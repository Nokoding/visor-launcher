package com.nokoding.deck;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.41: the tutorial step MAP THIS BUTTON TO WHAT?, its recommendations, and the mic icon in the listening panel. */
final class Tests241A {
    private Tests241A() {}

    private static String read(File f) throws Exception { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }

    /** The saved prefs as maps. */
    private static final class Fake implements TutorialMap.Store {
        final Map<String, Object> prefs = new HashMap<>();
        ComboTable combos = ComboTable.EMPTY;
        int flags, menuKey = RemoteCcKey.DEFAULT;
        boolean on = true, inputs = true, service;
        List<String[]> apps;

        @Override public RemapTable.Rule rule(long key) {
            RemapTable.Rule r = RemapTable.load(prefs).get(key);
            return r == null ? new RemapTable.Rule() : r.copy();
        }
        @Override public void save(long key, RemapTable.Rule r) {
            RemapTable.save(new RemapTable.Sink() {
                @Override public void put(String k, String v) { prefs.put(k, v); }
                @Override public void putBool(String k, boolean v) { prefs.put(k, v); }
                @Override public void remove(String k) { prefs.remove(k); }
            }, key, r);
        }
        @Override public ComboTable combos() { return combos; }
        @Override public void saveCombos(ComboTable t) { combos = ComboTable.parse(t.save()); }
        @Override public int flags() { return flags; }
        @Override public boolean remapsOn() { return on; }
        @Override public boolean inputs() { return inputs; }
        @Override public boolean service() { return service; }
        @Override public int menuKey() { return menuKey; }
        @Override public long learned() { return RemapKey.INVALID; }
        @Override public List<String[]> apps() { return apps; }
        @Override public String appName(String pkg) { return "com.a.tv".equals(pkg) ? "Alpha" : null; }
    }

    private static int find(TutorialMap m, int kind, int action) {
        for (int i = 0; i < m.rows.size(); i++) if (m.rows.get(i).kind == kind && (kind != TutorialMap.R_ACTION || m.rows.get(i).action == action)) return i;
        return -1;
    }

    /** Moves to a row with the D-pad, as a person would, and presses OK. */
    private static int choose(TutorialMap m, int kind, int action) {
        int want = find(m, kind, action);
        if (want < 0) return -1;
        m.bar = 0;
        while (m.row > want) m.move(0, -1);
        while (m.row < want) m.move(0, 1);
        return m.ok();
    }

    static void run() throws Exception {
        recommendations();
        drawings();
        flow();
        locks();
        pad();
        voice();
        wiring();
    }

    private static void recommendations() {
        section("2.41 the recommendations table");
        for (String id : TutorialRecs.ids()) {
            boolean pad = id.startsWith("pad:");
            int i = TutorialMap.indexOfId(TutorialMap.REMOTE, id);
            long key = pad ? TutorialMap.PAD_CODES[java.util.Arrays.asList(TutorialMap.PAD_IDS).indexOf(id)]
                    : (i >= 0 && TutorialMap.REMOTE[i].codes.length > 0 ? TutorialMap.REMOTE[i].codes[0] : 289);
            for (boolean isLong : new boolean[]{false, true}) for (boolean inputs : new boolean[]{false, true}) {
                int[] r = TutorialRecs.recommend(id, key, isLong, inputs, pad);
                Set<Integer> seen = new HashSet<>();
                boolean ok = r.length >= 3 && r.length <= 4;
                for (int a : r) {
                    ok &= seen.add(a) && RemapAction.valid(a) && a != RemapAction.DEFAULT && RemapAction.allowedFor(a, key);
                    ok &= !(isLong && RemapAction.deckKey(a)) && !(!inputs && a == RemapAction.INPUT_PICKER);
                    if (pad) ok &= ComboTable.validAction(a, "a.b", 104 == key ? 105 : 104, key);
                }
                check(ok, id + " offers 3 or 4 real actions (long " + isLong + ", inputs " + inputs + ")");
            }
        }
        for (TutorialMap.Btn b : TutorialMap.REMOTE) {
            if (b.id.equals("power")) continue;
            check(java.util.Arrays.asList(TutorialRecs.ids()).contains(b.id), b.id + " has its own row");
        }
        for (String id : TutorialMap.PAD_IDS) check(java.util.Arrays.asList(TutorialRecs.ids()).contains(id), id + " has its own row");
        check(TutorialRecs.recommend("input", 178, true, true, false)[0] == RemapAction.DECK_PS, "input offers the control center first");
    }

