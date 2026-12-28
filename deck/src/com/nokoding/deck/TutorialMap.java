package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 2.41: the tutorial step MAP THIS BUTTON TO WHAT?, without any Android types: where the buttons of the two drawings
 * are, how the highlight moves, what the card shows and what a choice saves. The drawing is TutorialMapArt, the key
 * handling is TutorialView. Choices are saved as ordinary remaps (RemapTable) and, for a gamepad, as ordinary combos
 * (ComboTable), so nothing new is stored.
 */
final class TutorialMap {

    static final String FINAL_1 = "YOU CAN CHANGE THESE LATER", FINAL_2 = "IN SETUP → CONTROLS.";
    static final String TITLE = "MAP THIS BUTTON TO WHAT?";

    /** One button of a drawing: centre and size in the drawing's own units, the key codes it is expected to send. */
    static final class Btn {
        final String id, name, about;
        final float x, y, w, h;
        final int[] codes;
        Btn(String id, String name, float x, float y, float w, float h, String about, int... codes) {
            this.id = id; this.name = name; this.x = x; this.y = y; this.w = w; this.h = h; this.about = about; this.codes = codes;
        }
    }

    /** The onn remote, from the top. Units: the body is REMOTE_W wide and REMOTE_H tall (the blank tail is cut). */
    static final float REMOTE_W = 520, REMOTE_H = 1600;

    static final Btn[] REMOTE = {
            new Btn("power", "POWER", 103, 100, 92, 92, "TURNS THE TV ON AND OFF.", 26),
            new Btn("input", "INPUT BUTTON", 422, 100, 92, 92, "OUT OF THE BOX IT SWITCHES THE TV INPUT.", 178),
            new Btn("voice", "ASSISTANT", 262, 257, 124, 124, "OUT OF THE BOX IT CALLS THE ASSISTANT.", 231, 219, 84),
            new Btn("account", "ACCOUNT SWITCHER", 115, 297, 120, 120, "OUT OF THE BOX IT SWITCHES THE PROFILE.", 288),
            new Btn("settings", "SETTINGS BUTTON", 408, 297, 120, 120, "OUT OF THE BOX IT OPENS ANDROID SETTINGS.", 176),
            new Btn("up", "UP", 262, 405, 104, 104, "MOVES THE FOCUS UP.", 19),
            new Btn("left", "LEFT", 119, 548, 104, 104, "MOVES THE FOCUS LEFT.", 21),
            new Btn("ok", "OK", 262, 548, 168, 168, "PICKS WHAT HAS THE FOCUS.", 23),
            new Btn("right", "RIGHT", 405, 548, 104, 104, "MOVES THE FOCUS RIGHT.", 22),
            new Btn("down", "DOWN", 262, 691, 104, 104, "MOVES THE FOCUS DOWN.", 20),
            new Btn("back", "BACK", 115, 800, 120, 120, "GOES BACK ONE STEP.", 4),
            new Btn("home", "HOME", 262, 838, 124, 124, "GOES TO THE HOME SCREEN.", 3),
            new Btn("tv", "TV BUTTON", 408, 800, 120, 120, "OUT OF THE BOX IT OPENS LIVE TV.", 170),
            new Btn("volup", "VOLUME UP", 116, 1003, 124, 134, "MAKES THE TV LOUDER.", 24),
            new Btn("voldown", "VOLUME DOWN", 116, 1143, 124, 134, "MAKES THE TV QUIETER.", 25),
            new Btn("mute", "MUTE BUTTON", 262, 1072, 92, 92, "MUTES THE SOUND.", 164),
            new Btn("chup", "CHANNEL UP", 408, 1003, 124, 134, "CHANGES THE CHANNEL IN LIVE TV.", 166),
            new Btn("chdown", "CHANNEL DOWN", 408, 1143, 124, 134, "CHANGES THE CHANNEL IN LIVE TV.", 167),
            new Btn("app1", "YOUTUBE BUTTON", 150, 1307, 188, 90, "OUT OF THE BOX IT OPENS YOUTUBE."),
            new Btn("app2", "NETFLIX BUTTON", 372, 1307, 188, 90, "OUT OF THE BOX IT OPENS NETFLIX."),
            new Btn("app3", "DISNEY BUTTON", 150, 1420, 188, 90, "OUT OF THE BOX IT OPENS DISNEY PLUS."),
            new Btn("app4", "PARAMOUNT BUTTON", 372, 1420, 188, 90, "OUT OF THE BOX IT OPENS PARAMOUNT PLUS.")};

