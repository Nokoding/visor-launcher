package com.nokoding.visorlink;


import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.util.Arrays;

import javax.crypto.KeyGenerator;

/** JVM tests for AesGcmBox with a software key (it seals the Voice Monkey token), and rules for the source. Run by link/tools/test.sh. */
public final class VaultTests {
    private static int pass;
    private static int fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static void section(String s) { System.out.println("[" + s + "]"); }

    private static final String TEXT = "a made up saved token 0123456789 abcdefghij";

    /** A software AES key in place of the Android Keystore. */
    private static final class SoftKeys implements AesGcmBox.KeySource {
        Key key;
        boolean deleted;
        @Override public Key get(boolean create) throws GeneralSecurityException {
            if (key == null && create) {
                KeyGenerator g = KeyGenerator.getInstance("AES");
                g.init(256);
                key = g.generateKey();
            }
            return key;
        }
        @Override public void delete() { key = null; deleted = true; }
    }

    public static void main(String[] args) throws Exception {
        gcm();
        sources();
        System.out.println(pass + " passed, " + fail + " failed (vault tests)");
        if (fail > 0) System.exit(1);
    }

    private static void gcm() throws Exception {
        section("AES GCM box with a software key");
        SoftKeys keys = new SoftKeys();
        AesGcmBox box = new AesGcmBox(keys, "label.one");
        byte[] plain = TEXT.getBytes(StandardCharsets.UTF_8);
        byte[] a = box.seal(plain);
        byte[] b = box.seal(plain);
        check(a[0] == AesGcmBox.VERSION && (a[1] & 255) == 12, "version 1, a 12 byte IV");
        check(!Arrays.equals(a, b), "two seals of the same text differ (random IV)");
        check(Arrays.equals(plain, box.open(a)) && Arrays.equals(plain, box.open(b)), "both open");
        check(a.length == 2 + 12 + plain.length + 16, "the length is header, IV, text and the 16 byte tag");
        check(!new String(a, StandardCharsets.ISO_8859_1).contains("made up"), "the plain text is not in the sealed bytes");
        byte[] t = a.clone();
        t[t.length - 1] ^= 1;
        check(fails(box, t), "a changed byte fails the tag");
        t = a.clone();
        t[20] ^= 1;
        check(fails(box, t), "a changed middle byte fails");
        t = a.clone();
        t[0] = 2;
        check(fails(box, t), "a wrong version fails");
        t = a.clone();
        t[1] = 0;
        check(fails(box, t), "a zero IV length fails");
        check(fails(box, Arrays.copyOf(a, 10)) && fails(box, null) && fails(box, new byte[0]), "short and empty blobs fail");
        check(fails(new AesGcmBox(keys, "label.two"), a), "a blob sealed under another label does not open");
        box.destroy();
        check(keys.deleted && fails(box, a), "after destroy nothing opens");
        check(plain.length == TEXT.length(), "the input was not changed");
    }

    private static boolean fails(KeyBox box, byte[] data) {
        try {
            box.open(data);
            return false;
        } catch (GeneralSecurityException | RuntimeException e) {
            return true;
        }
    }

    // ------------------------------------------------------------------ rules for the source

    private static void sources() throws Exception {
        section("source rules: no log, no em dash, nothing printed");
        File root = new File(System.getProperty("link.root", "link"));
        File src = new File(root, "src");
        if (!src.isDirectory()) src = new File("link/src");
        check(src.isDirectory(), "found the source folder");
        final int[] files = {0};
        final StringBuilder bad = new StringBuilder();
        scan(src, files, bad);
        File doc = new File(root, "../docs/visor-link.md");
        if (doc.isFile()) {
            String d = new String(Files.readAllBytes(doc.toPath()), StandardCharsets.UTF_8);
            if (d.indexOf('\u2014') >= 0) bad.append("em dash in docs/visor-link.md\n");
        }
        check(files[0] > 40, "scanned " + files[0] + " source files");
        check(bad.length() == 0, "no android.util.Log, System.out, printStackTrace or em dash in the app source: " + bad);
    }

    private static void scan(File dir, int[] files, StringBuilder bad) throws IOException {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) { scan(f, files, bad); continue; }
            if (!f.getName().endsWith(".java")) continue;
            files[0]++;
            String t = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            if (t.contains("android.util.Log") || t.contains("System.out") || t.contains("printStackTrace") || t.contains("Log.d(") || t.contains("Log.e(")) bad.append(f.getName()).append(" logs\n");
            if (t.indexOf('\u2014') >= 0) bad.append(f.getName()).append(" has an em dash\n");
        }
    }
}
