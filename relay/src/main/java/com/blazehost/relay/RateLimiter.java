package com.blazehost.relay;

import java.time.Instant;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class RateLimiter {
    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final int max;
    private final long windowMs;

    RateLimiter(int max, long windowMs) {
        this.max = max;
        this.windowMs = windowMs;
    }

    boolean allow(String key) {
        long now = Instant.now().toEpochMilli();
        Window window = windows.computeIfAbsent(key, ignored -> new Window());
        synchronized (window) {
            if (now - window.start > windowMs) {
                window.start = now;
                window.count = 0;
            }
            window.count++;
            return window.count <= max;
        }
    }

    void sweep() {
        long now = Instant.now().toEpochMilli();
        Iterator<Map.Entry<String, Window>> it = windows.entrySet().iterator();
        while (it.hasNext()) {
            Window window = it.next().getValue();
            if (now - window.start > windowMs * 4) {
                it.remove();
            }
        }
    }

    private static final class Window {
        long start = Instant.now().toEpochMilli();
        int count;
    }
}