    /** The ten gamepad buttons a combo may hold, with the PadTest button that gives their place on the drawing. */
    static final String[] PAD_IDS = {"pad:l2", "pad:r2", "pad:l1", "pad:r1", "pad:select", "pad:start", "pad:y", "pad:x", "pad:l3", "pad:r3"};
    static final int[] PAD_BUTTONS = {PadTest.L2, PadTest.R2, PadTest.L1, PadTest.R1, PadTest.SELECT, PadTest.START, PadTest.NORTH, PadTest.WEST, PadTest.L3, PadTest.R3};
    static final int[] PAD_CODES = {104, 105, 102, 103, 109, 108, 100, 99, 106, 107};
    static final long PAD_L2 = 104, PAD_R2 = 105;

    /** The pad's buttons as drawn: design pixels around the middle of the drawing (PadOutline.positions). */
    static Btn[] padButtons(int layout, int type, int product) {
        float[] pos = PadOutline.positions(layout == PadTest.XBOX ? PadTest.XBOX : PadTest.PLAYSTATION);
        Btn[] out = new Btn[PAD_IDS.length];
        for (int i = 0; i < out.length; i++) {
            int b = PAD_BUTTONS[i];
            boolean shoulder = i < 4, middle = b == PadTest.SELECT || b == PadTest.START;
            float x = pos[b * 2], y = pos[b * 2 + 1];
            // drawn a little clear of their neighbours so no two highlights sit on each other
            if (shoulder) y -= 16;
            if (middle && Math.abs(x) > 100) x -= Math.signum(x) * 30;
            String name = b == PadTest.L3 ? "L3" : (b == PadTest.R3 ? "R3" : PadTest.label(type, product, b));
            out[i] = new Btn(PAD_IDS[i], name, x, y, shoulder ? 130 : (middle ? 96 : 60), shoulder ? 46 : (middle ? 42 : 60), "", PAD_CODES[i]);
        }
        return out;
    }

    static int indexOfCode(Btn[] set, int code) {
        for (int i = 0; i < set.length; i++) for (int c : set[i].codes) if (c == code) return i;
        return -1;
    }

    static int indexOfId(Btn[] set, String id) {
        for (int i = 0; i < set.length; i++) if (set[i].id.equals(id)) return i;
        return -1;
    }

    /** The nearest button in one direction (dx or dy is -1 or 1), or -1. Buttons more sideways than ahead count for less. */
    static int neighbor(Btn[] set, int from, int dx, int dy) {
        Btn a = set[from];
        int best = -1;
        float bestScore = Float.MAX_VALUE;
        for (int i = 0; i < set.length; i++) {
            if (i == from) continue;
            float ex = set[i].x - a.x, ey = set[i].y - a.y;
            float ahead = ex * dx + ey * dy, side = Math.abs(ex * dy) + Math.abs(ey * dx);
            if (ahead < 20 || side > ahead * 2.5f) continue;
            float score = ahead + side * 2f;
            if (score < bestScore) { bestScore = score; best = i; }
        }
        return best;
    }

    // ------------------------------------------------------------------ what the app gives

    interface Store {
        /** A copy of the saved rule of a button, never null. */
        RemapTable.Rule rule(long key);
        void save(long key, RemapTable.Rule r);
        ComboTable combos();
        void saveCombos(ComboTable t);
        /** RemapGate switch bits. */
        int flags();
        boolean remapsOn();
        boolean inputs();
        boolean service();
        int menuKey();
        long learned();
        /** Installed apps as {name, package}, or null while they are still being read. */
        List<String[]> apps();
        String appName(String pkg);
    }

