package com.blazehost.core.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EndpointDiscoveryTest {
    @Test
    void treatsBlankAndLoopbackAsLocalDefault() {
        assertTrue(EndpointDiscovery.isLocalDefault(null));
        assertTrue(EndpointDiscovery.isLocalDefault(""));
        assertTrue(EndpointDiscovery.isLocalDefault("auto"));
        assertTrue(EndpointDiscovery.isLocalDefault("http://127.0.0.1:8787"));
        assertTrue(EndpointDiscovery.isLocalDefault("http://localhost:8787/"));
        assertFalse(EndpointDiscovery.isLocalDefault("https://example.invalid"));
    }

    @Test
    void keepsExplicitRemoteUrls() {
        assertEquals("https://api.example", EndpointDiscovery.resolve("https://api.example/"));
    }

    @Test
    void detectsCloudflareQuickTunnels() {
        assertTrue(EndpointDiscovery.isEphemeralTunnel("https://processed-cancer-coffee-noble.trycloudflare.com"));
        assertFalse(EndpointDiscovery.isEphemeralTunnel("https://api.example"));
        assertFalse(EndpointDiscovery.isEphemeralTunnel("auto"));
    }

    @Test
    void forgetClearsCachedEndpointsWithoutChangingExplicitHosts() {
        EndpointDiscovery.forget();
        assertEquals("https://api.example", EndpointDiscovery.resolve("https://api.example/"));
        EndpointDiscovery.forget();
        assertEquals("https://api.example", EndpointDiscovery.resolve("https://api.example/"));
    }
}
