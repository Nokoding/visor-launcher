package com.nokoding.deck;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** The RTSP messages of Wi-Fi Display: a parser fed with whatever TCP delivers, and two builders. No Android imports. */
final class MiceRtsp {
    static final int MAX_BYTES = 16 * 1024;

    static final class Message {
        boolean response;
        String method = "", uri = "", body = "";
        int status;
        final Map<String, String> headers = new LinkedHashMap<>();

        /** A header by its lower case name, or an empty string. */
        String header(String name) {
            String v = headers.get(name);
            return v == null ? "" : v;
        }

        int cseq() {
            return number(header("cseq"), 0);
        }
    }

    private final byte[] buffer = new byte[MAX_BYTES];
    private int have;

    /** False when the sender sent more than any real message holds. */
    boolean feed(byte[] data, int length) {
        if (length > MAX_BYTES - have) return false;
        System.arraycopy(data, 0, buffer, have, length);
        have += length;
        return true;
    }

    /** The next whole message, or null while it is not complete. */
    Message next() {
        int end = -1;
        for (int i = 0; i + 3 < have; i++) {
            if (buffer[i] == '\r' && buffer[i + 1] == '\n' && buffer[i + 2] == '\r' && buffer[i + 3] == '\n') {
                end = i;
                break;
            }
        }
        if (end < 0) return null;
        String[] lines = new String(buffer, 0, end, StandardCharsets.UTF_8).split("\r\n");
        Message m = new Message();
        String[] first = lines[0].trim().split(" ");
        if (first[0].startsWith("RTSP/")) {
            m.response = true;
            m.status = first.length > 1 ? number(first[1], 0) : 0;
        } else {
            m.method = first[0].toUpperCase(Locale.ROOT);
            m.uri = first.length > 1 ? first[1] : "";
        }
        for (int i = 1; i < lines.length; i++) {
            int c = lines[i].indexOf(':');
            if (c > 0) m.headers.put(lines[i].substring(0, c).trim().toLowerCase(Locale.ROOT), lines[i].substring(c + 1).trim());
        }
        int body = number(m.header("content-length"), 0);
        if (body < 0 || body > MAX_BYTES) body = 0;
        int total = end + 4 + body;
        if (total > have) return null;
        m.body = new String(buffer, end + 4, body, StandardCharsets.UTF_8);
        System.arraycopy(buffer, total, buffer, 0, have - total);
        have -= total;
        return m;
    }

    static String request(String method, String uri, int cseq, String headers, String body) {
        return build(method + " " + uri + " RTSP/1.0", cseq, headers, body);
    }

    static String response(int cseq, String headers, String body) {
        return build("RTSP/1.0 200 OK", cseq, headers, body);
    }

    private static String build(String line, int cseq, String headers, String body) {
        StringBuilder o = new StringBuilder(line).append("\r\nCSeq: ").append(cseq).append("\r\n").append(headers);
        if (!body.isEmpty()) {
            o.append("Content-Type: text/parameters\r\nContent-Length: ")
                    .append(body.getBytes(StandardCharsets.UTF_8).length).append("\r\n");
        }
        return o.append("\r\n").append(body).toString();
    }

    static int number(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
