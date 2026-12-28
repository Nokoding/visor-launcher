package com.nokoding.visorlink;

import java.util.Arrays;
import java.util.Collections;

/** 1.15: the words under the menu rows, and the TV's zip packs. Run with link/tools/test.sh. */
public final class MenuTests {
    private static int passed, failed;

    private MenuTests() {}

    private static void check(boolean ok, String what) {
        if (ok) passed++;
        else {
            failed++;
            System.out.println("  FAIL: " + what);
        }
    }

    public static void main(String[] args) {
        check(Menus.step(false, false, false, "", "").equals("NEVER RUN") && Menus.step(false, false, false, "", "NOT RUN YET").equals("NEVER RUN"), "never run");
        check(Menus.step(false, false, false, "", "PASS 12:00").equals("PASS 12:00"), "the TV's own line");
        check(Menus.step(true, true, false, "x", "").equals("RUNNING ON THE TV") && Menus.step(false, true, false, "NO", "").equals("FAILED. NO")
                && Menus.step(false, true, true, "OK", "old").equals("OK"), "running and results");
        String[] n = {"A", "B"};
        check(Menus.diagnostics(n, new long[] {0, 0}, new boolean[2]).equals("NEVER RUN"), "no check yet");
        check(Menus.diagnostics(n, new long[] {5, 9}, new boolean[] {true, false}).equals("B: FAILED"), "the newest check");
        check(Menus.setup(12, 0, 0).equals("NOT RUN FROM THIS PHONE YET") && Menus.setup(12, 12, 12).equals("DONE")
                && Menus.setup(12, 3, 2).equals("10 LINES LEFT") && Menus.setup(12, 12, 11).equals("1 LINE LEFT"), "deck setup");
        check(Menus.lineDone(Arrays.asList("MICROPHONE: ALREADY SET"), "MICROPHONE") && Menus.lineDone(Arrays.asList("MICROPHONE: SET AND CHECKED"), "MICROPHONE")
                && !Menus.lineDone(Arrays.asList("MICROPHONE: FAILED. x"), "MICROPHONE") && !Menus.lineDone(Collections.<String>emptyList(), "MICROPHONE"), "lines of SET UP EVERYTHING");
        check(Menus.notifications(false, true, false, 1).contains("ACCESS") && Menus.notifications(true, false, false, 1).equals("OFF")
                && Menus.notifications(true, true, true, 1).equals("DO NOT DISTURB IS ON") && Menus.notifications(true, true, false, 3).equals("ON, 3 APPS"), "notifications");
        for (String id : new String[] {"test.mouse", "test.play", "test.iphone", "setup.mic", "tv.report"}) {
            for (String code : new String[] {"", "adb", "check", "notallowed", "adbunpaired", "wifioff", "android", "busy", "timeout"}) {
                check(!Menus.fix(id, code).isEmpty(), "a way out for " + id + " " + code);
            }
        }
        check(!Menus.about("test.mouse").isEmpty() && !Menus.about("tv.report").isEmpty() && Menus.about("setup.mic").isEmpty(), "what a page does");
        check(!Arrays.toString(Menus.CHECKS).isEmpty(), "checks");

        TvState s = TvState.parse("{\"budget\":1,\"presets\":[],\"zips\":[{\"id\":\"s0123456789ab\",\"name\":\"Steam\",\"kind\":\"sound\",\"bytes\":7,\"active\":true},"
                + "{\"id\":\"../x\",\"name\":\"bad\"},{\"id\":\"w0123456789ab\",\"name\":\"Sea\",\"kind\":\"wallpaper\"}]}");
        check(s != null && s.zipPacks.size() == 2 && s.findZip("s0123456789ab").line().equals("SOUNDS, ON THE TV, IN USE")
                && s.findZip("w0123456789ab").line().equals("WALLPAPER, ON THE TV"), "zip packs of GET /packs, a bad id is dropped");
        check(TvState.parse("{\"budget\":1,\"presets\":[]}").zipPacks.isEmpty(), "an older Visor");
        ZipBox.Item it = new ZipBox.Item();
        check(ZipBox.installed(it, "{\"ok\":true,\"id\":\"s0123456789ab\",\"name\":\"Steam\",\"used\":true}") && it.tvId.equals("s0123456789ab"), "the id of a sent zip");
        System.out.println(passed + " passed, " + failed + " failed (menu tests)");
        if (failed > 0) System.exit(1);
    }
}
