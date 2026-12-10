package com.blazehost.core.net;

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
}
