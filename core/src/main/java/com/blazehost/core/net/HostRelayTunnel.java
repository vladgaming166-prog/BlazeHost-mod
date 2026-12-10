package com.blazehost.core.net;

import com.blazehost.core.model.RelayEndpoint;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;
import java.util.logging.Logger;

/**
 * Host-side reverse tunnel. The host never accepts inbound NAT traffic.
 * Guests connect to the relay public port; the relay asks this tunnel to open
 * a DATA stream which is spliced onto the local IntegratedServer LAN port.
 */
public final class HostRelayTunnel implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger("BlazeHost");
    private final RelayEndpoint endpoint;
    private final String sessionId;
    private final String hostToken;
    private final IntSupplier localPort;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Socket control;

    public HostRelayTunnel(RelayEndpoint endpoint, String sessionId, String hostToken, IntSupplier localPort) {
        this.endpoint = endpoint;
        this.sessionId = sessionId;
        this.hostToken = hostToken;
        this.localPort = localPort;
    }

    public void start() throws IOException {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        control = new Socket();
        control.connect(new InetSocketAddress(endpoint.controlHost, endpoint.controlPort), 8000);
        control.setTcpNoDelay(true);
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("ROLE", "HOST");
        fields.put("SESSION", sessionId);
        fields.put("TOKEN", hostToken);
        RelayProtocol.writeHandshake(control.getOutputStream(), fields);
        String status = LineIO.readLine(control.getInputStream(), 512);
        if (status == null || !status.startsWith("OK")) {
            running.set(false);
            throw new IOException("Relay rejected host tunnel: " + status);
        }
        Thread readerThread = new Thread(this::readControl, "blazehost-relay-control");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    private void readControl() {
        try {
            InputStream in = control.getInputStream();
            String line;
            while (running.get() && (line = LineIO.readLine(in, 512)) != null) {
                if (line.startsWith("OPEN ")) {
                    String connId = line.substring(5).trim();
                    openData(connId);
                } else if (line.startsWith("ERR ")) {
                    LOG.warning("Relay error: " + line.substring(4));
                }
            }
        } catch (IOException e) {
            if (running.get()) {
                LOG.warning("Relay control closed: " + e.getMessage());
            }
        } finally {
            close();
        }
    }

    private void openData(String connId) {
        Thread t = new Thread(() -> {
            Socket relayData = null;
            Socket local = null;
            try {
                int port = localPort.getAsInt();
                if (port <= 0) {
                    throw new IOException("Integrated server is not listening");
                }
                relayData = new Socket();
                relayData.connect(new InetSocketAddress(endpoint.controlHost, endpoint.controlPort), 8000);
                relayData.setTcpNoDelay(true);
                Map<String, String> fields = new LinkedHashMap<>();
                fields.put("ROLE", "DATA");
                fields.put("SESSION", sessionId);
                fields.put("TOKEN", hostToken);
                fields.put("CONN", connId);
                RelayProtocol.writeHandshake(relayData.getOutputStream(), fields);
                String status = LineIO.readLine(relayData.getInputStream(), 512);
                if (status == null || !status.startsWith("OK")) {
                    throw new IOException("DATA rejected: " + status);
                }
                local = new Socket();
                local.connect(new InetSocketAddress("127.0.0.1", port), 4000);
                local.setTcpNoDelay(true);
                TcpPipe.splice(relayData, local);
            } catch (IOException e) {
                LOG.warning("Failed to open guest data pipe: " + e.getMessage());
                TcpPipe.silentClose(relayData);
                TcpPipe.silentClose(local);
            }
        }, "blazehost-data-" + connId);
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void close() {
        running.set(false);
        TcpPipe.silentClose(control);
    }

    public boolean isRunning() {
        return running.get() && control != null && control.isConnected() && !control.isClosed();
    }
}
