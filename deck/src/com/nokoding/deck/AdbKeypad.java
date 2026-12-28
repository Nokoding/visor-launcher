package com.nokoding.deck;

import java.util.HashSet;

/**
 * 2.27 ADB LAB, OVERLAY KEYPAD: the state of a small number pad that sits over Settings while the Wireless debugging
 * pairing dialog stays open. The remote types the pairing code (and the port, if AUTO READ could not read it) with
 * the D-pad. Pure Java: key codes are plain ints, the view and the key filter are in AdbLabRunner and PsService.
 *
 * Layout, focus moves with the D-pad and does not wrap:
 * <pre>
 *   1   2   3
 *   4   5   6
 *   7   8   9
 *  DEL  0  FIELD
 *      GO
 * </pre>
 * Number keys on the remote (and the keypad's number row) type a digit straight away. OK presses the focused key.
 * Back, B and Escape close the pad. The channel keys move it to another corner (2.28). Every other key (Home, volume, power, the PS button) passes, so the pad can never
 * hold the remote hostage. A key taken on its down is also taken on its up, even if the pad closed in between, so no
 * orphan key up reaches Settings.
 */
final class AdbKeypad {
    static final int CODE_DIGITS = 6, PORT_MAX_DIGITS = 5;
    static final int FIELD_CODE = 0, FIELD_PORT = 1;
    static final String[] FIELD_NAMES = {"CODE", "PORT"};

