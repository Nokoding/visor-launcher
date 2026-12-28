package com.nokoding.deck;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 2.58: downloads Spotify's TV app from one source after another and checks it before anything is installed. A file is
 * an APK, or an XAPK (a zip of APKs, only the .apk entries are read), or a source names a base APK and its splits.
 * Every APK must carry the package name com.spotify.tv.android, and the base APK must have exactly one current signer,
 * Spotify's TV certificate. A split cannot be read by itself on Android; Android's installer refuses a session whose
 * splits are signed differently from the base, so they are held to the same one. Pure Java: the network, the
 * certificate reading and the box's facts are passed in. Nothing is sent about the user.
 */
final class SpotGet {
    private SpotGet() {}

    static final String PKG = "com.spotify.tv.android";
    /** SHA-256 of Spotify's TV signing certificate. */
    static final String CERT = "fd450f5f94b9dba0ae7f6b19e0b512e041ea7fc2cc291b71737b319ba7f4b3d4";

    static final long MIN = 1024 * 1024, MAX = 150L * 1024 * 1024, MAX_OPENED = 300L * 1024 * 1024, SPARE = 50L * 1024 * 1024;
    static final int REDIRECTS = 5, ENTRIES = 500, APKS = 80, TIMEOUT_MS = 20_000, MANIFEST_MAX = 1024 * 1024, META_MAX = 4 * 1024 * 1024;

    static final int OK = 0, NOT_THERE = 1, TOO_BIG = 2, NO_SPACE = 3, BAD_FILE = 4, NOT_SPOTIFY = 5, CANCELLED = 6, OFFLINE = 7,
            ABORTED = 8, INSTALL_FAILED = 9, WRONG_INSTALLED = 10, NONE = 11;

    static final SpotSource[] SOURCES = {new SpotSourceAptoide(), new SpotSourcePure(), new SpotSourceDirect()};

    static String words(int why) {
        switch (why) {
            case NO_SPACE: return "NOT ENOUGH FREE SPACE ON THIS TV";
            case NOT_SPOTIFY: return "THIS FILE IS NOT SIGNED BY SPOTIFY. NOTHING WAS INSTALLED";
            case OFFLINE: return "NO INTERNET";
            case ABORTED: return "THE INSTALL WAS CANCELLED. NOTHING WAS INSTALLED";
            case INSTALL_FAILED: return "ANDROID DID NOT INSTALL IT";
            case WRONG_INSTALLED: return "THIS SPOTIFY IS NOT SIGNED BY SPOTIFY. VISOR WILL NOT OPEN IT";
            case NOT_THERE:
            case TOO_BIG:
            case BAD_FILE:
            case NONE: return "NO SOURCE HAS IT FOR THIS TV RIGHT NOW. TRY A STORE BELOW";
            default: return "";
        }
    }

    /** What Android says about one APK file or about the installed app. */
    static final class Info {
        final String pkg, version;
        /** The current signers, the certificates' own bytes. */
        final List<byte[]> signers;
        final boolean several;

        Info(String pkg, String version, List<byte[]> signers, boolean several) {
            this.pkg = pkg;
            this.version = version;
            this.signers = signers;
            this.several = several;
        }
    }

    interface Inspector {
        /** Null when Android cannot read the file. */
        Info read(File apk);
    }

    /** What the box needs from the splits. */
    static final class Box {
        final String[] abis;
        final int dpi;
        final String language;

        Box(String[] abis, int dpi, String language) {
            this.abis = abis;
            this.dpi = dpi;
            this.language = language;
        }
    }

    static final class Part {
        final String url, md5;
        /** -1 when the source does not say. */
        final long size;

        Part(String url, long size, String md5) {
            this.url = url;
            this.size = size;
            this.md5 = md5;
        }
    }

    static final class Plan {
        final List<Part> parts;
        final String version;

        Plan(List<Part> parts, String version) {
            this.parts = parts;
            this.version = version;
        }
    }

    static final class Reply {
        final int status;
        final String location, type;
        /** -1 when not said. */
        final long length;
        final InputStream body;

