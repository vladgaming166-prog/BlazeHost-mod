package com.blazehost.core.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetAddressesTest {
    @Test
    void hidesPrivateAddresses() {
        assertFalse(NetAddresses.isPublicReachable("127.0.0.1"));
        assertFalse(NetAddresses.isPublicReachable("localhost"));
        assertFalse(NetAddresses.isPublicReachable("10.0.0.4"));
        assertFalse(NetAddresses.isPublicReachable("192.168.1.10"));
        assertFalse(NetAddresses.isPublicReachable("172.16.0.8"));
        assertTrue(NetAddresses.isPublicReachable("1.1.1.1"));
    }
}
