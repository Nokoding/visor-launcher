package com.nokoding.visorlink.adb;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** One adb packet: a 24 byte header (six little endian ints) and a payload. See AOSP adb protocol.txt. Pure Java. */
final class AdbMessage {
    static final int HEADER = 24;
    static final int A_SYNC = 0x434e5953;
    static final int A_CNXN = 0x4e584e43;
    static final int A_AUTH = 0x48545541;
    static final int A_OPEN = 0x4e45504f;
    static final int A_OKAY = 0x59414b4f;
    static final int A_CLSE = 0x45534c43;
    static final int A_WRTE = 0x45545257;
    static final int A_STLS = 0x534c5453;

    static final int AUTH_TOKEN = 1;
    static final int AUTH_SIGNATURE = 2;
    static final int AUTH_RSAPUBLICKEY = 3;

    final int command;
    final int arg0;
    final int arg1;
    final byte[] payload;

    AdbMessage(int command, int arg0, int arg1, byte[] payload) {
        this.command = command;
        this.arg0 = arg0;
        this.arg1 = arg1;
        this.payload = payload == null ? new byte[0] : payload;
    }

    static boolean knownCommand(int c) {
        return c == A_SYNC || c == A_CNXN || c == A_AUTH || c == A_OPEN || c == A_OKAY || c == A_CLSE || c == A_WRTE || c == A_STLS;
    }

    /** Header plus payload. The checksum is the byte sum, which both sides ignore from protocol 0x01000001 on. */
    byte[] encode() {
        ByteBuffer b = ByteBuffer.allocate(HEADER + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        int sum = 0;
        for (byte x : payload) sum += x & 0xff;
        b.putInt(command).putInt(arg0).putInt(arg1).putInt(payload.length).putInt(sum).putInt(~command);
        b.put(payload);
        return b.array();
    }

    void writeTo(OutputStream out) throws IOException {
        out.write(encode());
        out.flush();
    }

    /** Reads one packet. Throws IOException for a closed stream, a bad magic, an unknown command or a payload over maxData. */
    static AdbMessage read(InputStream in, int maxData) throws IOException {
        byte[] h = new byte[HEADER];
        readFully(in, h);
        ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        int command = b.getInt();
        int arg0 = b.getInt();
        int arg1 = b.getInt();
        int len = b.getInt();
        b.getInt(); // checksum, ignored
        int magic = b.getInt();
        if (command != ~magic) throw new IOException("NOT AN ADB PACKET (BAD MAGIC)");
        if (!knownCommand(command)) throw new IOException("UNKNOWN ADB COMMAND");
        if (len < 0 || len > maxData) throw new IOException("ADB PACKET TOO BIG: " + len);
        byte[] payload = new byte[len];
        readFully(in, payload);
        return new AdbMessage(command, arg0, arg1, payload);
    }

    private static void readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new IOException("THE TV CLOSED THE CONNECTION");
            off += n;
        }
    }

    static String name(int c) {
        switch (c) {
            case A_SYNC: return "SYNC";
            case A_CNXN: return "CNXN";
            case A_AUTH: return "AUTH";
            case A_OPEN: return "OPEN";
            case A_OKAY: return "OKAY";
            case A_CLSE: return "CLSE";
            case A_WRTE: return "WRTE";
            case A_STLS: return "STLS";
            default: return "????";
        }
    }
}
