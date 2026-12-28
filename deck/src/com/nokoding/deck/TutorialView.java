package com.nokoding.deck;

import android.content.Context;
import android.graphics.Canvas;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.ArrayList;

/**
 * 2.9: the tutorial. Full screen lessons (TutorialModel) that teach the controls and the features, with a
 * TRY IT step on some of them. It is a TestScreen, so while it is open every key comes here and nothing
 * navigates or launches behind it, and the usual exits work (Back on the remote, Start and Select held for
 * 2 seconds, the EXIT chip). A key that a pending TRY IT step is waiting for counts for the step and does not
 * change the page, so "press OK" can be tried without skipping the lesson.
 *
 * Nothing risky can be tried here: the escape lesson has no try step. Progress is saved as it goes
 * (TutorialProgress), so SETUP, TUTORIAL can continue where you stopped.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class TutorialView extends TestScreen {

    interface Sink {
        void save(String progress);
    }

    /** 2.44: how the AirPlay lesson reads and saves the mode. */
    interface AirChoice {
        int mode();
        void set(int mode);
    }

    private static final int[] AIR_ORDER = {AirConfig.ALWAYS, AirConfig.TOGGLE, AirConfig.OFF};
    private AirChoice air;
    private int airPick = -1;

    private final TutorialProgress prog;
    private final Sink sink;
    private int index;
    private TutorialModel.Lesson lesson;
    private String[][] wrapped = new String[0][];
    private TutorialModel.TryState tryState;
    private boolean closed;
    // 2.10: a TV is read from the couch, so the text is big. Design pixels, the canvas is scaled to the screen.
    private static final float BODY = 40f, LINE = 60f, WRAP_W = 1728f;
    private final android.text.TextPaint bodyP = tp(Ui.MONO, BODY), titleP = tp(Ui.HEAD, 84), tagP = tp(Ui.MONO, 28),
            tryP = tp(Ui.COND_B, 54), hintP = tp(Ui.MONO, 26);

    /** 2.41: the view while its button drawing is showing, for PsService to report what the key filter saw. Main thread only. */
    static volatile TutorialView mapping;

    private final TutorialMap map;
    private final TutorialMapArt art;
    private boolean onMap;
    private KeyEvent lastKey;
    private int hatX, hatY;
    private long dpadKeyAt = -1000;
    private int padType = PadTest.PLAYSTATION, padProduct;

    TutorialView(Context c, Host host, boolean reduce, TutorialProgress progress, int start, Sink sink, TutorialMap.Store store) {
        super(c, host, reduce, true);
        this.map = new TutorialMap(store);
        this.art = new TutorialMapArt(c, reduce);
        this.prog = progress;
        this.sink = sink;
        setChips(new String[]{"PREVIOUS", "NEXT", "SKIP TRY", "EXIT"}, new float[]{200, 150, 200, 130});
        wrapped = new String[TutorialModel.count()][];
        go(Math.max(0, Math.min(TutorialModel.count() - 1, start)), false);
    }

    void setAir(AirChoice choice) { air = choice; invalidate(); }

    private boolean onAir() { return lesson != null && "airplay".equals(lesson.id); }

    /** The highlighted choice: what is saved now, until UP or DOWN moves it. */
    private int airPick() {
        if (airPick < 0) {
            int mode = air == null ? AirConfig.OFF : air.mode();
            for (int i = 0; i < AIR_ORDER.length; i++) if (AIR_ORDER[i] == mode) airPick = i;
            // nothing chosen yet: the highlight starts on ALWAYS ON
            if (mode == AirConfig.OFF) airPick = 0;
        }
        return airPick;
    }

    private void airSave() {
        if (air != null) air.set(AIR_ORDER[airPick()]);
        host.testFx(SoundMap.SELECT);
        next();
    }

    private boolean last() { return index == TutorialModel.count() - 1; }

    private void go(int i, boolean sound) {
        index = i;
        lesson = TutorialModel.get(i);
        if (lesson == null) return;
        airPick = -1;
        if ("airplay".equals(lesson.id)) nav.clear();
        prog.mark(lesson.id);
        tryState = lesson.tryIt != null && lesson.tryIt.kind != TutorialModel.NONE ? new TutorialModel.TryState(lesson.tryIt) : null;
        chipLabel[1] = last() ? "FINISH" : "NEXT";
        boolean was = onMap;
        onMap = "map".equals(lesson.id);
        if (onMap) enterMap();
        else {
            if (mapping == this) mapping = null;
            if (was) setChips(new String[]{"PREVIOUS", "NEXT", "SKIP TRY", "EXIT"}, new float[]{200, 150, 200, 130});
            if (was) chipLabel[1] = last() ? "FINISH" : "NEXT";
        }
        art.pageChanged(was || onMap);
        if (wrapped[i] == null) wrapped[i] = wrap(lesson.lines);
        save();
        if (sound) host.testFx(SoundMap.MOVE);
        invalidate();
    }

    // ---------------------------------------------------------------- 2.41 MAP THIS BUTTON TO WHAT?

    private void enterMap() {
        nav.clear();
        InputDevice pad = findPad();
        if (pad != null) {
            int v = pad.getVendorId();
            padProduct = pad.getProductId();
            padType = PadTest.detect(v, padProduct, pad.getName() == null ? "" : pad.getName());
            map.setPad(TutorialMap.padButtons(PadTest.layout(padType), padType, padProduct));
        } else map.setPad(null);
        map.restart();
        // a pad that is already being used gets its own drawing first
        map.show(deviceId >= 0 && pad != null);
        mapChips();
        mapping = this;
    }

    private void mapChips() {
        if (map.hasPad()) setChips(new String[]{"PREVIOUS", "NEXT", map.pad ? "REMOTE" : "GAMEPAD", "EXIT"}, new float[]{200, 150, 200, 130});
        else setChips(new String[]{"PREVIOUS", "NEXT", "EXIT"}, new float[]{200, 150, 130});
        chipLabel[1] = "NEXT";
    }

    private InputDevice findPad() {
        InputDevice current = deviceId >= 0 ? InputDevice.getDevice(deviceId) : null;
        if (current != null && isPad(current)) return current;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && isPad(d) && InputMode.has(d.getSources(), InputMode.SRC_GAMEPAD)) return d;
        }
        return null;
    }

    private void mapDone(int result, boolean wasPad) {
        if (result == TutorialMap.NEXT_LESSON) { next(); return; }
        if (result == TutorialMap.MOVED) host.testFx(SoundMap.MOVE);
        else if (result == TutorialMap.PICKED) host.testFx(SoundMap.SELECT);
        else if (result == TutorialMap.REFUSED) host.testFx(SoundMap.ERROR);
        if (wasPad != map.pad) mapChips();
        invalidate();
    }

    private void mapKey(KeyEvent e, int code, boolean down, boolean first, boolean fromPad) {
        if (!down) return;
        boolean was = map.pad;
        int dx = code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0);
        int dy = code == KeyEvent.KEYCODE_DPAD_UP ? -1 : (code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0);
        if (dx != 0 || dy != 0) {
            dpadKeyAt = e.getEventTime();
            mapDone(map.move(dx, dy), was);
            return;
        }
        if (!first) return;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_NUMPAD_ENTER: case KeyEvent.KEYCODE_BUTTON_A:
                mapDone(map.ok(), was);
                break;
            case KeyEvent.KEYCODE_BUTTON_B:
                if (map.back()) mapDone(TutorialMap.PICKED, was); else prev();
                break;
            default:
                mapDone(map.press(keyOf(e), fromPad || KeyEvent.isGamepadButton(code)), was);
                break;
        }
    }

    private static long keyOf(KeyEvent e) {
        InputDevice d = e.getDevice();
        int code = e.getKeyCode();
        return code != 0 ? RemapKey.pack(code, 0, 0, 0)
                : RemapKey.pack(0, e.getScanCode(), d == null ? 0 : d.getVendorId(), d == null ? 0 : d.getProductId());
    }

    /** The overlay service saw a key at the key filter. Only a remote button that does not steer this step matters. */
    void fromService(KeyEvent e) {
        if (!onMap || KeyEvent.isGamepadButton(e.getKeyCode())) return;
        int c = e.getKeyCode();
        if (c != 0 && (RemapKey.clsOfCode(c) == RemapKey.NAV || c == KeyEvent.KEYCODE_HOME)) return;
        boolean was = map.pad;
        mapDone(map.press(keyOf(e), false), was);
    }

    void appsReady() {
        map.fillApps();
        invalidate();
    }

    @Override boolean ownsDpad() { return onMap || onAir(); }

    @Override boolean wantsAllKeys() { return onMap; }

    @Override boolean backUsed() {
        if (!onMap || !map.back()) return false;
        host.testFx(SoundMap.MENU_CLOSE);
        invalidate();
        return true;
    }

    @Override void deviceRemoved(int id) {
        if (onMap && id == deviceId) {
            deviceId = -1;
            map.setPad(null);
            map.restart();
            mapChips();
            invalidate();
            return;
        }
        super.deviceRemoved(id);
    }

    @Override void pause() { if (mapping == this) mapping = null; }

    @Override void resume() { if (onMap) mapping = this; }

    @Override void stop() { if (mapping == this) mapping = null; }

    @Override
    protected void onDetachedFromWindow() {
        if (mapping == this) mapping = null;
        super.onDetachedFromWindow();
    }

    private void save() {
        try { sink.save(prog.save()); } catch (Throwable ignored) {}
    }

    /** Lines are written short, but a long one is split at a space so it never runs off the screen. */
    private String[] wrap(String[] lines) {
        ArrayList<String> out = new ArrayList<>();
        float max = WRAP_W;
        for (String s : lines) {
            String rest = s;
            while (rest.length() > 0 && bodyP.measureText(rest) > max) {
                int cut = rest.length();
                while (cut > 0 && bodyP.measureText(rest, 0, cut) > max) cut--;
                int sp = rest.lastIndexOf(' ', cut);
                if (sp <= 0) sp = cut;
                out.add(rest.substring(0, sp));
                rest = rest.substring(sp).trim();
            }
            out.add(rest);
        }
        return out.toArray(new String[0]);
    }

    private void next() {
        if (last()) { finish(); return; }
        go(index + 1, true);
    }

    private void prev() {
        if (index > 0) go(index - 1, true);
    }

    private void finish() {
        if (closed) return;
        closed = true;
        prog.finish();
        save();
        exit(null);
    }

    /** A try step waits for this key: it counts for the step and does not change the page. */
    private boolean tryKey(int code) {
        return tryState != null && tryState.consumes(code);
    }

    @Override
    void rawKey(KeyEvent e) {
        lastKey = e;
        if (tryState == null || tryState.done()) return;
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (down && e.getRepeatCount() > 0) return;
        if (tryState.onKey(e.getKeyCode(), down)) {
            host.testFx(SoundMap.TOGGLE);
            invalidate();
        }
    }

    private void navKey(int code, boolean first) {
        if (!first || tryKey(code)) return;
        if (onAir()) {
            if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                int step = code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
                airPick = Math.max(0, Math.min(AIR_ORDER.length - 1, airPick() + step));
                host.testFx(SoundMap.MOVE);
                invalidate();
                return;
            }
            if (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER
                    || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                airSave();
                return;
            }
        }
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_BUTTON_R1: case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_NUMPAD_ENTER:
                next();
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_BUTTON_L1: case KeyEvent.KEYCODE_BUTTON_B:
                prev();
                break;
            default:
                break;
        }
    }

    @Override void bind(InputDevice d) { if (d != null) deviceId = d.getId(); }

    @Override void padKey(KeyEvent e, int code, boolean down, boolean first) {
        if (onMap) mapKey(e, code, down, first, true); else navKey(code, first);
    }

    @Override void otherKey(int code, boolean down, boolean first) {
        if (onMap && lastKey != null) mapKey(lastKey, code, down, first, false); else navKey(code, first);
    }

    /** On the button drawing the pad's D-pad (a hat) and left stick move the highlight. */
    @Override void motion(MotionEvent e) {
        if (!onMap || !InputMode.has(e.getSource(), InputMode.SRC_JOYSTICK)) return;
        int x = push(e.getAxisValue(MotionEvent.AXIS_HAT_X), e.getAxisValue(MotionEvent.AXIS_X));
        int y = push(e.getAxisValue(MotionEvent.AXIS_HAT_Y), e.getAxisValue(MotionEvent.AXIS_Y));
        boolean was = map.pad, keys = e.getEventTime() - dpadKeyAt < 100;
        if (x != hatX) { hatX = x; if (x != 0 && !keys) mapDone(map.move(x, 0), was); }
        if (y != hatY) { hatY = y; if (y != 0 && !keys) mapDone(map.move(0, y), was); }
    }

    private static int push(float hat, float stick) {
        float v = Math.abs(hat) >= 0.5f ? hat : (Math.abs(stick) >= 0.6f ? stick : 0f);
        return v > 0 ? 1 : (v < 0 ? -1 : 0);
    }

    @Override
    void chipClicked(int idx) {
        if (idx == 0) prev();
        else if (idx == 1) next();
        else if (idx == 2 && onMap && map.hasPad()) {
            map.show(!map.pad);
            mapChips();
            host.testFx(SoundMap.TOGGLE);
            invalidate();
        } else if (idx == 2 && !onMap) {
            if (tryState != null && !tryState.done()) { tryState.skip(); host.testFx(SoundMap.TOGGLE); invalidate(); }
        } else {
            // leaving early is a skip: it is not offered again by itself
            if (!closed) {
                closed = true;
                if (!prog.allSeen()) prog.dismiss();
                save();
                exit(null);
            }
        }
    }

    @Override boolean animating(long now) { return art.animating(now); }

    @Override
    void content(Canvas c, long now, float dt) {
        if (lesson == null) return;
        Ui.Theme t = Ui.T;
        head.setColor(t.a);
        c.drawText("// TUTORIAL", 96, 110, head);
        // the lesson number, and for a controller lesson a note beside it (never at the bottom, where the hints are)
        tagP.setColor(t.dim);
        String cnt = (index + 1) + " OF " + TutorialModel.count() + (lesson.gamepad ? "   //   ABOUT A GAME CONTROLLER" : "");
        c.drawText(cnt, 96, 158, tagP);
        titleP.setColor(t.text);
        c.drawText(lesson.title.toUpperCase(java.util.Locale.ROOT), 96, 268, titleP);
        if (onMap) {
            art.draw(c, map, padType, now, dt);
            progressStrip(c, t);
            hintP.setColor(t.dim);
            c.drawText(map.pad ? "D-PAD MOVES   A PICKS   B GOES BACK   PRESS A PAD OR REMOTE BUTTON TO JUMP TO IT"
                    : (map.hasPad() ? "D-PAD MOVES   OK PICKS   BACK GOES UP   PRESS A REMOTE OR PAD BUTTON TO JUMP TO IT"
                    : "D-PAD MOVES   OK PICKS   BACK GOES UP A LEVEL   PRESS A REMOTE BUTTON TO JUMP TO IT"), 96, 972, hintP);
            art.fade(c, now);
            return;
        }

        boolean hasTry = tryState != null;
        float top = 350f, bottom = hasTry ? 700f : onAir() ? 660f : 880f;
        String[] ls = wrapped[index];
        float lineH = Math.min(LINE, (bottom - top) / Math.max(1, ls.length));
        float scale = Math.min(1f, lineH / (LINE * 0.86f));   // a very long lesson shrinks a little instead of overlapping
        bodyP.setTextSize(BODY * scale);
        bodyP.setColor(t.text);
        float y = top + 40f * scale;
        for (String s : ls) {
            c.drawText(s, 96, y, bodyP);
            y += lineH;
        }
        // the TRY IT box
        if (hasTry) {
            boolean ok = tryState.done();
            float x = 96, w = 1728, h = 160, by = 730;
            Ui.cut(path, x, by, x + w, by + h, 18, 6);
            fill.setColor(ok ? Ui.alpha(t.a, 0.22f) : Ui.alpha(t.panel, 0.95f));
            c.drawPath(path, fill);
            line.setColor(ok ? t.a : Ui.alpha(t.dim, 0.7f));
            c.drawPath(path, line);
            tagP.setColor(ok ? t.a : t.dim);
            c.drawText(ok ? "TRY IT   //   DONE" : "TRY IT", x + 32, by + 52, tagP);
            tryP.setColor(t.text);
            c.drawText(ok ? lesson.tryIt.done : lesson.tryIt.prompt, x + 32, by + 122, tryP);
        }
        if (onAir()) {
            for (int i = 0; i < AIR_ORDER.length; i++) {
                boolean on = i == airPick();
                float x = 96 + i * 584f, w = 560, h = 150, by = 700;
                Ui.cut(path, x, by, x + w, by + h, 18, 6);
                fill.setColor(on ? Ui.alpha(t.a, 0.22f) : Ui.alpha(t.panel, 0.95f));
                c.drawPath(path, fill);
                line.setColor(on ? t.a : Ui.alpha(t.dim, 0.7f));
                c.drawPath(path, line);
                tagP.setColor(on ? t.a : t.dim);
                c.drawText(AirConfig.MODE_NAMES[AIR_ORDER[i]], x + 28, by + 62, tagP);
                if (air != null && air.mode() == AIR_ORDER[i]) c.drawText("NOW SET", x + 28, by + 116, tagP);
            }
        }
        progressStrip(c, t);
        hintP.setColor(t.dim);
        if (onAir()) {
            c.drawText("UP DOWN PICK   A OR OK SAVES   RIGHT SKIPS   LEFT GOES BACK   BACK OR EXIT LEAVES", 96, 972, hintP);
            art.fade(c, now);
            return;
        }
        c.drawText("A OR OK NEXT   LEFT RIGHT OR LB RB CHANGE PAGE   SKIP TRY SKIPS THE STEP   BACK OR EXIT LEAVES", 96, 972, hintP);
        art.fade(c, now);
    }

    private void progressStrip(Canvas c, Ui.Theme t) {
        float sx = 96, sy = 912, sw = 1728f / TutorialModel.count();
        for (int i = 0; i < TutorialModel.count(); i++) {
            TutorialModel.Lesson l = TutorialModel.get(i);
            boolean cur = i == index, seen = l != null && prog.seen(l.id);
            fill.setColor(cur ? t.a : (seen ? Ui.alpha(t.a, 0.45f) : Ui.alpha(t.dim, 0.3f)));
            rr.set(sx + i * sw, sy, sx + (i + 1) * sw - 10, sy + (cur ? 16 : 10));
            c.drawRect(rr, fill);
        }
    }
}