    static final int DRAW = 0, CARD = 1, LIST = 2, APPS = 3, WAIT = 4, DONE_CARD = 5;
    /** What an input did. */
    static final int NOTHING = 0, MOVED = 1, PICKED = 2, REFUSED = 3, NEXT_LESSON = 4;
    /** Kinds of card row. */
    static final int R_SHORT = 0, R_LONG = 1, R_ACTION = 2, R_RESET = 3, R_OTHER = 4, R_BACK = 5, R_APP = 6;

    static final class Row {
        final int kind, action;
        final String text, tag, arg;
        Row(int kind, int action, String text, String tag, String arg) {
            this.kind = kind; this.action = action; this.text = text; this.tag = tag; this.arg = arg;
        }
    }

    final Store store;
    private Btn[] pads = new Btn[0];
    boolean pad;
    int mode = DRAW;
    int at = indexOfId(REMOTE, "input");
    private int padAt = 7;   // the X or Square button
    /** 0 the drawing or the card rows, 1 SKIP, 2 DONE. */
    int bar;
    final ArrayList<Row> rows = new ArrayList<>();
    int row;
    boolean isLong;
    /** The button the card is about: its drawing id ("other" for one that is not drawn) and key. */
    String id = "";
    long key = RemapKey.INVALID;
    String locked = "";
    String note = "";
    /** Key learned this session for a drawn button that has no known code. */
    private final long[] bound = new long[REMOTE.length];
    /** Goes up each time the card changes, so the screen can fade the new one in. */
    int serial;

    TutorialMap(Store store) { this.store = store; }

    void setPad(Btn[] buttons) { pads = buttons == null ? new Btn[0] : buttons; if (pads.length == 0) pad = false; }

    boolean hasPad() { return pads.length > 0; }

    Btn[] set() { return pad ? pads : REMOTE; }

    int at() { return pad ? padAt : at; }

    Btn current() { return set()[at()]; }

    /** Back to the drawing, keeping the highlight. */
    void show(boolean padDrawing) {
        pad = padDrawing && hasPad();
        toDrawing();
    }

    void restart() {
        bar = 0;
        note = "";
        toDrawing();
    }

    private void toDrawing() {
        mode = DRAW;
        rows.clear();
        row = 0;
        locked = "";
        serial++;
    }

    private void highlight(int i) {
        if (pad) padAt = i; else at = i;
    }

    // ------------------------------------------------------------------ input

    int move(int dx, int dy) {
        if (mode == DONE_CARD) return NOTHING;
        if (bar > 0) {
            if (dx > 0 && bar == 1) { bar = 2; return MOVED; }
            if (dx < 0 && bar == 2) { bar = 1; return MOVED; }
            if (dy < 0 || dx < 0) {
                bar = 0;
                if (mode != DRAW) row = Math.max(0, rows.size() - 1);
                return MOVED;
            }
            return NOTHING;
        }
        if (mode == DRAW) {
            int n = neighbor(set(), at(), dx, dy);
            if (n >= 0) { highlight(n); note = ""; return MOVED; }
            if (dx > 0 || dy > 0) { bar = 1; return MOVED; }
            return NOTHING;
        }
        if (dy < 0 && row > 0) { row--; return MOVED; }
        if (dy > 0) {
            if (row < rows.size() - 1) row++; else bar = 1;
            return MOVED;
        }
        return NOTHING;
    }

