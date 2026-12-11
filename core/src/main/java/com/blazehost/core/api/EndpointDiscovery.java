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
    public static final String FALLBACK_API = "https://ongoing-diane-rome-doors.trycloudflare.com";

    private static final Gson GSON = new Gson();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(6))
            .build();

    private static volatile String cached;
    private static volatile long cachedAt;
    private static volatile String lastGood;
    private static volatile long lastGoodAt;

    private EndpointDiscovery() {
    }

    public static boolean isLocalDefault(String url) {
        if (url == null || url.isBlank() || "auto".equalsIgnoreCase(url.trim())) {
            return true;
        }
        String value = trimSlash(url).toLowerCase();
        return value.equals(DEFAULT_LOCAL) || value.equals("http://localhost:8787");
    }

    public static boolean isEphemeralTunnel(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            String host = URI.create(url.trim()).getHost();
            return host != null && host.toLowerCase().endsWith(".trycloudflare.com");
        } catch (Exception ignored) {
            return url.toLowerCase().contains(".trycloudflare.com");
        }
    }

    public static void forget() {
        lastGood = null;
        lastGoodAt = 0;
        cached = null;
        cachedAt = 0;
    }

    public static String resolve(String configured) {
        long now = System.currentTimeMillis();
        if (lastGood != null && now - lastGoodAt < 45_000) {
            if (isLocalDefault(configured) || isEphemeralTunnel(configured) || lastGood.equals(trimSlash(configured))) {
                if (!isEphemeralTunnel(lastGood) || reachable(lastGood)) {
                    return lastGood;
                }
                forget();
            }
        }
        if (!isLocalDefault(configured)) {
            String explicit = trimSlash(configured);
            if (!isEphemeralTunnel(explicit) || reachable(explicit)) {
                remember(explicit);
                return explicit;
            }
        }
        String discovered = fetchLiveDiscovery();
        if (discovered != null) {
            remember(discovered);
            return lastGood;
        }
        if (FALLBACK_API != null && !FALLBACK_API.isBlank() && reachable(FALLBACK_API)) {
            remember(trimSlash(FALLBACK_API));
            return lastGood;
        }
        return DEFAULT_LOCAL;
    }

    private static String fetchLiveDiscovery() {
        String discovered = fetchDiscovery();
        if (discovered != null && !discovered.isBlank() && reachable(discovered)) {
            return trimSlash(discovered);
        }
        cached = null;
        cachedAt = 0;
        discovered = fetchDiscovery();
        if (discovered != null && !discovered.isBlank() && reachable(discovered)) {
            return trimSlash(discovered);
        }
        return null;
    }

    public static String fetchDiscovery() {
        long now = System.currentTimeMillis();
        if (cached != null && now - cachedAt < 60_000) {
            return cached;
        }
        String url = fetchDiscoveryBody(DISCOVERY_URL + "?t=" + (now / 30_000));
        if (url == null) {
            url = fetchDiscoveryBody(DISCOVERY_URL);
        }
        if (url != null) {
            cached = url;
            cachedAt = now;
        }
        return cached;
    }

    private static String fetchDiscoveryBody(String discoveryUrl) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(discoveryUrl))
                    .timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-cache")
                    .header("User-Agent", "BlazeHost-Client/1.0")
                    .GET()
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300 || response.body() == null) {
                return null;
            }
            JsonObject json = GSON.fromJson(response.body(), JsonObject.class);
            if (json != null && json.has("apiBaseUrl")) {
                String url = json.get("apiBaseUrl").getAsString();
                if (url != null && !url.isBlank() && !isLocalDefault(url)) {
                    return trimSlash(url);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    static boolean reachable(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(trimSlash(url) + "/health"))
                    .timeout(Duration.ofSeconds(5))
                    .header("User-Agent", "BlazeHost-Client/1.0")
                    .GET()
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            return response.statusCode() >= 200 && response.statusCode() < 300;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void remember(String url) {
        lastGood = url;
        lastGoodAt = System.currentTimeMillis();
    }

    public static String trimSlash(String url) {
        if (url == null || url.isBlank()) {
            return DEFAULT_LOCAL;
        }
        String trimmed = url.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }
}
