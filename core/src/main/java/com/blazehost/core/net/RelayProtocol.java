package com.blazehost.core.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Line-oriented relay handshake, then raw Minecraft TCP.
 *
 * HOST control:
 *   BLAZEHOST/1
 *   ROLE HOST
 *   SESSION <id>
 *   TOKEN <hostRelayToken>
 *
 * HOST data:
 *   BLAZEHOST/1
 *   ROLE DATA
 *   SESSION <id>
 *   TOKEN <hostRelayToken>
 *   CONN <connId>
 *
 * GUEST is not used by the Minecraft client (it speaks vanilla protocol on the
 * allocated public port). DATA/HOST are only on the control port.
 */
public final class RelayProtocol {
    public static final String VERSION = "BLAZEHOST/1";

    private RelayProtocol() {
    }

    public static void writeHandshake(OutputStream out, Map<String, String> fields) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append(VERSION).append('\n');
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            sb.append(entry.getKey()).append(' ').append(entry.getValue()).append('\n');
        }
        sb.append('\n');
        out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    public static Map<String, String> readHandshake(InputStream in, int maxBytes) throws IOException {
        Map<String, String> fields = new LinkedHashMap<>();
        String first = LineIO.readLine(in, maxBytes);
        if (first == null || !VERSION.equals(first.trim())) {
            throw new IOException("Invalid relay handshake");
        }
        int total = first.length();
        while (true) {
            String line = LineIO.readLine(in, maxBytes);
            if (line == null) {
                throw new IOException("Truncated relay handshake");
            }
            total += line.length() + 1;
            if (total > maxBytes) {
                throw new IOException("Relay handshake too large");
            }
            if (line.isEmpty()) {
                break;
            }
            int space = line.indexOf(' ');
            if (space <= 0) {
                fields.put(line.trim(), "");
            } else {
                fields.put(line.substring(0, space).trim(), line.substring(space + 1).trim());
            }
        }
        return fields;
    }

    public static void writeLine(OutputStream out, String line) throws IOException {
        out.write((line + "\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }
}
