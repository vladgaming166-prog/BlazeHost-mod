package com.blazehost.core.net;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WsUrlsTest {
    @Test
    void convertsHttpAndHttpsBases() {
        assertEquals("wss://example.test/v1/relay", WsUrls.relay("https://example.test/"));
        assertEquals("ws://127.0.0.1:8787/v1/relay", WsUrls.relay("http://127.0.0.1:8787"));
    }
}
