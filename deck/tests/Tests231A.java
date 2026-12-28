package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.util.HashMap;

/**
 * 2.23.1 input classifier from evidence (InputEvidence). The key sequences are modelled from the Android key layouts
 * of each kind of device (Generic.kl, the Sony and Xbox layouts, Google TV remote key lists). They are NOT captured
 * from a real device. The user's own remote has not been captured yet: INPUT LAB LOG is how that happens.
 */
final class Tests231A {
    private Tests231A() {}

    static final int KB = 0x101, DPAD = 0x201, GP = InputMode.SRC_GAMEPAD, JOY = InputMode.SRC_JOYSTICK;
    // key codes
    static final int BACK = 4, HOME = 3, UP = 19, DOWN = 20, LEFT = 21, RIGHT = 22, CENTER = 23, VOL_UP = 24, VOL_DOWN = 25, MENU = 82,
            MUTE = 91, A = 96, B = 97, X = 99, Y = 100, L1 = 102, R1 = 103, THUMBL = 106, START = 108, SELECT = 109, MODE = 110,
            TV_INPUT = 178, CH_UP = 166, ASSIST = 219, VOICE = 231, PLAY_PAUSE = 85, REWIND = 89, GUIDE = 172, RED = 183, ENTER = 66,
            LETTER_A = 29, SPACE = 62, TAB = 61, ESC = 111, F5 = 135, NUM_5 = 12;

    static InputEvidence.Device dev(String key, String name, int vendor, int product, int sources, int axes, int kb, int padCaps, int remoteCaps, boolean virtual) {
        return new InputEvidence.Device(key, name, vendor, product, sources, axes, kb, padCaps, remoteCaps, virtual);
    }

    /** Google TV remote: keyboard and D-pad sources only, TV keys in its layout. */
    static InputEvidence.Device googleTvRemote() { return dev("ga1", "Google Chromecast Remote", 0x18d1, 0x9400, KB | DPAD, 0, 1, 0, 9, false); }

    /** The user's kind of remote: a Bluetooth remote that declares gamepad source bits. Hat only, no sticks. */
    static InputEvidence.Device genericRemoteGamepadBits() { return dev("gr1", "BT Remote", 0x1234, 0x0001, GP | DPAD | KB, InputEvidence.AX_HAT, 1, 0, 2, false); }

    /** The same, declaring a joystick and two axes as well. */
    static InputEvidence.Device genericRemoteJoystickBits() {
        return dev("gr2", "BT Remote", 0x1234, 0x0002, GP | JOY | DPAD | KB, InputEvidence.AX_X | InputEvidence.AX_Y | InputEvidence.AX_HAT, 1, 0, 0, false);
    }

    /** Worst case: a remote whose descriptor says everything a pad says. Only the keys it sends can tell. */
    static InputEvidence.Device perfectLiar() {
        return dev("gr3", "BT Remote", 0x1234, 0x0003, GP | JOY | DPAD | KB,
                InputEvidence.AX_X | InputEvidence.AX_Y | InputEvidence.AX_Z | InputEvidence.AX_RZ | InputEvidence.AX_HAT | InputEvidence.AX_LT, 1, 0, 0, false);
    }

    static InputEvidence.Device dualSense() {
        return dev("ds1", "Wireless Controller", 0x054c, 0x0ce6, GP | JOY | DPAD | KB,
                InputEvidence.AX_X | InputEvidence.AX_Y | InputEvidence.AX_Z | InputEvidence.AX_RZ | InputEvidence.AX_HAT | InputEvidence.AX_LT | InputEvidence.AX_RT, 1, 12, 0, false);
    }

    static InputEvidence.Device xbox() {
        return dev("xb1", "Xbox Wireless Controller", 0x045e, 0x0b13, GP | JOY | DPAD | KB,
                InputEvidence.AX_X | InputEvidence.AX_Y | InputEvidence.AX_Z | InputEvidence.AX_RZ | InputEvidence.AX_HAT | InputEvidence.AX_GAS | InputEvidence.AX_BRAKE, 1, 12, 0, false);
    }

