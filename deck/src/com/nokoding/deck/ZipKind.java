package com.nokoding.deck;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 2.50 a zip sent from the phone: what it is, from the names of its entries. Nothing is unpacked here. Visor Link has the
 * same rules in its own ZipPeek, so the phone and the TV say the same thing about one zip. Pure Java.
 * Part of the receiver: the public build leaves every Zip*.java out (tools/build.sh).
 */
final class ZipKind {
    private ZipKind() {}

    static final String AUTO = "auto", SOUND = "sound", ICON = "icon", WALLPAPER = "wallpaper";
    /** More entries than any pack has. A zip with more is refused before anything is listed or unpacked. */
    static final int MAX_ENTRIES = 4000;

    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");

    /** A folder, a dot file or a Mac's own extra: never counted. */
    private static String file(String entry) {
        if (entry == null) return null;
        String n = entry.replace('\\', '/');
        if (n.isEmpty() || n.endsWith("/")) return null;
        for (String s : n.split("/")) if (s.equals("__MACOSX") || (s.startsWith(".") && !s.equals(".") && !s.equals(".."))) return null;
        return n.substring(n.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean ends(String n, String... exts) {
        for (String e : exts) if (n.endsWith(e) && n.length() > e.length()) return true;
        return false;
    }

    private static boolean audio(String n) { return ends(n, SoundMap.EXTS); }

    private static boolean image(String n) { return ends(n, ".png", ".webp", ".jpg", ".jpeg", ".gif"); }

    /** An image named like an Android package: com.netflix.ninja.png. */
    static boolean packageImage(String name) {
        if (name == null || !ends(name.toLowerCase(Locale.ROOT), ".png", ".webp")) return false;
        String stem = name.substring(0, name.lastIndexOf('.'));
        return stem.length() <= 200 && PACKAGE.matcher(stem).matches();
    }

    /** SOUND, ICON or WALLPAPER, or "" when it is not clear. */
    static String detect(List<String> entries) {
        int all = 0, audio = 0, video = 0, images = 0, packaged = 0;
        boolean packJson = false, wallJson = false;
        for (String e : entries) {
            String n = file(e);
            if (n == null) continue;
            all++;
            if (n.equals("pack.json")) packJson = true;
            else if (n.equals("wallpaper.json")) wallJson = true;
            else if (audio(n)) audio++;
            else if (ends(n, ".mp4")) video++;
            else if (image(n)) {
                images++;
                if (packageImage(e.substring(Math.max(e.lastIndexOf('/'), e.lastIndexOf('\\')) + 1))) packaged++;
            }
        }
        if (packJson || wallJson) return packJson && wallJson ? "" : packJson ? SOUND : WALLPAPER;
        if (video > 0 && audio == 0) return WALLPAPER;
        if (audio * 2 > all) return SOUND;
        if (images * 2 > all && packaged * 2 > images) return ICON;
        return "";
    }

    /** True when the zip holds zips and nothing a pack is made of. */
    static boolean onlyZips(List<String> entries) {
        boolean zips = false;
        for (String e : entries) {
            String n = file(e);
            if (n == null) continue;
            if (audio(n) || image(n) || ends(n, ".mp4")) return false;
            if (ends(n, ".zip")) zips = true;
        }
        return zips;
    }

    private static int u16(byte[] b, int at) { return (b[at] & 255) | (b[at + 1] & 255) << 8; }

    private static long u32(byte[] b, int at) { return u16(b, at) | (long) u16(b, at + 2) << 16; }

    /** True when the zip's own list says an entry has a password. False when the list cannot be read. */
    static boolean encrypted(File zip) {
        try (RandomAccessFile f = new RandomAccessFile(zip, "r")) {
            long len = f.length();
            byte[] tail = new byte[(int) Math.min(len, 22 + 65535)];
            f.seek(len - tail.length);
            f.readFully(tail);
            for (int i = tail.length - 22; i >= 0; i--) {
                if (u32(tail, i) != 0x06054b50L) continue;
                long size = u32(tail, i + 12), at = len - tail.length + i - size;
                if (at < 0 || size > 4L * 1024 * 1024) return false;
                byte[] list = new byte[(int) size];
                f.seek(at);
                f.readFully(list);
                for (int p = 0; p + 46 <= list.length && u32(list, p) == 0x02014b50L;
                        p += 46 + u16(list, p + 28) + u16(list, p + 30) + u16(list, p + 32)) {
                    if ((u16(list, p + 8) & 1) != 0) return true;
                }
                return false;
            }
        } catch (IOException | RuntimeException ignored) {
            // not a zip we can read: the install says so
        }
        return false;
    }
}
