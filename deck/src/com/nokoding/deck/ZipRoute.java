package com.nokoding.deck;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 2.50: PUT /zip, a whole pack zip from Visor Link. NoteServer has already checked the sender's address, the rate and the
 * token. The body goes to a hidden part file, then the same code that installs a zip dropped into a folder (PackZip)
 * installs it, and the zip is deleted. Pure Java, so the JVM tests run it behind a real socket. docs/packs-protocol.md
 * lists the headers and answers. Part of the receiver: the public build leaves every Zip*.java out (tools/build.sh).
 */
final class ZipRoute {
    private ZipRoute() {}

    /** What Deck's Android side does. Tests use a fake. */
    interface Host {
        /** Deck's files folder. The upload is staged in a hidden folder inside it. */
        File base();
        /** The bytes free where base() is. */
        long free();
        /** A pack is in place. use = make it the current one. */
        void installed(String kind, String name, boolean use);
    }

    static final String INCOMING = ".incoming";
    /** Kept free after the zip and what comes out of it. */
    static final long SPARE = 16L * 1024 * 1024;
    /** A sender that trickles bytes does not hold the one upload slot for ever. */
    static final long MAX_MS = 10 * 60 * 1000;
    static final long MAX_ANY = Math.max(PackZip.SOUND.maxZip, Math.max(PackZip.ICONS.maxZip, PackZip.WALLPAPERS.maxZip));

    private static final AtomicBoolean BUSY = new AtomicBoolean();

    private static PackRoutes.Reply err(int status, String code, String msg) {
        try {
            return new PackRoutes.Reply(status, new JSONObject().put("error", msg).put("code", code).toString());
        } catch (Exception impossible) {
            return new PackRoutes.Reply(status, "{\"error\":\"error\"}");
        }
    }

    static PackZip.Rules rules(String kind) {
        return ZipKind.ICON.equals(kind) ? PackZip.ICONS : ZipKind.WALLPAPER.equals(kind) ? PackZip.WALLPAPERS : PackZip.SOUND;
    }

    static String folder(String kind) {
        return ZipKind.ICON.equals(kind) ? "icons" : ZipKind.WALLPAPER.equals(kind) ? "wallpapers" : "soundpacks";
    }

    /** The zip's name from the header, safe to use as a file and folder name, without ".zip". */
    static String baseName(String header) {
        String s = header == null ? "" : header;
        try {
            s = URLDecoder.decode(s, "UTF-8");
        } catch (IOException | IllegalArgumentException bad) {
            s = "";
        }
        String n = PackZip.cleanName(PackZip.baseName(s.trim()));
        return n.isEmpty() ? "pack" : n;
    }