    static InputEvidence.Device keyboard() { return dev("kb1", "USB Keyboard", 0x046d, 0xc31c, KB, 0, 2, 0, 0, false); }

    /** Feeds the key codes one by one, returns the verdicts as a string of R and G. */
    static String run(InputEvidence.Device d, int... keys) {
        StringBuilder b = new StringBuilder();
        for (int k : keys) b.append(InputEvidence.onKey(d, k).verdict == InputEvidence.GAMEPAD ? 'G' : 'R');
        return b.toString();
    }

    static void run() {
        section("2.23.1 input evidence: key classes");
        check(InputEvidence.keyClass(A) == InputEvidence.K_PAD && InputEvidence.keyClass(MODE) == InputEvidence.K_PAD && InputEvidence.keyClass(THUMBL) == InputEvidence.K_PAD, "pad buttons are pad keys");
        check(InputEvidence.keyClass(188) == InputEvidence.K_PAD && InputEvidence.keyClass(203) == InputEvidence.K_PAD && InputEvidence.keyClass(204) == InputEvidence.K_NEUTRAL, "BUTTON_1 to 16 are pad keys");
        check(InputEvidence.keyClass(TV_INPUT) == InputEvidence.K_REMOTE && InputEvidence.keyClass(CH_UP) == InputEvidence.K_REMOTE && InputEvidence.keyClass(RED) == InputEvidence.K_REMOTE
                && InputEvidence.keyClass(VOICE) == InputEvidence.K_REMOTE && InputEvidence.keyClass(ASSIST) == InputEvidence.K_REMOTE && InputEvidence.keyClass(PLAY_PAUSE) == InputEvidence.K_REMOTE
                && InputEvidence.keyClass(GUIDE) == InputEvidence.K_REMOTE, "TV, channel, colour, voice and media keys are remote keys");
        check(InputEvidence.keyClass(CENTER) == InputEvidence.K_SOFT && InputEvidence.keyClass(HOME) == InputEvidence.K_SOFT && InputEvidence.keyClass(MENU) == InputEvidence.K_SOFT
                && InputEvidence.keyClass(VOL_UP) == InputEvidence.K_SOFT && InputEvidence.keyClass(NUM_5) == InputEvidence.K_SOFT, "OK, Home, Menu, volume and number keys lean remote");
        check(InputEvidence.keyClass(UP) == InputEvidence.K_NEUTRAL && InputEvidence.keyClass(BACK) == InputEvidence.K_NEUTRAL && InputEvidence.keyClass(0) == InputEvidence.K_NEUTRAL, "D-pad and Back are shared");
        check(InputEvidence.keyClass(LETTER_A) == InputEvidence.K_KEYBOARD && InputEvidence.keyClass(SPACE) == InputEvidence.K_KEYBOARD && InputEvidence.keyClass(ESC) == InputEvidence.K_KEYBOARD
                && InputEvidence.keyClass(F5) == InputEvidence.K_KEYBOARD && InputEvidence.keyClass(TAB) == InputEvidence.K_KEYBOARD, "letters, space, tab, escape and F keys are keyboard keys");
        check(InputEvidence.padKey(96) == InputMode.isGamepadButton(96) && InputEvidence.padKey(110) == InputMode.isGamepadButton(110) && InputEvidence.padKey(111) == InputMode.isGamepadButton(111)
                && InputEvidence.padKey(95) == InputMode.isGamepadButton(95), "the pad key range matches InputMode.isGamepadButton");
        for (int c = 0; c < 400; c++) check(InputEvidence.padKey(c) == InputMode.isGamepadButton(c), "pad key range agrees at " + c);
        check(InputEvidence.keyName(A).equals("BUTTON_A") && InputEvidence.keyName(TV_INPUT).equals("TV_INPUT") && InputEvidence.keyName(400).equals("KEY 400"), "key names");

        section("2.23.1 input evidence: a Google TV remote");
        InputEvidence.Device g = googleTvRemote();
        check(run(g, RIGHT, RIGHT, DOWN, CENTER, BACK, HOME, VOL_UP, MUTE, TV_INPUT, VOICE, UP, BACK).equals("RRRRRRRRRRRR"), "every key of a Google TV remote is REMOTE");
        check(g.remoteScore() > g.padScore() && g.padScore() == 0, "its remote score is high and its pad score is zero");
        check(InputEvidence.kind(g, InputEvidence.peekKey(g, UP)).equals("REMOTE"), "its kind reads REMOTE");

        section("2.23.1 input evidence: a generic Bluetooth remote that reports gamepad source bits (the user's case)");
        InputEvidence.Device r1 = genericRemoteGamepadBits();
        check(r1.staticPad() == 1 && InputMode.classifyKey(GP | DPAD, r1.sources, UP, false) == InputMode.GAMEPAD, "the old classifier called this remote a GAMEPAD from its source bits");
        check(run(r1, UP, UP, DOWN, CENTER, BACK, MENU, HOME, VOL_UP, LEFT, RIGHT).equals("RRRRRRRRRR"), "the evidence classifier says REMOTE for every key, even the first D-pad press");
        check(InputEvidence.onKey(r1, UP).why.contains("NOT PAD ENOUGH") || InputEvidence.onKey(r1, UP).why.contains("REMOTE LEANING"), "and the why line says why");
        InputEvidence.Device r2 = genericRemoteJoystickBits();
        check(r2.staticPad() == 4, "a remote that also declares a joystick and two axes has 4 pad points from facts");
        check(run(r2, DOWN, DOWN, CENTER, UP, BACK, TV_INPUT, UP).equals("RRRRRRR"), "it is still REMOTE for its very first D-pad key (4 points are below the gap of 5)");
        InputEvidence.Device r3 = perfectLiar();
        check(r3.staticPad() >= InputEvidence.STATIC_GAP, "a descriptor that says everything a pad says reaches the gap");
        check(run(r3, UP).equals("G"), "known limit: its very first D-pad key is guessed GAMEPAD, nothing else has been seen");
        check(run(r3, CENTER, UP, DOWN, BACK).equals("RRRR"), "the first OK corrects it, and every key after is REMOTE");
        InputEvidence.Device r4 = genericRemoteGamepadBits();
        check(run(r4, VOL_UP, UP, UP, DOWN, BACK).equals("RRRRR"), "any remote leaning key first keeps the D-pad keys after it on REMOTE");

        section("2.23.1 input evidence: a DualSense");
        InputEvidence.Device ds = dualSense();
        check(ds.staticPad() == 7, "a DualSense has 7 pad points from facts alone");
        check(run(ds, UP, UP, DOWN, A, B, L1, X, Y, MODE, START, SELECT, RIGHT, BACK).equals("GGGGGGGGGGGGG"), "every key of a DualSense is GAMEPAD, the D-pad first too");
        check(ds.padSeen.cardinality() >= 8 && ds.padScore() > ds.remoteScore(), "its pad score is far above its remote score");
        check(InputEvidence.kind(ds, InputEvidence.peekKey(ds, UP)).equals("GAMEPAD"), "its kind reads GAMEPAD");
        InputEvidence.Device ds2 = dualSense();
        check(run(ds2, A, HOME, MENU, CENTER, UP, BACK).equals("GGGGGG"), "a pad that sent a button keeps GAMEPAD through remote leaning keys (HOME, MENU, OK)");

        section("2.23.1 input evidence: an Xbox pad");
        InputEvidence.Device xb = xbox();
        check(run(xb, DOWN, A, B, X, Y, L1, R1, START, SELECT, MODE, THUMBL, UP, LEFT).equals("GGGGGGGGGGGGG"), "every key of an Xbox pad is GAMEPAD");
        InputEvidence.Device xb2 = xbox();
        check(run(xb2, BACK, UP, A, BACK).equals("GGGG"), "an old firmware View button sending BACK is still GAMEPAD (shared key, device facts say pad)");

        section("2.23.1 input evidence: a keyboard");
        InputEvidence.Device kb = keyboard();
        check(run(kb, ENTER, LETTER_A, SPACE, TAB, ESC, F5, UP, DOWN, BACK, CENTER).equals("RRRRRRRRRR"), "every key of a keyboard is REMOTE");
        check(InputEvidence.kind(kb, InputEvidence.peekKey(kb, LETTER_A)).startsWith("KEYBOARD"), "its kind says KEYBOARD, counted as remote");
        check(kb.keyboardLike() && kb.staticRemote() >= 3, "an alphabetic keyboard type counts as remote facts");

        section("2.23.1 input evidence: motion");
        InputEvidence.Device m1 = dualSense();
        check(InputEvidence.onMotion(m1, true, false, false).verdict == InputEvidence.GAMEPAD && m1.stick && m1.last == InputEvidence.GAMEPAD, "a stick push is GAMEPAD and strong evidence");
        check(InputEvidence.onMotion(m1, false, true, false).verdict == InputEvidence.GAMEPAD && m1.trigger, "a trigger push is GAMEPAD");
        InputEvidence.Device m2 = genericRemoteGamepadBits();
        check(InputEvidence.onMotion(m2, false, false, true).verdict == InputEvidence.REMOTE && m2.hat, "a hat from a remote with gamepad bits is REMOTE until something says otherwise");
        InputEvidence.onKey(m2, CENTER);
        check(InputEvidence.onMotion(m2, false, false, true).verdict == InputEvidence.REMOTE, "a hat after OK stays REMOTE");
        InputEvidence.Device m3 = dualSense();
        check(InputEvidence.onMotion(m3, false, false, true).verdict == InputEvidence.GAMEPAD, "a hat from a DualSense is GAMEPAD (device facts)");
        InputEvidence.Device m4 = dualSense();
        InputEvidence.onKey(m4, A);
        check(InputEvidence.onMotion(m4, false, false, true).verdict == InputEvidence.GAMEPAD, "a hat after a pad button is GAMEPAD");

        section("2.23.1 input evidence: last strong evidence wins");
        InputEvidence.Device h = dev("hy1", "Hybrid", 1, 1, GP | DPAD | KB, 0, 1, 0, 0, false);
        check(run(h, A, UP, TV_INPUT, UP, A, UP).equals("GGRRGG"), "a device that sends both: a pad button then D-pad is GAMEPAD, a TV key then D-pad is REMOTE, per event");
        InputEvidence.Device peek = googleTvRemote();
        run(peek, CENTER);
        int before = peek.total;
        InputEvidence.peekKey(peek, UP);
        check(peek.total == before && peek.padSeen.isEmpty(), "peekKey records nothing");

        section("2.23.1 input evidence: virtual devices and overrides");
        InputEvidence.Device v = dev("vd1", "hdmi-cec", 0, 0, KB | DPAD | GP, InputEvidence.AX_X | InputEvidence.AX_Y, 1, 0, 0, true);
        check(run(v, UP, CENTER, BACK).equals("RRR"), "a virtual device (HDMI CEC, adb) is REMOTE for shared keys");
        check(run(v, A, MODE).equals("GG"), "a pad button from a virtual device is still GAMEPAD");
        InputEvidence.Device o1 = genericRemoteGamepadBits();
        o1.override = InputEvidence.OV_GAMEPAD;
        check(run(o1, CENTER, TV_INPUT, UP).equals("GGG") && InputEvidence.onKey(o1, UP).why.startsWith("YOU SET"), "an override to GAMEPAD wins over every key");
        InputEvidence.Device o2 = dualSense();
        o2.override = InputEvidence.OV_REMOTE;
        check(run(o2, A, L1, UP).equals("RRR"), "an override to REMOTE wins over every key");
        check(InputEvidence.onMotion(o2, true, false, false).verdict == InputEvidence.REMOTE, "an override to REMOTE wins over a stick too");
        InputEvidence.Device o3 = genericRemoteGamepadBits();
        o3.override = InputEvidence.OV_AUTO;
        check(run(o3, UP).equals("R"), "AUTO goes back to the evidence");
        check(InputEvidence.nextOverride(0) == 1 && InputEvidence.nextOverride(1) == 2 && InputEvidence.nextOverride(2) == 0, "THIS DEVICE IS cycles AUTO, REMOTE, GAMEPAD");

        section("2.23.1 input evidence: saved overrides per descriptor");
        HashMap<String, Integer> map = new HashMap<>();
        map.put("abc123", InputEvidence.OV_REMOTE);
        map.put("def456", InputEvidence.OV_GAMEPAD);
        map.put("ghi789", InputEvidence.OV_AUTO);
        map.put("id:5", InputEvidence.OV_REMOTE);
        String saved = InputEvidence.saveOverrides(map);
        check(saved.equals("abc123=1,def456=2"), "save keeps REMOTE and GAMEPAD, drops AUTO and devices with no stable id: " + saved);
        HashMap<String, Integer> back = InputEvidence.loadOverrides(saved);
        check(back.size() == 2 && back.get("abc123") == 1 && back.get("def456") == 2, "load restores them");
        check(InputEvidence.loadOverrides(null).isEmpty() && InputEvidence.loadOverrides("").isEmpty() && InputEvidence.loadOverrides("junk,=1,a=,a=9,a=x,id:3=1").isEmpty(), "load survives junk");
        check(!InputEvidence.stableKey("") && !InputEvidence.stableKey("id:4") && !InputEvidence.stableKey("a,b") && InputEvidence.stableKey("d0f3a4"), "stable keys are plain non empty descriptors");
        InputTrack.reset();
        InputTrack.loadOverrides("kb1=1");
        InputEvidence.Device reg = InputTrack.register(keyboard());
        check(reg.override == InputEvidence.OV_REMOTE && InputTrack.overrideFor("kb1") == InputEvidence.OV_REMOTE, "a device seen later picks up its saved override");
        String s2 = InputTrack.setOverride("kb1", InputEvidence.OV_GAMEPAD);
        check(reg.override == InputEvidence.OV_GAMEPAD && s2.equals("kb1=2") && InputTrack.device("kb1") == reg, "setOverride changes the live record and returns the text to save");
        s2 = InputTrack.setOverride("kb1", InputEvidence.OV_AUTO);
        check(reg.override == InputEvidence.OV_AUTO && s2.isEmpty(), "AUTO clears it");

        section("2.23.1 input evidence: the shared tracker follows the evidence");
        InputTrack.reset();
        InputEvidence.Device tvr = InputTrack.register(genericRemoteGamepadBits());
        InputEvidence.Device pad = InputTrack.register(dualSense());
        boolean ch = InputTrack.noteEvidence(tvr, InputEvidence.onKey(tvr, CENTER), 5, GP | DPAD, CENTER, false, 1000);
        check(!InputTrack.gamepad() && ch && InputTrack.lastDevice() == tvr && InputTrack.lastResult().verdict == InputEvidence.REMOTE, "the user's remote OK key is REMOTE in the shared tracker");
        ch = InputTrack.noteEvidence(pad, InputEvidence.onKey(pad, A), 9, GP, A, false, 2000);
        check(InputTrack.gamepad() && InputTrack.padId() == 9 && InputTrack.padStyle() == InputMode.STYLE_SONY, "the pad button flips it to GAMEPAD with Sony glyphs");
        ch = InputTrack.noteEvidence(tvr, InputEvidence.onKey(tvr, UP), 5, GP | DPAD, UP, false, 3000);
        check(!InputTrack.gamepad() && InputTrack.padId() == 9, "the remote after the pad flips back, the idle pad stops counting");
        check(InputTrack.lastResult().why.length() > 10 && InputTrack.lastDevice().lastKeys().length == 2, "the lab can read the why line and the key ring");

        section("2.23.1 input evidence: key ring, scores and the report");
        InputEvidence.Device rg = googleTvRemote();
        for (int i = 0; i < 20; i++) InputEvidence.onKey(rg, i % 2 == 0 ? UP : DOWN);
        InputEvidence.onKey(rg, TV_INPUT);
        int[] last = rg.lastKeys();
        check(last.length == 12 && last[11] == TV_INPUT && last[10] == DOWN && last[0] == DOWN && last[1] == UP, "the ring keeps the last 12 key codes, oldest first");
        InputEvidence.Device fresh = dualSense();
        check(fresh.lastKeys().length == 0 && InputEvidence.keysText(fresh).equals("NONE YET"), "a device with no keys yet shows NONE YET");
        InputEvidence.Result res = InputEvidence.onKey(fresh, A);
        String rep = InputEvidence.report(fresh, res, "GAMEPAD JOYSTICK DPAD KEYBOARD");
        check(rep.contains("NAME  WIRELESS CONTROLLER") && rep.contains("VENDOR  0x54C  PRODUCT  0xCE6") && rep.contains("AXES  X Y Z RZ HAT LTRIGGER RTRIGGER")
                && rep.contains("LAST KEYS  BUTTON_A") && rep.contains("SCORE  REMOTE") && rep.contains("VERDICT  GAMEPAD") && rep.contains("WHY  BUTTON_A IS A PAD ONLY BUTTON"), "the report has every field the lab shows");
        check(!rep.contains("\u2014") && !res.why.contains("\u2014"), "no em dash in the report");
        check(InputEvidence.report(keyboard(), null, "KEYBOARD").contains("NOTHING SEEN YET"), "a report with nothing seen says so");
        check(InputEvidence.axesText(0).equals("NONE") && InputEvidence.axisBit(15) == InputEvidence.AX_HAT && InputEvidence.axisBit(16) == InputEvidence.AX_HAT && InputEvidence.axisBit(17) == InputEvidence.AX_LT
                && InputEvidence.axisBit(99) == 0, "axis numbers map to bits");
        check(InputEvidence.kbTypeText(2).equals("ALPHABETIC") && InputEvidence.kbTypeText(1).equals("NON ALPHABETIC") && InputEvidence.kbTypeText(0).equals("NONE"), "keyboard type words");
        InputTrack.reset();
        realCapture();
    }