    int ok() {
        if (mode == DONE_CARD) return NEXT_LESSON;
        if (bar == 1) return NEXT_LESSON;                       // SKIP
        if (bar == 2) { bar = 0; mode = DONE_CARD; serial++; return PICKED; }   // DONE
        if (mode == DRAW) return open();
        if (row < 0 || row >= rows.size()) return NOTHING;
        Row r = rows.get(row);
        switch (r.kind) {
            case R_SHORT: case R_LONG:
                // Only switching presses moves on to the actions. OK pressed again and again (the habit of the other
                // lessons) stays on SHORT PRESS and can never save anything by accident.
                boolean other = isLong != (r.kind == R_LONG);
                isLong = r.kind == R_LONG;
                note = "";
                buildCard();
                if (other) row = Math.min(rows.size() - 1, 2);
                serial++;
                return PICKED;
            case R_ACTION:
                if (r.action == RemapAction.APP) { openApps(); return PICKED; }
                return apply(r.action, "");
            case R_RESET:
                return apply(RemapAction.DEFAULT, "");
            case R_OTHER:
                openList();
                return PICKED;
            case R_APP:
                return r.arg.isEmpty() ? REFUSED : apply(RemapAction.APP, r.arg);
            default:
                back();
                return PICKED;
        }
    }

    /** One level up. @return false when already on the drawing, so the caller does its own thing with Back. */
    boolean back() {
        bar = 0;
        if (mode == DRAW) return false;
        if (mode == LIST) { openCard(); return true; }
        if (mode == APPS) { openCard(); return true; }
        note = "";
        toDrawing();
        return true;
    }

    /** A real button that is not one of the keys that steer this step. Jumps the highlight to it. */
    int press(long k, boolean fromPad) {
        if (!RemapKey.valid(k)) return NOTHING;
        int code = RemapKey.code(k);
        if (fromPad) {
            int i = indexOfCode(pads, code);
            if (i < 0) return NOTHING;
            bar = 0;
            note = "";
            boolean moved = !pad || padAt != i || mode != DRAW;
            pad = true;
            padAt = i;
            if (mode != DRAW) toDrawing();
            return moved ? MOVED : NOTHING;
        }
        if (mode == WAIT) {
            bound[at] = k;
            bar = 0;
            return open();
        }
        int i = code > 0 ? indexOfCode(REMOTE, code) : -1;
        for (int j = 0; i < 0 && j < bound.length; j++) if (bound[j] == k) i = j;
        bar = 0;
        // the open card's own button, or the same press seen by both the window and the overlay service: the card stays
        if (!pad && i >= 0 && i == at && (mode == CARD || mode == LIST || mode == APPS)) return NOTHING;
        if (i >= 0) {
            boolean moved = pad || at != i || mode != DRAW;
            note = "";
            pad = false;
            at = i;
            if (mode != DRAW) toDrawing();
            return moved ? MOVED : NOTHING;
        }
        if (mode != DRAW && key == k) return NOTHING;   // seen twice: by the window and by the overlay service
        pad = false;
        id = "other";
        key = k;
        isLong = false;
        note = "THAT BUTTON IS NOT ON THE DRAWING. IT CAN STILL BE MAPPED.";
        openCard();
        return PICKED;
    }

    // ------------------------------------------------------------------ the card

    private int open() {
        Btn b = current();
        id = b.id;
        isLong = false;
        note = "";
        if (pad) key = b.codes[0];
        else if (b.codes.length > 0) {
            key = b.codes[0];
            // more than one code (the assistant): the one that already has a rule wins
            for (int c : b.codes) if (store.rule(c).active()) { key = c; break; }
        } else if (bound[at] != 0) key = bound[at];
        else {
            mode = WAIT;
            key = RemapKey.INVALID;
            rows.clear();
            rows.add(new Row(R_BACK, 0, "BACK TO THE REMOTE", "", ""));
            row = 0;
            serial++;
            return PICKED;
        }
        openCard();
        return PICKED;
    }

    private void openCard() {
        mode = CARD;
        bar = 0;
        buildCard();
        row = 0;
        serial++;
    }

    /** Why this button cannot be changed from here, or "". The warnings in Setup are not skipped. */
    static String lockedReason(long key, int flags) {
        int cls = RemapKey.cls(key);
        if (cls == RemapKey.PROTECTED) return RemapKey.protectedReason(key);
        boolean adv = (flags & RemapGate.F_ADVANCED) != 0;
        if (key == RemapKey.KC_HOME && (!adv || (flags & RemapGate.F_HOME) == 0)) return "HOME HAS ITS OWN WARNING. SEE SETUP → CONTROLS → ADVANCED.";
        if (cls != RemapKey.STANDARD && !adv) return "A SYSTEM BUTTON. UNLOCK IT IN SETUP → CONTROLS → ADVANCED.";
        return "";
    }

