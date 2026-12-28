package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** 2.30 guards that keep the docs, the scripts and the screens in step with the code: the nine lines, the honest wording and the rows. */
final class Tests230D {
    private Tests230D() {}

    private static String rd(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    static void run() {
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        try {
            File src = new File(dir);
            File repo = src.getParentFile().getParentFile().getParentFile().getParentFile().getParentFile();
            section("2.30 guard: the setup list and the docs say the same commands");
            String cmds = rd(new File(repo, "docs/adb-commands.md"));
            String missing = "";
            for (String c : Tests230B.OWNERS) {
                String adb = c.startsWith("cmd appops ") || c.startsWith("dumpsys") || c.startsWith("am ") || c.startsWith("pm ") || c.startsWith("appops") || c.startsWith("cmd notification") ? "adb shell " + c : c;
                if (!cmds.contains(adb)) missing += " [" + adb + "]";
            }
            check(missing.isEmpty(), "docs/adb-commands.md lists all eleven lines of SETUP MYSELF:" + missing);
            StringBuilder scripts = new StringBuilder();
            File[] tools = new File(repo, "deck/tools").listFiles();
            for (File f : tools) if (f.getName().endsWith(".sh")) scripts.append(rd(f)).append('\n');
            String norm = scripts.toString().replace("\"", "").replace("com.nokoding.deck/com.nokoding.deck.DeckNoteService", "$LISTENER").replace("com.nokoding.deck", "$PKG");
            for (String c : Tests230B.OWNERS) {
                String n = c.replace("com.nokoding.deck/com.nokoding.deck.DeckNoteService", "$LISTENER").replace("com.nokoding.deck", "$PKG");
                check(norm.contains(n), "the scripts run it too: " + c);
            }
            // 2.30 merge: the last three lines are the 2.29 power group of setup-all.sh, same lines, same order.
            java.util.ArrayList<String> power = new java.util.ArrayList<>();
            java.util.regex.Matcher pm = java.util.regex.Pattern.compile("(?m)^\\s+power_step (.+?) \\|\\| fail power$").matcher(rd(new File(repo, "deck/tools/setup-all.sh")).replace("\"", ""));
            while (pm.find()) power.add(pm.group(1));
            java.util.ArrayList<String> expect = new java.util.ArrayList<>();
            for (int i = 8; i < 11; i++) expect.add(Tests230B.OWNERS[i].replace("com.nokoding.deck", "$PKG"));
            check(power.size() == 3 && power.equals(expect), "setup-all.sh power group is the last three SETUP MYSELF lines in order: " + power);
            java.util.ArrayList<String> six = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++) six.add(Tests230B.OWNERS[i]);
            java.util.ArrayList<String> all = new java.util.ArrayList<>(six);
            for (int i = 8; i < 11; i++) all.add(Tests230B.OWNERS[i]);
            check(java.util.Arrays.equals(AdbSetupList.commands(), all.toArray(new String[0])), "SETUP MYSELF is the eight older lines then the three power lines");
            check(cmds.contains("## Power state") && cmds.contains("the same three lines in the same order as the power group of setup-all.sh"), "the docs have one Power state section and SETUP MYSELF refers to it");
            check(!cmds.contains("Background (SETUP MYSELF only)") && !rd(new File(repo, "README.md")).contains("Background (SETUP MYSELF only)"), "the duplicated Background (SETUP MYSELF only) text is gone");

            section("2.30 guard: the docs are honest");
            String doc = rd(new File(repo, "docs/adb-on-tv.md"));
            check(doc.contains("Nothing was run on a real TV") && doc.contains("unverified") && doc.contains("Android 14") && doc.contains("its own device"), "adb-on-tv.md says nothing ran on a real TV and names the open questions");
            check(doc.contains("AdbBridgeReal") && doc.contains("SETUP MYSELF") && doc.contains("TAKE BACK") && doc.contains("VISOR_NET=0"), "adb-on-tv.md covers the real client, SETUP MYSELF, TAKE BACK and the public build");
            String home = rd(new File(src, "HomeActivity.java"));
            for (String l : new String[] {"SETUP MYSELF", "RUN SETUP", "SHELL COMMAND", "RUN SHELL COMMAND", "TAKE BACK"}) {
                check(home.contains("Row(\"" + l + "\""), "HomeActivity has the row " + l);
            }
            section("2.30 guard: README, history and testing notes");
            String readme = rd(new File(repo, "README.md"));
            check(readme.contains("SETUP MYSELF") && readme.contains("ADB on the TV itself") && readme.contains("### Power state") && readme.contains("ADB client and SETUP MYSELF"), "the README has the feature section, the Setup row, the Commands section and the known limits");
            check(readme.contains("VISOR_NET=0") && readme.contains("AdbBridgeReal") && readme.contains("INTERNET"), "the README says the public build leaves the client out");
            String pairRunner = rd(new File(src, "AdbPairRunner.java"));
            check(pairRunner.contains("AdbPairTail") && pairRunner.contains("static List<String> lines()"), "START PAIRING shows the tail's steps on the same screen");
            home = rd(new File(src, "HomeActivity.java"));
            check(home.contains("AdbPairRunner.lines()") && home.contains("p.tab(\"SHELL\")") && home.contains("\"adbclient\""), "the lab shows all six steps, has the SHELL tab and the SETUP MYSELF screen");
        } catch (Exception ex) {
            LogicTests.fail++;
            System.out.println("  FAIL: Tests230D threw " + ex);
            ex.printStackTrace();
        }
    }
}
