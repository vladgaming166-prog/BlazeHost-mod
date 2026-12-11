package com.blazehost.relay;

public final class RelayMain {
    public static void main(String[] args) throws Exception {
        RelayConfig config = new RelayConfig();
        if (args.length > 0) {
            for (int i = 0; i < args.length - 1; i++) {
                if ("--bind".equals(args[i])) {
                    config.bindAddress = args[++i];
                } else if ("--public-host".equals(args[i])) {
                    config.publicHost = args[++i];
                } else if ("--control-port".equals(args[i])) {
                    config.controlPort = Integer.parseInt(args[++i]);
                } else if ("--admin-port".equals(args[i])) {
                    config.adminPort = Integer.parseInt(args[++i]);
                }
            }
        }
        RelayServer server = new RelayServer(config);
        Runtime.getRuntime().addShutdownHook(new Thread(server::close, "blazehost-relay-shutdown"));
        server.start();
        Thread.sleep(Long.MAX_VALUE);
    }
}
