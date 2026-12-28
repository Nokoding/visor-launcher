package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.35: the CLOSE ALL BACKGROUND decisions, the radio switch and the low battery rules. */
final class Tests235A {
    private Tests235A() {}

    static void run() {
        closable();
        targets();
        running();
        stop();
        radios();
        battery();
    }

    private static final CloseAll.App USER = new CloseAll.App(false, false, true);
    private static final CloseAll.App PLAIN = new CloseAll.App(true, false, true);
    private static final CloseAll.App UPDATED = new CloseAll.App(true, true, true);

    private static Set<String> set(String... s) { return new HashSet<>(Arrays.asList(s)); }

    static void closable() {
        section("2.35 close all: what may be force stopped");
        check(CloseAll.closable("com.spotify.tv.android", USER), "a user app");
        check(CloseAll.closable("com.google.android.youtube.tv", UPDATED) && CloseAll.closable("com.netflix.ninja", UPDATED), "an updated preinstalled app with an icon");
        check(!CloseAll.closable("com.vendor.thing", PLAIN), "a plain system app never");
        check(!CloseAll.closable("com.vendor.service", new CloseAll.App(true, true, false)), "an updated system part with no icon never");
        for (String p : new String[]{"android", "com.android.vending", "com.google.android.gms", "com.google.android.tvlauncher",
                "com.google.android.apps.tv.launcherx", "com.google.android.inputmethod.latin", "com.droidlogic.tv.settings"}) {
            check(!CloseAll.closable(p, UPDATED) && !CloseAll.closable(p, USER), "part of the box: " + p);
        }
        check(!CloseAll.closable("com.a.b", null) && !CloseAll.closable("a b; rm x", USER) && !CloseAll.closable(null, USER), "unknown and bad names");
    }

    static void targets() {
        section("2.35 close all: the targets");
        final Map<String, CloseAll.App> apps = new HashMap<>();
        for (String p : new String[]{"com.a", "com.b", "com.c", "com.nokoding.deck", "com.home", "com.front", "com.keep"}) apps.put(p, USER);
        apps.put("com.sys", PLAIN);
        CloseAll.Apps a = apps::get;
        List<String> cand = Arrays.asList("com.a", "com.nokoding.deck", "com.home", "com.front", "com.keep", "com.sys", "com.gone", "com.b", "com.c", "com.a");
        Set<String> protect = set("com.keep", "com.home");
        check(CloseAll.targets(cand, null, "com.front", "com.nokoding.deck", protect, a).equals(Arrays.asList("com.a", "com.b", "com.c")),
                "never Visor, the home app, the app in front, a protected app or a system app, and no app twice");
        check(CloseAll.targets(cand, set("com.b", "com.front", "com.nokoding.deck"), "com.front", "com.nokoding.deck", protect, a).equals(Arrays.asList("com.b")),
                "with a process list only running apps");
        check(CloseAll.targets(cand, set(), "com.front", "com.nokoding.deck", protect, a).isEmpty(), "nothing running, nothing to stop");
        check(CloseAll.targets(null, null, null, "s", protect, a).isEmpty() && CloseAll.targets(cand, null, null, "s", null, null).isEmpty(), "null input");
    }

