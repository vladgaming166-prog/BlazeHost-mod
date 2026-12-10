package com.blazehost.core.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;

public final class TcpPipe {
    private TcpPipe() {
    }

    public static void splice(Socket a, Socket b) {
        Thread ab = new Thread(() -> copy(a, b), "blazehost-pipe-ab");
        Thread ba = new Thread(() -> copy(b, a), "blazehost-pipe-ba");
        ab.setDaemon(true);
        ba.setDaemon(true);
        ab.start();
        ba.start();
    }

    public static void copy(Socket from, Socket to) {
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                out.flush();
            }
        } catch (SocketException ignored) {
            // peer closed
        } catch (IOException ignored) {
            // broken pipe
        } finally {
            silentClose(from);
            silentClose(to);
        }
    }

    public static void silentClose(Socket socket) {
        if (socket == null) {
            return;
        }
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
