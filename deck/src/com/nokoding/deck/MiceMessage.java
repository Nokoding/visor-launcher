package com.nokoding.deck;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * The messages of [MS-MICE] section 2.2 on TCP 7250: Size (2 bytes, big endian, the whole message), Version 1,
 * Command, then TLVs of Type (1), Length (2) and Value. Names are UTF-16 little endian, as the spec's own examples
 * write them. No Android imports.
 */
final class MiceMessage {
    static final int PORT = 7250, VERSION = 1, MAX_BYTES = 4096;
    static final int SOURCE_READY = 1, STOP_PROJECTION = 2, SECURITY_HANDSHAKE = 3, SESSION_REQUEST = 4,
            PIN_CHALLENGE = 5, PIN_RESPONSE = 6;
    static final int T_NAME = 0, T_RTSP_PORT = 2, T_SOURCE_ID = 3;

    int size, command, rtspPort;
    String name = "";
    byte[] sourceId = new byte[0];

    /**
     * How long the message at the start of the buffer is: 0 while more bytes are needed, -1 when it is not a
     * message of this protocol and the connection should close.
     */
    static int length(byte[] b, int have) {
        if (have < 4) return 0;
        int size = u16(b, 0);
        if (size < 4 || size > MAX_BYTES || (b[2] & 255) != VERSION) return -1;
        return have >= size ? size : 0;
    }

    /** Parses one whole message, or null when a TLV runs past the end. */
    static MiceMessage parse(byte[] b, int length) {
        if (length < 4 || length > b.length || u16(b, 0) != length || (b[2] & 255) != VERSION) return null;
        MiceMessage m = new MiceMessage();
        m.size = length;
        m.command = b[3] & 255;
        // a security handshake or a PIN message is not offered by this sink, so their bodies are not read
        if (m.command != SOURCE_READY && m.command != STOP_PROJECTION) return m;
        int at = 4;
        while (at < length) {
            if (at + 3 > length) return null;
            int type = b[at] & 255, n = u16(b, at + 1);
            at += 3;
            if (at + n > length) return null;
            if (type == T_NAME) m.name = clean(new String(b, at, n & ~1, StandardCharsets.UTF_16LE));
            else if (type == T_RTSP_PORT && n == 2) m.rtspPort = u16(b, at);
            else if (type == T_SOURCE_ID) m.sourceId = java.util.Arrays.copyOfRange(b, at, at + n);
            at += n;
        }
        return m;
    }

    /** STOP_PROJECTION from the sink, when the viewer ends it here. */
    static byte[] stop(String friendlyName, byte[] sourceId) {
        ByteArrayOutputStream t = new ByteArrayOutputStream();
        byte[] n = friendlyName.getBytes(StandardCharsets.UTF_16LE);
        tlv(t, T_NAME, n, Math.min(n.length, 520));
        if (sourceId.length > 0) tlv(t, T_SOURCE_ID, sourceId, sourceId.length);
        byte[] body = t.toByteArray();
        byte[] out = new byte[4 + body.length];
        out[0] = (byte) (out.length >> 8);
        out[1] = (byte) out.length;
        out[2] = VERSION;
        out[3] = STOP_PROJECTION;
        System.arraycopy(body, 0, out, 4, body.length);
        return out;
    }

    private static void tlv(ByteArrayOutputStream o, int type, byte[] value, int n) {
        o.write(type);
        o.write(n >> 8);
        o.write(n);
        o.write(value, 0, n);
    }

    private static int u16(byte[] b, int at) {
        return ((b[at] & 255) << 8) | (b[at + 1] & 255);
    }

    private static String clean(String s) {
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < s.length() && o.length() < 64; i++) {
            char c = s.charAt(i);
            if (!Character.isISOControl(c)) o.append(c);
        }
        return o.toString().trim();
    }
}