    private static void drawings() {
        section("2.41 the drawings and the highlight");
        TutorialMap.Btn[][] sets = {TutorialMap.REMOTE,
                TutorialMap.padButtons(PadTest.PLAYSTATION, PadTest.PLAYSTATION, 0),
                TutorialMap.padButtons(PadTest.XBOX, PadTest.XBOX, 0)};
        for (TutorialMap.Btn[] set : sets) {
            Set<Integer> reached = new HashSet<>();
            ArrayList<Integer> todo = new ArrayList<>();
            todo.add(0);
            reached.add(0);
            int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            while (!todo.isEmpty()) {
                int at = todo.remove(todo.size() - 1);
                for (int[] d : dirs) {
                    int n = TutorialMap.neighbor(set, at, d[0], d[1]);
                    if (n >= 0 && reached.add(n)) todo.add(n);
                }
            }
            check(reached.size() == set.length, "the D-pad reaches all " + set.length + " buttons, got " + reached.size());
        }
        for (TutorialMap.Btn b : TutorialMap.REMOTE) {
            check(b.x - b.w / 2 >= 0 && b.x + b.w / 2 <= TutorialMap.REMOTE_W && b.y - b.h / 2 >= 0 && b.y + b.h / 2 <= TutorialMap.REMOTE_H, b.id + " is on the remote");
            for (int c : b.codes) check(TutorialMap.REMOTE[TutorialMap.indexOfCode(TutorialMap.REMOTE, c)] == b, b.id + " owns key code " + c);
        }
        for (int i = 0; i < TutorialMap.PAD_CODES.length; i++) check(ComboTable.allowedKey(TutorialMap.PAD_CODES[i]), TutorialMap.PAD_IDS[i] + " may be in a combo");
    }

