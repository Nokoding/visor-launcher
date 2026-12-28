package com.nokoding.deck;

/**
 * 2.38 NOTE STYLE DISCORD: the layout math of a card that looks like the Discord overlay notification. Pure Java.
 * All numbers are design px on a 1920 by 1080 screen, made large enough to read from a couch. u turns them into pixels.
 * Toasts sit at the left edge, top by default, newest at the corner.
 */
final class DiscordLayout {
    private DiscordLayout() {}

    static final float CARD_W = 680, CARD_H = 172, GAP = 16, MARGIN = 40, RADIUS = 18, PAD = 20;
    static final float AVATAR = 84, AVATAR_GAP = 20, BADGE = 34;
    static final float NAME_SIZE = 33, SUB_SIZE = 24, TEXT_SIZE = 28, LINE = 34;
    static final int BG = 0xE61E1F22, BORDER = 0x33FFFFFF, NAME = 0xFFFFFFFF, SUB = 0xFF949BA4, TEXT = 0xFFDBDEE1, BLURPLE = 0xFF5865F2;

    /** Toast rectangles {x, y, w, h} per card at the left edge, the newest (index 0) at the top or bottom corner. @return how many */
    static int toastCards(int h, float u, boolean bottom, int count, float[] out) {
        float m = MARGIN * u, ch = CARD_H * u, gap = GAP * u;
        int n = Math.min(count, out.length / 4);
        for (int i = 0; i < n; i++) {
            out[i * 4] = m;
            out[i * 4 + 1] = bottom ? h - m - ch - i * (ch + gap) : m + i * (ch + gap);
            out[i * 4 + 2] = CARD_W * u;
            out[i * 4 + 3] = ch;
        }
        return n;
    }

    /** In the NOTE SCENE the cards keep the right half, with the Discord height. */
    static int sceneCards(int w, int h, float u, int count, float[] out) {
        float m = NoteScene.MARGIN * u, ch = CARD_H * u, gap = GAP * u;
        float x = w / 2f + NoteScene.GAP * u / 2f, cw = Math.max(0, w - m - x);
        int fit = (int) Math.max(0, Math.floor((h - 2 * m + gap) / (ch + gap)));
        int n = Math.min(Math.min(count, fit), out.length / 4);
        float y = (h - (n * ch + Math.max(0, n - 1) * gap)) / 2f;
        for (int i = 0; i < n; i++) {
            out[i * 4] = x; out[i * 4 + 1] = y + i * (ch + gap); out[i * 4 + 2] = cw; out[i * 4 + 3] = ch;
        }
        return n;
    }

    /** How far left a card is shifted while it slides in: all the way off the screen at appear 0, in place at 1. */
    static float slide(float appear, float x, float w) {
        float a = appear < 0f ? 0f : (appear > 1f ? 1f : appear);
        return -(1f - a) * (x + w);
    }

    /** The line under the name: the notification's subtext, else a conversation title that differs from the sender, else "". */
    static String subLine(String sub, String conv, String sender) {
        if (sub != null && !sub.isEmpty()) return sub;
        if (conv != null && !conv.isEmpty() && !conv.equals(sender)) return conv;
        return "";
    }

    static float textLeft(float x, float u) { return x + (PAD + AVATAR + AVATAR_GAP) * u; }

    static float textRight(float x, float w, float u) { return x + w - PAD * u; }

    /** Where the name ends: before the corner badge. */
    static float nameRight(float x, float w, float u) { return x + w - (PAD + BADGE + 12) * u; }

    static float textWidth(float w, float u) { return w - (PAD + AVATAR + AVATAR_GAP + PAD) * u; }

    /** The avatar circle: {centre x, centre y, radius}. */
    static void avatar(float x, float y, float h, float u, float[] out) {
        out[2] = AVATAR * u / 2f;
        out[0] = x + PAD * u + out[2];
        out[1] = y + h / 2f;
    }

    /** The small app badge in the top right corner: {left, top, size}. */
    static void badge(float x, float y, float w, float u, float[] out) {
        out[2] = BADGE * u;
        out[0] = x + w - PAD * u * 0.7f - out[2];
        out[1] = y + PAD * u * 0.7f;
    }

    static float nameBase(boolean hasSub) { return hasSub ? 46 : 58; }

    static float subBase() { return 78; }

    /** Baseline of message line i (0 or 1), from the card top. */
    static float textBase(boolean hasSub, int i) { return (hasSub ? 116 : 100) + i * LINE; }
}
