package com.nokoding.deck;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

/** 2.47 section 4: the Wi Fi name, the network list and the join command. */
final class Tests247Wifi {
    private Tests247Wifi() {}

    private static void check(boolean ok, String name) { LogicTests.check(ok, name); }

    static void run() throws Exception {
        reading();
        quoting();
        joining();
    }

    private static String scanLine(String bssid, int freq, String rssi, String age, String ssid, String flags) {
        return String.format("  %17s  %9d  %18s   %7s    %-32s  %s", bssid, freq, rssi, age, ssid, flags);
    }

    private static void reading() {
        LogicTests.section("2.47 reading cmd wifi (Android 14 formats)");
        String status = "Wifi is enabled\r\nWifi scanning is only available when wifi is enabled\r\n==== Primary ClientModeManager instance ====\r\n"
                + "Wifi is connected to \"Home  5G \uD83C\uDFE0\"\r\nWifiInfo: SSID: \"x\"\r\n";
        check("Home  5G \uD83C\uDFE0".equals(WifiPlan.connected(status)), "the name, with its quotes off and its spaces and emoji kept");
        check(WifiPlan.connected("Wifi is enabled\nWifi is not connected\n") == null, "not connected has no name");
        check(WifiPlan.connected("Wifi is connected to <unknown ssid>\n") == null && WifiPlan.connected(null) == null, "a hidden name is no name");

        String results = "    BSSID              Frequency      RSSI           Age(sec)     SSID                                 Flags\n"
                + scanLine("aa:bb:cc:dd:ee:01", 5180, "-48(0:-50/1:-49)", "1.200", "Home", "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]") + "\n"
                + scanLine("aa:bb:cc:dd:ee:02", 2412, "-70         ", ">1000.0", "Home", "[WPA2-PSK-CCMP][ESS]") + "\n"
                + scanLine("aa:bb:cc:dd:ee:03", 2437, "-60         ", "0.000", "Cafe  [free]", "[ESS]") + "\n"
                + scanLine("aa:bb:cc:dd:ee:04", 2462, "-80         ", "___?___", "New 6", "[RSN-SAE-CCMP][ESS][MFPR]") + "\n"
                + scanLine("aa:bb:cc:dd:ee:05", 2462, "-66(0:-66)       ", "3.000", "Work", "[RSN-EAP/SHA1-CCMP][ESS]") + "\n"
                + scanLine("aa:bb:cc:dd:ee:06", 2462, "-50         ", "3.000", "", "[ESS]") + "\n"
                + scanLine("aa:bb:cc:dd:ee:07", 2462, "-55         ", "3.000", "Air", "[RSN-OWE_TRANSITION-CCMP][ESS]") + "\n";
        Map<String, WifiPlan.Net> m = WifiPlan.scan(results);
        check(m.size() == 5, "the header and the hidden network are left out, a name is listed once");
        check(m.get("Home").rssi == -48 && WifiPlan.WPA2.equals(m.get("Home").type), "the strongest of a name");
        check(m.containsKey("Cafe  [free]") && WifiPlan.OPEN.equals(m.get("Cafe  [free]").type), "a name with spaces and brackets");
        check(WifiPlan.WPA3.equals(m.get("New 6").type) && WifiPlan.OTHER.equals(m.get("Work").type) && WifiPlan.OPEN.equals(m.get("Air").type), "the types");

        String list = "Network Id      SSID                         Security type\n"
                + String.format("%-12d %-32s %-4s", 0, "Home", "wpa2-psk/wpa3-sae^") + "\n"
                + String.format("%-12d %-32s %-4s", 12, "Cafe  [free]", "open") + "\n";
        List<String> saved = WifiPlan.saved(list);
        check(saved.size() == 2 && saved.get(0).equals("Home") && saved.get(1).equals("Cafe  [free]"), "the saved names");
        check(WifiPlan.saved("No networks\n").isEmpty() && WifiPlan.scan("No scan results\n").isEmpty(), "empty answers");

        List<WifiPlan.Net> rows = WifiPlan.rows(m, saved, "Cafe  [free]");
        check(rows.get(0).ssid.equals("Cafe  [free]") && rows.get(0).current && rows.get(1).ssid.equals("Home") && rows.get(1).saved, "connected first, then saved");
        check(rows.get(2).ssid.equals("Air") && rows.get(4).ssid.equals("New 6"), "then by signal");
        check(WifiPlan.plan(rows.get(0)) == WifiPlan.NOTHING, "the connected one does nothing");
        check(WifiPlan.plan(rows.get(1)) == WifiPlan.ANDROID_PAGE, "a saved locked one is Android's, so its password is never replaced");
        check(WifiPlan.plan(rows.get(2)) == WifiPlan.JOIN, "an open one joins");
        check(WifiPlan.plan(rows.get(4)) == WifiPlan.ASK_PASSWORD && WifiPlan.plan(rows.get(3)) == WifiPlan.ANDROID_PAGE, "a new locked one asks, a company one does not");
    }

