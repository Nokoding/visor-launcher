package com.nokoding.visorlink;

/** 1.12 mouse and keyboard: the messages of the contract as bytes. Pure Java. All numbers big endian. */
final class CtlMsg {
    private CtlMsg() {}

    static final int MOVE = 1, BUTTON = 2, SCROLL = 3, KEY = 4, TEXT = 5, MEDIA = 6, PING = 7, BYE = 8, KEYBOARD = 9, FOCUS = 10;
    static final int LEFT = 1, RIGHT = 2;
    static final int TEXT_MAX = 1000;
    static final int ENTER = 0x28, ESCAPE = 0x29, BACKSPACE = 0x2A, TAB = 0x2B, DELETE = 0x4C;
    static final int ARROW_RIGHT = 0x4F, ARROW_LEFT = 0x50, ARROW_DOWN = 0x51, ARROW_UP = 0x52, LEFT_SHIFT = 0xE1;
    static final int HOME = 0x223, BACK = 0x224, PLAY = 0xCD, VOLUME_UP = 0xE9, VOLUME_DOWN = 0xEA;

    private static byte[] two16(int type, int a, int b) {
        return new byte[] {(byte) type, (byte) (a >> 8), (byte) a, (byte) (b >> 8), (byte) b};
    }

    static byte[] move(int dx, int dy) { return two16(MOVE, dx, dy); }

    /** 120 is one notch, up and right are positive. */
    static byte[] scroll(int vertical, int horizontal) { return two16(SCROLL, vertical, horizontal); }

    static byte[] button(int button, boolean down) { return new byte[] {BUTTON, (byte) button, (byte) (down ? 1 : 0)}; }

    static byte[] key(int usage, boolean down) { return new byte[] {KEY, (byte) (usage >> 8), (byte) usage, (byte) (down ? 1 : 0)}; }

    static byte[] media(int usage, boolean down) { return new byte[] {MEDIA, (byte) (usage >> 8), (byte) usage, (byte) (down ? 1 : 0)}; }

    static byte[] text(byte[] utf8, int from, int n) {
        byte[] o = new byte[1 + n];
        o[0] = TEXT;
        System.arraycopy(utf8, from, o, 1, n);
        return o;
    }

    static byte[] ping(int n) { return new byte[] {PING, (byte) (n >> 24), (byte) (n >> 16), (byte) (n >> 8), (byte) n}; }

    static byte[] bye(int reason) { return new byte[] {BYE, (byte) reason}; }

    static byte[] keyboard(boolean open) { return new byte[] {KEYBOARD, (byte) (open ? 1 : 0)}; }
}
