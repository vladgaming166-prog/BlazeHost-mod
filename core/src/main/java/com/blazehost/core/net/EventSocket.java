package com.blazehost.core.net;

import com.blazehost.core.api.ApiClient;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public final class EventSocket implements AutoCloseable {
    private static final Gson GSON = new Gson();
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile WebSocket socket;
    private volatile Consumer<JsonObject> listener;

    public void start(ApiClient api, Consumer<JsonObject> listener) {
        this.listener = listener;
        running.set(true);
        connect(api);
    }

    private void connect(ApiClient api) {
        if (!running.get()) {
            return;
        }
        String token = api.getBearerToken();
        if (token == null || token.isBlank()) {
            return;
        }
        try {
            String url = api.websocketUrl() + "?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
            HttpClient http = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(8))
                    .build();
            http.newWebSocketBuilder()
                    .header("Authorization", "Bearer " + token)
                    .connectTimeout(Duration.ofSeconds(8))
                    .buildAsync(URI.create(url), new WebSocket.Listener() {
                        private final StringBuilder buffer = new StringBuilder();

                        @Override
                        public void onOpen(WebSocket webSocket) {
                            socket = webSocket;
                            webSocket.request(1);
                        }

                        @Override
                        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                            buffer.append(data);
                            if (last) {
                                String raw = buffer.toString();
                                buffer.setLength(0);
                                try {
                                    JsonObject json = GSON.fromJson(raw, JsonObject.class);
                                    if (json != null && listener != null) {
                                        listener.accept(json);
                                    }
                                } catch (Exception ignored) {
                                }
                            }
                            webSocket.request(1);
                            return null;
                        }

                        @Override
                        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                            socket = null;
                            scheduleReconnect(api);
                            return null;
                        }

                        @Override
                        public void onError(WebSocket webSocket, Throwable error) {
                            socket = null;
                            scheduleReconnect(api);
                        }
                    });
        } catch (Exception ignored) {
            scheduleReconnect(api);
        }
    }

    private void scheduleReconnect(ApiClient api) {
        if (!running.get()) {
            return;
        }
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(4000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            connect(api);
        }, "blazehost-events-reconnect");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void close() {
        running.set(false);
        WebSocket current = socket;
        socket = null;
        if (current != null) {
            try {
                current.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
            } catch (Exception ignored) {
            }
        }
    }
}