    /** Reads and drops what is left of a refused body, so the phone can read the answer. */
    private static void drain(InputStream in, long left) {
        byte[] buf = new byte[8192];
        long end = System.currentTimeMillis() + 30000;
        try {
            long todo = Math.min(left, MAX_ANY);
            while (todo > 0 && System.currentTimeMillis() < end) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, todo));
                if (n < 0) return;
                todo -= n;
            }
        } catch (IOException ignored) {
            // the phone went away
        }
    }

    private static PackRoutes.Reply refuse(InputStream in, long left, int status, String code, String msg) {
        drain(in, left);
        return err(status, code, msg);
    }

    /** Handles one request. Never throws. */
    static PackRoutes.Reply handle(Host host, NoteHttp.Head head, InputStream in) {
        try {
            long len = head.contentLength;
            if (!"PUT".equals(head.method)) return refuse(in, len, 405, "method", "use PUT");
            if (len < 0) return err(411, "no_length", "length required");
            String kind = head.header("X-Zip-Kind");
            if (kind == null) kind = ZipKind.AUTO;
            if (!kind.equals(ZipKind.AUTO) && !kind.equals(ZipKind.SOUND) && !kind.equals(ZipKind.ICON) && !kind.equals(ZipKind.WALLPAPER)) {
                return refuse(in, len, 400, "bad_kind", "unknown kind of pack");
            }
            long cap = kind.equals(ZipKind.AUTO) ? MAX_ANY : rules(kind).maxZip;
            if (len > cap) return refuse(in, len, 413, "too_big", "ZIP OVER " + (cap >> 20) + " MB");
            if (!BUSY.compareAndSet(false, true)) return refuse(in, len, 409, "busy", "THE TV IS ALREADY TAKING A ZIP");
            try {
                return take(host, head, in, len, kind);
            } finally {
                BUSY.set(false);
            }
        } catch (Throwable t) {
            return err(500, "error", "the TV could not handle this");
        }
    }

    private static void clear(File stage) {
        File[] old = stage.listFiles();
        if (old != null) for (File f : old) if (f.isFile()) f.delete();
    }

    private static PackRoutes.Reply take(Host host, NoteHttp.Head head, InputStream in, long len, String kind) throws Exception {
        File base = host.base();
        File stage = new File(base, INCOMING);
        if (!stage.isDirectory() && !stage.mkdirs()) return refuse(in, len, 500, "error", "THE TV CANNOT WRITE THE FILE");
        clear(stage);   // a part left by a box that lost power
        // the zip, and at least as much again for what comes out of it
        if (host.free() < len * 2 + SPARE) return refuse(in, len, 507, "space", "NOT ENOUGH SPACE ON THE TV");
        File part = new File(stage, ".part");
        try {
            CRC32 crc = new CRC32();
            byte[] buf = new byte[16 * 1024];
            long got = 0, end = System.currentTimeMillis() + MAX_MS;
            try (OutputStream o = new FileOutputStream(part)) {
                while (got < len) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, len - got));
                    if (n < 0) return err(400, "cut", "the upload was cut off");
                    if (got < 4) {
                        for (int i = (int) got; i < 4 && i - got < n; i++) {
                            byte b = buf[(int) (i - got)];
                            boolean ok = i == 0 ? b == 'P' : i == 1 ? b == 'K' : i == 2 ? b == 3 || b == 5 : b == 4 || b == 6;
                            if (!ok) return refuse(in, len - got - n, 415, "not_zip", "THIS IS NOT A ZIP FILE");
                        }
                    }
                    o.write(buf, 0, n);
                    crc.update(buf, 0, n);
                    got += n;
                    if (System.currentTimeMillis() > end) return err(400, "slow", "the upload took too long");
                }
            } catch (IOException e) {
                return err(400, "cut", "the upload was cut off");
            }
            if (got < 4) return err(415, "not_zip", "THIS IS NOT A ZIP FILE");
            File zip = new File(stage, baseName(head.header("X-Zip-Name")) + ".zip");
            if (!part.renameTo(zip)) return err(500, "error", "THE TV CANNOT WRITE THE FILE");
            // the same bytes sent again get the same marker, so the sounds picked on the TV are kept (SmartPacks.keepSaved)
            zip.setLastModified(crc.getValue() * 1000L);
            return install(host, head, zip, kind);
        } finally {
            clear(stage);
        }
    }

    private static PackRoutes.Reply install(Host host, NoteHttp.Head head, File zip, String kind) throws Exception {
        // asked first: ZipFile refuses to open such a zip and does not say why
        if (ZipKind.encrypted(zip)) return err(415, "install", "THE ZIP HAS A PASSWORD");
        List<String> names = new ArrayList<>();
        try (ZipFile zf = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                names.add(en.nextElement().getName());
                if (names.size() > ZipKind.MAX_ENTRIES) return err(415, "install", "TOO MANY FILES IN THE ZIP");
            }
        } catch (IOException | RuntimeException bad) {
            return err(415, "install", "THE TV CANNOT READ THIS ZIP");
        }
        if (names.isEmpty()) return err(415, "install", "THE ZIP IS EMPTY");
        if (ZipKind.onlyZips(names)) return err(415, "install", "THERE ARE ZIPS INSIDE. UNPACK IT FIRST");
        if (kind.equals(ZipKind.AUTO)) {
            kind = ZipKind.detect(names);
            if (kind.isEmpty()) return err(422, "kind", "SOUNDS, ICONS OR WALLPAPER?");
        }
        File dir = new File(host.base(), folder(kind));
        if (!dir.isDirectory() && !dir.mkdirs()) return err(500, "error", "THE TV CANNOT WRITE THE FILE");
        // zips dropped into the folder by hand, by the pack each one made: the next look at the folder must not undo this one
        HashMap<String, StringBuilder> dropped = new HashMap<>();
        for (File z : PackZip.zips(dir)) {
            String as = PackZip.installedAs(z, dir);
            if (as == null) continue;
            StringBuilder b = dropped.get(as);
            if (b == null) dropped.put(as, b = new StringBuilder());
            b.append(PackZip.markerText(z));
        }
        PackZip.Result r = PackZip.extract(zip, dir, rules(kind), PackSlots.PREFIX);
        if (!r.ok) return err(415, "install", r.error);
        StringBuilder older = dropped.get(r.name);
        if (older != null) PackZip.superseded(new File(dir, r.name), older.toString());
        boolean use = "1".equals(head.header("X-Zip-Use"));
        host.installed(kind, r.name, use);
        int review = 0;
        if (kind.equals(ZipKind.SOUND)) {
            File pack = new File(dir, r.name);
            if (SmartPacks.needs(pack)) {
                review = SoundMap.EVENTS.length - SoundMap.resolve(r.name, SmartPacks.files(pack), SmartPacks.json(pack)).found();
            }
        }
        return new PackRoutes.Reply(200, new JSONObject().put("ok", true).put("id", ZipShelf.id(kind, r.name)).put("kind", kind).put("name", r.name)
                .put("files", r.files).put("used", use).put("review", review).toString());
    }
}