    // ------------------------------------------------------------------ the user's real box (docs/captures on main, 26 Nov 2026)

    /** AXIS_GENERIC_1 in MotionEvent. The remote's only axis is ABS_VOLUME, which Android reports as GENERIC_1 (0 to 1). */
    static final int AXIS_GENERIC_1 = 32;

    /**
     * "Onn-Remote Keyboard", vendor 0957 product 0005, sources KEYBOARD DPAD JOYSTICK. The JOYSTICK bit comes from the
     * one volume axis. No BTN_GAMEPAD key, keyboard type NON ALPHABETIC (1), many TV keys. The sources, the axis, the
     * ids and the evdev key list are from the capture. remoteCaps is what REMOTE_PROBE would count: HOME, MENU, INFO,
     * channel up and down, TV, the four colour keys, play pause, rewind, fast forward, assistant, voice assistant (15,
     * read off the evdev list through Generic.kl, not captured as hasKeys output).
     */
    static InputEvidence.Device onnRemote(int remoteCaps) {
        return dev("onn-remote", "Onn-Remote Keyboard", 0x0957, 0x0005, KB | DPAD | JOY, InputEvidence.axisBit(AXIS_GENERIC_1), 1, 0, remoteCaps, false);
    }

    /**
     * "virtual-remote" and "virtual-search", vendor 18d1 product 0100, sources KEYBOARD DPAD GAMEPAD, no axes. Their key
     * list has BTN_GAMEPAD, BTN_EAST, BTN_NORTH and BTN_WEST (BUTTON_A, B, X and Y in Generic.kl), so padCaps is 4.
     * Android's isVirtual() is true only for ids below 0, and these have ids 6 and 7, so virtual is false here.
     */
    static InputEvidence.Device onnVirtual(String name, int remoteCaps) {
        return dev(name, name, 0x18d1, 0x0100, KB | DPAD | GP, 0, 1, 4, remoteCaps, false);
    }

