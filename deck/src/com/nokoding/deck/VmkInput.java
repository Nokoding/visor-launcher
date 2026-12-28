package com.nokoding.deck;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * 2.62 mouse and keyboard: turns the phone's messages into commands for the helper. Pure Java. It checks every range, holds
 * what is down (so all of it can be let go), and keeps the rest of a scroll notch. A helper command is one letter, two bytes
 * of length and the payload. Nothing here is ever logged.
 */
final class VmkInput {
    static final int MOVE = 1, BUTTON = 2, SCROLL = 3, KEY = 4, TEXT = 5, MEDIA = 6, PING = 7, BYE = 8, KEYBOARD = 9;
    /** 2.67, TV to phone: a text field got focus or lost it (docs/specs/mouse-keyboard.md). */
    static final int FOCUS = 10;
    static final int TEXT_MAX = 1000, NOTCH = 120;
    /** Helper commands: report, open the keyboard, close it, paste text, still there, quit. */
    static final byte CMD_REPORT = 'R', CMD_OPEN = 'O', CMD_CLOSE = 'C', CMD_TEXT = 'T', CMD_KEEP = 'K', CMD_QUIT = 'X';

    private int buttons, modifiers, mediaBits, padBits, scrollV, scrollH;
    private final int[] keys = new int[32];
    private int held;
    private boolean keyboardOpen;

    static byte[] command(byte letter, byte[] payload) {
        byte[] o = new byte[3 + payload.length];
        o[0] = letter;
        o[1] = (byte) (payload.length >> 8);
        o[2] = (byte) payload.length;
        System.arraycopy(payload, 0, o, 3, payload.length);
        return o;
    }

    static byte[] report(int device, byte[] data) {
        byte[] p = new byte[1 + data.length];
        p[0] = (byte) device;
        System.arraycopy(data, 0, p, 1, data.length);
        return command(CMD_REPORT, p);
    }

    boolean keyboardOpen() { return keyboardOpen; }

    private static int u16(byte[] m, int at) { return ((m[at] & 255) << 8) | (m[at + 1] & 255); }

    private static int s16(byte[] m, int at) { return (short) u16(m, at); }

    /** The commands for one message. Empty for anything wrong or unknown. PING and BYE belong to the connection. */
    ArrayList<byte[]> apply(byte[] m) {
        ArrayList<byte[]> out = new ArrayList<>();
        if (m == null || m.length == 0) return out;
        switch (m[0]) {
            case MOVE:
                if (m.length == 5) out.add(report(VmkHid.MOUSE, VmkHid.mouse(buttons, s16(m, 1), s16(m, 3), 0, 0)));
                break;
            case BUTTON: {
                if (m.length != 3 || m[1] < 1 || m[1] > 3 || m[2] < 0 || m[2] > 1) break;
                int bit = 1 << (m[1] - 1);
                buttons = m[2] == 1 ? buttons | bit : buttons & ~bit;
                out.add(report(VmkHid.MOUSE, VmkHid.mouse(buttons, 0, 0, 0, 0)));
                break;
            }
            case SCROLL: {
                if (m.length != 5) break;
                scrollV += s16(m, 1);
                scrollH += s16(m, 3);
                int v = scrollV / NOTCH, h = scrollH / NOTCH;
                scrollV -= v * NOTCH;
                scrollH -= h * NOTCH;
                while (v != 0 || h != 0) {
                    int a = Math.max(-127, Math.min(127, v)), b = Math.max(-127, Math.min(127, h));
                    out.add(report(VmkHid.MOUSE, VmkHid.mouse(buttons, 0, 0, a, b)));
                    v -= a;
                    h -= b;
                }
                break;
            }
            case KEY:
                if (m.length == 4 && m[3] >= 0 && m[3] <= 1) key(u16(m, 1), m[3] == 1, out);
                break;
            case TEXT: {
                if (!keyboardOpen || m.length < 2 || m.length > 1 + TEXT_MAX) break;
                try {
                    StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(m, 1, m.length - 1));
                } catch (CharacterCodingException bad) {
                    break;
                }
                byte[] t = new byte[m.length - 1];
                System.arraycopy(m, 1, t, 0, t.length);
                out.add(command(CMD_TEXT, t));
                break;
            }
            case MEDIA: {
                if (m.length != 4 || m[3] < 0 || m[3] > 1) break;
                int i = VmkHid.index(VmkHid.MEDIA_USAGES, u16(m, 1));
                if (i < 0) break;
                mediaBits = m[3] == 1 ? mediaBits | (1 << i) : mediaBits & ~(1 << i);
                out.add(report(VmkHid.MEDIA, VmkHid.media(mediaBits)));
                break;
            }
            case KEYBOARD:
                if (m.length != 2 || m[1] < 0 || m[1] > 1 || (m[1] == 1) == keyboardOpen) break;
                if (m[1] == 1) {
                    keyboardOpen = true;
                    out.add(command(CMD_OPEN, new byte[0]));
                } else {
                    closeKeyboard(out);
                }
                break;
            default:
                break;
        }
        return out;
    }

    private void key(int usage, boolean down, ArrayList<byte[]> out) {
        boolean modifier = usage >= 0xE0 && usage <= 0xE7;
        if (!modifier && (usage < 0x04 || usage > 0xDD)) return;
        int pad = VmkHid.index(VmkHid.PAD_USAGES, usage);
        // a key of the arrow pad that went down without the keyboard comes up the same way, even if it opened in between
        if (pad >= 0 && (padBits & (1 << pad)) != 0 && !down) {
            padBits &= ~(1 << pad);
            out.add(report(VmkHid.MEDIA, VmkHid.pad(padBits)));
            return;
        }
        if (!keyboardOpen) {
            if (pad < 0) return;
            padBits = down ? padBits | (1 << pad) : padBits & ~(1 << pad);
            out.add(report(VmkHid.MEDIA, VmkHid.pad(padBits)));
            return;
        }
        if (modifier) {
            int bit = 1 << (usage - 0xE0);
            modifiers = down ? modifiers | bit : modifiers & ~bit;
        } else {
            int at = -1;
            for (int i = 0; i < held; i++) if (keys[i] == usage) at = i;
            if (down && at < 0 && held < keys.length) keys[held++] = usage;
            if (!down && at >= 0) {
                System.arraycopy(keys, at + 1, keys, at, held - at - 1);
                held--;
            }
        }
        out.add(report(VmkHid.KEYBOARD, VmkHid.keyboard(modifiers, keys, held)));
    }

    private void closeKeyboard(ArrayList<byte[]> out) {
        if (modifiers != 0 || held != 0) out.add(report(VmkHid.KEYBOARD, VmkHid.keyboard(0, keys, 0)));
        modifiers = 0;
        held = 0;
        keyboardOpen = false;
        out.add(command(CMD_CLOSE, new byte[0]));
    }

    /** Lets go of everything, unplugs the keyboard and ends the helper. */
    ArrayList<byte[]> releaseAll() {
        ArrayList<byte[]> out = new ArrayList<>();
        if (buttons != 0) out.add(report(VmkHid.MOUSE, VmkHid.mouse(0, 0, 0, 0, 0)));
        if (mediaBits != 0) out.add(report(VmkHid.MEDIA, VmkHid.media(0)));
        if (padBits != 0) out.add(report(VmkHid.MEDIA, VmkHid.pad(0)));
        buttons = mediaBits = padBits = scrollV = scrollH = 0;
        if (keyboardOpen) closeKeyboard(out);
        out.add(command(CMD_QUIT, new byte[0]));
        return out;
    }
}
