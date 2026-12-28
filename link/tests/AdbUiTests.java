package com.nokoding.visorlink;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** JVM tests for the pure parts of the ADB TERMINAL screen: scrollback, history, input checks, SETUP lists. */
public final class AdbUiTests {
    private static int pass;
    private static int fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static void trouble() {
        AdbTrouble t = AdbTrouble.from(new java.net.SocketTimeoutException("Read timed out"), false);
        check("A-QUIET".equals(t.code), "Android's read timeout is not a wrong port: " + t.line());
        check("A-CPORT".equals(AdbTrouble.from(new java.net.ConnectException("refused"), false).code), "nothing listens");
        check("A-PPORT".equals(AdbTrouble.from(new java.net.SocketTimeoutException("failed to connect"), true).code), "no pairing port");
        check("A-CTLS".equals(AdbTrouble.from(new javax.net.ssl.SSLException("x"), false).code), "unknown phone");
        AdbTrouble lab = AdbTrouble.tap(new OneTap.Outcome(OneTap.NEEDS_LAB, "VISOR HAS NO ADB CONNECTION"));
        check("A-LAB".equals(lab.code) && lab.words.contains("PAIR WITH CODE"), "no ADB on Visor points at the code: " + lab.line());
        for (int r = OneTap.ASK_FIRST; r <= OneTap.CANCELLED; r++) {
            AdbTrouble o = AdbTrouble.tap(new OneTap.Outcome(r, "WORDS"));
            check(o.code.startsWith("A-") && o.words.contains("TAP "), "result " + r + " has a code and a next tap: " + o.line());
        }
    }

    private static void section(String s) { System.out.println("[" + s + "]"); }

    public static void main(String[] args) throws Exception {
        buffer();
        history();
        input();
        overlayMerge();
        lists();
        runner();
        trouble();
        System.out.println(pass + " passed, " + fail + " failed (adb screen tests)");
        if (fail > 0) System.exit(1);
    }

    private static byte[] b(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    private static void feed(TerminalBuffer t, String s) { byte[] x = b(s); t.appendBytes(x, 0, x.length); }

    private static void buffer() {
        section("terminal buffer");
        TerminalBuffer t = new TerminalBuffer(5000);
        feed(t, "hello\r\nworld\r\n");
        check("hello\nworld\n".equals(t.text()), "CR LF becomes LF");
        t.clear();
        feed(t, "\u001b[31mred\u001b[0m text\n");
        check("red text\n".equals(t.text()), "colour codes are dropped: " + t.text());
        t.clear();
        feed(t, "a\u001b[3");
        feed(t, "1mb\n");
        check("ab\n".equals(t.text()), "a colour code split across two chunks");
        t.clear();
        feed(t, "\u001b]0;title\u0007after\n");
        check("after\n".equals(t.text()), "a window title sequence is dropped");
        t.clear();
        byte[] euro = b("€\n");
        t.appendBytes(euro, 0, 2);
        check(t.text().isEmpty(), "half a character waits");
        t.appendBytes(euro, 2, euro.length - 2);
        check("€\n".equals(t.text()), "a character split across two chunks is joined");
        t.clear();
        feed(t, "10%\r20%\r30%\n");
        check("10%\n20%\n30%\n".equals(t.text()), "a progress line redrawn with CR starts new lines: " + t.text().replace("\n", "|"));
        t.clear();
        feed(t, "a\u0000b\u0007c\u007fd\te\n");
        check("abcd\te\n".equals(t.text()), "control characters are dropped, a tab stays");
        t.clear();
        t.appendLine("$ ls");
        feed(t, "file1");
        t.appendLine("[done]");
        check("$ ls\nfile1\n[done]\n".equals(t.text()), "our own lines start on a new line");
        t.appendLine("with\r\nCR");
        check(t.text().endsWith("with\nCR\n"), "CR in our own lines is dropped");
        TerminalBuffer small = new TerminalBuffer(1000);
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 400; i++) many.append("line ").append(i).append('\n');
        feed(small, many.toString());
        String s = small.text();
        check(s.length() <= 1000 && s.endsWith("line 399\n") && !s.contains("line 0\n") && s.startsWith("line "), "old lines are dropped past the limit, whole lines only: " + s.length());
        check(TerminalBuffer.incompleteTail(b("abc")) == 0 && TerminalBuffer.incompleteTail(new byte[] {'a', (byte) 0xe2}) == 1 && TerminalBuffer.incompleteTail(new byte[] {(byte) 0xe2, (byte) 0x82}) == 2, "incomplete tail sizes");
        feed(t, "bad ÿþ bytes\n");
        check(t.text().endsWith("bytes\n"), "invalid bytes never throw");
    }