    static void realCapture() {
        section("2.23.1 input evidence: the user's real box (captured 26 Nov 2026)");
        InputTrack.reset();
        check(InputEvidence.axisBit(AXIS_GENERIC_1) == 0, "the remote's volume axis (GENERIC_1) is not a stick or a trigger axis");
        int[] shared = {UP, DOWN, LEFT, RIGHT, CENTER, BACK};
        String[] names = {"UP", "DOWN", "LEFT", "RIGHT", "OK", "BACK"};
        // remoteCaps 0 is the worst case (the probe found nothing), 15 and 14 are what the key lists give
        for (int caps : new int[]{0, 15}) {
            for (int i = 0; i < shared.length; i++) {
                InputEvidence.Device d = onnRemote(caps);
                check(InputEvidence.onKey(d, shared[i]).verdict == InputEvidence.REMOTE, "Onn-Remote Keyboard, first key " + names[i] + " is REMOTE (remote caps " + caps + ")");
            }
            for (int i = 0; i < shared.length; i++) {
                InputEvidence.Device d = onnVirtual("virtual-remote", caps);
                check(InputEvidence.onKey(d, shared[i]).verdict == InputEvidence.REMOTE, "virtual-remote, first key " + names[i] + " is REMOTE (remote caps " + caps + ")");
                InputEvidence.Device s = onnVirtual("virtual-search", caps);
                check(InputEvidence.onKey(s, shared[i]).verdict == InputEvidence.REMOTE, "virtual-search, first key " + names[i] + " is REMOTE (remote caps " + caps + ")");
            }
            // a whole session on one device: every key in a row stays REMOTE
            check(run(onnRemote(caps), UP, DOWN, LEFT, RIGHT, CENTER, BACK, UP, CENTER, BACK).equals("RRRRRRRRR"), "Onn-Remote Keyboard, a whole session of D-pad, OK and Back stays REMOTE (remote caps " + caps + ")");
            check(run(onnVirtual("virtual-remote", caps), UP, DOWN, LEFT, RIGHT, CENTER, BACK, UP, CENTER, BACK).equals("RRRRRRRRR"), "virtual-remote, a whole session stays REMOTE (remote caps " + caps + ")");
            check(run(onnVirtual("virtual-search", caps), UP, DOWN, LEFT, RIGHT, CENTER, BACK, UP, CENTER, BACK).equals("RRRRRRRRR"), "virtual-search, a whole session stays REMOTE (remote caps " + caps + ")");
        }
        // peek (repeats, key ups) gives the same answer without recording
        check(InputEvidence.peekKey(onnRemote(15), UP).verdict == InputEvidence.REMOTE && InputEvidence.peekKey(onnVirtual("virtual-remote", 14), CENTER).verdict == InputEvidence.REMOTE, "a peek at a D-pad or OK key is REMOTE too");
        // the remote's own TV keys are remote evidence, so the colour keys and channel keys keep it a remote
        check(run(onnRemote(15), CH_UP, RED, TV_INPUT, ASSIST, UP, CENTER).equals("RRRRRR"), "Onn-Remote Keyboard TV keys and then the D-pad stay REMOTE");
        // and the user's rule still holds: a real pad button on one of these devices would still be a pad button
        check(InputEvidence.onKey(onnVirtual("virtual-remote", 14), A).verdict == InputEvidence.GAMEPAD, "a BUTTON_A from the virtual device is still read as a pad button (the rule is about the shared keys)");
        // the static score of each, so a change in the weights shows up here
        check(onnRemote(15).staticPad() == 1 && onnRemote(15).staticRemote() == 2, "Onn-Remote Keyboard facts: pad 1 (the JOYSTICK bit), remote 2 (TV keys)");
        check(onnVirtual("virtual-remote", 0).staticPad() == 3 && InputEvidence.STATIC_GAP > 3, "virtual device facts: pad 3, which stays under the gap of " + InputEvidence.STATIC_GAP);
        InputTrack.reset();
    }
}
