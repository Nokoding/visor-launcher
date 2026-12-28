package com.nokoding.deck;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/** 2.46: the AirPlay code's life, the neon digits, the keys, and how the pieces are wired. */
final class Tests246 {
    private Tests246() {}

    private static void section(String s) { LogicTests.section(s); }
    private static void check(boolean ok, String name) { LogicTests.check(ok, name); }

    static void run() throws Exception {
        life();
        digits();
        keys();
        turning();
        picture();
        castSection();
        typed();
        wiring();
    }

    private static boolean rect(int[] r, int x, int y, int w, int h) {
        return r[0] == x && r[1] == y && r[2] == w && r[3] == h;
    }

    private static void turning() {
        section("2.46 a turned sender");
        check(rect0(AirMath.shape(1280, 736, 0, 1279, 8, 727), 1280, 720), "the crop rectangle is the picture, not the buffer");
        check(rect0(AirMath.shape(1280, 720, -1, -1, -1, -1), 1280, 720), "without a crop, the width and height");
        check(rect0(AirMath.shape(736, 1280, 8, 727, 0, 1279), 720, 1280), "a portrait crop");
        check(AirMath.reshaped(1280, 720, 720, 1280) && AirMath.reshaped(720, 1280, 1280, 720), "portrait and landscape are different shapes");
        check(!AirMath.reshaped(1280, 720, 1920, 1080) && !AirMath.reshaped(960, 720, 961, 720) && !AirMath.reshaped(0, 0, 1280, 720), "another size of the same shape, or a first size, is no turn");
        check(rect(AirMath.fit(720, 960, 1920, 1080), 555, 0, 810, 1080), "portrait is fitted with bars at the sides");
        check(rect(AirMath.fit(960, 720, 1920, 1080), 240, 0, 1440, 1080), "and turned to landscape it takes its own shape");
        check(rect(AirMath.fit(720, 960, 1920, 1080), 555, 0, 810, 1080), "and back again");
    }

    private static boolean rect0(int[] r, int w, int h) {
        return r[0] == w && r[1] == h;
    }

    private static void picture() {
        section("2.46 PICTURE FIT and OVERSCAN");
        int W = 1920, H = 1080;
        check(rect(AirMath.place(960, 720, W, H, AirMath.FIT, 100, 100, 100), 240, 0, 1440, 1080), "FIT shows the whole picture");
        check(rect(AirMath.place(960, 720, W, H, AirMath.STRETCH, 100, 100, 100), 0, 0, W, H), "STRETCH fills the TV");
        check(rect(AirMath.place(960, 720, W, H, AirMath.ZOOM, 100, 100, 100), 0, -180, 1920, 1440), "ZOOM fills it and keeps the proportions");
        int[] p = AirMath.fit(720, 960, W, H);
        check(Arrays.equals(AirMath.place(720, 960, W, H, AirMath.STRETCH, 100, 100, 100), p)
                && Arrays.equals(AirMath.place(720, 960, W, H, AirMath.ZOOM, 100, 100, 100), p), "portrait is always fitted");
        check(rect(AirMath.place(1280, 720, W, H, AirMath.FIT, 80, 100, 100), 192, 108, 1536, 864), "80 percent leaves black all round");
        check(rect(AirMath.place(1280, 720, W, H, AirMath.FIT, 120, 100, 100), -192, -108, 2304, 1296), "120 percent goes past the edges");
        check(rect(AirMath.place(1280, 720, W, H, AirMath.FIT, 100, 90, 110), 96, -54, 1728, 1188), "width and height on their own");
        check(rect(AirMath.place(960, 720, W, H, AirMath.STRETCH, 90, 100, 100), 96, 54, 1728, 972), "after STRETCH");
        check(rect(AirMath.place(960, 720, W, H, AirMath.ZOOM, 80, 100, 100), 192, -36, 1536, 1152), "after ZOOM");
        check(rect(AirMath.place(720, 960, W, H, AirMath.FIT, 110, 100, 100), 514, -54, 891, 1188), "portrait too");
        check(Arrays.equals(AirMath.place(1280, 720, W, H, AirMath.FIT, 5, 500, 100), AirMath.place(1280, 720, W, H, AirMath.FIT, 80, 120, 100))
                && AirMath.clampOver(79) == 80 && AirMath.clampOver(121) == 120 && AirMath.clampFit(9) == AirMath.FIT, "values out of range are held to the limits");
        check(rect(AirMath.place(1280, 720, W, H, AirMath.FIT, 99, 99, 100), 19, 5, 1882, 1069), "odd amounts round and stay centred");
    }

