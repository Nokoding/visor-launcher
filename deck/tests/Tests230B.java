package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

/**
 * 2.30 the pure parts around the client: the own address rule, the shell guard, the user's setup list and its run
 * (against a fake shell), the START PAIRING tail (against a fake clock and a fake lab), the client with a fake adbd on
 * 127.0.0.1, the bridge checks and the shell wrapper.
 */
final class Tests230B {
    private Tests230B() {}

    static void run() throws Exception {
        selfRule();
        guard();
        presets();
        setupList();
        setupRun();
        tail();
        shellWrap();
        client();
        bridges();
    }

    // ------------------------------------------------------------------ own address

    static void selfRule() {
        section("2.30 the client only talks to this TV");
        List<String> own = Arrays.asList("192.168.1.23", "10.0.0.7");
        check(AdbSelf.isOwn("192.168.1.23", own) && AdbSelf.isOwn(" 10.0.0.7 ", own), "an address the TV has is allowed");
        check(AdbSelf.isOwn("127.0.0.1", own) && AdbSelf.isOwn("127.0.0.1", null) && AdbSelf.isOwn("127.1.2.3", new ArrayList<String>()), "loopback is allowed, even with no list");
        check(!AdbSelf.isOwn("192.168.1.24", own) && !AdbSelf.isOwn("8.8.8.8", own) && !AdbSelf.isOwn("192.168.1.2", own), "another address is refused, a prefix does not match");
        check(!AdbSelf.isOwn(null, own) && !AdbSelf.isOwn("", own) && !AdbSelf.isOwn("  ", own) && !AdbSelf.isOwn("192.168.1.23", null), "no address, and no list, is refused");
        check(!AdbSelf.isOwn("example.com", own) && !AdbSelf.isOwn("192.168.1.23.evil.com", own) && !AdbSelf.isOwn("0.0.0.0", own), "names and look alikes are refused");
        check(AdbSelf.refusal("192.168.1.23", own) == null, "no refusal for an own address");
        String r = AdbSelf.refusal("8.8.8.8", own);
        check(r != null && r.contains("8.8.8.8") && r.contains("OWN"), "the refusal names the address: " + r);
        check(AdbSelf.refusal("1.2.3.4.5.6.7.8.9.10.11.12.13.14.15.16.17.18.19.20", own).length() < 120, "a long text is clipped");
        check(AdbSelf.candidates("192.168.1.23", own).equals(Arrays.asList("192.168.1.23", "127.0.0.1")), "the own address first, loopback second");
        check(AdbSelf.candidates("127.0.0.1", own).equals(Arrays.asList("127.0.0.1")), "loopback alone is tried once");
        check(AdbSelf.candidates("8.8.8.8", own).isEmpty(), "a stranger has no candidates");
    }

    // ------------------------------------------------------------------ guard

    private static boolean refused(String cmd) { return AdbShellGuard.check(cmd) != null; }

