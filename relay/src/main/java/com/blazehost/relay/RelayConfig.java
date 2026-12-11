package com.blazehost.relay;

public final class RelayConfig {
    public String bindAddress = env("BLAZEHOST_RELAY_BIND", "0.0.0.0");
    public String publicHost = env("BLAZEHOST_RELAY_PUBLIC_HOST", "127.0.0.1");
    public int controlPort = envInt("BLAZEHOST_RELAY_CONTROL_PORT", 25580);
    public int adminPort = envInt("BLAZEHOST_RELAY_ADMIN_PORT", 8788);
    public int gamePortMin = envInt("BLAZEHOST_RELAY_GAME_PORT_MIN", 26000);
    public int gamePortMax = envInt("BLAZEHOST_RELAY_GAME_PORT_MAX", 26999);
    public String sharedSecret = env("BLAZEHOST_RELAY_SECRET", "dev-relay-secret-change-me");
    public String backendUrl = env("BLAZEHOST_BACKEND_URL", "http://127.0.0.1:8787");
    public int handshakeTimeoutMs = 10_000;
    public int maxPlayersHardCap = 32;
    public int maxSessions = 5000;

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static int envInt(String key, int fallback) {
        try {
            return Integer.parseInt(env(key, Integer.toString(fallback)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