    private static void flow() {
        section("2.41 the step: pick, choose, saved as a normal remap");
        Fake f = new Fake();
        TutorialMap m = new TutorialMap(f);
        check(m.current().id.equals("input") && m.mode == TutorialMap.DRAW, "it starts on the input button");
        check(m.ok() == TutorialMap.PICKED && m.mode == TutorialMap.CARD && m.rows.get(0).tag.equals("DEFAULT") && m.rows.get(1).tag.equals("SAME AS SHORT PRESS"), "the card shows both presses");
        for (int i = 0; i < 6; i++) m.ok();
        check(f.prefs.isEmpty() && m.mode == TutorialMap.CARD && m.row == 0, "pressing OK over and over saves nothing");
        check(m.press(178, false) == TutorialMap.NOTHING && m.mode == TutorialMap.CARD, "the card's own button does not close it");
        check(find(m, TutorialMap.R_OTHER, 0) > 0 && find(m, TutorialMap.R_RESET, 0) < 0, "OTHER is offered, PUT IT BACK only when something is set");
        choose(m, TutorialMap.R_LONG, 0);
        check(m.isLong && m.rows.get(m.row).kind == TutorialMap.R_ACTION, "LONG PRESS moves on to its recommendations");
        choose(m, TutorialMap.R_ACTION, RemapAction.DECK_PS);
        RemapTable.Rule r = f.rule(178);
        check(r.longA == RemapAction.DECK_PS && r.shortA == RemapAction.DEFAULT && "v1|default||deck_ps||INPUT BUTTON".equals(f.prefs.get("rm:kc:178")) == false, "saved as a remap rule");
        check(f.prefs.containsKey("rm:kc:178") && f.prefs.size() == 1, "one normal rm: entry and nothing new");
        check(m.note.contains("SHORT PRESS NOW DOES NOTHING"), "the lost short press is said");
        choose(m, TutorialMap.R_RESET, 0);
        check(!f.rule(178).active(), "PUT IT BACK restores the button");

        choose(m, TutorialMap.R_OTHER, 0);
        check(m.mode == TutorialMap.LIST && m.rows.size() > 15, "OTHER opens the whole list");
        check(m.back() && m.mode == TutorialMap.CARD, "Back from the list goes to the card");
        choose(m, TutorialMap.R_OTHER, 0);
        choose(m, TutorialMap.R_ACTION, RemapAction.APP);
        check(m.mode == TutorialMap.APPS && m.rows.get(0).arg.isEmpty() && m.ok() == TutorialMap.REFUSED, "apps still loading cannot be picked");
        f.apps = new ArrayList<>();
        f.apps.add(new String[]{"Alpha", "com.a.tv"});
        m.fillApps();
        check(m.ok() == TutorialMap.PICKED && f.rule(178).longA == RemapAction.APP && f.rule(178).longArg.equals("com.a.tv"), "LAUNCH APP saves the package");
        check(m.pressText(true).equals("APP ALPHA"), "and shows the app's name");

        check(m.back() && m.mode == TutorialMap.DRAW && !m.back(), "Back goes up, then leaves the step to the tutorial");
        check(m.press(166, false) == TutorialMap.MOVED && m.current().id.equals("chup") && m.mode == TutorialMap.DRAW, "a real press jumps the highlight");
        check(m.press(172, false) == TutorialMap.PICKED && m.mode == TutorialMap.CARD && m.title().equals("GUIDE") && m.press(172, false) == TutorialMap.NOTHING,
                "a button that is not drawn gets its own card, once");

        section("2.41 the app buttons are learned by pressing them");
        m.back();
        m.press(166, false);
        while (!m.current().id.startsWith("app") && m.move(0, 1) == TutorialMap.MOVED && m.bar == 0) { }
        check(m.current().id.startsWith("app"), "the D-pad reaches the app buttons");
        String app = m.current().id;
        m.ok();
        check(m.mode == TutorialMap.WAIT, "an app button with no known code asks for a press");
        m.press(289, false);
        m.press(289, false);
        check(m.mode == TutorialMap.CARD && m.id.equals(app) && m.key == 289, "the press names it for this session, seen twice or not");
        m.back();
        m.press(166, false);
        check(m.press(289, false) == TutorialMap.MOVED && m.current().id.equals(app), "and jumps to it afterwards");

        section("2.41 SKIP, DONE and the last card");
        m = new TutorialMap(f);
        for (int i = 0; i < 40 && m.bar == 0; i++) m.move(1, 0);
        check(m.bar == 1 && m.ok() == TutorialMap.NEXT_LESSON, "right from the drawing reaches SKIP");
        check(m.move(1, 0) == TutorialMap.MOVED && m.bar == 2 && m.ok() == TutorialMap.PICKED && m.mode == TutorialMap.DONE_CARD, "DONE shows the last card");
        check(m.ok() == TutorialMap.NEXT_LESSON && (TutorialMap.FINAL_1 + " " + TutorialMap.FINAL_2).equals("YOU CAN CHANGE THESE LATER IN SETUP → CONTROLS."), "with the agreed words");
        m.restart();
        m.ok();
        for (int i = 0; i < 40; i++) m.move(0, 1);
        check(m.bar == 1, "down from the card reaches SKIP too");

        f = new Fake();
        f.menuKey = RemoteCcKey.SETTINGS;
        m = new TutorialMap(f);
        m.press(176, false);
        m.ok();
        check(m.pressText(true).contains("CONTROL CENTER"), "the remote menu key's hold shows as the preset");
    }

    private static void locks() {
        section("2.41 the warnings are not skipped");
        Fake f = new Fake();
        TutorialMap m = new TutorialMap(f);
        for (int code : new int[]{26, 3, 24, 164, 231, 19, 23, 4}) {
            check(!TutorialMap.lockedReason(code, 0).isEmpty(), "key " + code + " is locked without the advanced unlock");
        }
        check(TutorialMap.lockedReason(178, 0).isEmpty() && TutorialMap.lockedReason(176, 0).isEmpty(), "spare buttons are open");
        check(TutorialMap.lockedReason(24, RemapGate.F_ADVANCED).isEmpty() && !TutorialMap.lockedReason(3, RemapGate.F_ADVANCED).isEmpty()
                && TutorialMap.lockedReason(3, RemapGate.F_ADVANCED | RemapGate.F_HOME).isEmpty(), "advanced unlocks them, Home needs its own");
        check(!TutorialMap.lockedReason(26, RemapGate.F_ADVANCED | RemapGate.F_HOME).isEmpty(), "power never opens");
        m.press(24, false);
        m.ok();
        check(m.rows.size() == 1 && m.rows.get(0).kind == TutorialMap.R_BACK && f.prefs.isEmpty(), "a locked card only goes back");
        m.ok();
        check(m.mode == TutorialMap.DRAW, "back to the drawing");
    }

