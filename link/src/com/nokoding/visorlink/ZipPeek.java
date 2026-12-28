package com.nokoding.visorlink;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 1.5: what is in a zip, from the names of its entries. Nothing is unpacked on the phone. The rules are the same as Deck
 * 2.50's ZipKind, so the phone and the TV say the same thing about one zip. The TV checks everything again. Pure Java.
 */
final class ZipPeek {
    private ZipPeek() {}

    static final String SOUND = "sound", ICON = "icon", WALLPAPER = "wallpaper";
    static final int MAX_ENTRIES = 4000;
    /** Deck's own caps for one pack zip (PackZip). */
    static final long MAX_SOUND = 32L << 20, MAX_ICON = 64L << 20, MAX_WALL = 49L << 20;
    static final long MAX_ANY = MAX_ICON;

    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");
    private static final String[] AUDIO = {".wav", ".ogg", ".mp3", ".m4a"};

    static final class Look {
        /** Why it cannot be sent, or "". */
        String problem = "";
        /** SOUND, ICON, WALLPAPER, or "" when the person has to say. */
        String kind = "";
    }

    static long cap(String kind) {
        return SOUND.equals(kind) ? MAX_SOUND : WALLPAPER.equals(kind) ? MAX_WALL : MAX_ANY;
    }

    static String overCap(long cap) { return "THE ZIP IS OVER " + (cap >> 20) + " MB"; }

    private static Look no(String why) {
        Look l = new Look();
        l.problem = why;
        return l;
    }

    static Look look(File zip) {
        if (zip.length() > MAX_ANY) return no(overCap(MAX_ANY));
        byte[] start = new byte[4];
        try (RandomAccessFile f = new RandomAccessFile(zip, "r")) {
            if (f.length() == 0) return no("THE FILE IS EMPTY");
            f.readFully(start);
        } catch (IOException e) {
            return no("THIS IS NOT A ZIP FILE");
        }
        if (start[0] != 'P' || start[1] != 'K') return no("THIS IS NOT A ZIP FILE");
        // asked first: ZipFile refuses to open such a zip and does not say why
        if (encrypted(zip)) return no("THE ZIP HAS A PASSWORD");
        List<String> names = new ArrayList<String>();
        try (ZipFile zf = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                names.add(en.nextElement().getName());
                if (names.size() > MAX_ENTRIES) return no("TOO MANY FILES IN THE ZIP");
            }
        } catch (IOException e) {
            return no("THIS ZIP CANNOT BE READ");
        } catch (RuntimeException e) {
            return no("THIS ZIP CANNOT BE READ");
        }
        boolean files = false;
        for (String n : names) if (file(n) != null) files = true;
        if (!files) return no("THE ZIP IS EMPTY");
        if (onlyZips(names)) return no("THERE ARE ZIPS INSIDE. UNPACK IT FIRST");
        Look l = new Look();
        l.kind = detect(names);
        if (!l.kind.isEmpty() && zip.length() > cap(l.kind)) return no(overCap(cap(l.kind)));
        return l;
    }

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

    private static boolean image(String n) { return ends(n, ".png", ".webp", ".jpg", ".jpeg", ".gif"); }

    static boolean packageImage(String name) {
        if (name == null || !ends(name.toLowerCase(Locale.ROOT), ".png", ".webp")) return false;
        String stem = name.substring(0, name.lastIndexOf('.'));
        return stem.length() <= 200 && PACKAGE.matcher(stem).matches();
    }

    static String detect(List<String> entries) {
        int all = 0, audio = 0, video = 0, images = 0, packaged = 0;
        boolean packJson = false, wallJson = false;
        for (String e : entries) {
            String n = file(e);
            if (n == null) continue;
            all++;
            if (n.equals("pack.json")) packJson = true;
            else if (n.equals("wallpaper.json")) wallJson = true;
            else if (ends(n, AUDIO)) audio++;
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

    static boolean onlyZips(List<String> entries) {
        boolean zips = false;
        for (String e : entries) {
            String n = file(e);
            if (n == null) continue;
            if (ends(n, AUDIO) || image(n) || ends(n, ".mp4")) return false;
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
        } catch (IOException e) {
            return false;
        } catch (RuntimeException e) {
            return false;
        }
        return false;
    }
}