    private static void castSection() {
        section("2.46 the AIRPLAY section of the control center");
        CastState c = new CastState();
        final int[] heard = {0};
        c.listener = () -> heard[0]++;
        check(!c.on && !c.castScreen(), "no session, no section");
        check(c.take(false, true, "Ada's iPad", 1280, 720, true, false) && c.on && c.castScreen() && heard[0] == 1, "a session is heard once");
        check(!c.take(false, true, "Ada's iPad", 1280, 720, true, false) && heard[0] == 1, "saying the same again changes nothing");
        check("AIRPLAY".equals(c.title()) && "1280 X 720".equals(c.size()) && "Ada's iPad".equals(c.sender()), "the title, the size and the name");
        check(!c.take(true, false, "", 0, 0, false, false) && c.on, "the receiver without the session cannot end it");
        check(c.take(false, false, "", 0, 0, false, false) && !c.on && !c.castScreen(), "its own receiver can");
        check(c.take(true, true, "", 0, 0, false, false) && "MIRACAST".equals(c.title()) && "A COMPUTER".equals(c.sender())
                && "SOUND ONLY".equals(c.size()) && !c.castScreen(), "Miracast has its own title, and no front screen by itself");
        check(c.take(false, false, "", 0, 0, false, true) && !c.on, "when nothing at all is on, that ends it");
        c.take(false, true, "x", 720, 960, true, false);
        check("STRETCH (PORTRAIT: FIT)".equals(c.fitText(AirMath.STRETCH)) && "FIT".equals(c.fitText(AirMath.FIT)), "a portrait picture says STRETCH waits");

        check(CcModel.COUNT == 4 && CcModel.CAST == 4 && CcModel.castTiles().size() == 7, "the section is outside the four saved ones");
        for (CcModel.Tile t : CcModel.castTiles()) {
            check(t.section == CcModel.CAST && !t.help.isEmpty() && CcModel.byId(t.id) == null && CcModel.castById(t.id) == t && !CcPrefs.canHide(t.id),
                    t.id + " has help text and is neither hidden nor reordered");
        }
        CcPrefs p = CcPrefs.parse("v3|c.fit,c.end|c.size,c.end");
        check(p.isDefault() && "".equals(p.save()) && p.order(CcModel.CAST).isEmpty(), "saved tile settings ignore it");

        PsGate g = new PsGate("com.nokoding.deck");
        g.setForeground("com.nokoding.deck");
        check(g.onKey(PsGate.BUTTON_MODE, true, 0, true, 0) == PsGate.PASS, "on Visor's home the window reads the PS button");
        g.onKey(PsGate.BUTTON_MODE, false, 0, true, 5);
        g.cast = true;
        check(g.onKey(PsGate.BUTTON_MODE, true, 0, true, 10) == PsGate.OPEN && g.menuOpen, "over the mirror screen it opens the control center");
        check(g.onKey(PsGate.BUTTON_MODE, false, 0, true, 20) == PsGate.SWALLOW, "and the mirror screen gets neither half");
        check(PsGate.consumes(g.onKey(PsGate.BACK, true, 0, false, 30)) && !g.menuOpen, "Back closes the menu without reaching the mirror");
        check(g.onKey(PsGate.BACK, false, 0, false, 40) == PsGate.SWALLOW, "its release too");
        check(g.onKey(PsGate.BACK, true, 0, false, 50) == PsGate.PASS, "the next Back ends the session as before");
    }

