package com.blazehost.relay;

import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

final class RelaySession {
    final String sessionId;
    final String token;
    final int maxPlayers;
    volatile Socket hostControl;
    volatile ServerSocket publicServer;
    volatile int publicPort;
    volatile boolean live;
    final AtomicInteger guests = new AtomicInteger();
    final Map<String, PendingGuest> pending = new ConcurrentHashMap<>();

    RelaySession(String sessionId, String token, int maxPlayers) {
        this.sessionId = sessionId;
        this.token = token;
        this.maxPlayers = maxPlayers;
    }

    static final class PendingGuest {
        final Socket guest;
        final long createdAt = System.currentTimeMillis();

        PendingGuest(Socket guest) {
            this.guest = guest;
        }
    }
}