    /** The button's name for the card. */
    String title() {
        if (pad) {
            Btn b = current();
            long p = partner(key);
            return "HOLD " + padName(p) + ", THEN PRESS " + b.name;
        }
        int i = indexOfId(REMOTE, id);
        return i >= 0 ? REMOTE[i].name : RemapKey.name(key);
    }

    String about() {
        if (pad) return "A GAMEPAD BUTTON IS MAPPED AS A COMBO, SO IT KEEPS ITS OWN JOB ALONE.";
        int i = indexOfId(REMOTE, id);
        return i >= 0 ? REMOTE[i].about : "A BUTTON VISOR LEARNED JUST NOW.";
    }

    private String padName(long k) {
        int i = indexOfCode(pads, (int) k);
        return i >= 0 ? pads[i].name : RemapKey.name(k);
    }

    /** The other button of the combo: the one a saved combo with this button already uses, else L2 (R2 for L2 itself). */
    long partner(long k) {
        ComboTable t = store.combos();
        for (int i = 0; i < t.size(); i++) {
            ComboTable.Combo c = t.get(i);
            if (c.a == k) return c.b;
            if (c.b == k) return c.a;
        }
        return k == PAD_L2 ? PAD_R2 : PAD_L2;
    }

    /** What one press does now, in words. */
    String pressText(boolean longPress) {
        RemapTable.Rule r = store.rule(key);
        int a = longPress ? r.longA : r.shortA;
        String arg = longPress ? r.longArg : r.shortArg;
        boolean cc = longPress && RemoteCcKey.matchesKey(store.menuKey(), store.learned(), key)
                && (!r.active() || RemoteCcKey.yields(r));
        if (cc) return "OPENS THE CONTROL CENTER (REMOTE MENU KEY)";
        if (a == RemapAction.DEFAULT) {
            if (longPress) return "SAME AS SHORT PRESS";
            return r.longA != RemapAction.DEFAULT ? "DO NOTHING (A LONG PRESS IS SET)" : "DEFAULT";
        }
        return words(a, arg);
    }

    String comboText() {
        ComboTable.Combo c = store.combos().find(partner(key), key);
        return c == null ? "NOT MAPPED" : words(c.action, c.arg);
    }

    private String words(int a, String arg) {
        if (a != RemapAction.APP) return RemapAction.name(a);
        String n = store.appName(arg);
        return "APP " + (n == null || n.isEmpty() ? arg : n).toUpperCase(Locale.ROOT);
    }

    private int nowAction() {
        if (pad) {
            ComboTable.Combo c = store.combos().find(partner(key), key);
            return c == null ? RemapAction.DEFAULT : c.action;
        }
        RemapTable.Rule r = store.rule(key);
        return isLong ? r.longA : r.shortA;
    }

    private String tag(int a, int now) {
        if (a == now && a != RemapAction.DEFAULT) return "NOW";
        return RemapAction.needsService(a) && !store.service() ? "NEEDS SERVICE" : "";
    }

    private void buildCard() {
        rows.clear();
        locked = pad ? "" : lockedReason(key, store.flags());
        if (locked.isEmpty()) {
            if (!pad) {
                rows.add(new Row(R_SHORT, 0, "SHORT PRESS", pressText(false), ""));
                rows.add(new Row(R_LONG, 0, "LONG PRESS", pressText(true), ""));
            }
            int now = nowAction();
            for (int a : TutorialRecs.recommend(id, key, isLong, store.inputs(), pad)) {
                rows.add(new Row(R_ACTION, a, a == RemapAction.APP ? "LAUNCH AN APP" : RemapAction.name(a), tag(a, now), ""));
            }
            if (now != RemapAction.DEFAULT) rows.add(new Row(R_RESET, RemapAction.DEFAULT, pad ? "REMOVE THIS COMBO" : "PUT IT BACK", "", ""));
            rows.add(new Row(R_OTHER, 0, "OTHER", "", ""));
        }
        rows.add(new Row(R_BACK, 0, pad ? "BACK TO THE GAMEPAD" : "BACK TO THE REMOTE", "", ""));
    }