    private static void typed() {
        section("2.46 TYPE A NAME");
        check("Ada's Room".equals(AirConfig.typedName("  Ada's Room \n")), "a typed name is trimmed");
        check(AirConfig.typedName("   ") == null && AirConfig.typedName("") == null && AirConfig.typedName(null) == null
                && AirConfig.typedName("\u0001\u0002") == null, "nothing readable saves nothing");
        StringBuilder sixty = new StringBuilder();
        for (int i = 0; i < 60; i++) sixty.append('a');
        check(AirConfig.typedName(sixty.toString()).length() == 40, "40 characters at most");
        StringBuilder wide = new StringBuilder();
        for (int i = 0; i < 40; i++) wide.append('\u96fb');   // three bytes each
        String n = AirConfig.typedName(wide.toString());
        check(n.getBytes(StandardCharsets.UTF_8).length <= AirConfig.NAME_BYTES && n.getBytes(StandardCharsets.UTF_8).length + 13 <= 63,
                "long wide characters still fit an mDNS label with the audio record's prefix");
        check(Arrays.asList(AirConfig.nameChoices("Ada's Room")).contains("Ada's Room"), "RECEIVER NAME keeps a typed name in its list");
    }

    private static void life() {
        section("2.46 the AirPlay code's life");
        AirSession s = new AirSession();
        AirCode c = new AirCode();
        s.connected();
        check(c.show("0427", "", 1000) && c.pending(1000) && "0427".equals(c.digits()), "a code is asked");
        s.disconnected();
        check(!s.busy() && c.pending(2000), "the sender closes its connection while its user types: the code stays (the 2.45 bug)");
        s.connected();
        check(c.pending(60_000) && c.leftMs(61_000) == AirCode.LIFE_MS - 60_000, "it is still there when the sender comes back");
        check(c.end() && !c.pending(61_000) && !c.end(), "accepted or dismissed ends it, once");
        c.show("1111", "", 0);
        int first = c.serial();
        c.show("2222", "Pad", 10);
        check("2222".equals(c.digits()) && c.serial() != first && "Pad".equals(c.who()), "a newer code replaces it");
        check(!c.end(first) && c.pending(20), "a late message about the old one does not end the new one");
        check(!c.expire(10 + AirCode.LIFE_MS - 1) && c.expire(10 + AirCode.LIFE_MS) && !c.pending(10 + AirCode.LIFE_MS), "two minutes and it is gone");
        check(!c.show("12", "", 0) && !c.show("12a4", "", 0) && !c.show(null, "", 0), "only four digits are a code");
        AirCode copy = new AirCode();
        check(copy.copy("3333", "", 7, 500, 100) && copy.serial() == 7 && copy.pending(599) && !copy.pending(600), "Visor's copy keeps the serial and the time left");
        check(!copy.copy("3333", "", 7, 0, 100), "nothing left, nothing copied");
    }