    static void guard() {
        section("2.30 the shell guard");
        String[] fine = {"id", "getprop ro.product.model", "pm path com.nokoding.deck", "pm list packages", "appops get com.nokoding.deck GET_USAGE_STATS",
            "settings get secure enabled_accessibility_services", "settings put secure screensaver_enabled 1", "settings put system screen_off_timeout 600000",
            "settings get global window_animation_scale", "settings put global window_animation_scale 0.5", "settings --user 0 put global animator_duration_scale 0",
            "pm uninstall com.nokoding.deck", "pm clear com.nokoding.deck", "pm grant com.nokoding.deck android.permission.WRITE_SECURE_SETTINGS",
            "dumpsys package com.nokoding.deck | grep WRITE_SECURE_SETTINGS", "ls /sdcard", "cat /proc/meminfo", "am force-stop com.example.app", "echo rm is a word",
            "pm list packages | grep rmx", "dumpsys deviceidle whitelist +com.nokoding.deck", "am set-standby-bucket com.nokoding.deck active", "wm size"};
        String slipped = "";
        for (String c : fine) if (refused(c)) slipped += " [" + c + "]";
        check(slipped.isEmpty(), "ordinary commands pass:" + slipped);
        check(AdbShellGuard.check("") == null && AdbShellGuard.check(null) == null, "an empty line is not the guard's business");

        String[] never = {"rm /sdcard/x", "rm -rf /sdcard", "/system/bin/rm -r /data/local/tmp", "RM x", "rmdir /sdcard/a", "unlink /sdcard/a", "reboot", "reboot recovery", "/system/bin/reboot",
            "svc power reboot", "svc power shutdown", "setprop sys.powerctl reboot", "su", "su -c id", "su 0 id", "id; rm /sdcard/x", "id && reboot", "id || su", "ls | rm -f x",
            "FOO=1 rm x", "sh -c 'rm x'", "bash -c reboot", "eval rm x", "exec rm x", "xargs rm", "busybox rm x", "toybox rm x", "nohup rm x", "echo $(rm x)", "echo `reboot`",
            "ls\nrm x", "id & rm x", "(rm x)", "{ rm x; }", "env rm x", "sudo id", "timeout 5 rm x", "shutdown"};
        String missed = "";
        for (String c : never) if (!refused(c)) missed += " [" + c.replace("\n", "\\n") + "]";
        check(missed.isEmpty(), "rm, reboot, su and the wrappers are refused:" + missed);

        String[] packages = {"pm uninstall com.example.app", "pm uninstall -k --user 0 com.google.android.tvlauncher", "pm uninstall --user 0 com.example.app", "pm clear com.example.app",
            "pm clear --user 0 com.android.settings", "cmd package uninstall com.example.app", "cmd package clear com.example.app", "pm uninstall", "pm uninstall -k", "pm clear",
            "pm uninstall com.nokoding.deckx", "pm uninstall com.nokoding.deck.evil", "pm uninstall com.example.app com.nokoding.deck", "pm uninstall /system/bin/pm"};
        missed = "";
        for (String c : packages) if (!refused(c)) missed += " [" + c + "]";
        check(missed.isEmpty(), "pm uninstall and pm clear of other packages are refused:" + missed);
        check(!refused("pm uninstall com.nokoding.deck") && !refused("pm clear com.nokoding.deck") && !refused("cmd package clear com.nokoding.deck"), "Visor's own package is the one exception");
        check(refused("pm uninstall com.example.app; pm uninstall com.nokoding.deck"), "a second command does not rescue the first");

        String[] globals = {"settings put global adb_enabled 0", "settings put global development_settings_enabled 0", "settings put global airplane_mode_on 1", "settings --user 0 put global device_name x",
            "settings delete global adb_enabled", "settings put global", "settings put global stay_on_while_plugged_in", "SETTINGS put GLOBAL x 1", "settings put global window_animation_scale_x 1"};
        missed = "";
        for (String c : globals) if (!refused(c)) missed += " [" + c + "]";
        check(missed.isEmpty(), "settings put or delete in global outside the allow list is refused:" + missed);
        check(!refused("settings put global transition_animation_scale 0") && !refused("settings get global adb_enabled") && !refused("settings list global") && !refused("settings put secure x 1"), "the allowed keys, reads and other tables pass");
        String m = AdbShellGuard.check("rm /sdcard/x");
        check(m != null && m.startsWith("REFUSED.") && m.contains("rm") && m.indexOf((char) 0x2014) < 0 && m.indexOf((char) 0x2013) < 0, "the message is plain: " + m);
        m = AdbShellGuard.check("settings put global adb_enabled 0");
        check(m != null && m.contains("window_animation_scale"), "the global message lists the allowed keys: " + m);
        check(AdbShellGuard.GLOBAL_ALLOWED.length == 3, "three global keys are allowed");
        // the lines of the setup list, and the lab presets, all pass
        String bad = "";
        for (AdbSetupList.Item it : AdbSetupList.ITEMS) {
            if (refused(it.command)) bad += " [" + it.command + "]";
            if (it.check != null && refused(it.check)) bad += " [" + it.check + "]";
        }
        check(bad.isEmpty(), "every line of the setup list passes the guard:" + bad);
        // the guard in the bridge
        final List<String> reached = new ArrayList<>();
        AdbBridge fake = new AdbBridge() {
            @Override public boolean available() { return true; }
            @Override public String name() { return "FAKE"; }
            @Override public AdbResult pair(String host, int port, String code) { return AdbResult.ok("p"); }
            @Override public AdbResult connect(String host, int port) { return AdbResult.ok("c"); }
            @Override public AdbResult shell(String cmd) { reached.add(cmd); return AdbResult.ok("ran " + cmd); }
        };
        AdbBridge before = AdbBridges.get();
        try {
            AdbBridges.install(fake);
            AdbResult r1 = AdbBridges.shell("rm /sdcard/x"), r2 = AdbBridges.shell("id"), r3 = AdbBridges.shell("su");
            check(!r1.isOk() && r1.text.startsWith("REFUSED.") && !r3.isOk() && r2.isOk() && reached.equals(Arrays.asList("id")), "AdbBridges.shell refuses before the client sees a line: " + reached);
            check(AdbBridges.forget().needsClient() && AdbBridges.disconnect().needsClient() && !fake.connected() && fake.where().isEmpty() && !fake.hasKey() && fake.savedConnection().isEmpty(), "a bridge without the 2.30 methods answers the defaults");
        } finally {
            AdbBridges.install(before);
        }
        check(new AdbBridgeStub().forget().needsClient() && !new AdbBridgeStub().connected(), "the stub answers NEEDS ADB CLIENT for the new methods");
    }

