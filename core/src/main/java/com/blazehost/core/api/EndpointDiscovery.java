package com.blazehost.core.api;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public final class EndpointDiscovery {
    public static final String DEFAULT_LOCAL = "http://127.0.0.1:8787";
    public static final String DISCOVERY_URL =
            "https://raw.githubusercontent.com/vladgaming166-prog/BlazeHost-mod/cursor/blazehost-complete-mod-b244/dist/servers.json";
    public static final String FALLBACK_API = "https://processed-cancer-coffee-noble.trycloudflare.com";

    private static final Gson GSON = new Gson();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(6))
            .build();

    private static volatile String cached;
    private static volatile long cachedAt;

    private EndpointDiscovery() {
    }

    public static boolean isLocalDefault(String url) {
        if (url == null || url.isBlank() || "auto".equalsIgnoreCase(url.trim())) {
            return true;
        }
        String value = trimSlash(url).toLowerCase();
        return value.equals(DEFAULT_LOCAL) || value.equals("http://localhost:8787");
    }

    public static String resolve(String configured) {
        if (!isLocalDefault(configured)) {
            return trimSlash(configured);
        }
        String discovered = fetchDiscovery();
        if (discovered != null && !discovered.isBlank()) {
            return trimSlash(discovered);
        }
        if (FALLBACK_API != null && !FALLBACK_API.isBlank()) {
            return trimSlash(FALLBACK_API);
        }
        return trimSlash(configured == null || configured.isBlank() ? DEFAULT_LOCAL : configured);
    }

    public static String fetchDiscovery() {
        long now = System.currentTimeMillis();
        if (cached != null && now - cachedAt < 60_000) {
            return cached;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(DISCOVERY_URL))
                    .timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/json")
                    .header("User-Agent", "BlazeHost-Client/1.0")
                    .GET()
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300 || response.body() == null) {
                return cached;
            }
            JsonObject json = GSON.fromJson(response.body(), JsonObject.class);
            if (json != null && json.has("apiBaseUrl")) {
                String url = json.get("apiBaseUrl").getAsString();
                if (url != null && !url.isBlank() && !isLocalDefault(url)) {
                    cached = trimSlash(url);
                    cachedAt = now;
                    return cached;
                }
            }
        } catch (Exception ignored) {
        }
        return cached;
    }

    public static String trimSlash(String url) {
        if (url == null || url.isBlank()) {
            return DEFAULT_LOCAL;
        }
        String trimmed = url.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }
}