    private static void history() {
        section("command history");
        CommandHistory h = new CommandHistory(3);
        check(h.previous() == null && h.next() == null, "empty history gives null");
        h.add("ls");
        h.add("  pm list packages  ");
        h.add("pm list packages");
        h.add("");
        h.add(null);
        h.add("a\nb");
        check(h.size() == 2 && "pm list packages".equals(h.items().get(1)), "trimmed, no empty, no repeat of the last, no line breaks");
        check("pm list packages".equals(h.previous()) && "ls".equals(h.previous()) && "ls".equals(h.previous()), "up walks back and stays at the oldest");
        check("pm list packages".equals(h.next()) && "".equals(h.next()) && "".equals(h.next()), "down walks forward to an empty line");
        h.add("id");
        h.add("date");
        check(h.size() == 3 && "ls".equals(h.items().get(0)) == false && "pm list packages".equals(h.items().get(0)), "the oldest is dropped past the limit");
        check("date".equals(h.previous()), "adding resets the cursor to the newest");
        CommandHistory back = CommandHistory.parse(h.serialize(), 3);
        check(back.items().equals(h.items()), "serialize and parse");
        check(CommandHistory.parse(null, 3).size() == 0 && CommandHistory.parse("", 3).size() == 0, "parse nothing");
        h.clear();
        check(h.size() == 0 && h.previous() == null, "clear");
    }