    private static void digits() {
        section("2.46 the neon digits");
        float[] a = new float[CodeDigits.MAX_POINTS * 2];
        boolean every = true, inside = true, whole = true, fits = true, grows = true;
        for (int d = 0; d <= 9; d++) {
            every &= CodeDigits.strokes(d) > 0;
            boolean solid = false;
            for (int k = 0; k < CodeDigits.strokes(d); k++) {
                CodeDigits.Stroke st = CodeDigits.stroke(d, k);
                fits &= st.pts.length <= CodeDigits.MAX_POINTS * 2 && st.t0 >= 0 && st.t1 <= 1 && st.t0 < st.t1;
                for (int i = 0; i <= 100; i++) {
                    int n = CodeDigits.sample(d, k, i / 100f, a);
                    for (int j = 0; j < n; j++) {
                        inside &= a[j * 2] >= 0 && a[j * 2] <= CodeDigits.W && a[j * 2 + 1] >= 0 && a[j * 2 + 1] <= CodeDigits.H;
                    }
                }
                int n = CodeDigits.sample(d, k, 1, a);
                if (st.comet()) {
                    whole &= n == 0;
                    continue;
                }
                solid = true;
                whole &= n == st.pts.length / 2;
                for (int j = 0; whole && j < n * 2; j++) whole = Math.abs(a[j] - st.pts[j]) < 0.01f;
            }
            every &= solid;
            for (int k = 0; k < CodeDigits.strokes(d); k++) grows &= CodeDigits.sample(d, k, 0, a) == 0;
        }
        check(every, "every digit has a path");
        check(fits, "every stroke has its own time inside the digit's and fits the buffer");
        check(grows, "nothing shows before a digit starts");
        check(inside, "no point ever leaves the digit's box");
        check(whole, "at the end every digit is exactly its finished shape and the lead-in light is gone");
        check(CodeDigits.strokes(1) == 4 && CodeDigits.stroke(1, 2).t0 == CodeDigits.stroke(1, 3).t0, "the 1 splits left and right into its base");
        float dx = CodeDigits.stroke(1, 0).pts[CodeDigits.stroke(1, 0).pts.length - 2] - CodeDigits.stroke(1, 0).pts[0];
        float dy = CodeDigits.stroke(1, 0).pts[1] - CodeDigits.stroke(1, 0).pts[CodeDigits.stroke(1, 0).pts.length - 1];
        check(dx > 0 && Math.abs(dx - dy) < 0.01f, "and first goes up at 45 degrees");
        check(CodeDigits.stroke(6, 0).comet(), "a light swirls in before the 6");
        check(CodeDigits.strokes(4) == 3 && CodeDigits.strokes(8) == 1, "the 4 is three bars, the 8 one line");
        check(CodeDigits.DONE_MS <= 1000, "all four can be read within a second");
        check(CodeDigits.progress(1, CodeDigits.STAGGER_MS, false) == 0 && CodeDigits.progress(0, CodeDigits.STAGGER_MS, false) > 0, "they start one after the other");
        check(CodeDigits.progress(3, CodeDigits.DONE_MS, false) == 1, "and the last one ends at DONE_MS");
        check(CodeDigits.progress(3, 0, true) == 1 && CodeDigits.pulse(CodeDigits.DONE_MS + 100, true) == 0, "Reduce effects shows them at once, with no pulse");
        check(CodeDigits.pulse(CodeDigits.DONE_MS + CodeDigits.PULSE_MS / 2, false) > 0.9f && CodeDigits.pulse(CodeDigits.STILL_MS, false) == 0, "one glow pulse, then still");
        check(CodeDigits.leaving(1, 0, false) == 1 && CodeDigits.leaving(1, CodeDigits.LEAVE_MS / 2, false) < 1
                && CodeDigits.leaving(1, CodeDigits.LEAVE_MS, false) == 0 && CodeDigits.leaving(0.2f, 0, false) == 0.2f, "leaving runs the strokes backwards from where they were");
    }