    static void running() {
        section("2.35 close all: the process list");
        Set<String> r = CloseAll.running(AdbResult.ok("NAME\ninit\ncom.a\ncom.b:remote\n[kworker/0:1]\nsystem_server"));
        check(r != null && r.equals(set("com.a", "com.b")), "package processes, the part after a colon dropped");
        check(CloseAll.running(AdbResult.ok("com.a\ncom.b")) == null, "no header, not a list");
        check(CloseAll.running(AdbResult.ok("(NO OUTPUT)")) == null && CloseAll.running(AdbResult.failed("X")) == null
                && CloseAll.running(AdbResult.notAvailable()) == null && CloseAll.running(null) == null, "no answer is unknown, not empty");
        check(CloseAll.running(AdbResult.ok("NAME\ncom.a [CUT]")) == null, "a cut list is not trusted");
        check(CloseAll.front(AdbResult.ok("  topResumedActivity=ActivityRecord{1a2 u0 com.game.x/.Main t12}\n  ResumedActivity: ActivityRecord{3 u0 com.other/com.other.A t4}")).equals(set("com.game.x", "com.other")), "the app on screen as the TV sees it");
        check(CloseAll.front(AdbResult.failed("EXIT 1")).isEmpty() && CloseAll.front(null).isEmpty() && AdbShellGuard.check(CloseAll.FRONT) == null, "no answer adds nothing");
        check(AdbShellGuard.check(CloseAll.PS) == null && AdbShellGuard.check("am force-stop com.a") == null, "the shell guard lets both lines through");
    }

    /** A fake TV: a process list, apps that die on force stop and some that come back. */
    private static final class Tv implements CloseAll.Shell {
        final Set<String> up = new java.util.LinkedHashSet<>();
        final Set<String> stubborn = new HashSet<>();
        final List<String> lines = new ArrayList<>();
        boolean deaf;
        @Override public AdbResult run(String cmd) {
            lines.add(cmd);
            if (deaf) return AdbResult.failed("GONE");
            if (cmd.equals(CloseAll.PS)) return AdbResult.ok("NAME\ninit\n" + String.join("\n", up));
            String p = cmd.substring("am force-stop ".length());
            if (!stubborn.contains(p)) up.remove(p);
            return AdbResult.ok("(NO OUTPUT)");
        }
    }

    static void stop() {
        section("2.35 close all: stop and count");
        final long[] slept = {0};
        CloseAll.Pause pause = ms -> slept[0] += ms;
        Tv tv = new Tv();
        tv.up.addAll(Arrays.asList("com.a", "com.b", "com.c"));
        tv.stubborn.add("com.c");
        CloseAll.Result r = CloseAll.stop(Arrays.asList("com.a", "com.b", "com.c"), tv, pause);
        check(r.tried == 3 && r.closed == 2 && r.still == 1 && r.line().equals("CLOSED 2 APPS, 1 STILL RUNNING"), "only what is gone counts: " + r.line());
        check(tv.lines.get(0).equals("am force-stop com.a") && tv.lines.get(3).equals(CloseAll.PS) && slept[0] == CloseAll.SETTLE_MS, "force stop each, wait, read again");
        tv = new Tv();
        tv.up.add("com.a");
        check(CloseAll.stop(Arrays.asList("com.a"), tv, pause).line().equals("CLOSED 1 APP"), "one app");
        tv = new Tv();
        check(CloseAll.stop(new ArrayList<String>(), tv, pause).line().equals(CloseAll.NOTHING) && tv.lines.isEmpty(), "no target, no command");
        tv.deaf = true;
        r = CloseAll.stop(Arrays.asList("com.a", "bad name"), tv, pause);
        check(r.closed == -1 && r.line().equals("SENT STOP TO 1 APP, NOT CHECKED"), "no second list, no claim: " + r.line());
        check(CloseAll.LIGHT.equals("LIGHT CLOSE ONLY, CONNECT ADB FOR FULL"), "the light close says so");
    }

