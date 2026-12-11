package com.blazehost.core.net;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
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
    private final StringBuilder textBuf = new StringBuilder();
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();
    private volatile WebSocket control;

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
            control = connect(WsUrls.relaySocket(relayUrl, "host", sessionId, hostToken, null), hostListener());
        } catch (Exception e) {
            running.set(false);
            throw new IOException("Could not open BlazeHost websocket relay: " + e.getMessage(), e);
        }
        Thread keep = new Thread(this::maintain, "blazehost-ws-host");
        keep.setDaemon(true);
        keep.start();
    }

    private WebSocket.Listener hostListener() {
        return new WebSocket.Listener() {
            @Override
            public void onOpen(WebSocket webSocket) {
                textBuf.setLength(0);
                webSocket.request(1);
            }

            @Override
            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                textBuf.append(data);
                if (!last) {
                    webSocket.request(1);
                    return null;
                }
                String line = textBuf.toString().trim();
                textBuf.setLength(0);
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

            @Override
            public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                if (control == webSocket) {
                    control = null;
                }
                return null;
            }
        };
    }

    private void maintain() {
        while (running.get()) {
            try {
                WebSocket current = control;
                if (current == null || current.isOutputClosed() || current.isInputClosed()) {
                    control = connect(WsUrls.relaySocket(relayUrl, "host", sessionId, hostToken, null), hostListener());
                    continue;
                }
                current.sendPing(ByteBuffer.wrap(new byte[]{1}));
                Thread.sleep(15_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                LOG.warning("Host relay websocket reconnect: " + e.getMessage());
                try {
                    Thread.sleep(2_000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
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
                local = connectLan(port);
                Socket tcp = local;
                data = connect(WsUrls.relaySocket(relayUrl, "data", sessionId, hostToken, connId), new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer buffer, boolean last) {
                        try {
                            byte[] bytes = new byte[buffer.remaining()];
                            buffer.get(bytes);
                            tcp.getOutputStream().write(bytes);
                            tcp.getOutputStream().flush();
                        } catch (IOException ignored) {
                            webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "");
                            TcpPipe.silentClose(tcp);
                        }
                        webSocket.request(1);
                        return null;
                    }

                    @Override
                    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                        TcpPipe.silentClose(tcp);
                        return null;
                    }

                    @Override
                    public void onError(WebSocket webSocket, Throwable error) {
                        TcpPipe.silentClose(tcp);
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

    private static Socket connectLan(int port) throws IOException {
        IOException last = new IOException("Integrated server is not listening");
        for (int attempt = 0; attempt < 15; attempt++) {
            Socket socket = new Socket();
            try {
                socket.connect(new InetSocketAddress("127.0.0.1", port), 1000);
                socket.setTcpNoDelay(true);
                return socket;
            } catch (IOException e) {
                last = e;
                TcpPipe.silentClose(socket);
                try {
                    Thread.sleep(200);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
        throw last;
    }

    private WebSocket connect(String url, WebSocket.Listener listener) throws Exception {
        CountDownLatch open = new CountDownLatch(1);
        WebSocket[] holder = new WebSocket[1];
        Exception[] error = new Exception[1];
        http.newWebSocketBuilder()
                .header("Authorization", "Bearer " + hostToken)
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
                    public CompletionStage<?> onPing(WebSocket webSocket, ByteBuffer message) {
                        webSocket.request(1);
                        return listener.onPing(webSocket, message);
                    }

                    @Override
                    public CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer message) {
                        webSocket.request(1);
                        return listener.onPong(webSocket, message);
                    }

                    @Override
                    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                        return listener.onClose(webSocket, statusCode, reason);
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

    static void copyTcpToWs(Socket tcp, WebSocket ws) {
        try {
            tcp.setSoTimeout(1000);
            InputStream in = tcp.getInputStream();
            byte[] buffer = new byte[16 * 1024];
            while (!ws.isOutputClosed() && !tcp.isClosed()) {
                int read;
                try {
                    read = in.read(buffer);
                } catch (SocketTimeoutException timeout) {
                    continue;
                }
                if (read == -1) {
                    break;
                }
                ByteBuffer chunk = ByteBuffer.wrap(java.util.Arrays.copyOf(buffer, read));
                ws.sendBinary(chunk, true).join();
            }
        } catch (IOException ignored) {
            // peer closed
        } finally {
            TcpPipe.silentClose(tcp);
            try {
                ws.sendClose(WebSocket.NORMAL_CLOSURE, "");
            } catch (Exception ignored) {
                // already closed
            }
        }
    }

    public boolean isRunning() {
        WebSocket current = control;
        return running.get() && current != null && !current.isOutputClosed();
    }

    @Override
    public void close() {
        running.set(false);
        WebSocket current = control;
        control = null;
        if (current != null) {
            try {
                current.sendClose(WebSocket.NORMAL_CLOSURE, "");
            } catch (Exception ignored) {
                // already closed
            }
        }
    }
}
