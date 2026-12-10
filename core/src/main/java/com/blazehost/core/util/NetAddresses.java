package com.blazehost.core.util;

import java.net.InetAddress;

public final class NetAddresses {
    private NetAddresses() {
    }

    public static boolean isPublicReachable(String host) {
        if (host == null || host.isBlank()) {
            return false;
        }
        String trimmed = host.trim().toLowerCase();
        if ("localhost".equals(trimmed) || trimmed.endsWith(".local") || trimmed.endsWith(".internal")) {
            return false;
        }
        try {
            InetAddress address = InetAddress.getByName(host);
            return !(address.isAnyLocalAddress()
                    || address.isLoopbackAddress()
                    || address.isLinkLocalAddress()
                    || address.isSiteLocalAddress()
                    || address.isMulticastAddress());
        } catch (Exception e) {
            return false;
        }
    }
}
