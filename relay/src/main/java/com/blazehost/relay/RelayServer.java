package com.blazehost.relay;

import com.blazehost.core.net.LineIO;
import com.blazehost.core.net.RelayProtocol;
import com.blazehost.core.net.TcpPipe;
import com.blazehost.core.util.Tokens;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

public final class RelayServer implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger("BlazeHostRelay");
    private static final Gson GSON = new Gson();

    private final RelayConfig config;
    private final Map<String, RelaySession> sessions = new ConcurrentHashMap<>();
    private final RateLimiter handshakeLimiter = new RateLimiter(40, 10_000);
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "blazehost-relay");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean running = new AtomicBoolean(false);
    private ServerSocket controlServer;
    private HttpServer adminServer;

    public RelayServer(RelayConfig config) {
        this.config = config;
    }

    public RelayConfig config() {
        return config;
    }

    public void start() throws IOException {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        controlServer = new ServerSocket();
        controlServer.bind(new InetSocketAddress(config.bindAddress, config.controlPort));
        adminServer = HttpServer.create(new InetSocketAddress(config.bindAddress, config.adminPort), 0);
        adminServer.createContext("/health", this::health);
        adminServer.createContext("/internal/sessions", this::adminSessions);
        adminServer.setExecutor(pool);
        adminServer.start();
        pool.submit(this::acceptControl);
        pool.submit(() -> {
            while (running.get()) {
                handshakeLimiter.sweep();
                expirePending();
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        });
        LOG.info("BlazeHost relay listening control=" + config.controlPort + " admin=" + config.adminPort);
    }

    public int controlPort() {
        return controlServer == null ? config.controlPort : controlServer.getLocalPort();
    }

    public int adminPort() {
        return adminServer == null ? config.adminPort : adminServer.getAddress().getPort();
    }

    public String publicHost() {
        return config.publicHost;
    }

    public RelaySession registerSession(String sessionId, String token, int maxPlayers) {
        if (sessions.size() >= config.maxSessions) {
            throw new IllegalStateException("Relay is full");
        }
        int cap = Math.min(Math.max(maxPlayers, 1), config.maxPlayersHardCap);
        RelaySession session = new RelaySession(sessionId, token, cap);
        sessions.put(sessionId, session);
        return session;
    }

    public void unregisterSession(String sessionId) {
        RelaySession session = sessions.remove(sessionId);
        if (session != null) {
            closeSession(session);
        }
    }

    public RelaySession session(String sessionId) {
        return sessions.get(sessionId);
    }

    private void acceptControl() {
        while (running.get()) {
            try {
                Socket socket = controlServer.accept();
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(config.handshakeTimeoutMs);
                pool.submit(() -> handleControl(socket));
            } catch (IOException e) {
                if (running.get()) {
                    LOG.warning("Control accept failed: " + e.getMessage());
                }
            }
        }
    }

    private void handleControl(Socket socket) {
        String ip = socket.getInetAddress() == null ? "unknown" : socket.getInetAddress().getHostAddress();
        try {
            if (!handshakeLimiter.allow(ip)) {
                RelayProtocol.writeLine(socket.getOutputStream(), "ERR rate_limited");
                socket.close();
                return;
            }
            Map<String, String> fields = RelayProtocol.readHandshake(socket.getInputStream(), 2048);
            String role = value(fields, "ROLE");
            String sessionId = value(fields, "SESSION");
            String token = value(fields, "TOKEN");
            RelaySession session = sessions.get(sessionId);
            if (session == null || token == null || !Tokens.constantTimeEquals(session.token, token)) {
                RelayProtocol.writeLine(socket.getOutputStream(), "ERR unauthorized");
                socket.close();
                return;
            }
            if ("HOST".equals(role)) {
                bindHost(session, socket);
            } else if ("DATA".equals(role)) {
                attachData(session, value(fields, "CONN"), socket);
            } else {
                RelayProtocol.writeLine(socket.getOutputStream(), "ERR unknown_role");
                socket.close();
            }
        } catch (Exception e) {
            TcpPipe.silentClose(socket);
        }
    }

    private void bindHost(RelaySession session, Socket socket) throws IOException {
        if (session.hostControl != null && !session.hostControl.isClosed()) {
            RelayProtocol.writeLine(socket.getOutputStream(), "ERR already_bound");
            socket.close();
            return;
        }
        ServerSocket publicServer = new ServerSocket();
        publicServer.bind(new InetSocketAddress(config.bindAddress, 0));
        session.publicServer = publicServer;
        session.publicPort = publicServer.getLocalPort();
        session.hostControl = socket;
        session.live = true;
        socket.setSoTimeout(0);
        RelayProtocol.writeLine(socket.getOutputStream(), "OK " + config.publicHost + " " + session.publicPort);
        pool.submit(() -> acceptGuests(session));
        pool.submit(() -> watchHost(session, socket));
        LOG.info("Session " + session.sessionId + " bound on " + session.publicPort);
    }

    private void acceptGuests(RelaySession session) {
        while (running.get() && session.live && session.publicServer != null && !session.publicServer.isClosed()) {
            try {
                Socket guest = session.publicServer.accept();
                guest.setTcpNoDelay(true);
                if (session.guests.get() >= session.maxPlayers) {
                    guest.close();
                    continue;
                }
                String connId = UUID.randomUUID().toString().replace("-", "");
                session.pending.put(connId, new RelaySession.PendingGuest(guest));
                session.guests.incrementAndGet();
                try {
                    RelayProtocol.writeLine(session.hostControl.getOutputStream(), "OPEN " + connId);
                } catch (IOException e) {
                    session.pending.remove(connId);
                    session.guests.decrementAndGet();
                    guest.close();
                }
            } catch (IOException e) {
                if (session.live) {
                    LOG.fine("Guest accept ended for " + session.sessionId);
                }
                break;
            }
        }
    }

    private void attachData(RelaySession session, String connId, Socket data) throws IOException {
        RelaySession.PendingGuest pending = session.pending.remove(connId);
        if (pending == null) {
            RelayProtocol.writeLine(data.getOutputStream(), "ERR unknown_conn");
            data.close();
            session.guests.decrementAndGet();
            return;
        }
        data.setSoTimeout(0);
        pending.guest.setSoTimeout(0);
        RelayProtocol.writeLine(data.getOutputStream(), "OK");
        TcpPipe.splice(pending.guest, data);
        pool.submit(() -> {
            while (!pending.guest.isClosed() && !data.isClosed()) {
                try {
                    Thread.sleep(250);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            session.guests.decrementAndGet();
            TcpPipe.silentClose(pending.guest);
            TcpPipe.silentClose(data);
        });
    }

    private void watchHost(RelaySession session, Socket socket) {
        try {
            InputStream in = socket.getInputStream();
            while (session.live && in.read() != -1) {
                // Host control is write-mostly; any inbound bytes keep the socket alive.
            }
        } catch (IOException ignored) {
        } finally {
            unregisterSession(session.sessionId);
        }
    }

    private void expirePending() {
        long now = System.currentTimeMillis();
        for (RelaySession session : sessions.values()) {
            session.pending.entrySet().removeIf(entry -> {
                if (now - entry.getValue().createdAt > 15_000) {
                    TcpPipe.silentClose(entry.getValue().guest);
                    session.guests.decrementAndGet();
                    return true;
                }
                return false;
            });
        }
    }

    private void closeSession(RelaySession session) {
        session.live = false;
        TcpPipe.silentClose(session.hostControl);
        if (session.publicServer != null) {
            try {
                session.publicServer.close();
            } catch (IOException ignored) {
            }
        }
        for (RelaySession.PendingGuest pending : session.pending.values()) {
            TcpPipe.silentClose(pending.guest);
        }
        session.pending.clear();
    }

    private void health(HttpExchange exchange) throws IOException {
        JsonObject json = new JsonObject();
        json.addProperty("ok", true);
        json.addProperty("sessions", sessions.size());
        writeJson(exchange, 200, json);
    }

    private void adminSessions(HttpExchange exchange) throws IOException {
        if (!authorize(exchange)) {
            writeJson(exchange, 401, error("unauthorized"));
            return;
        }
        try {
            if ("POST".equals(exchange.getRequestMethod())) {
                JsonObject body = readJson(exchange);
                String sessionId = body.get("sessionId").getAsString();
                String token = body.get("token").getAsString();
                int maxPlayers = body.has("maxPlayers") ? body.get("maxPlayers").getAsInt() : 8;
                registerSession(sessionId, token, maxPlayers);
                JsonObject ok = new JsonObject();
                ok.addProperty("ok", true);
                ok.addProperty("controlHost", config.publicHost);
                ok.addProperty("controlPort", controlPort());
                writeJson(exchange, 200, ok);
            } else if ("DELETE".equals(exchange.getRequestMethod())) {
                String query = exchange.getRequestURI().getQuery();
                String sessionId = query == null ? "" : query.replace("id=", "");
                unregisterSession(sessionId);
                JsonObject ok = new JsonObject();
                ok.addProperty("ok", true);
                writeJson(exchange, 200, ok);
            } else if ("GET".equals(exchange.getRequestMethod())) {
                String query = exchange.getRequestURI().getRawQuery();
                String sessionId = null;
                if (query != null) {
                    for (String part : query.split("&")) {
                        if (part.startsWith("id=")) {
                            sessionId = java.net.URLDecoder.decode(part.substring(3), StandardCharsets.UTF_8);
                        }
                    }
                }
                RelaySession session = sessionId == null ? null : sessions.get(sessionId);
                JsonObject json = new JsonObject();
                json.addProperty("found", session != null);
                if (session != null) {
                    json.addProperty("live", session.live);
                    json.addProperty("publicHost", config.publicHost);
                    json.addProperty("publicPort", session.publicPort);
                    json.addProperty("guests", session.guests.get());
                }
                writeJson(exchange, 200, json);
            } else {
                writeJson(exchange, 405, error("method"));
            }
        } catch (Exception e) {
            writeJson(exchange, 400, error(e.getMessage()));
        }
    }

    private boolean authorize(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            return false;
        }
        return Tokens.constantTimeEquals(header.substring("Bearer ".length()), config.sharedSecret);
    }

    private static JsonObject readJson(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readAllBytes();
        return GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), JsonObject.class);
    }

    private static void writeJson(HttpExchange exchange, int status, JsonObject json) throws IOException {
        byte[] bytes = GSON.toJson(json).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static JsonObject error(String message) {
        JsonObject json = new JsonObject();
        json.addProperty("error", message == null ? "error" : message);
        return json;
    }

    private static String value(Map<String, String> fields, String key) {
        return fields.getOrDefault(key, fields.getOrDefault(key.toLowerCase(), null));
    }

    @Override
    public void close() {
        running.set(false);
        for (String id : sessions.keySet()) {
            unregisterSession(id);
        }
        if (controlServer != null) {
            try {
                controlServer.close();
            } catch (IOException ignored) {
            }
        }
        if (adminServer != null) {
            adminServer.stop(0);
        }
        pool.shutdownNow();
    }
}