    static void presets() {
        section("2.30 the shell box presets");
        check(AdbShellPresets.NAMES.length == AdbShellPresets.COMMANDS.length && AdbShellPresets.size() >= 6 && AdbShellPresets.size() <= 12, "a few presets, one name for each");
        boolean ok = true;
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < AdbShellPresets.size(); i++) {
            String n = AdbShellPresets.NAMES[i], c = AdbShellPresets.command(i);
            ok &= n.equals(n.toUpperCase(java.util.Locale.ROOT)) && n.length() <= 24 && seen.add(n) && AdbShellGuard.check(c) == null && AdbArgs.checkShell(c) == null;
            ok &= !c.contains(" put ") && !c.startsWith("pm grant") && !c.contains("set ");
        }
        check(ok, "every preset is a short capital name, a read only line, and passes the guard and the argument checks");
        check(AdbShellPresets.command(-1).equals("id") && AdbShellPresets.command(99).equals("id") && AdbShellPresets.command(0).equals("id"), "a bad index falls back to id");
    }

    // ------------------------------------------------------------------ the list

    static final String[] OWNERS = {
        "pm grant com.nokoding.deck android.permission.WRITE_SECURE_SETTINGS",
        "cmd notification allow_listener com.nokoding.deck/com.nokoding.deck.DeckNoteService",
        "appops set com.nokoding.deck TURN_SCREEN_ON allow",
        "pm grant com.nokoding.deck android.permission.RECORD_AUDIO",
        "pm grant com.nokoding.deck android.permission.BLUETOOTH_CONNECT",
            "appops set com.nokoding.deck REQUEST_INSTALL_PACKAGES allow",
        "appops set com.nokoding.deck GET_USAGE_STATS allow",
        "appops set com.nokoding.deck ACCESS_RESTRICTED_SETTINGS allow",
        "dumpsys deviceidle whitelist +com.nokoding.deck",
        "cmd appops set com.nokoding.deck RUN_ANY_IN_BACKGROUND allow",
        "am set-standby-bucket com.nokoding.deck active"};

    static void setupList() {
        section("2.30 SETUP MYSELF: the list");
        check(Arrays.equals(AdbSetupList.commands(), OWNERS), "the eleven setter lines are the user's list, in order");
        check(AdbSetupList.size() == 11, "eleven items");
        boolean allCheck = true, noDanger = true;
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (AdbSetupList.Item it : AdbSetupList.ITEMS) {
            allCheck &= it.check != null && it.match != null;
            noDanger &= !it.danger;
            ids.add(it.id);
        }
        check(allCheck && noDanger && ids.size() == 11, "every item has a read command and a matcher, none is dangerous, the ids differ");
        for (String c : OWNERS) check(AdbSetupList.allows(c), "allowed: " + c);
        check(AdbSetupList.allows("dumpsys package com.nokoding.deck | grep WRITE_SECURE_SETTINGS") && AdbSetupList.allows("appops get com.nokoding.deck GET_USAGE_STATS") && AdbSetupList.allows("am get-standby-bucket com.nokoding.deck"), "the read commands are allowed");
        String other = "";
        for (String c : new String[] {"id", "rm -rf /", "pm grant com.nokoding.deck android.permission.WRITE_SECURE_SETTINGS; id", "pm grant com.other android.permission.WRITE_SECURE_SETTINGS", "settings put global adb_enabled 0",
            "appops set com.nokoding.deck GET_USAGE_STATS deny", "pm grant com.nokoding.deck android.permission.WRITE_SECURE_SETTINGS ", "", null}) {
            if (AdbSetupList.allows(c)) other += " [" + c + "]";
        }
        check(other.isEmpty(), "nothing outside the list is allowed:" + other);
        // the matchers
        AdbSetupList.Item[] it = AdbSetupList.ITEMS;
        check(it[0].match.ok("      android.permission.WRITE_SECURE_SETTINGS: granted=true, flags=[ ]") && !it[0].match.ok("android.permission.WRITE_SECURE_SETTINGS") && !it[0].match.ok("") && !it[0].match.ok("WRITE_SECURE_SETTINGS: granted=false"), "the permission matcher wants granted=true");
        check(it[1].match.ok("com.google.x/.Y:com.nokoding.deck/com.nokoding.deck.DeckNoteService") && !it[1].match.ok("com.google.x/.Y") && !it[1].match.ok("null"), "the listener matcher wants Visor's component");
        check(it[2].match.ok("TURN_SCREEN_ON: allow") && !it[2].match.ok("TURN_SCREEN_ON: ignore") && !it[2].match.ok("TURN_SCREEN_ON: deny") && !it[2].match.ok("GET_USAGE_STATS: allow"), "an appops matcher wants its own op and allow");
        check(it[4].match.ok("android.permission.BLUETOOTH_CONNECT: granted=true") && !it[4].match.ok("android.permission.BLUETOOTH_CONNECT: granted=false") && it[3].match.ok("android.permission.RECORD_AUDIO: granted=true") && !it[3].match.ok("android.permission.RECORD_AUDIO: granted=false") && it[5].match.ok("REQUEST_INSTALL_PACKAGES: allow") && it[6].match.ok("GET_USAGE_STATS: allow; time=+3s") && it[7].match.ok("ACCESS_RESTRICTED_SETTINGS: allow") && it[9].match.ok("RUN_ANY_IN_BACKGROUND: allow"), "the other appops matchers");
        check(it[8].match.ok("system-excidle,com.android.x,1\nuser,com.nokoding.deck,10161") && !it[8].match.ok("user,com.nokoding.decks,1") && !it[8].match.ok("") && !it[8].match.ok("system,com.other,1"), "the whitelist matcher wants Visor's line");
        check(it[10].match.ok("10") && it[10].match.ok(" 10\n") && it[10].match.ok("ACTIVE") && !it[10].match.ok("40") && !it[10].match.ok("100") && !it[10].match.ok("") && !it[10].match.ok("20"), "the standby matcher wants bucket 10");
    }

    // ------------------------------------------------------------------ the run

    /** A fake TV that keeps the settings in a map and answers the list's lines. Records every line it was sent. */
    static final class FakeTv implements AdbSetupRun.Shell {
        final List<String> sent = new ArrayList<>();
        final java.util.HashSet<String> on = new java.util.HashSet<>();
        String failId;       // setter that exits 1
        String lieId;        // setter that exits 0 but changes nothing
        String breakAt;      // a line that breaks the connection
        boolean noCheckOutput;

        @Override public AdbSetupRun.Out exec(String c) throws IOException {
            sent.add(c);
            if (c.equals(breakAt)) throw new IOException("THE TV STOPPED ANSWERING");
            for (AdbSetupList.Item it : AdbSetupList.ITEMS) {
                if (c.equals(it.command)) {
                    if (it.id.equals(failId)) return new AdbSetupRun.Out("Exception occurred while executing:\nSecurityException: nope", 1);
                    if (!it.id.equals(lieId)) on.add(it.id);
                    return new AdbSetupRun.Out("", 0);
                }
                if (c.equals(it.check)) {
                    if (noCheckOutput) return new AdbSetupRun.Out("", 1);
                    return new AdbSetupRun.Out(on.contains(it.id) ? positive(it) : negative(it), 0);
                }
            }
            return new AdbSetupRun.Out("unknown", 127);
        }

        static String positive(AdbSetupList.Item it) {
            switch (it.id) {
                case "secure": return "android.permission.WRITE_SECURE_SETTINGS: granted=true";
                case "mic": return "android.permission.RECORD_AUDIO: granted=true";
                case "bluetooth": return "android.permission.BLUETOOTH_CONNECT: granted=true";
                case "listener": return "com.nokoding.deck/com.nokoding.deck.DeckNoteService";
                case "idle": return "user,com.nokoding.deck,10161";
                case "bucket": return "10";
                default: return it.check.substring(it.check.lastIndexOf(' ') + 1) + ": allow";
            }
        }

        static String negative(AdbSetupList.Item it) {
            switch (it.id) {
                case "secure": return "android.permission.WRITE_SECURE_SETTINGS";
                case "mic": return "android.permission.RECORD_AUDIO: granted=false";
                case "bluetooth": return "android.permission.BLUETOOTH_CONNECT: granted=false";
                case "listener": return "null";
                case "idle": return "system,com.other,1";
                case "bucket": return "40";
                default: return it.check.substring(it.check.lastIndexOf(' ') + 1) + ": default";
            }
        }
    }

    static void setupRun() {
        section("2.30 SETUP MYSELF: a fresh run");
        AdbSetupRun r = new AdbSetupRun(AdbSetupList.ITEMS);
        check(r.phase() == AdbSetupRun.IDLE && r.summary().equals("NOT RUN YET") && r.lines().size() == 11 && r.next() == null, "before the run: idle, eleven lines, nothing to send");
        FakeTv tv = new FakeTv();
        final List<String> log = new ArrayList<>();
        r.run(tv, false, new AdbSetupRun.Log() { @Override public void line(String t) { log.add(t); } });
        check(r.phase() == AdbSetupRun.FINISHED && r.okCount() == 11 && r.summary().equals("ALL 11 IN PLACE"), "a fresh TV: all eleven set and checked: " + r.summary());
        boolean done = true;
        for (int i = 0; i < 11; i++) done &= r.state(i) == AdbSetupRun.DONE;
        check(done, "every item says SET AND CHECKED: " + r.lines());
        check(tv.sent.size() == 33, "each item sends a read, the setter, a read again: " + tv.sent.size() + " lines");
        boolean order = true;
        for (int i = 0; i < 11; i++) {
            AdbSetupList.Item it = AdbSetupList.ITEMS[i];
            order &= tv.sent.get(3 * i).equals(it.check) && tv.sent.get(3 * i + 1).equals(it.command) && tv.sent.get(3 * i + 2).equals(it.check);
        }
        check(order, "the order is read, set, read for each item, in list order");
        boolean inList = true;
        for (String s : tv.sent) inList &= AdbSetupList.allows(s);
        check(inList, "every line sent is in the list");
        check(log.size() > 40 && log.get(0).startsWith("+ ") && has(log, "  -> exit 0"), "the log shows each line and its answer");
        check(r.lines().get(0).equals("1 SECURE SETTINGS PERMISSION: SET AND CHECKED. READ BACK: android.permission.WRITE_SECURE_SETTINGS: granted=true"), "a line reads well: " + r.lines().get(0));

        section("2.30 SETUP MYSELF: a second run is idempotent");
        tv.sent.clear();
        r.run(tv, false, null);
        boolean already = true;
        for (int i = 0; i < 11; i++) already &= r.state(i) == AdbSetupRun.ALREADY;
        check(already && tv.sent.size() == 11, "everything is already set: eleven reads, no setter sent");
        boolean noSetter = true;
        for (String s : tv.sent) for (String c : OWNERS) noSetter &= !s.equals(c);
        check(noSetter && r.summary().equals("ALL 11 IN PLACE (11 WERE ALREADY SET)"), "no setter was sent: " + r.summary());

        section("2.30 SETUP MYSELF: one setter fails, one lies");
        tv = new FakeTv();
        tv.failId = "usage";
        tv.lieId = "bucket";
        r.run(tv, false, null);
        check(r.state(6) == AdbSetupRun.FAILED && r.note(6).startsWith("EXIT 1: Exception occurred"), "the failing setter says FAILED with its first line: " + r.lines().get(6));
        check(r.state(10) == AdbSetupRun.MISMATCH && r.note(10).startsWith("IT READS: 40"), "a setter that exits 0 but changes nothing says the check did not match: " + r.lines().get(10));
        check(r.state(7) == AdbSetupRun.DONE && r.state(9) == AdbSetupRun.DONE && r.phase() == AdbSetupRun.FINISHED, "the other items still ran");
        check(r.summary().equals("9 OF 11 IN PLACE, 1 CHECK DID NOT MATCH, 1 FAILED"), "the summary counts them: " + r.summary());
        boolean noPost = true;
        int usageAt = -1;
        for (int i = 0; i < tv.sent.size(); i++) if (tv.sent.get(i).equals(AdbSetupList.ITEMS[6].command)) usageAt = i;
        noPost = usageAt >= 0 && !tv.sent.get(usageAt + 1).equals(AdbSetupList.ITEMS[6].check);
        check(noPost, "a failed setter is not read back");

        section("2.30 SETUP MYSELF: no output from the read command");
        tv = new FakeTv();
        tv.noCheckOutput = true;
        r.run(tv, false, null);
        check(r.state(0) == AdbSetupRun.MISMATCH && r.note(0).equals("IT READS: (NOTHING)"), "an empty reading is a mismatch, said plainly: " + r.lines().get(0));

        section("2.30 SETUP MYSELF: the connection breaks");
        tv = new FakeTv();
        tv.breakAt = AdbSetupList.ITEMS[3].command;
        r.run(tv, false, null);
        check(r.phase() == AdbSetupRun.ABORTED && r.state(2) == AdbSetupRun.DONE && r.state(3) == AdbSetupRun.FAILED && r.state(4) == AdbSetupRun.SKIPPED && r.state(10) == AdbSetupRun.SKIPPED, "items before it are done, the broken one failed, the rest not run");
        check(r.note(3).startsWith("NO ANSWER: THE TV STOPPED") && r.note(10).equals("NOT RUN") && r.summary().contains("NOT RUN"), "the reason is shown: " + r.summary());
        int sentBefore = tv.sent.size();
        check(r.next() == null, "an aborted run sends nothing more");
        r.result(new AdbSetupRun.Out("x", 0));
        check(tv.sent.size() == sentBefore && r.phase() == AdbSetupRun.ABORTED, "a late answer changes nothing");

        section("2.30 SETUP MYSELF: stepwise driving and the dangerous flag");
        r = new AdbSetupRun(AdbSetupList.ITEMS);
        r.start(false);
        String first = r.next();
        check(first.equals(AdbSetupList.ITEMS[0].check) && r.next().equals(first) && r.state(0) == AdbSetupRun.CHECKING, "next() gives the first read and repeats until it is answered");
        r.result(new AdbSetupRun.Out("android.permission.WRITE_SECURE_SETTINGS: granted=true", 0));
        check(r.state(0) == AdbSetupRun.ALREADY && r.next().equals(AdbSetupList.ITEMS[1].check), "the answer moved on to item 2");
        r.result(new AdbSetupRun.Out("null", 0));
        check(r.next().equals(AdbSetupList.ITEMS[1].command) && r.state(1) == AdbSetupRun.RUNNING, "an unset item sends its setter");
        r.broke("test");
        check(r.phase() == AdbSetupRun.ABORTED, "broke() ends the run");

        AdbSetupList.Item danger = new AdbSetupList.Item("d", "A DANGEROUS ONE", AdbSetupList.ITEMS[0].command, null, AdbSetupList.ITEMS[0].match, true, "x");
        AdbSetupList.Item plain = new AdbSetupList.Item("p", "A PLAIN ONE", AdbSetupList.ITEMS[2].command, null, AdbSetupList.ITEMS[2].match, false, "x");
        AdbSetupRun dr = new AdbSetupRun(new AdbSetupList.Item[] {danger, plain});
        tv = new FakeTv();
        dr.run(tv, false, null);
        check(dr.state(0) == AdbSetupRun.SKIPPED && dr.note(0).contains("CONFIRM") && dr.state(1) == AdbSetupRun.UNCHECKED && tv.sent.size() == 1 && tv.sent.get(0).equals(plain.command), "a dangerous item is skipped without a confirm, an item with no read command says RAN, NO CHECK");
        tv = new FakeTv();
        dr.run(tv, true, null);
        check(dr.state(0) == AdbSetupRun.UNCHECKED && dr.state(1) == AdbSetupRun.UNCHECKED && tv.sent.size() == 2, "with a confirm it runs");

        AdbSetupList.Item stranger = new AdbSetupList.Item("s", "NOT IN THE LIST", "id", null, AdbSetupList.ITEMS[0].match, false, "x");
        AdbSetupRun sr = new AdbSetupRun(new AdbSetupList.Item[] {stranger});
        tv = new FakeTv();
        sr.run(tv, false, null);
        check(tv.sent.isEmpty() && sr.phase() == AdbSetupRun.ABORTED && sr.note(0).contains("OUTSIDE THE LIST"), "a line outside the list never reaches the shell");

        section("2.30 SETUP MYSELF: bridge answers become shell answers");
        try {
            AdbSetupRun.Out a = AdbSetupRun.fromResult(AdbResult.ok("hello"));
            AdbSetupRun.Out b = AdbSetupRun.fromResult(AdbResult.ok("(NO OUTPUT)"));
            AdbSetupRun.Out c = AdbSetupRun.fromResult(AdbResult.failed("EXIT 3: bad thing"));
            AdbSetupRun.Out d = AdbSetupRun.fromResult(AdbResult.failed("EXIT 1"));
            check(a.code == 0 && a.text.equals("hello") && b.text.isEmpty() && c.code == 3 && c.text.equals("bad thing") && d.code == 1 && d.text.isEmpty(), "ok, no output, exit with text, exit alone");
        } catch (IOException e) {
            check(false, "fromResult threw " + e);
        }
        check(throwsIo(AdbResult.failed("NOT CONNECTED. PAIR AND CONNECT FIRST")) && throwsIo(AdbResult.notAvailable()) && throwsIo(AdbResult.failed("REFUSED. THE SHELL BOX DOES NOT RUN rm.")), "a refused or lost connection stops the run");
    }

    private static boolean throwsIo(AdbResult r) {
        try { AdbSetupRun.fromResult(r); return false; } catch (IOException e) { return true; }
    }

    static boolean has(List<String> l, String part) {
        for (String s : l) if (s.contains(part)) return true;
        return false;
    }

    // ------------------------------------------------------------------ the tail

    static final class FakeLab implements AdbPairTail.Env {
        boolean client = true, portKnown;
        int pair = AdbPairTail.NONE, connect = AdbPairTail.NONE;
        String pairText = "", connectText = "";
        int connects;

        @Override public boolean clientReady() { return client; }
        @Override public int pairState() { return pair; }
        @Override public String pairText() { return pairText; }
        @Override public int connectState() { return connect; }
        @Override public String connectText() { return connectText; }
        @Override public boolean connectPortKnown() { return portKnown; }
        @Override public void startConnect() { connects++; connect = AdbPairTail.RUNNING; }
    }

    static long runTail(AdbPairTail t, long from, long to) {
        long now = from;
        while (now < to) {
            now += AdbPairTail.POLL_MS;
            t.tick(now);
        }
        return now;
    }

    static void tail() {
        section("2.30 START PAIRING tail: no client, the chain ends where 2.28 ended");
        FakeLab lab = new FakeLab();
        lab.client = false;
        AdbPairTail t = new AdbPairTail(lab);
        check(!t.begin(0) && t.phase() == AdbPairTail.OFF && !t.active() && !t.shown() && t.lines().isEmpty(), "with the stub the tail stays off and shows nothing");

        section("2.30 START PAIRING tail: the whole way");
        lab = new FakeLab();
        t = new AdbPairTail(lab);
        check(t.lines().isEmpty(), "before it starts there are no lines");
        check(t.begin(1000) && t.phase() == AdbPairTail.WAIT_PAIR && t.active() && t.shown(), "with a client the tail starts");
        check(t.lines().size() == 2 && t.lines().get(0).startsWith("5 PAIR WITH THE TV: WORKING") && t.lines().get(1).startsWith("6 CONNECT TO THE TV: WAITING"), "the lines continue the numbering at 5: " + t.lines());
        long now = runTail(t, 1000, 6000);
        check(t.phase() == AdbPairTail.WAIT_PAIR && t.drain().isEmpty(), "waiting for the code is quiet");
        lab.pair = AdbPairTail.RUNNING;
        now = runTail(t, now, now + 1000);
        check(t.stepText(AdbPairTail.PAIR).startsWith("PAIRING WITH THE TV"), "the pair call is running: " + t.stepText(AdbPairTail.PAIR));
        lab.pair = AdbPairTail.OK;
        lab.pairText = "OK: PAIRED. THIS TV NOW LISTS VISOR'S KEY AS AN ALLOWED COMPUTER";
        now = runTail(t, now, now + 600);
        check(t.stepState(AdbPairTail.PAIR) == AdbPairTail.DONE && t.stepText(AdbPairTail.PAIR).startsWith("PAIRED. THIS TV") && t.phase() == AdbPairTail.WAIT_CONNECT, "paired: step 5 done, the tail waits for the connect port: " + t.stepText(AdbPairTail.PAIR));
        check(t.stepState(AdbPairTail.CONNECT) == AdbPairTail.WORKING && lab.connects == 0, "no connect without a port");
        lab.portKnown = true;
        now = runTail(t, now, now + 600);
        check(lab.connects == 1 && t.stepText(AdbPairTail.CONNECT).startsWith("CONNECTING"), "the port is known: connect started once");
        now = runTail(t, now, now + 3000);
        check(lab.connects == 1, "it does not start a second connect");
        lab.connect = AdbPairTail.OK;
        lab.connectText = "OK: CONNECTED TO 192.168.1.23:37425 (TLS). MODEL Onn";
        now = runTail(t, now, now + 600);
        check(t.phase() == AdbPairTail.FINISHED && !t.active() && t.stepState(AdbPairTail.CONNECT) == AdbPairTail.DONE && t.stepText(AdbPairTail.CONNECT).startsWith("CONNECTED TO"), "connected: finished: " + t.lines());
        List<String> said = t.drain();
        check(said.size() == 2 && said.get(0).startsWith("PAIRED") && said.get(1).contains("SETUP MYSELF IS READY") && t.drain().isEmpty(), "the user is told twice, once each: " + said);
        long ch = t.changes();
        t.tick(now + 1000);
        check(t.changes() == ch, "ticking a finished tail changes nothing");

        section("2.30 START PAIRING tail: pairing and connecting already happened before the tail looked");
        lab = new FakeLab();
        lab.pair = AdbPairTail.OK;
        lab.connect = AdbPairTail.OK;
        lab.portKnown = true;
        t = new AdbPairTail(lab);
        t.begin(0);
        runTail(t, 0, 1500);
        check(t.phase() == AdbPairTail.FINISHED && lab.connects == 0, "a pair and a connect that finished earlier are picked up, no second connect");

        section("2.30 START PAIRING tail: a wrong code");
        lab = new FakeLab();
        t = new AdbPairTail(lab);
        t.begin(0);
        lab.pair = AdbPairTail.FAILED;
        lab.pairText = "FAILED: WRONG CODE, OR THE TV CLOSED THE CONNECTION";
        runTail(t, 0, 1000);
        check(t.phase() == AdbPairTail.STOPPED && !t.active() && t.stepState(AdbPairTail.PAIR) == AdbPairTail.STEP_FAILED && t.stepState(AdbPairTail.CONNECT) == AdbPairTail.SKIPPED, "the chain stops at step 5, step 6 says skipped");
        check(t.stepText(AdbPairTail.PAIR).startsWith("WRONG CODE") && t.stepText(AdbPairTail.PAIR).contains("PRESS START PAIRING AGAIN") && has(t.drain(), "STOPPED AT STEP 5"), "the reason and the way on are shown: " + t.stepText(AdbPairTail.PAIR));

        section("2.30 START PAIRING tail: connect fails, no port, no code");
        lab = new FakeLab();
        lab.pair = AdbPairTail.OK;
        lab.portKnown = true;
        t = new AdbPairTail(lab);
        t.begin(0);
        runTail(t, 0, 1500);
        lab.connect = AdbPairTail.FAILED;
        lab.connectText = "FAILED: THE TV REFUSED VISOR. PAIR WITH THE TV FIRST";
        runTail(t, 1500, 3000);
        check(t.phase() == AdbPairTail.STOPPED && t.stepState(AdbPairTail.PAIR) == AdbPairTail.DONE && t.stepState(AdbPairTail.CONNECT) == AdbPairTail.STEP_FAILED && has(t.drain(), "STOPPED AT STEP 6"), "a refused connect stops at step 6, step 5 stays done");
        lab = new FakeLab();
        lab.pair = AdbPairTail.OK;
        t = new AdbPairTail(lab);
        t.begin(0);
        runTail(t, 0, AdbPairTail.CONNECT_WAIT_MS - 1000);
        check(t.phase() == AdbPairTail.WAIT_CONNECT, "just before 90 seconds: still waiting for the port");
        runTail(t, AdbPairTail.CONNECT_WAIT_MS - 1000, AdbPairTail.CONNECT_WAIT_MS + 2000);
        check(t.phase() == AdbPairTail.TIMED_OUT && t.stepState(AdbPairTail.CONNECT) == AdbPairTail.MANUAL && t.stepText(AdbPairTail.CONNECT).contains("USE CONNECT IN THE LAB") && lab.connects == 0, "no port in 90 seconds: BY HAND, with the way on");
        lab = new FakeLab();
        t = new AdbPairTail(lab);
        t.begin(0);
        runTail(t, 0, AdbPairTail.PAIR_WAIT_MS + 1000);
        check(t.phase() == AdbPairTail.TIMED_OUT && t.stepState(AdbPairTail.PAIR) == AdbPairTail.STEP_FAILED && has(t.drain(), "NO PORT AND CODE"), "no port and code in 3 minutes: it says so");

        section("2.30 START PAIRING tail: reset and cancel");
        lab = new FakeLab();
        t = new AdbPairTail(lab);
        t.begin(0);
        t.cancel();
        check(t.phase() == AdbPairTail.STOPPED && t.stepState(AdbPairTail.PAIR) == AdbPairTail.STEP_FAILED && t.stepState(AdbPairTail.CONNECT) == AdbPairTail.SKIPPED && !t.active(), "cancel stops it");
        t.cancel();
        t.reset();
        check(t.phase() == AdbPairTail.OFF && t.lines().isEmpty() && !t.shown(), "reset empties it");
        check(AdbPairTail.STEP_NAMES.length == AdbPairTail.STEPS && AdbPairTail.PHASE_NAMES.length == 6 && AdbPairFlow.STEPS == 4, "name tables match, the flow still has its four steps");
    }

    // ------------------------------------------------------------------ the shell wrapper

    static void shellWrap() {
        section("2.30 the shell wrapper");
        check(AdbCShell.wrap("id").equals("id; echo __DECKX__$?"), "the command, then its exit code on a marked line");
        AdbCShell.Out o = AdbCShell.split("uid=2000(shell)\r\n__DECKX__0\r\n", false);
        check(o.code == 0 && o.text.equals("uid=2000(shell)"), "output and exit 0: " + o.text);
        o = AdbCShell.split("Error\r\n__DECKX__255\r\n", false);
        check(o.code == 255 && o.text.equals("Error"), "exit 255");
        o = AdbCShell.split("no marker here", true);
        check(o.code == -1 && o.text.equals("no marker here") && o.cut, "no marker: exit unknown, cut flag kept");
        o = AdbCShell.split("__DECKX__1", false);
        check(o.code == 1 && o.text.isEmpty(), "no output at all");
        o = AdbCShell.split("a\n__DECKX__0 is in the middle\n__DECKX__0", false);
        check(o.code == 0 && o.text.startsWith("a\n__DECKX__0 is in the middle"), "a marker inside the text is not the end marker");
        o = AdbCShell.split(null, false);
        check(o.code == -1 && o.text.isEmpty(), "null is safe");
    }

    // ------------------------------------------------------------------ the client against a fake adbd

    static final class TestEnv implements AdbCClient.Env {
        final List<String> own;
        final byte[] material;
        final List<String> logs = new ArrayList<>();
        String savedHost = "";
        int savedPort;
        boolean tls = true;

        TestEnv(List<String> own, byte[] material) { this.own = own; this.material = material; }

        @Override public AdbCKeys keys() throws GeneralSecurityException {
            try { return Tests230.keysForTests(); } catch (GeneralSecurityException e) { throw e; } catch (Exception e) { throw new GeneralSecurityException(e); }
        }
        @Override public byte[] export(SSLSocket socket) { return material; }
        @Override public String keyName() { return "deck@Test"; }
        @Override public List<String> ownAddresses() { return own; }
        @Override public boolean tlsAvailable() { return tls; }
        @Override public void saveConnection(String host, int port) { savedHost = host; savedPort = port; }
        @Override public void log(String line) { logs.add(line); }
    }

    static void client() throws Exception {
        section("2.30 the client: connect and shell against a fake adbd over TLS");
        final byte[] material = new byte[64];
        for (int i = 0; i < 64; i++) material[i] = (byte) (i * 7 + 1);
        AdbCKeys serverKeys = AdbCKeys.generate("fake tv");
        SSLContext serverCtx = Tests230A.serverContext(serverKeys);
        Tests230A.FakeAdbd d = new Tests230A.FakeAdbd("tls", "shell_v2,cmd", serverCtx);
        Thread t = new Thread(d);
        t.start();
        TestEnv env = new TestEnv(Arrays.asList("192.168.1.23", "127.0.0.1"), material);
        AdbCClient c = new AdbCClient(env);
        check(!c.connected() && c.where().isEmpty(), "not connected at first");
        AdbResult r = c.connect("127.0.0.1", d.port());
        check(r.isOk() && r.text.startsWith("CONNECTED TO 127.0.0.1:" + d.port() + " (TLS)") && r.text.contains("MODEL FakeTV"), "connects over TLS: " + r.text);
        check(c.connected() && c.where().equals("127.0.0.1:" + d.port()) && env.savedHost.equals("127.0.0.1") && env.savedPort == d.port(), "the connection is remembered");
        r = c.shell("echo hello");
        check(r.isOk() && r.text.startsWith("hello"), "a shell line runs: " + r.text);
        check(d.seenService.get().startsWith("shell:echo hello; echo __DECKX__"), "the TV was sent the command with the exit marker: " + d.seenService.get());
        r = c.shell("rm /sdcard/x");
        check(!r.isOk() && r.text.startsWith("REFUSED.") && !d.seenService.get().contains("rm "), "the client itself refuses rm, nothing was sent");
        r = c.shell("su");
        check(!r.isOk() && r.text.startsWith("REFUSED."), "and su");
        java.security.cert.X509Certificate[] chain = d.clientChain.get();
        check(chain != null && chain.length == 1 && ((java.security.interfaces.RSAPublicKey) chain[0].getPublicKey()).getModulus().equals(Tests230.keysForTests().publicKey.getModulus()), "the TV saw Visor's key as the client certificate");
        c.disconnect();
        check(!c.connected() && c.where().isEmpty(), "disconnect closes it");
        r = c.shell("id");
        check(!r.isOk() && r.text.startsWith("NOT CONNECTED"), "no shell without a connection: " + r.text);
        t.join(3000);

        section("2.30 the client: only its own address, and loopback as the second try");
        env = new TestEnv(Arrays.asList("192.168.1.23"), material);
        c = new AdbCClient(env);
        final int[] opened = {0};
        final ServerSocket spy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread st = new Thread(new Runnable() {
            @Override public void run() { try { spy.accept().close(); opened[0]++; } catch (IOException ignored) { /* test */ } }
        });
        st.start();
        r = c.connect("8.8.8.8", spy.getLocalPort());
        check(!r.isOk() && r.text.startsWith("REFUSED:") && r.text.contains("8.8.8.8") && !c.connected(), "connect to a stranger is refused: " + r.text);
        r = c.pair("8.8.8.8", 41423, "123456");
        check(!r.isOk() && r.text.startsWith("REFUSED:") && !r.text.contains("123456"), "pair with a stranger is refused, the code is not in the text");
        r = c.pair("192.168.1.99", 41423, "123456");
        check(!r.isOk() && r.text.startsWith("REFUSED:"), "another address in the same network is refused too");
        spy.close();
        st.join(500);
        check(opened[0] == 0, "no socket was opened for a refused address");
        check(env.logs.isEmpty(), "and nothing was logged as an attempt");

        // a second address that is not loopback: the fake adbd listens on 127.0.0.1 only, so this address refuses the socket and loopback is the second try
        String lan = null;
        java.util.Enumeration<java.net.NetworkInterface> nis = java.net.NetworkInterface.getNetworkInterfaces();
        while (nis != null && nis.hasMoreElements() && lan == null) {
            java.util.Enumeration<InetAddress> as = nis.nextElement().getInetAddresses();
            while (as.hasMoreElements() && lan == null) {
                InetAddress a = as.nextElement();
                if (a instanceof java.net.Inet4Address && !a.isLoopbackAddress()) lan = a.getHostAddress();
            }
        }
        if (lan != null) {
            Tests230A.FakeAdbd d2 = new Tests230A.FakeAdbd("tls", "cmd", serverCtx);
            Thread t2 = new Thread(d2);
            t2.start();
            env = new TestEnv(Arrays.asList(lan), material);
            c = new AdbCClient(env);
            r = c.connect(lan, d2.port());
            check(r.isOk() && c.where().equals("127.0.0.1:" + d2.port()) && has(env.logs, "TRYING LOOPBACK"), "the own address refused the socket, loopback worked: " + r.text + " " + env.logs);
            c.disconnect();
            t2.join(3000);
        } else {
            System.out.println("  (no non loopback address on this machine, the loopback fallback check is skipped)");
        }
        // a TV that answers but refuses the key is not retried on loopback
        env = new TestEnv(Arrays.asList("127.0.0.2"), material);
        c = new AdbCClient(env);
        r = c.connect("127.0.0.2", 1);
        check(!r.isOk() && r.text.startsWith("NO ANSWER") && !c.connected(), "nothing listens: NO ANSWER: " + r.text);
        if (lan != null) {
            env = new TestEnv(Arrays.asList(lan), material);
            c = new AdbCClient(env);
            r = c.connect(lan, 1);
            check(!r.isOk() && r.text.startsWith("NO ANSWER") && has(env.logs, "TRYING LOOPBACK") && has(env.logs, "NO MORE ADDRESSES"), "nothing listens on either address: NO ANSWER after both tries: " + env.logs);
        }

        section("2.30 the client: pairing over TLS with the exported material");
        for (final String serverCode : new String[] {"482915", "000000"}) {
            final SSLServerSocket ss = (SSLServerSocket) serverCtx.getServerSocketFactory().createServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
            final AtomicReference<byte[]> got = new AtomicReference<>();
            final AtomicReference<Throwable> err = new AtomicReference<>();
            Thread pt = new Thread(new Runnable() {
                @Override public void run() {
                    try (SSLSocket s = (SSLSocket) ss.accept()) {
                        s.setEnabledProtocols(new String[] {"TLSv1.3"});
                        s.startHandshake();
                        got.set(Tests230A.fakePairingServer(s.getInputStream(), s.getOutputStream(), serverCode, material, "tv-guid-1234".getBytes(StandardCharsets.US_ASCII)));
                    } catch (Throwable e) {
                        err.set(e);
                    }
                }
            });
            pt.start();
            env = new TestEnv(Arrays.asList("127.0.0.1"), material);
            c = new AdbCClient(env);
            boolean right = serverCode.equals("482915");
            r = c.pair("127.0.0.1", ss.getLocalPort(), right ? serverCode : "111111");
            pt.join(5000);
            if (right) {
                check(r.isOk() && r.text.startsWith("PAIRED."), "right code: PAIRED: " + r.text);
                byte[] peer = got.get();
                byte[] line = Tests230.keysForTests().publicKeyForAdb("deck@Test");
                check(peer != null && peer[0] == 0 && Arrays.equals(Arrays.copyOfRange(peer, 1, 1 + line.length), line), "the TV got Visor's key line with the name deck@Test");
            } else {
                check(!r.isOk() && r.text.startsWith("WRONG CODE") && !r.text.contains("111111") && !has(env.logs, "111111") && !has(env.logs, "000000"), "wrong code: WRONG CODE, and the code is in no text and no log: " + r.text);
            }
            ss.close();
        }
        env = new TestEnv(Arrays.asList("127.0.0.1"), material);
        c = new AdbCClient(env);
        r = c.pair("127.0.0.1", 1, "123456");
        check(!r.isOk() && r.text.startsWith("NO ANSWER. CHECK THE PAIRING PORT"), "a closed pairing port: " + r.text);

        section("2.30 the client: words and key name");
        check(AdbCClient.keyName("Onn 4K").equals("deck@Onn_4K") && AdbCClient.keyName("").equals("deck@tv") && AdbCClient.keyName(null).equals("deck@tv") && AdbCClient.keyName("a/b$c").equals("deck@a_b_c"), "key names use safe characters");
        check(AdbCClient.keyName("x1234567890123456789012345678901234567890").length() <= 41, "key names are short");
        check(AdbCClient.explain(new javax.net.ssl.SSLException("x"), false).startsWith("THE TV REFUSED VISOR") && AdbCClient.explain(new javax.net.ssl.SSLException("x"), true).startsWith("TLS FAILED WITH THE PAIRING PORT")
                && AdbCClient.explain(new java.net.SocketTimeoutException("Read timed out"), false).startsWith("THE TV STOPPED ANSWERING") && AdbCClient.explain(new java.net.ConnectException("x"), true).startsWith("NO ANSWER")
                && AdbCClient.explain(new IOException(), false).equals("IOException"), "exceptions become plain words");
    }

    // ------------------------------------------------------------------ the bridge checks

    static void bridges() {
        section("2.30 the bridge arguments are still checked");
        final List<String> calls = new ArrayList<>();
        AdbBridge fake = new AdbBridge() {
            @Override public boolean available() { return true; }
            @Override public String name() { return "FAKE"; }
            @Override public AdbResult pair(String host, int port, String code) { calls.add("pair"); return AdbResult.ok("p"); }
            @Override public AdbResult connect(String host, int port) { calls.add("connect"); return AdbResult.ok("c"); }
            @Override public AdbResult shell(String cmd) { calls.add("shell"); return AdbResult.ok("s"); }
            @Override public AdbResult forget() { calls.add("forget"); return AdbResult.ok("f"); }
            @Override public AdbResult disconnect() { calls.add("disconnect"); return AdbResult.ok("d"); }
        };
        AdbBridge before = AdbBridges.get();
        try {
            AdbBridges.install(fake);
            AdbBridges.pair("999.1.1.1", 4000, "123456");
            AdbBridges.pair("192.168.1.2", 4000, "12345");
            AdbBridges.connect("192.168.1.2", 80);
            AdbBridges.shell("id\nrm x");
            check(calls.isEmpty(), "a bad host, a short code, a low port and a two line command never reach the client");
            check(AdbBridges.pair("192.168.1.2", 41423, "123456").isOk() && AdbBridges.connect("192.168.1.2", 37425).isOk() && AdbBridges.shell("id").isOk(), "good calls pass");
            check(AdbBridges.forget().isOk() && AdbBridges.disconnect().isOk() && calls.contains("forget") && calls.contains("disconnect"), "forget and disconnect reach the client");
        } finally {
            AdbBridges.install(before);
        }
    }
}
