package com.blazehost.relay;

import com.blazehost.core.model.RelayEndpoint;
import com.blazehost.core.net.HostRelayTunnel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RelayServerTest {
    private RelayServer relay;

    @AfterEach
    void tearDown() {
        if (relay != null) {
            relay.close();
        }
    }

    @Test
    void guestBytesReachLocalMinecraftPortWithoutExposingHost() throws Exception {
        RelayConfig config = new RelayConfig();
        config.bindAddress = "127.0.0.1";
        config.publicHost = "127.0.0.1";
        config.controlPort = 0;
        config.adminPort = 0;
        relay = new RelayServer(config);
        relay.start();

        String sessionId = "session-test-1";
        String token = "host-token-secret";
        relay.registerSession(sessionId, token, 8);

        AtomicInteger localPort = new AtomicInteger();
        CountDownLatch localAccepted = new CountDownLatch(1);
        AtomicReference<String> localReceived = new AtomicReference<>();
        ServerSocket fakeIntegrated = new ServerSocket();
        fakeIntegrated.bind(new InetSocketAddress("127.0.0.1", 0));
        localPort.set(fakeIntegrated.getLocalPort());
        Thread localThread = new Thread(() -> {
            try (Socket mc = fakeIntegrated.accept()) {
                localAccepted.countDown();
                byte[] buf = new byte[64];
                int read = mc.getInputStream().read(buf);
                localReceived.set(new String(buf, 0, read, StandardCharsets.US_ASCII));
                mc.getOutputStream().write("from-host".getBytes(StandardCharsets.US_ASCII));
                mc.getOutputStream().flush();
            } catch (Exception ignored) {
            }
        }, "fake-mc");
        localThread.setDaemon(true);
        localThread.start();

        RelayEndpoint endpoint = new RelayEndpoint();
        endpoint.controlHost = "127.0.0.1";
        endpoint.controlPort = relay.controlPort();
        HostRelayTunnel tunnel = new HostRelayTunnel(endpoint, sessionId, token, localPort::get);
        tunnel.start();

        RelaySession session = waitForLive(sessionId);
        try (Socket guest = new Socket()) {
            guest.connect(new InetSocketAddress("127.0.0.1", session.publicPort), 3000);
            OutputStream out = guest.getOutputStream();
            out.write("hello-from-guest".getBytes(StandardCharsets.US_ASCII));
            out.flush();
            assertTrue(localAccepted.await(5, TimeUnit.SECONDS), "integrated server never received the guest");
            InputStream in = guest.getInputStream();
            byte[] buf = new byte[64];
            int read = in.read(buf);
            assertEquals("from-host", new String(buf, 0, read, StandardCharsets.US_ASCII));
        }
        assertEquals("hello-from-guest", localReceived.get());
        tunnel.close();
        fakeIntegrated.close();
    }

    private RelaySession waitForLive(String sessionId) throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            RelaySession session = relay.session(sessionId);
            if (session != null && session.live && session.publicPort > 0) {
                return session;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("relay session did not become live");
    }
}