    private static void input() {
        section("input checks");
        check(AdbInput.checkHost("192.168.1.50") == null && AdbInput.checkHost("onn-tv.local") == null, "home hosts are fine");
        check(AdbInput.checkHost("8.8.8.8") != null && AdbInput.checkHost("example.com") != null && AdbInput.checkHost("") != null && AdbInput.checkHost(null) != null, "public hosts and empty are refused");
        check(AdbInput.checkHost("192.168.1.50:37425") == null, "host:port typed in the host box is accepted as the host");
        check(AdbInput.checkPort("37425") == null && AdbInput.checkPort("0") != null && AdbInput.checkPort("70000") != null && AdbInput.checkPort("abc") != null && AdbInput.checkPort("") != null, "ports");
        check(AdbInput.checkCode("123456") == null && AdbInput.checkCode("12345") != null && AdbInput.checkCode("12345a") != null, "codes");
        check(AdbInput.checkCommand("pm list packages") == null, "a command");
        check(AdbInput.checkCommand("") != null && AdbInput.checkCommand("   ") != null && AdbInput.checkCommand(null) != null, "empty command");
        check(AdbInput.checkCommand("a\nb") != null && AdbInput.checkCommand("a\u0000b") != null, "one line, no NUL");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 1001; i++) big.append('a');
        check(AdbInput.checkCommand(big.toString()) != null, "too long");
        check("visorlink@SM-A156U".equals(AdbInput.keyName("SM-A156U")) && "visorlink@Pixel_8_Pro".equals(AdbInput.keyName("Pixel 8 Pro")) && "visorlink@phone".equals(AdbInput.keyName("")) && AdbInput.keyName(null).equals("visorlink@phone"), "key name");
        check(AdbInput.keyName("x y\nz;rm").indexOf(' ') < 0 && AdbInput.keyName("x y\nz;rm").indexOf('\n') < 0, "no spaces or line breaks in the key name");
        StringBuilder longModel = new StringBuilder();
        for (int i = 0; i < 100; i++) longModel.append('m');
        check(AdbInput.keyName(longModel.toString()).length() <= 40, "key name is cut");
    }

    private static void overlayMerge() {
        section("overlay merge (same logic as enable-ps-overlay.sh)");
        String deck = OverlayMerge.SERVICE;
        check("com.nokoding.deck/com.nokoding.deck.PsService".equals(deck), "service name");
        check("".equals(OverlayMerge.clean("null")) && "".equals(OverlayMerge.clean(null)) && "".equals(OverlayMerge.clean("  ")), "null and blanks");
        check("a/b:c/d".equals(OverlayMerge.clean(" a/b : c/d :: a/b :null\n")), "spaces, blanks, repeats and null dropped, order kept");
        check(deck.equals(OverlayMerge.withDeck("")) && deck.equals(OverlayMerge.withDeck("null")), "empty list gets only Visor");
        check(("x/y:" + deck).equals(OverlayMerge.withDeck("x/y")), "Visor is added at the end and the other service stays");
        check(("x/y:" + deck).equals(OverlayMerge.withDeck("x/y:" + deck)), "already listed: nothing changes");
        check(OverlayMerge.hasDeck("x/y:com.nokoding.deck/.PsService") && !OverlayMerge.hasDeck("x/y") && !OverlayMerge.hasDeck("com.nokoding.deck/com.nokoding.deck.Other"), "the short name counts, other Visor classes do not");
        check("x/y:z/w".equals(OverlayMerge.withoutDeck("x/y:" + deck + ":z/w")) && "".equals(OverlayMerge.withoutDeck(deck)), "removing Visor keeps the others");
        check(OverlayMerge.safe("a.b/c.D:e_f$g-h") && !OverlayMerge.safe("a b") && !OverlayMerge.safe("a'b") && !OverlayMerge.safe("a;b") && !OverlayMerge.safe("a$(b)") && !OverlayMerge.safe(null), "safe characters only");
        check(("settings put secure enabled_accessibility_services '" + deck + "'").equals(OverlayMerge.putCommand(deck)), "the write line");
    }

    // These strings are copied from deck/tools/setup-all.sh (groups access, overlay, display, saver, home, notify)
    // and docs/adb-commands.md. If a command changes there, change it here and in SetupLists.
    private static final String[] EXPECTED = {
        "appops set com.nokoding.deck GET_USAGE_STATS allow",
        "appops get com.nokoding.deck GET_USAGE_STATS",
        "appops set com.nokoding.deck ACCESS_RESTRICTED_SETTINGS allow",
        "pm grant com.nokoding.deck android.permission.WRITE_SECURE_SETTINGS",
        "settings put secure screensaver_components com.nokoding.deck/com.nokoding.deck.DeckDream",
        "settings put secure screensaver_enabled 1",
        "settings put secure screensaver_activate_on_sleep 1",
        "cmd role add-role-holder --user 0 android.app.role.HOME com.nokoding.deck",
        "cmd package set-home-activity com.nokoding.deck/.HomeActivity",
        "cmd role get-role-holders android.app.role.HOME",
        "cmd notification allow_listener com.nokoding.deck/com.nokoding.deck.DeckNoteService",
        "appops set com.nokoding.deck TURN_SCREEN_ON allow",
    };

    private static void lists() {
        section("setup lists");
        check(Arrays.asList(EXPECTED).equals(SetupLists.literalCommands()), "the saved commands are exactly the ones in setup-all.sh: " + SetupLists.literalCommands());
        check(SetupLists.ALL.size() == 6, "six buttons, one per setup-all group");
        List<String> ids = new ArrayList<>();
        for (SetupLists.SetupList l : SetupLists.ALL) {
            ids.add(l.id);
            check(!l.title.isEmpty() && !l.help.isEmpty() && !l.steps.isEmpty(), "list " + l.id + " has a title, help and steps");
            check(!l.help.contains("\u2014") && !l.title.contains("\u2014"), "no em dash in " + l.id);
        }
        check(Arrays.asList("access", "overlay", "display", "saver", "home", "notify").equals(ids), "same order as setup-all.sh");
        boolean googleLauncher = false;
        for (String c : SetupLists.literalCommands()) if (c.contains("launcherx") || c.contains("disable-user")) googleLauncher = true;
        check(!googleLauncher, "no list turns Google TV's launcher off");
        for (SetupLists.SetupList l : SetupLists.ALL) {
            for (SetupLists.Step s : l.steps) {
                if (s.command == null) continue;
                check(!s.command.contains("\n") && !s.command.contains(";") && !s.command.contains("|") && !s.command.contains("&"), "plain command, no shell tricks: " + s.command);
            }
        }
        for (SetupLists.Step s : SetupLists.CHECK.steps) {
            check(s.command.startsWith("settings get ") || s.command.startsWith("appops get ") || s.command.startsWith("pm path ") || s.command.startsWith("cmd role get-role-holders"), "the check list only reads: " + s.command);
        }
    }

    // ---- a fake TV shell

    private static final class FakeTv implements SetupRunner.Shell {
        String services = "null";
        String a11yOn = "0";
        final List<String> seen = new ArrayList<>();
        boolean refusePut;     // ignores the settings put, like a TV that blocks it
        boolean failAppops;
        boolean breakAfter = false;
        int calls;

        @Override public String exec(String wrapped) throws IOException {
            calls++;
            if (breakAfter && calls > 2) throw new IOException("THE TV CLOSED THE CONNECTION");
            String c = wrapped;
            int i = c.lastIndexOf("; echo __VLEXIT__$?");
            if (i < 0) return "no marker";
            c = c.substring(0, i);
            seen.add(c);
            int code = 0;
            String out = "";
            if (c.equals("settings get secure enabled_accessibility_services")) out = services + "\r\n";
            else if (c.startsWith("settings put secure enabled_accessibility_services '")) {
                if (!refusePut) services = c.substring(c.indexOf('\'') + 1, c.lastIndexOf('\''));
            } else if (c.equals("settings put secure accessibility_enabled 1")) a11yOn = "1";
            else if (c.startsWith("appops ") && failAppops) { out = "Error: no such package\r\n"; code = 255; }
            else if (c.startsWith("appops get")) out = "GET_USAGE_STATS: allow\r\n";
            return out + "__VLEXIT__" + code + "\r\n";
        }
    }

    private static final class Lines implements SetupRunner.Log {
        final List<String> all = new ArrayList<>();
        @Override public void line(String s) { all.add(s); }
        String joined() { return String.join("\n", all); }
    }

    private static void runner() throws Exception {
        section("setup runner against a fake TV");
        check("a; echo __VLEXIT__$?".equals(SetupRunner.wrap("a")), "wrap");
        SetupRunner.Out o = SetupRunner.split("hello\r\nworld\r\n__VLEXIT__3\r\n");
        check("hello\nworld".equals(o.text) && o.code == 3, "split output and code");
        o = SetupRunner.split("no marker here");
        check(o.code == -1 && "no marker here".equals(o.text), "missing marker is code -1");
        check(SetupRunner.split(null).code == -1, "null output");

        FakeTv tv = new FakeTv();
        Lines log = new Lines();
        SetupRunner.Result r = SetupRunner.run(SetupLists.ACCESS, tv, log);
        check(r.ok() && tv.seen.size() == 2 && tv.seen.get(0).equals(EXPECTED[0]), "usage access list runs both commands");
        check(log.all.get(0).equals("== USAGE ACCESS") && log.all.get(1).equals("+ " + EXPECTED[0]), "every command is shown before it runs");
        check(log.joined().contains("GET_USAGE_STATS: allow"), "its output is shown");

        tv = new FakeTv();
        tv.services = "com.other/.Remote:com.talk/.Back";
        log = new Lines();
        r = SetupRunner.run(SetupLists.OVERLAY, tv, log);
        check(r.ok(), "overlay list works: " + log.joined());
        check(("com.other/.Remote:com.talk/.Back:" + OverlayMerge.SERVICE).equals(tv.services), "the other services are kept and Visor is added");
        check("1".equals(tv.a11yOn), "accessibility is switched on");
        tv = new FakeTv();
        tv.services = "null";
        r = SetupRunner.run(SetupLists.OVERLAY, tv, new Lines());
        check(r.ok() && OverlayMerge.SERVICE.equals(tv.services), "an empty list becomes just Visor");
        tv = new FakeTv();
        tv.services = "x/y:" + OverlayMerge.SERVICE;
        log = new Lines();
        r = SetupRunner.run(SetupLists.OVERLAY, tv, log);
        boolean wrote = false;
        for (String s : tv.seen) if (s.startsWith("settings put secure enabled_accessibility_services")) wrote = true;
        check(r.ok() && !wrote && log.joined().contains("already listed"), "already listed: no write");
        tv = new FakeTv();
        tv.services = "x/y";
        tv.refusePut = true;
        log = new Lines();
        r = SetupRunner.run(SetupLists.OVERLAY, tv, log);
        check(!r.ok() && r.failed.size() == 1 && log.joined().contains("did not keep the new list"), "a TV that ignores the write is reported");
        tv = new FakeTv();
        tv.services = "x y/z";
        log = new Lines();
        r = SetupRunner.run(SetupLists.OVERLAY, tv, log);
        // "x y/z" is cleaned to "xy/z", which is safe, so it is written as such
        check(r.ok(), "spaces are cleaned like the script does");
        tv = new FakeTv();
        tv.services = "x/y;rm";
        log = new Lines();
        r = SetupRunner.run(SetupLists.OVERLAY, tv, log);
        boolean put = false;
        for (String s : tv.seen) if (s.startsWith("settings put secure enabled_accessibility_services")) put = true;
        check(!r.ok() && !put && log.joined().contains("unexpected characters"), "unsafe characters in the list are never written");

        tv = new FakeTv();
        tv.failAppops = true;
        log = new Lines();
        r = SetupRunner.run(SetupLists.NOTIFY, tv, log);
        check(!r.ok() && r.failed.size() == 1 && tv.seen.size() == 2, "a failing step is reported and the next one still runs");
        check(log.joined().contains("exit 255"), "the exit code is shown");
        tv = new FakeTv();
        tv.failAppops = true;
        r = SetupRunner.run(SetupLists.OVERLAY, tv, new Lines());
        check(r.ok(), "the harmless restricted settings step may fail");

        tv = new FakeTv();
        log = new Lines();
        r = SetupRunner.runAll(SetupLists.ALL, tv, log);
        check(r.ok() && log.all.get(log.all.size() - 1).equals("done."), "RUN ALL runs every list");
        int seenCommands = 0;
        for (String s : tv.seen) if (s.startsWith("appops") || s.startsWith("pm ") || s.startsWith("cmd ") || s.startsWith("settings put secure screensaver")) seenCommands++;
        check(seenCommands >= 12, "all the plain commands ran: " + seenCommands);

        tv = new FakeTv();
        tv.breakAfter = true;
        boolean threw = false;
        try { SetupRunner.runAll(SetupLists.ALL, tv, new Lines()); } catch (IOException e) { threw = true; }
        check(threw, "a broken connection stops the run with an IOException");
    }
}
