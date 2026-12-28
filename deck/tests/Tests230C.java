package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.30 guards on the sources, the build script and the docs. They read the files, so they run with -Ddeck.src
 * (tools/test.sh sets it). They keep three promises: the public build does not contain the adb client, the key is
 * never handed to anything, and the docs and the setup list say the same commands.
 */
final class Tests230C {
    private Tests230C() {}

    private static String rd(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    /** The source with comments and string literals taken out, so a name in a sentence or a string is not code. */
    static String code(String src) {
        String s = src.replaceAll("(?s)/\\*.*?\\*/", " ");
        s = s.replaceAll("//[^\\n]*", " ");
        s = s.replaceAll("\"(?:[^\"\\\\\\n]|\\\\.)*\"", "\"\"");
        return s;
    }

    static boolean netOnly(String name) {
        return name.startsWith("AdbC") || name.equals("AdbBridgeReal.java");
    }

    static void run() {
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        try {
            File src = new File(dir);
            File repo = src.getParentFile().getParentFile().getParentFile().getParentFile().getParentFile();
            File[] all = src.listFiles();
            List<File> java = new ArrayList<>();
            for (File f : all) if (f.getName().endsWith(".java")) java.add(f);

            section("2.30 guard: the public build leaves the adb client out");
            String build = rd(new File(repo, "deck/tools/build.sh"));
            check(build.contains("VISOR_NET:-1}\" = \"0\"") && build.contains("! -name 'AdbC*.java'") && build.contains("! -name 'AdbBridgeReal.java'") && build.contains("NETFILTER"), "build.sh skips AdbC*.java and AdbBridgeReal.java when VISOR_NET=0");
            check(build.indexOf("NETFILTER=(") < build.indexOf("find \"$HERE/src\""), "the filter is set before the compile line");
            check(rd(new File(repo, "deck/proguard-rules.pro")).contains("-keep class com.nokoding.deck.AdbBridgeReal { <init>(android.content.Context); }"), "ProGuard keeps the class the loader creates by name");
            int netFiles = 0;
            String leak = "";
            Pattern ident = Pattern.compile("\\bAdbC[A-Z][A-Za-z0-9]*|\\bAdbBridgeReal\\b");
            for (File f : java) {
                if (netOnly(f.getName())) { netFiles++; continue; }
                Matcher m = ident.matcher(code(rd(f)));
                if (m.find()) leak += " " + f.getName() + "(" + m.group() + ")";
            }
            check(netFiles >= 10 && leak.isEmpty(), "no file that stays in the public build names an AdbC class or AdbBridgeReal in code (" + netFiles + " excluded files):" + leak);
            String loader = rd(new File(src, "AdbBridgeLoader.java"));
            check(loader.contains("Class.forName(\"com.nokoding.deck.AdbBridgeReal\")") && loader.contains("android.permission.INTERNET"), "the loader finds the class by name and only when the build has INTERNET");
            String manifest = rd(new File(repo, "deck/AndroidManifest.xml"));
            int b = manifest.indexOf("VISOR_NET:BEGIN"), e = manifest.indexOf("VISOR_NET:END");
            check(b > 0 && e > b && manifest.substring(b, e).contains("android.permission.INTERNET") && manifest.indexOf("android.permission.INTERNET") > b, "INTERNET stays inside the VISOR_NET block that the public build removes");

            section("2.30 guard: the key stays inside");
            String uses = "";
            for (File f : java) {
                String c = code(rd(f));
                if (c.contains("privateKeyBytes") && !f.getName().equals("AdbCKeys.java") && !f.getName().equals("AdbCKeyStore.java")) uses += " " + f.getName();
                if (c.contains("getEncoded()") && f.getName().startsWith("Adb") && !f.getName().equals("AdbCKeys.java") && !f.getName().equals("AdbCPubkey.java")) uses += " getEncoded:" + f.getName();
            }
            check(uses.isEmpty(), "only the key class and the key store touch the private key bytes:" + uses);
            String ks = code(rd(new File(src, "AdbCKeyStore.java")));
            check(!ks.contains("Toast") && !ks.contains("Log.") && !ks.contains("Socket") && !ks.contains("Intent") && !ks.contains("note("), "the key store never logs, shows or sends anything");
            check(ks.contains("static synchronized boolean forget(") && ks.contains("KEY_FILE).delete()") && ks.contains("CERT_FILE).delete()") && ks.contains("clear().apply()"), "forget deletes the key, the certificate and the saved connection");
            String real = code(rd(new File(src, "AdbBridgeReal.java")));
            check(!real.contains("privateKeyBytes") && !real.contains("certificateBytes"), "the bridge never reads the key bytes");
            String lab = rd(new File(src, "AdbLabRunner.java"));
            check(!lab.contains("WITH THE CODE \" + code") && !lab.contains("CODE \" + code + \"\"\"") && lab.contains("CODE OF \" + code.length()"), "the lab log does not write the pairing code");

            section("2.30 guard: no dashes in the new text");
            String bad = "";
            List<File> mine = new ArrayList<>();
            for (File f : java) {
                String n = f.getName();
                if (n.startsWith("AdbC") || n.startsWith("AdbSetup") || n.equals("AdbShellPresets.java") || n.equals("AdbSelf.java") || n.equals("AdbShellGuard.java") || n.equals("AdbPairTail.java") || n.equals("AdbBridgeReal.java") || n.equals("AdbBridgeLoader.java")) mine.add(f);
            }
            for (String n : new String[] {"Tests230.java", "Tests230A.java", "Tests230B.java", "Tests230C.java", "Tests230D.java"}) if (new File(repo, "deck/tests/" + n).isFile()) mine.add(new File(repo, "deck/tests/" + n));
            mine.add(new File(repo, "docs/adb-on-tv.md"));
            mine.add(new File(repo, "docs/adb-commands.md"));
            for (File f : mine) {
                String t = rd(f);
                if (t.indexOf((char) 0x2014) >= 0 || t.indexOf((char) 0x2013) >= 0) bad += " " + f.getName();
            }
            check(bad.isEmpty(), "no em dash or en dash in the new files:" + bad);
        } catch (Exception ex) {
            LogicTests.fail++;
            System.out.println("  FAIL: Tests230C threw " + ex);
            ex.printStackTrace();
        }
    }
}