    private static void keys() {
        section("2.46 the keys while the code is up");
        CodeKeys k = new CodeKeys();
        check(k.on(1, CodeKeys.BACK, true, true, false, 0) == CodeKeys.PASS && k.on(1, CodeKeys.BACK, false, false, false, 1) == CodeKeys.PASS, "card: Back goes to the app");
        check(k.on(2, CodeKeys.DOWN, true, true, false, 10) == CodeKeys.ARM && k.armed(11), "card: Down previews DISMISS");
        check(k.on(2, CodeKeys.DOWN, true, false, false, 12) == CodeKeys.TAKE && k.on(2, CodeKeys.DOWN, false, false, false, 13) == CodeKeys.TAKE, "its repeats and release are taken too");
        check(k.on(1, CodeKeys.BACK, true, true, false, 20) == CodeKeys.DISARM_TAKE && !k.armed(21), "card: Back cancels the preview");
        k.on(2, CodeKeys.DOWN, true, true, false, 30);
        check(k.on(2, CodeKeys.DOWN, true, true, false, 40) == CodeKeys.DISMISS, "card: Down again dismisses");
        check(k.holds(2), "and the release after that is still known");
        k.on(2, CodeKeys.DOWN, true, true, false, 100);
        check(k.on(2, CodeKeys.DOWN, true, true, false, 100 + CodeKeys.ARM_MS) == CodeKeys.ARM, "a preview left alone runs out");
        check(k.on(3, CodeKeys.OK, true, true, false, 200 + CodeKeys.ARM_MS) == CodeKeys.PASS && !k.armed(201 + CodeKeys.ARM_MS), "any other key goes to the app and drops the preview");
        check(k.on(4, CodeKeys.PS, true, true, false, 9000) == CodeKeys.ARM && k.press(9001) == CodeKeys.DISMISS, "gamepad: PS then the D-pad or stick down");
        k.reset();
        k.on(4, CodeKeys.PS, true, true, false, 20000);
        check(k.on(4, CodeKeys.PS, true, true, false, 20001) == CodeKeys.PASS, "a second PS goes on to open its menu");
        k.reset();
        check(k.on(5, CodeKeys.BACK, true, true, true, 0) == CodeKeys.DISMISS && k.on(6, CodeKeys.DOWN, true, true, true, 0) == CodeKeys.DISMISS
                && k.on(7, CodeKeys.OK, true, true, true, 0) == CodeKeys.DISMISS, "full screen: Back, Down or OK dismiss at once");
        check(k.on(8, CodeKeys.ARROW, true, true, true, 0) == CodeKeys.TAKE && k.on(9, CodeKeys.OTHER, true, true, true, 0) == CodeKeys.PASS, "full screen: arrows stop here, volume and the rest go on");
    }

    private static String read(String path) throws Exception {
        File deck = new File(System.getProperty("deck.src")).getParentFile().getParentFile().getParentFile().getParentFile();
        return new String(Files.readAllBytes(new File(deck, path).toPath()), StandardCharsets.UTF_8);
    }

    private static void wiring() throws Exception {
        if (System.getProperty("deck.src") == null) return;
        section("2.46 how the code travels");
        String p = "src/com/nokoding/deck/";
        String manifest = read("AndroidManifest.xml"), service = read(p + "AirPlayService.java"), source = read(p + "MirrorSource.java"),
                board = read(p + "CodeBoard.java"), build = read("tools/build.sh"), bridge = read(p + "CastBridge.java");
        check(manifest.contains("<receiver android:name=\".CastBridge\" android:exported=\"false\" />"), "the bridge is not exported");
        check(manifest.indexOf(".CastBridge") > manifest.indexOf("VISOR_NET:BEGIN"), "and only the private build has it");
        check(source.contains("setClassName(this, AirControl.BRIDGE)"), "messages name the receiving class, so they stay in the package");
        check(build.contains("'CastBridge.java'"), "the public build leaves the bridge out");
        boolean quiet = true;
        for (String line : (service + board).split("\n")) {
            if ((line.contains("line(") || line.contains("Log.") || line.contains("status(")) && (line.contains("digits") || line.contains("+ pin)") || line.contains("+ pin +"))) quiet = false;
        }
        check(quiet, "the digits are in no log or status line");
        check(!board.contains("store.") && !board.contains("LinkLog") && !board.contains("labText") && !bridge.contains("submit("), "and never in the notes list or a note log");
        check(service.contains("code asked") && service.contains("code card shown") && service.contains("code not shown") && service.contains("code accepted")
                && service.contains("code dismissed") && service.contains("code timed out"), "every step is in the AirPlay log");
        check(service.contains("!message.contains(\"PIN =\")"), "the native line with the code is still dropped");
    }
}
