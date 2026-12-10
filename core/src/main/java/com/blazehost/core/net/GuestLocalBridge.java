package com.blazehost.core.net;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Local TCP port on the guest that Minecraft connects to. Bytes are spliced
 * over an outbound websocket to the BlazeHost relay, then to the host world.
 */
public final class GuestLocalBridge implements AutoCloseable {
    private final String relayUrl;
    private final String sessionId;
    private final String bearerToken;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();
    private ServerSocket server;

    public GuestLocalBridge(String relayUrl, String sessionId, String bearerToken) {
        this.relayUrl = relayUrl;
        this.sessionId = sessionId;
        this.bearerToken = bearerToken;
    }

    public int start() throws IOException {
        if (!running.compareAndSet(false, true)) {
            return server.getLocalPort();
        }
        server = new ServerSocket();
        server.bind(new InetSocketAddress("127.0.0.1", 0));
        Thread accept = new Thread(this::acceptLoop, "blazehost-guest-bridge");
        accept.setDaemon(true);
        accept.start();
        return server.getLocalPort();
    }

    private void acceptLoop() {
        while (running.get() && server != null && !server.isClosed()) {
            try {
                Socket local = server.accept();
                local.setTcpNoDelay(true);
                Thread t = new Thread(() -> handle(local), "blazehost-guest-conn");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                if (running.get()) {
                    break;
                }
            }
        }
    }

    private void handle(Socket local) {
        try {
            String url = relayUrl
                    + "?role=guest&session=" + URLEncoder.encode(sessionId, StandardCharsets.UTF_8)
                    + "&token=" + URLEncoder.encode(bearerToken, StandardCharsets.UTF_8);
            CountDownLatch open = new CountDownLatch(1);
            WebSocket[] holder = new WebSocket[1];
            Exception[] error = new Exception[1];
            http.newWebSocketBuilder()
                    .header("Authorization", "Bearer " + bearerToken)
                    .connectTimeout(Duration.ofSeconds(8))
                    .buildAsync(URI.create(url), new WebSocket.Listener() {
                        @Override
                        public void onOpen(WebSocket webSocket) {
                            holder[0] = webSocket;
                            webSocket.request(1);
                            open.countDown();
                        }

                        @Override
                        public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer buffer, boolean last) {
                            try {
                                byte[] bytes = new byte[buffer.remaining()];
                                buffer.get(bytes);
                                local.getOutputStream().write(bytes);
                                local.getOutputStream().flush();
                            } catch (IOException ignored) {
                                webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "");
                            }
                            webSocket.request(1);
                            return null;
                        }

                        @Override
                        public void onError(WebSocket webSocket, Throwable throwable) {
                            error[0] = throwable instanceof Exception ? (Exception) throwable : new IOException(throwable);
                            open.countDown();
                        }
                    });
            if (!open.await(10, TimeUnit.SECONDS) || holder[0] == null) {
                throw error[0] == null ? new IOException("Guest relay websocket failed") : error[0];
            }
            HostWsTunnel.copyTcpToWs(local, holder[0]);
        } catch (Exception e) {
            TcpPipe.silentClose(local);
        }
    }

    @Override
    public void close() {
        running.set(false);
        if (server != null) {
            try {
                server.close();
            } catch (IOException ignored) {
            }
        }
    }
}