    static void radios() {
        section("2.35 WIFI and BLUETOOTH over adb");
        check(RadioPlan.commands(RadioPlan.WIFI, true)[0].equals("svc wifi enable") && RadioPlan.commands(RadioPlan.WIFI, false)[0].equals("svc wifi disable"), "wifi lines");
        String[] bt = RadioPlan.commands(RadioPlan.BLUETOOTH, false);
        check(bt[0].equals("cmd bluetooth_manager disable") && bt[1].equals("svc bluetooth disable"), "bluetooth lines and the fallback");
        for (int radio = 0; radio < 2; radio++) for (boolean on : new boolean[]{true, false})
            for (String c : RadioPlan.commands(radio, on)) check(AdbShellGuard.check(c) == null, "the guard allows " + c);
        check(RadioPlan.fromSetting(1) == 1 && RadioPlan.fromSetting(2) == 1 && RadioPlan.fromSetting(0) == 0 && RadioPlan.fromSetting(3) == 0 && RadioPlan.fromSetting(-1) == -1, "the setting values");
        final List<String> lines = new ArrayList<>();
        CloseAll.Pause pause = ms -> {};
        CloseAll.Shell ok = c -> { lines.add(c); return AdbResult.ok(""); };
        CloseAll.Shell first = c -> { lines.add(c); return c.startsWith("cmd") ? AdbResult.failed("NO") : AdbResult.ok(""); };
        check(RadioPlan.run(RadioPlan.WIFI, true, ok, () -> 1, pause).equals("WIFI ON"), "switched and read back");
        lines.clear();
        check(RadioPlan.run(RadioPlan.BLUETOOTH, false, first, () -> 0, pause).equals("BLUETOOTH OFF") && lines.size() == 2, "the fallback runs only after a failure");
        lines.clear();
        RadioPlan.run(RadioPlan.BLUETOOTH, false, ok, () -> 0, pause);
        check(lines.size() == 1, "no fallback after success");
        check(RadioPlan.run(RadioPlan.WIFI, false, c -> AdbResult.failed("CONNECTION LOST"), () -> 0, pause).equals("WIFI OFF"), "the state decides, not the shell answer");
        check(RadioPlan.run(RadioPlan.WIFI, false, ok, () -> 1, pause).equals("WIFI DID NOT CHANGE"), "no change is said");
        check(RadioPlan.run(RadioPlan.WIFI, false, ok, () -> -1, pause).equals("SENT, CANNOT READ THE STATE"), "unreadable state");
    }

    static void battery() {
        section("2.35 low battery note");
        BatteryAlert b = new BatteryAlert();
        check(b.update("p", 55, false) == -1 && b.update("p", 21, false) == -1, "above 20 is quiet");
        check(b.update("p", 20, false) == 20 && b.update("p", 18, false) == -1, "one note at 20 or below");
        check(b.update("p", 21, false) == -1 && b.update("p", 20, false) == -1, "a wobble at the edge does not repeat");
        check(b.update("p", 10, false) == 10 && b.update("p", 4, false) == -1, "one more at 10 or below");
        check(b.update("p", 15, false) == -1 && b.update("p", 9, false) == 9, "charging a little past 13 arms the 10 percent one only");
        check(b.update("p", 90, false) == -1 && b.update("p", 18, false) == 18, "a charged pad warns again");
        BatteryAlert c = new BatteryAlert();
        check(c.update("p", 8, false) == 8 && c.update("p", 8, false) == -1 && c.update("p", 19, false) == -1, "starting under 10 gives one note, not two");
        check(c.update("q", 8, false) == 8, "each controller counts alone");
        check(new BatteryAlert().update("p", 5, true) == -1, "no note while charging");
        check(new BatteryAlert().update("p", -1, false) == -1 && new BatteryAlert().update(null, 5, false) == -1, "unknown level or pad does nothing");
        check(BatteryAlert.percent(0.18f) == 18 && BatteryAlert.percent(Float.NaN) == -1 && BatteryAlert.percent(-1f) == -1 && BatteryAlert.percent(2f) == -1, "percent from capacity");
        BatteryAlert d = BatteryAlert.load(c.save());
        check(d.update("p", 12, false) == -1 && d.update("q", 8, false) == -1, "what was said survives a restart");
        check(BatteryAlert.load(null).save().isEmpty() && BatteryAlert.load("junk;=3;x=9;y=").save().isEmpty(), "bad saved text is ignored");
        check(BatteryAlert.text(18).equals("CONTROLLER BATTERY 18%, CHARGE IT SOON"), "the wording");
    }
}