    private void openList() {
        mode = LIST;
        rows.clear();
        int now = nowAction();
        row = 0;
        for (int a : RemapAction.picker(!pad && RemapKey.nav(key), store.inputs())) {
            if (isLong && RemapAction.deckKey(a)) continue;
            if (pad && !ComboTable.validAction(a, "a.b", partner(key), key)) continue;
            String text = isLong && a == RemapAction.DEFAULT ? RemapAction.SAME_NAME : (a == RemapAction.APP ? "LAUNCH AN APP" : RemapAction.name(a));
            if (a == now) row = rows.size();
            rows.add(new Row(R_ACTION, a, text, tag(a, now), ""));
        }
        serial++;
    }

    private void openApps() {
        mode = APPS;
        row = 0;
        fillApps();
        serial++;
    }

    /** Fills the app list, again when the apps arrive. */
    void fillApps() {
        if (mode != APPS) return;
        List<String[]> apps = store.apps();
        rows.clear();
        if (apps == null) rows.add(new Row(R_APP, RemapAction.APP, "READING THE APPS, PLEASE WAIT", "", ""));
        else for (String[] a : apps) rows.add(new Row(R_APP, RemapAction.APP, a[0].toUpperCase(Locale.ROOT), "", a[1]));
        if (rows.isEmpty()) rows.add(new Row(R_APP, RemapAction.APP, "NO APPS FOUND", "", ""));
        if (row >= rows.size()) row = 0;
    }

    private int apply(int a, String arg) {
        if (pad) return applyPad(a, arg);
        if (!lockedReason(key, store.flags()).isEmpty()) return REFUSED;
        RemapTable.Rule r = store.rule(key);
        if (isLong) { r.longA = a; r.longArg = arg; } else { r.shortA = a; r.shortArg = arg; }
        r.fix(key);
        store.save(key, r);
        String n = "SAVED: " + (isLong ? "LONG PRESS" : "SHORT PRESS") + ".";
        if (!store.remapsOn()) n = "SAVED, BUT REMAPS ARE OFF IN THE CONTROL CENTER.";
        else if (isLong && a != RemapAction.DEFAULT && r.shortA == RemapAction.DEFAULT) {
            n = "SAVED. A SHORT PRESS NOW DOES NOTHING." + (RemapKey.nav(key) ? " HOLD BACK 6 S TO UNDO." : "");
        }
        else if (!isLong && RemapAction.deckKey(a)) n = "SAVED. IT WORKS INSIDE VISOR ONLY.";
        else if (RemapKey.nav(key) && a != RemapAction.DEFAULT) n = "SAVED. HOLD BACK FOR 6 SECONDS TO UNDO IT.";
        note = n;
        mode = CARD;
        buildCard();
        row = isLong ? 1 : 0;
        serial++;
        return PICKED;
    }

    private int applyPad(int a, String arg) {
        long other = partner(key);
        ComboTable t = store.combos();
        ComboTable next;
        if (a == RemapAction.DEFAULT) next = t.without(other, key);
        else {
            ComboTable.Combo c = new ComboTable.Combo(other, key);
            c.action = a;
            c.arg = arg;
            if (!ComboTable.canSet(t, c)) {
                note = "THE COMBO LIST IS FULL. REMOVE ONE IN SETUP → CONTROLS → COMBOS.";
                mode = CARD;
                buildCard();
                row = 0;
                serial++;
                return REFUSED;
            }
            next = t.with(c);
        }
        store.saveCombos(next);
        note = !store.remapsOn() ? "SAVED, BUT REMAPS ARE OFF IN THE CONTROL CENTER."
                : (a == RemapAction.DEFAULT ? "COMBO REMOVED." : "SAVED AS A COMBO.");
        mode = CARD;
        buildCard();
        row = 0;
        serial++;
        return PICKED;
    }
}