    /** Key ids on the pad, in focus order. */
    static final String[] KEYS = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "DEL", "0", "FIELD", "GO"};
    static final int K_DEL = 9, K_ZERO = 10, K_FIELD = 11, K_GO = 12;

    /** What onKey says. */
    static final int PASS = 0, TAKEN = 1, SUBMIT = 2, CANCEL = 3;
    /** 2.28: the channel keys move the pad to the next or the previous corner (the caller does the move). */
    static final int CORNER_NEXT = 4, CORNER_PREV = 5;

    // key codes (the same numbers as android.view.KeyEvent, so this class needs no Android)
    static final int UP = 19, DOWN = 20, LEFT = 21, RIGHT = 22, CENTER = 23, ENTER = 66, NUM_ENTER = 160, BTN_A = 96;
    static final int BACK = 4, BTN_B = 97, ESC = 111, DEL = 67, FWD_DEL = 112, CLEAR = 28;
    static final int K0 = 7, K9 = 16, NUM0 = 144, NUM9 = 153;
    static final int CH_UP = 166, CH_DOWN = 167;

    static final long IDLE_MS = 3 * 60 * 1000L;

    final StringBuilder code = new StringBuilder();
    final StringBuilder port = new StringBuilder();
    int field = FIELD_CODE;
    int focus = 4;          // the 5 key
    boolean visible;
    String hint = "";
    private int lastCol = 1;
    private long lastKeyAt;
    private final HashSet<Integer> pendingUp = new HashSet<>();

    // ------------------------------------------------------------------ show, hide, fill

    void show(long now, String presetPort, String presetCode) {
        code.setLength(0);
        port.setLength(0);
        if (presetPort != null && presetPort.matches("\\d{1,5}")) port.append(presetPort);
        if (presetCode != null && presetCode.matches("\\d{1,6}")) code.append(presetCode);
        field = code.length() >= CODE_DIGITS && !portOk() ? FIELD_PORT : FIELD_CODE;
        focus = 4;
        lastCol = 1;
        hint = "";
        visible = true;
        lastKeyAt = now;
    }

    void hide() { visible = false; }

    /** True when the pad is hidden and owes no key up: the key filter can skip it without a call. */
    boolean idle() { return !visible && pendingUp.isEmpty(); }

    /** True when the pad has been left alone too long and should close itself. */
    boolean expired(long now) { return visible && now - lastKeyAt > IDLE_MS; }

    // ------------------------------------------------------------------ values

    boolean portOk() {
        if (port.length() < 4 || port.length() > PORT_MAX_DIGITS) return false;
        return AdbDialogParse.validPort(Integer.parseInt(port.toString()));
    }

    boolean codeOk() { return code.length() == CODE_DIGITS; }

    boolean canSubmit() { return codeOk() && portOk(); }

    int portValue() { return portOk() ? Integer.parseInt(port.toString()) : -1; }

    /** Why GO does nothing yet, or "" when it can run. */
    String blockReason() {
        if (!codeOk()) return "THE CODE NEEDS 6 DIGITS (HAS " + code.length() + ")";
        if (!portOk()) return "THE PORT NEEDS 4 OR 5 DIGITS, 1024 TO 65535";
        return "";
    }

    String current() { return field == FIELD_CODE ? code.toString() : port.toString(); }

    // ------------------------------------------------------------------ keys

    static boolean isDigitKey(int k) { return (k >= K0 && k <= K9) || (k >= NUM0 && k <= NUM9); }

    static int digitOf(int k) { return k >= NUM0 ? k - NUM0 : k - K0; }

    static boolean isBack(int k) { return k == BACK || k == BTN_B || k == ESC; }

    static boolean isPress(int k) { return k == CENTER || k == ENTER || k == NUM_ENTER || k == BTN_A; }

    static boolean isErase(int k) { return k == DEL || k == FWD_DEL || k == CLEAR; }

    static boolean isMove(int k) { return k == UP || k == DOWN || k == LEFT || k == RIGHT; }

    /** True when the pad takes this key code while it is open. */
    static boolean takes(int k) { return isDigitKey(k) || isBack(k) || isPress(k) || isErase(k) || isMove(k) || isCorner(k); }

    static boolean isCorner(int k) { return k == CH_UP || k == CH_DOWN; }

    int row() { return focus == K_GO ? 4 : focus / 3; }

    int col() { return focus == K_GO ? lastCol : focus % 3; }

    private void focusAt(int row, int col) {
        if (row >= 4) { focus = K_GO; return; }
        focus = Math.max(0, Math.min(3, row)) * 3 + Math.max(0, Math.min(2, col));
    }

    /**
     * One key event. Returns PASS (not ours), TAKEN (ours, nothing more to do), SUBMIT (GO with a complete code and
     * port: the caller pairs now) or CANCEL (the pad closed itself).
     */
    int onKey(int keyCode, boolean down, int repeat, long now) {
        if (!down) return pendingUp.remove(keyCode) ? TAKEN : PASS;
        if (!visible || !takes(keyCode)) return PASS;
        pendingUp.add(keyCode);
        lastKeyAt = now;
        if (repeat > 0) return TAKEN;
        if (isBack(keyCode)) { visible = false; return CANCEL; }
        if (isCorner(keyCode)) return keyCode == CH_UP ? CORNER_NEXT : CORNER_PREV;
        if (isMove(keyCode)) { move(keyCode); return TAKEN; }
        if (isDigitKey(keyCode)) { type(digitOf(keyCode)); return TAKEN; }
        if (isErase(keyCode)) { erase(); return TAKEN; }
        return press(focus);
    }

    private void move(int k) {
        int r = row(), c = col();
        if (k == UP) r = r - 1;
        else if (k == DOWN) r = r + 1;
        else if (k == LEFT) c = c - 1;
        else c = c + 1;
        if (r < 0) r = 0;
        if (focus == K_GO && (k == LEFT || k == RIGHT)) return;
        if (r < 4) lastCol = Math.max(0, Math.min(2, c));
        focusAt(r, c);
        hint = "";
    }

    private int press(int key) {
        if (key <= 8) { type(key + 1); return TAKEN; }
        if (key == K_ZERO) { type(0); return TAKEN; }
        if (key == K_DEL) { erase(); return TAKEN; }
        if (key == K_FIELD) { field = field == FIELD_CODE ? FIELD_PORT : FIELD_CODE; hint = ""; return TAKEN; }
        // GO
        String why = blockReason();
        if (!why.isEmpty()) { hint = why; return TAKEN; }
        hint = "";
        return SUBMIT;
    }

    private void type(int d) {
        StringBuilder b = field == FIELD_CODE ? code : port;
        int max = field == FIELD_CODE ? CODE_DIGITS : PORT_MAX_DIGITS;
        if (b.length() >= max) { hint = field == FIELD_CODE ? "THE CODE IS FULL" : "THE PORT IS FULL"; return; }
        b.append((char) ('0' + d));
        hint = "";
        // a full code with no good port yet: move on to the port
        if (field == FIELD_CODE && code.length() == CODE_DIGITS && !portOk()) field = FIELD_PORT;
    }

    private void erase() {
        StringBuilder b = field == FIELD_CODE ? code : port;
        if (b.length() > 0) b.setLength(b.length() - 1);
        hint = "";
    }

    /** The code shown with dots for the digits not typed yet, for the view. */
    String codeShown() { return pad(code, CODE_DIGITS); }

    String portShown() { return port.length() == 0 ? "-----" : port.toString(); }

    private static String pad(StringBuilder b, int n) {
        StringBuilder o = new StringBuilder(b);
        while (o.length() < n) o.append('-');
        return o.toString();
    }
}
