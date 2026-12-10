package com.blazehost.core.net;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public final class WsUrls {
    private WsUrls() {
    }

    public static String relay(String httpBase) {
        String base = httpBase == null ? "" : httpBase.trim();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.startsWith("https://")) {
            return "wss://" + base.substring("https://".length()) + "/v1/relay";
        }
        if (base.startsWith("http://")) {
            return "ws://" + base.substring("http://".length()) + "/v1/relay";
        }
        return base + "/v1/relay";
    }

    public static String relaySocket(String relayUrl, String role, String session, String token, String conn) {
        StringBuilder url = new StringBuilder(relayUrl == null ? "" : relayUrl);
        url.append(relayUrl != null && relayUrl.contains("?") ? '&' : '?');
        url.append("role=").append(enc(role));
        url.append("&session=").append(enc(session));
        if (token != null && !token.isBlank()) {
            url.append("&token=").append(enc(token));
        }
        if (conn != null && !conn.isBlank()) {
            url.append("&conn=").append(enc(conn));
        }
        return url.toString();
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
