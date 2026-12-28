package com.nokoding.deck;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * 2.62 mouse and keyboard: the three virtual devices as bytes. Pure Java. The HID report descriptors, the reports, and the
 * uhid events of include/uapi/linux/uhid.h (packed structs, the box's own byte order, little endian on ARM). The mouse and
 * the media device declare no letter keys, so Android does not count them as a keyboard. Only the keyboard does.
 */
final class VmkHid {
    private VmkHid() {}

    static final int MOUSE = 0, KEYBOARD = 1, MEDIA = 2;

    /** Every name holds "virtual": the cards on the TV refuse such a device (TvAdbKeyRule), so a phone cannot say yes. */
    static final String[] NAMES = {"Visor virtual mouse", "Visor virtual keyboard", "Visor virtual media keys"};

    static final int UHID_DESTROY = 1, UHID_OPEN = 4, UHID_CREATE2 = 11, UHID_INPUT2 = 12;
    static final int BUS_USB = 3, VENDOR = 0x1209, PRODUCT = 0x0001;
    /** sizeof(struct uhid_event): the type, then a union of 4376 (uhid_create2_req, rounded up to 8 for a 64 bit member). */
    static final int EVENT_SIZE = 4380;

    private static byte[] b(int... v) {
        byte[] o = new byte[v.length];
        for (int i = 0; i < v.length; i++) o[i] = (byte) v[i];
        return o;
    }

    /** 3 buttons, x and y 16 bit relative, wheel, horizontal wheel (AC Pan). */
    static final byte[] MOUSE_DESCRIPTOR = b(
            0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x09, 0x01, 0xA1, 0x00,
            0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x05, 0x81, 0x01,
            0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x16, 0x01, 0x80, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95, 0x02, 0x81, 0x06,
            0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
            0x05, 0x0C, 0x0A, 0x38, 0x02, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
            0xC0, 0xC0);

    /** Boot style: a modifier byte, a reserved byte, six keys. */
    static final byte[] KEYBOARD_DESCRIPTOR = b(
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01,
            0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
            0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x26, 0xDD, 0x00, 0x05, 0x07, 0x19, 0x00, 0x29, 0xDD, 0x81, 0x00,
            0xC0);

    /** The media usages of page 0x0C in the order of their bits: home, back, play, next, previous, up, down, mute. */
    static final int[] MEDIA_USAGES = {0x223, 0x224, 0xCD, 0xB5, 0xB6, 0xE9, 0xEA, 0xE2};
    /** The keys of page 7 that work without the keyboard: Enter, Escape, right, left, down, up. */
    static final int[] PAD_USAGES = {0x28, 0x29, 0x4F, 0x50, 0x51, 0x52};

    /** Report 1 the media keys, report 2 the six keys of the arrow pad. Each a bit of its own, so nothing else is declared. */
    static final byte[] MEDIA_DESCRIPTOR = b(
            0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, 0x01, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08,
            0x0A, 0x23, 0x02, 0x0A, 0x24, 0x02, 0x09, 0xCD, 0x09, 0xB5, 0x09, 0xB6, 0x09, 0xE9, 0x09, 0xEA, 0x09, 0xE2,
            0x81, 0x02, 0xC0,
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x02, 0x05, 0x07, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x06,
            0x09, 0x28, 0x09, 0x29, 0x09, 0x4F, 0x09, 0x50, 0x09, 0x51, 0x09, 0x52, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x02, 0x81, 0x01, 0xC0);

    static byte[] descriptor(int device) {
        return device == MOUSE ? MOUSE_DESCRIPTOR : device == KEYBOARD ? KEYBOARD_DESCRIPTOR : MEDIA_DESCRIPTOR;
    }

    static byte[] mouse(int buttons, int dx, int dy, int wheel, int pan) {
        dx = Math.max(-32767, dx);
        dy = Math.max(-32767, dy);
        return b(buttons & 7, dx, dx >> 8, dy, dy >> 8, wheel, pan);
    }

    static byte[] keyboard(int modifiers, int[] keys, int n) {
        byte[] o = new byte[8];
        o[0] = (byte) modifiers;
        for (int i = 0; i < Math.min(6, n); i++) o[2 + i] = (byte) keys[i];
        return o;
    }

    static byte[] media(int bits) { return b(1, bits); }

    static byte[] pad(int bits) { return b(2, bits); }

    static int index(int[] list, int usage) {
        for (int i = 0; i < list.length; i++) if (list[i] == usage) return i;
        return -1;
    }

    // ------------------------------------------------------------------ uhid events

    /** UHID_CREATE2. Short of EVENT_SIZE: the kernel fills the rest with zeros. */
    static byte[] create(int device) {
        byte[] desc = descriptor(device);
        ByteBuffer o = ByteBuffer.allocate(4 + 276 + desc.length).order(ByteOrder.LITTLE_ENDIAN);
        o.putInt(UHID_CREATE2);
        o.put(NAMES[device].getBytes(StandardCharsets.US_ASCII));
        o.position(4 + 128);
        o.put(("deck/vmk/" + device).getBytes(StandardCharsets.US_ASCII));
        o.position(4 + 256);
        o.putShort((short) desc.length).putShort((short) BUS_USB).putInt(VENDOR).putInt(PRODUCT + device).putInt(1).putInt(0);
        o.put(desc);
        return o.array();
    }

    static byte[] input(byte[] report) {
        return ByteBuffer.allocate(6 + report.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(UHID_INPUT2).putShort((short) report.length).put(report).array();
    }

    static byte[] destroy() { return b(UHID_DESTROY, 0, 0, 0); }
}