    /**
     * Runs a real shell, so the quoting is proven and not argued. The payloads below can only print or expand if the
     * quoting were wrong, and the shell starts in an empty throwaway folder with an empty environment.
     */
    private static String sh(File dir, String script) throws Exception {
        ProcessBuilder b = new ProcessBuilder("/bin/sh").directory(dir).redirectErrorStream(true);
        b.environment().clear();
        Process p = b.start();
        // the script goes in as UTF-8 bytes, which is how Deck's adb client sends a command
        p.getOutputStream().write(script.getBytes(StandardCharsets.UTF_8));
        p.getOutputStream().close();
        InputStream in = p.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        p.waitFor();
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static final String[] NASTY = {"it's", "\"quoted\"", "two  spaces", "$HOME and ${PATH}", "`echo x`", "$(echo x)", "a;echo x",
            "a && echo x", "a|echo x", "back\\slash", "emoji \uD83D\uDE00\uD83C\uDFE0", "-x", "''''", "';echo x;'", "*?[a]~", "#hash", "(paren){brace}"};

    private static void quoting() throws Exception {
        LogicTests.section("2.47 names and passwords reach the shell unchanged");
        File dir = Files.createTempDirectory("deckquote").toFile();
        try {
            for (String s : NASTY) {
                String got = sh(dir, "printf '%s' " + WifiPlan.quote(s));
                check(got.equals(s), "quoted round trip: " + s + " -> " + got);
            }
            for (String s : NASTY) {
                String pw = "passwd " + s;
                String cmd = WifiPlan.join(s, WifiPlan.WPA2, pw);
                String got = cmd == null ? null : sh(dir, "cmd() { printf '<%s>' \"$@\"; }\n" + cmd);
                check(("<wifi><connect-network><" + s + "><wpa2><" + pw + ">").equals(got), "one command, five words: " + s);
            }
        } finally {
            dir.delete();
        }
    }

    private static void joining() {
        LogicTests.section("2.47 the join command and its answer");
        check("cmd wifi connect-network 'Cafe' open".equals(WifiPlan.join("Cafe", WifiPlan.OPEN, null)), "open");
        check("cmd wifi connect-network 'N' wpa3 'secret123'".equals(WifiPlan.join("N", WifiPlan.WPA3, "secret123")), "wpa3");
        check(WifiPlan.join("a\nb", WifiPlan.OPEN, null) == null && WifiPlan.join("", WifiPlan.OPEN, null) == null
                && WifiPlan.join("N", WifiPlan.WPA2, "short") == null && WifiPlan.join("N", WifiPlan.WPA2, "12345678\n") == null
                && WifiPlan.join("N", WifiPlan.OTHER, "12345678") == null && WifiPlan.join("N", "open x", null) == null, "what cannot be used is refused");
        check(WifiPlan.passwordOk("12345678") && !WifiPlan.passwordOk("1234567") && !WifiPlan.passwordOk(new String(new char[64]).replace('\0', 'g'))
                && WifiPlan.passwordOk(new String(new char[64]).replace('\0', 'a')), "WPA password lengths");
        check(WifiPlan.outcome(true, "Connection initiated \r\n") == WifiPlan.STARTED, "started");
        check(WifiPlan.outcome(false, "EXIT 255: java.lang.SecurityException: Uid 2000 does not have access to connect-network wifi command") == WifiPlan.REFUSED,
                "Android 14 as released refuses the shell user");
        check(WifiPlan.outcome(true, "Connection failed") == WifiPlan.FAILED && WifiPlan.outcome(false, "broken pipe") == WifiPlan.UNSURE, "failed and unsure");

        // a fake client: nothing is run
        final String[] seen = new String[1];
        AdbBridges.install(new AdbBridge() {
            @Override public boolean available() { return true; }
            @Override public String name() { return "TEST"; }
            @Override public AdbResult pair(String h, int p, String c) { return AdbResult.ok(""); }
            @Override public AdbResult connect(String h, int p) { return AdbResult.ok(""); }
            @Override public AdbResult shell(String cmd) { seen[0] = cmd; return AdbResult.ok("Connection initiated"); }
        });
        try {
            check(AdbBridges.shell("cmd wifi connect-network 'a$(b)' open").status == AdbResult.FAILED && seen[0] == null, "the shell box guard would refuse such a name");
            check(AdbBridges.wifiJoin("a$(b)", WifiPlan.OPEN, null).isOk() && "cmd wifi connect-network 'a$(b)' open".equals(seen[0]), "the join passes it, quoted");
            seen[0] = null;
            check(!AdbBridges.wifiJoin("x\ny", WifiPlan.OPEN, null).isOk() && seen[0] == null, "a bad name never reaches the client");
        } finally {
            AdbBridges.install(null);
        }

        String host = Tests247Notes.source("WifiHost.java"), activity = Tests247Notes.source("HomeActivity.java");
        if (host != null && activity != null) {
            check(!host.contains("AdbLabRunner.note") && !host.contains("Log.") && !host.contains("putString"), "the join logs and saves nothing");
            check(activity.contains("InputWatch.secret = true"), "no key is traced while a password is typed");
        }
    }
}