        Reply(int status, String location, String type, long length, InputStream body) {
            this.status = status;
            this.location = location;
            this.type = type;
            this.length = length;
            this.body = body;
        }
    }

    interface Net {
        /** One request, no redirect followed. */
        Reply get(URL u, String[][] headers) throws IOException;
    }

    interface Space {
        long free();
    }

    interface Progress {
        /** total is -1 when the server did not say. */
        void at(long got, long total);
        void another();
        void checking();
    }

    static final class Result {
        final int why;
        /** The APKs to install, the base first. */
        final List<File> apks;
        final String version, source;
        final long size;

        Result(int why, List<File> apks, String version, long size, String source) {
            this.why = why;
            this.apks = apks;
            this.version = version;
            this.size = size;
            this.source = source;
        }
    }

    static final Net HTTPS = (u, headers) -> {
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "Deck");
        c.setRequestProperty("Accept-Encoding", "identity");
        for (String[] h : headers) c.setRequestProperty(h[0], h[1]);
        int code = c.getResponseCode();
        InputStream body = code == 200 ? c.getInputStream() : null;
        if (body == null) c.disconnect();
        return new Reply(code, c.getHeaderField("Location"), c.getContentType(), c.getContentLengthLong(), body);
    };

    /** The network as one source may use it: its hosts only, redirects followed by hand. */
    static final class Web {
        private final Net net;
        private final SpotSource source;
        /** True once any server answered. */
        boolean heard;

        Web(Net net, SpotSource source) {
            this.net = net;
            this.source = source;
        }

        /** The 200 answer, or null. */
        Reply open(String url, String[][] headers) throws IOException {
            try {
                URL u = new java.net.URI(url).toURL();
                for (int hop = 0; ; hop++) {
                    if (!source.allows(u)) return null;
                    Reply r = net.get(u, headers);
                    heard = true;
                    if (r.status < 300 || r.status >= 400) return r.status == 200 && r.body != null ? r : null;
                    if (hop >= REDIRECTS || r.location == null || r.location.length() > 2000) return null;
                    u = u.toURI().resolve(new java.net.URI(r.location.replace(" ", "%20"))).toURL();
                }
            } catch (java.net.URISyntaxException | IllegalArgumentException e) {
                return null;
            }
        }

        /** A short answer whole, empty when it is not to be had. */
        byte[] bytes(String url, String[][] headers) throws IOException {
            Reply r = open(url, headers);
            if (r == null) return new byte[0];
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (InputStream in = r.body) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (b.size() + n > META_MAX) return new byte[0];
                    b.write(buf, 0, n);
                }
            }
            return b.toByteArray();
        }
    }

    private static Result failed(int why) { return new Result(why, new ArrayList<File>(), "", 0, ""); }

    /**
     * Tries the sources in order, downloading into dir. dir is the caller's to delete afterwards, whatever this returns.
     * A wrong signature ends it: no other source is asked. min, max and cert are MIN, MAX and CERT outside the tests.
     */
    static Result run(SpotSource[] sources, Net net, Inspector inspector, Box box, File dir, Space space, Progress progress,
                      AtomicBoolean cancel, long min, long max, String cert) {
        boolean heard = false;
        for (int s = 0; s < sources.length; s++) {
            SpotSource source = sources[s];
            if (s > 0) progress.another();
            Web web = new Web(net, source);
            List<Plan> plans;
            try {
                plans = source.plans(web, box);
            } catch (IOException e) {
                plans = new ArrayList<>();
            }
            for (Plan plan : plans) {
                if (cancel.get()) return failed(CANCELLED);
                empty(dir);
                Result r = one(web, plan, source.name(), inspector, box, dir, space, progress, cancel, min, max, cert);
                if (cancel.get()) return failed(CANCELLED);
                if (r.why == OK) return r;
                if (r.why == NOT_SPOTIFY || r.why == NO_SPACE) return new Result(r.why, r.apks, "", 0, source.name());
            }
            heard |= web.heard;
            if (cancel.get()) return failed(CANCELLED);
        }
        return failed(heard ? NONE : OFFLINE);
    }

    private static void empty(File dir) {
        File[] f = dir.listFiles();
        if (f != null) for (File x : f) x.delete();
    }

    private static Result one(Web web, Plan plan, String source, Inspector inspector, Box box, File dir, Space space,
                              Progress progress, AtomicBoolean cancel, long min, long max, String cert) {
        long all = 0;
        for (Part p : plan.parts) all = all < 0 || p.size < 0 ? -1 : all + p.size;
        if (all > max) return failed(TOO_BIG);
        List<File> files = new ArrayList<>();
        long done = 0;
        try {
            for (int k = 0; k < plan.parts.size(); k++) {
                Part p = plan.parts.get(k);
                Reply r = web.open(p.url, new String[0][]);
                if (r == null) return failed(NOT_THERE);
                File to = new File(dir, "get" + k + ".apk");
                try (InputStream in = r.body) {
                    if (r.type != null && r.type.toLowerCase(Locale.ROOT).startsWith("text/")) return failed(NOT_THERE);
                    if (r.length > max - done) return failed(TOO_BIG);
                    // the files, the unpacked APKs and the installer's copy
                    long expect = all > 0 ? all : r.length > 0 ? r.length : max;
                    if (space.free() < expect * 3 + SPARE) return failed(NO_SPACE);
                    MessageDigest md5 = digest("MD5");
                    long got = 0;
                    try (OutputStream out = new FileOutputStream(to)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            if (cancel.get()) return failed(CANCELLED);
                            // every zip starts with PK; a web page does not
                            if (got == 0 && (n < 2 || buf[0] != 'P' || buf[1] != 'K')) return failed(NOT_THERE);
                            got += n;
                            if (done + got > max) return failed(TOO_BIG);
                            out.write(buf, 0, n);
                            md5.update(buf, 0, n);
                            progress.at(done + got, all > 0 ? all : plan.parts.size() == 1 ? r.length : -1);
                        }
                    }
                    // the first file is the app itself; a split may be small
                    if ((k == 0 && got < min) || (r.length >= 0 && got != r.length) || (p.size >= 0 && got != p.size)) return failed(NOT_THERE);
                    if (!p.md5.isEmpty() && !p.md5.equalsIgnoreCase(hex(md5.digest()))) return failed(BAD_FILE);
                    done += got;
                    files.add(to);
                }
            }
        } catch (java.net.UnknownHostException | java.net.ConnectException | java.net.NoRouteToHostException e) {
            return failed(OFFLINE);
        } catch (IOException e) {
            return failed(space.free() < SPARE ? NO_SPACE : OFFLINE);
        }
        progress.checking();
        return check(files, plan.version, source, dir, inspector, box, space, cancel, cert);
    }

    // ------------------------------------------------------------------ the checks

    private static boolean unsafe(String n) {
        return n.isEmpty() || n.indexOf('\0') >= 0 || PackZip.classify(n, n.endsWith("/")) == PackZip.UNSAFE;
    }

    /** An XAPK is unpacked into dir; anything else is the APK itself. OK with the APKs, or why not. */
    private static int unpack(File file, List<File> apks, File dir, Space space, AtomicBoolean cancel) {
        try (ZipFile zip = new ZipFile(file)) {
            if (zip.getEntry("AndroidManifest.xml") != null) {
                apks.add(file);
                return OK;
            }
            List<ZipEntry> inside = new ArrayList<>();
            int count = 0;
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry z = e.nextElement();
                String n = z.getName();
                if (++count > ENTRIES || unsafe(n)) return BAD_FILE;
                if (!z.isDirectory() && n.toLowerCase(Locale.ROOT).endsWith(".apk")) inside.add(z);
            }
            if (inside.isEmpty() || inside.size() > APKS || ZipKind.encrypted(file)) return BAD_FILE;
            long total = 0;
            for (ZipEntry z : inside) {
                // the name in the zip is never used for the file on the TV
                File out = new File(dir, "part" + apks.size() + ".apk");
                byte[] buf = new byte[65536];
                try (InputStream in = zip.getInputStream(z); OutputStream o = new FileOutputStream(out)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > MAX_OPENED) return TOO_BIG;
                        if (cancel.get()) return CANCELLED;
                        o.write(buf, 0, n);
                    }
                }
                apks.add(out);
            }
            return OK;
        } catch (IOException | RuntimeException bad) {
            return space.free() < SPARE ? NO_SPACE : BAD_FILE;
        }
    }

    private static Result check(List<File> files, String said, String source, File dir, Inspector inspector, Box box, Space space,
                                AtomicBoolean cancel, String cert) {
        List<File> apks = new ArrayList<>();
        if (files.size() == 1) {
            int why = unpack(files.get(0), apks, dir, space, cancel);
            if (why != OK) return failed(why);
        } else {
            apks.addAll(files);
        }
        File base = null;
        String version = "";
        List<String> splits = new ArrayList<>();
        List<File> splitFiles = new ArrayList<>();
        for (File f : apks) {
            Manifest m = manifest(f);
            if (m == null) return failed(BAD_FILE);
            if (!PKG.equals(m.pkg)) return failed(NOT_SPOTIFY);
            if (m.split.isEmpty()) {
                if (base != null) return failed(BAD_FILE);
                base = f;
                Info i = inspector.read(f);
                if (!spotify(i, cert)) return failed(NOT_SPOTIFY);
                version = plainVersion(i.version);
            } else {
                Info i = inspector.read(f);
                if (i != null && !spotify(i, cert)) return failed(NOT_SPOTIFY);
                splits.add(m.split);
                splitFiles.add(f);
            }
        }
        if (base == null) return failed(BAD_FILE);
        List<Integer> take = choose(splits, box);
        // never half an app
        if (take == null) return failed(BAD_FILE);
        List<File> out = new ArrayList<>();
        out.add(base);
        for (int i : take) out.add(splitFiles.get(i));
        long size = 0;
        for (File f : out) size += f.length();
        return new Result(OK, out, version.equals("UNKNOWN") ? plainVersion(said) : version, size, source);
    }

    /** Spotify's package, exactly one current signer, and it is Spotify's certificate. */
    static boolean spotify(Info i) { return spotify(i, CERT); }

    static boolean spotify(Info i, String cert) {
        if (i == null || !PKG.equals(i.pkg) || i.several || i.signers == null || i.signers.size() != 1 || i.signers.get(0) == null) return false;
        return MessageDigest.isEqual(digest("SHA-256").digest(i.signers.get(0)), bytes(cert));
    }

    static MessageDigest digest(String kind) {
        try {
            return MessageDigest.getInstance(kind);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] bytes(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        return out;
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }

    /** A version name fit for a log line. */
    static String plainVersion(String v) {
        return v != null && v.matches("[0-9A-Za-z._-]{1,30}") ? v : "UNKNOWN";
    }

    // ------------------------------------------------------------------ which splits

    private static final String[] ABI = {"armeabi", "armeabi_v7a", "arm64_v8a", "x86", "x86_64", "mips", "mips64"};
    private static final String[] DENSITY = {"ldpi", "mdpi", "tvdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};
    private static final int[] DPI = {120, 160, 213, 240, 320, 480, 640};

    private static String value(String split) {
        int at = split.lastIndexOf("config.");
        return at >= 0 ? split.substring(at + 7) : "";
    }

    /** "abi", "dpi", "lang" or "" for a split's name. */
    static String kind(String split) {
        String v = value(split);
        return has(ABI, v) ? "abi" : has(DENSITY, v) ? "dpi" : v.matches("[a-z]{2,3}") ? "lang" : "";
    }

    /**
     * Which splits go in: the box's best ABI, the nearest density, its language (else English, else none: it is not
     * needed). Null when there are ABI splits and none fits this box. A split that is none of the three goes in.
     */
    static List<Integer> choose(List<String> names, Box box) {
        boolean anyAbi = false;
        for (String n : names) anyAbi |= kind(n).equals("abi");
        String abi = null;
        for (String a : box.abis) {
            String v = a.replace('-', '_');
            for (String n : names) if (abi == null && kind(n).equals("abi") && value(n).equals(v)) abi = v;
        }
        if (anyAbi && abi == null) return null;
        String dpi = null, lang = null;
        int near = Integer.MAX_VALUE;
        for (String n : names) {
            if (kind(n).equals("dpi")) {
                for (int i = 0; i < DENSITY.length; i++) {
                    if (DENSITY[i].equals(value(n)) && Math.abs(DPI[i] - box.dpi) < near) { near = Math.abs(DPI[i] - box.dpi); dpi = DENSITY[i]; }
                }
            }
            if (kind(n).equals("lang") && (value(n).equals(box.language) || (lang == null && value(n).equals("en")))) lang = value(n);
        }
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String k = kind(names.get(i));
            if (k.isEmpty() || value(names.get(i)).equals(k.equals("abi") ? abi : k.equals("dpi") ? dpi : lang)) out.add(i);
        }
        return out;
    }

    private static boolean has(String[] list, String s) {
        for (String x : list) if (x.equals(s)) return true;
        return false;
    }

    // ------------------------------------------------------------------ the package and split names

    static final class Manifest {
        final String pkg, split;
        Manifest(String pkg, String split) { this.pkg = pkg; this.split = split; }
    }

    static Manifest manifest(File apk) {
        try (ZipFile z = new ZipFile(apk)) {
            ZipEntry e = z.getEntry("AndroidManifest.xml");
            if (e == null) return null;
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (InputStream in = z.getInputStream(e)) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (b.size() + n > MANIFEST_MAX) return null;
                    b.write(buf, 0, n);
                }
            }
            return parse(b.toByteArray());
        } catch (IOException | RuntimeException bad) {
            return null;
        }
    }

    private static int u16(byte[] b, int at) { return (b[at] & 255) | (b[at + 1] & 255) << 8; }

    private static int u32(byte[] b, int at) { return u16(b, at) | u16(b, at + 2) << 16; }

    /** The first element of Android's binary XML: its "package" and "split" attributes. Null when it is not that. */
    static Manifest parse(byte[] b) {
        try {
            if (u16(b, 0) != 0x0003) return null;
            String[] strings = null;
            for (int at = u16(b, 2); at + 8 <= b.length; ) {
                int type = u16(b, at), head = u16(b, at + 2), size = u32(b, at + 4);
                if (size < 8 || size > b.length - at) return null;
                if (type == 0x0001) {
                    strings = strings(b, at);
                } else if (type == 0x0102) {
                    if (strings == null) return null;
                    int ext = at + head;
                    if (!"manifest".equals(strings[u32(b, ext + 4)])) return null;
                    int first = ext + u16(b, ext + 8), each = u16(b, ext + 10), count = u16(b, ext + 12);
                    String pkg = "", split = "";
                    for (int i = 0; i < count; i++) {
                        int a = first + i * each;
                        // no namespace, a string value
                        if (u32(b, a) != -1 || u32(b, a + 8) == -1) continue;
                        String name = strings[u32(b, a + 4)], v = strings[u32(b, a + 8)];
                        if (name.equals("package")) pkg = v;
                        if (name.equals("split")) split = v;
                    }
                    return new Manifest(pkg, split);
                }
                at += size;
            }
            return null;
        } catch (RuntimeException bad) {
            return null;
        }
    }

    private static String[] strings(byte[] b, int at) {
        int count = u32(b, at + 8), flags = u32(b, at + 16), start = at + u32(b, at + 20), head = u16(b, at + 2);
        if (count < 0 || count > 20_000) throw new IllegalArgumentException("too many strings");
        boolean utf8 = (flags & 0x100) != 0;
        String[] out = new String[count];
        for (int i = 0; i < count; i++) {
            int p = start + u32(b, at + head + 4 * i);
            if (utf8) {
                p += (b[p] & 0x80) != 0 ? 2 : 1;
                int len = b[p] & 255;
                if ((len & 0x80) != 0) len = ((len & 0x7f) << 8) | (b[++p] & 255);
                out[i] = new String(b, p + 1, len, StandardCharsets.UTF_8);
            } else {
                int len = u16(b, p);
                if ((len & 0x8000) != 0) { p += 2; len = ((len & 0x7fff) << 16) | u16(b, p); }
                out[i] = new String(b, p + 2, len * 2, StandardCharsets.UTF_16LE);
            }
        }
        return out;
    }
}
