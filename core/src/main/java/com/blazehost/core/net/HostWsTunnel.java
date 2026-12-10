package com.blazehost.core.net;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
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
import java.util.function.IntSupplier;
import java.util.logging.Logger;

/**
 * Host reverse tunnel over WebSocket so BlazeHost can run on HTTPS-only hosting.
 */
public final class HostWsTunnel implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger("BlazeHost");
    private final String relayUrl;
    private final String sessionId;
    private final String hostToken;
    private final IntSupplier localPort;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();
    private WebSocket control;

    public HostWsTunnel(String relayUrl, String sessionId, String hostToken, IntSupplier localPort) {
        this.relayUrl = relayUrl;
        this.sessionId = sessionId;
        this.hostToken = hostToken;
        this.localPort = localPort;
    }

    public void start() throws IOException {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            control = connect(roleUrl("host", null), new WebSocket.Listener() {
                @Override
                public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                    String line = data.toString();
                    if (line.startsWith("OPEN ")) {
                        openData(line.substring(5).trim());
                    }
                    webSocket.request(1);
                    return null;
                }

                @Override
                public void onError(WebSocket webSocket, Throwable error) {
                    LOG.warning("Host relay websocket error: " + error.getMessage());
                }
            });
        } catch (Exception e) {
            running.set(false);
            throw new IOException("Could not open BlazeHost websocket relay: " + e.getMessage(), e);
        }
    }

    private void openData(String connId) {
        Thread t = new Thread(() -> {
            Socket local = null;
            WebSocket data = null;
            try {
                int port = localPort.getAsInt();
                if (port <= 0) {
                    throw new IOException("Integrated server is not listening");
                }
                local = new Socket();
                local.connect(new InetSocketAddress("127.0.0.1", port), 4000);
                local.setTcpNoDelay(true);
                Socket tcp = local;
                data = connect(roleUrl("data", connId), new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer buffer, boolean last) {
                        try {
                            byte[] bytes = new byte[buffer.remaining()];
                            buffer.get(bytes);
                            tcp.getOutputStream().write(bytes);
                            tcp.getOutputStream().flush();
                        } catch (IOException ignored) {
                            webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "");
                        }
                        webSocket.request(1);
                        return null;
                    }
                });
                copyTcpToWs(tcp, data);
            } catch (Exception e) {
                LOG.warning("Failed to open guest websocket pipe: " + e.getMessage());
                TcpPipe.silentClose(local);
                if (data != null) {
                    data.sendClose(WebSocket.NORMAL_CLOSURE, "");
                }
            }
        }, "blazehost-ws-data-" + connId);
        t.setDaemon(true);
        t.start();
    }

    private WebSocket connect(String url, WebSocket.Listener listener) throws Exception {
        CountDownLatch open = new CountDownLatch(1);
        WebSocket[] holder = new WebSocket[1];
        Exception[] error = new Exception[1];
        http.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .buildAsync(URI.create(url), new WebSocket.Listener() {
                    @Override
                    public void onOpen(WebSocket webSocket) {
                        holder[0] = webSocket;
                        listener.onOpen(webSocket);
                        webSocket.request(1);
                        open.countDown();
                    }

                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        return listener.onText(webSocket, data, last);
                    }

                    @Override
                    public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer buffer, boolean last) {
                        return listener.onBinary(webSocket, buffer, last);
                    }

                    @Override
                    public void onError(WebSocket webSocket, Throwable throwable) {
                        error[0] = throwable instanceof Exception ? (Exception) throwable : new IOException(throwable);
                        listener.onError(webSocket, throwable);
                        open.countDown();
                    }
                });
        if (!open.await(10, TimeUnit.SECONDS)) {
            throw new IOException("Timed out opening websocket relay");
        }
        if (holder[0] == null) {
            throw error[0] == null ? new IOException("Websocket relay failed") : error[0];
        }
        return holder[0];
    }

    private String roleUrl(String role, String conn) {
        String encodedSession = URLEncoder.encode(sessionId, StandardCharsets.UTF_8);
        String encodedToken = URLEncoder.encode(hostToken, StandardCharsets.UTF_8);
        String url = relayUrl + "?role=" + role + "&session=" + encodedSession + "&token=" + encodedToken;
        if (conn != null) {
            url += "&conn=" + URLEncoder.encode(conn, StandardCharsets.UTF_8);
        }
        return url;
    }

    static void copyTcpToWs(Socket tcp, WebSocket ws) {
        try {
            InputStream in = tcp.getInputStream();
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1 && !ws.isOutputClosed()) {
                ByteBuffer chunk = ByteBuffer.wrap(java.util.Arrays.copyOf(buffer, read));
                ws.sendBinary(chunk, true).join();
            }
        } catch (IOException ignored) {
            // peer closed
        } finally {
            TcpPipe.silentClose(tcp);
            ws.sendClose(WebSocket.NORMAL_CLOSURE, "");
        }
    }

    public boolean isRunning() {
        return running.get() && control != null && !control.isOutputClosed();
    }

    @Override
    public void close() {
        running.set(false);
        if (control != null) {
            control.sendClose(WebSocket.NORMAL_CLOSURE, "");
        }
    }
}