    private static void pad() {
        section("2.41 the gamepad step saves combos");
        Fake f = new Fake();
        TutorialMap m = new TutorialMap(f);
        check(!m.hasPad(), "no pad, no pad drawing");
        m.setPad(TutorialMap.padButtons(PadTest.PLAYSTATION, PadTest.PLAYSTATION, 0));
        check(m.press(102, true) == TutorialMap.MOVED && m.pad && m.current().id.equals("pad:l1"), "a pad press jumps on the pad drawing");
        m.press(99, true);
        m.ok();
        check(m.title().startsWith("HOLD L2, THEN PRESS ") && m.comboText().equals("NOT MAPPED"), "hold L2 by default");
        choose(m, TutorialMap.R_ACTION, RemapAction.DECK_PS);
        check(f.combos.size() == 1 && f.combos.find(104, 99).action == RemapAction.DECK_PS && f.prefs.isEmpty(), "saved as a normal combo");
        choose(m, TutorialMap.R_OTHER, 0);
        boolean only = true;
        for (TutorialMap.Row r : m.rows) only &= r.action != RemapAction.DEFAULT && r.action != RemapAction.NOTHING && !RemapAction.deckKey(r.action);
        check(only, "the combo list has only what a combo can do");
        m.back();
        choose(m, TutorialMap.R_RESET, 0);
        check(f.combos.size() == 0, "REMOVE THIS COMBO removes it");
        m.back();
        m.press(104, true);
        m.ok();
        check(m.title().startsWith("HOLD R2, THEN PRESS L2"), "L2 itself is held with R2");
        for (int i = 0; i < ComboTable.MAX; i++) {
            ComboTable.Combo c = new ComboTable.Combo(166 + 0, 200 + 72 + i);
            c.action = RemapAction.HOME;
            f.combos = f.combos.with(c);
        }
        if (f.combos.size() == ComboTable.MAX) {
            check(choose(m, TutorialMap.R_ACTION, TutorialRecs.recommend("pad:l2", 104, false, true, true)[0]) == TutorialMap.REFUSED && m.note.contains("FULL"), "a full list says so");
        }
        m.show(false);
        check(!m.pad && m.current().id.equals("input"), "back to the remote keeps its highlight");
    }

    private static void voice() throws Exception {
        section("2.41 no word for the mic in the voice UI");
        check(VoiceHint.retryKeys(84, "OK").startsWith("HOLD " + VoiceHint.ICON + " TO TRY AGAIN") && VoiceHint.reviewKeys(84, "OK").contains(VoiceHint.ICON + " AGAIN REDOES"), "the icon stands in the key lines");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        Pattern lit = Pattern.compile("\"(?:[^\"\\\\]|\\\\.)*\"");
        Pattern word = Pattern.compile("\\bmic\\b", Pattern.CASE_INSENSITIVE);
        StringBuilder bad = new StringBuilder();
        for (File j : new File(dir).listFiles()) {
            if (!j.getName().endsWith(".java")) continue;
            if (j.getName().equals("SmartMatch.java")) continue;   // 2.42: words looked for in file names, never shown
            for (String s : read(j).split("\n")) {
                String t = s.trim();
                if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) continue;
                if (t.contains("new Item(\"mic\"")) t = t.replace("new Item(\"mic\"", "");   // an id, never shown
                Matcher m = lit.matcher(t);
                while (m.find()) if (!m.group().equals("\"NO MIC FOUND\"") && word.matcher(m.group()).find()) bad.append(' ').append(j.getName()).append(':').append(m.group());
            }
        }
        check(bad.length() == 0, "no string says MIC:" + bad);
    }

    private static void wiring() throws Exception {
        section("2.41 wiring");
        check(TutorialModel.indexOf("map") == TutorialModel.indexOf("remap") + 1 && TutorialModel.byId("map").title.equals(TutorialMap.TITLE), "the step follows REMAPPING BUTTONS");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        String ps = read(new File(dir, "PsService.java")), tv = read(new File(dir, "TutorialView.java")), home = read(new File(dir, "HomeActivity.java"));
        check(ps.contains("TutorialView.mapping") && tv.contains("mapping = null") && tv.contains("void pause()"), "the overlay service only reports while the drawing is up");
        check(home.contains("tutorialStore()") && home.contains("saveRemap(key, r)") && home.contains("ComboTable.PREF, t.save()"), "it saves through the same stores as Setup");
    }
}
