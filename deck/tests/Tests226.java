package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

/** 2.26 packs over Visor Link: slot rules, path tricks, the preset store and budget, eviction, activation, and the HTTP routes over a real socket. */
final class Tests226 {
    private Tests226() {}

    static final String ID1 = "a1b2c3d4e5f6", ID2 = "0123456789ab", ID3 = "deadbeef0001";
    static final String THEME = "{\"format\":1,\"name\":\"T\",\"colors\":{\"accent\":\"#FF2E97\",\"accent2\":\"#A855F7\",\"background\":\"#07040D\",\"panel\":\"#120A21\",\"text\":\"#F4EEFF\"}}";

    static void run() throws Exception {
        slots();
        paths();
        sniff();
        store();
        eviction();
        apply();
        routes();
        rows();
    }

    static byte[] fake(String ext, int total) {
        byte[] b = new byte[total];
        byte[] h;
        switch (ext) {
            case "png": h = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}; break;
            case "jpg": h = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}; break;
            case "wav": h = "RIFF\0\0\0\0WAVE".getBytes(StandardCharsets.ISO_8859_1); break;
            case "webp": h = "RIFF\0\0\0\0WEBP".getBytes(StandardCharsets.ISO_8859_1); break;
            case "ogg": h = "OggS".getBytes(StandardCharsets.ISO_8859_1); break;
            case "mp3": h = "ID3".getBytes(StandardCharsets.ISO_8859_1); break;
            case "m4a": h = "\0\0\0 ftypM4A ".getBytes(StandardCharsets.ISO_8859_1); break;
            default: h = new byte[0];
        }
        System.arraycopy(h, 0, b, 0, Math.min(h.length, total));
        return b;
    }

    static byte[] obj() { return "v 0 0 0\nv 1 0 0\nv 0 1 0\nv 0 0 1\nf 1 2 3\nf 1 2 4\n".getBytes(StandardCharsets.UTF_8); }

    static PackStore newStore(File base) {
        return new PackStore(new File(base, "packs"), new File(base, "soundpacks"), new File(base, "icons"), new File(base, "wallpapers"));
    }

    static void slots() {
        section("2.26 PackSlots: ids, names, slots, types, caps");
        check(PackSlots.validId(ID1) && PackSlots.validId("01234567") && PackSlots.validId("0123456789abcdef"), "ids of 8 to 16 lowercase hex");
        check(!PackSlots.validId("0123456") && !PackSlots.validId("0123456789abcdef0") && !PackSlots.validId("A1B2C3D4E5F6") && !PackSlots.validId("../abcdef12") && !PackSlots.validId(null) && !PackSlots.validId(""), "bad ids");
        check(PackSlots.validName("Night Drive") && PackSlots.validName("a") && PackSlots.validName("x.y-z_1") && PackSlots.validName("123456789012345678901234"), "good names");
        check(!PackSlots.validName("") && !PackSlots.validName(" a") && !PackSlots.validName(".a") && !PackSlots.validName("a/b") && !PackSlots.validName("a\\b") && !PackSlots.validName("a..b")
                && !PackSlots.validName("1234567890123456789012345") && !PackSlots.validName("a\0b") && !PackSlots.validName("café") && !PackSlots.validName(null), "bad names");
        String[] snd = PackSlots.soundSlots();
        check(snd.length == SoundMap.EVENTS.length + 1 && snd[snd.length - 1].equals("sound.call"), "one sound slot per Visor event, then CALL");
        boolean all = true;
        for (String s : snd) all &= PackSlots.kind(s) == PackSlots.K_SOUND;
        check(all && PackSlots.kind("sound.note") == PackSlots.K_SOUND && PackSlots.kind("sound.move") == PackSlots.K_SOUND, "every sound slot is a sound");
        check(PackSlots.kind("sound.nope") == PackSlots.K_NONE && PackSlots.kind("sound.") == PackSlots.K_NONE && PackSlots.kind("sound.../x") == PackSlots.K_NONE && PackSlots.kind(null) == PackSlots.K_NONE, "unknown sound slots");
        check(PackSlots.kind("icon.com.netflix.ninja") == PackSlots.K_ICON && PackSlots.kind("icon.") == PackSlots.K_NONE && PackSlots.kind("icon.a/b") == PackSlots.K_NONE && PackSlots.kind("icon..x") == PackSlots.K_NONE
                && PackSlots.kind("icon.a b") == PackSlots.K_NONE, "icon slots take a package name only");
        check(PackSlots.kind("theme") == PackSlots.K_THEME && PackSlots.kind("wallpaper.image") == PackSlots.K_WALL && PackSlots.kind("model.dualsense") == PackSlots.K_MODEL && PackSlots.kind("model.xbox") == PackSlots.K_MODEL
                && PackSlots.kind("model.other") == PackSlots.K_NONE && PackSlots.kind("wallpaper.video") == PackSlots.K_NONE, "theme, wallpaper and model slots, no video");
        check("m4a".equals(PackSlots.ext("sound.note", "M4A")) && PackSlots.ext("sound.note", "flac") == null && PackSlots.ext("sound.note", null) == null && PackSlots.ext("sound.note", "") == null, "sound extensions");
        check("jpg".equals(PackSlots.ext("wallpaper.image", "jpeg")) && PackSlots.ext("wallpaper.image", "gif") == null && PackSlots.ext("icon.a", "jpg") == null && "png".equals(PackSlots.ext("icon.a", ".png")), "image extensions");
        check("json".equals(PackSlots.ext("theme", null)) && PackSlots.ext("theme", "png") == null && "obj".equals(PackSlots.ext("model.xbox", "")) && PackSlots.ext("model.xbox", "stl") == null, "theme and model need no header");
        check(PackSlots.cap("sound.move") == 1048576 && PackSlots.cap("sound.call") == 2097152 && PackSlots.cap("icon.a") == 524288 && PackSlots.cap("theme") == 8192
                && PackSlots.cap("wallpaper.image") == 8388608 && PackSlots.cap("model.xbox") == 1572864 && PackSlots.cap("zzz") == 0, "caps");
        check("move.m4a".equals(PackSlots.fileName("sound.move", "m4a")) && "com.a.png".equals(PackSlots.fileName("icon.com.a", "png")) && "theme.json".equals(PackSlots.fileName("theme", "json"))
                && "wallpaper.jpg".equals(PackSlots.fileName("wallpaper.image", "jpg")) && "dualsense.obj".equals(PackSlots.fileName("model.dualsense", "obj")) && "xbox-one.obj".equals(PackSlots.fileName("model.xbox", "obj"))
                && PackSlots.fileName("sound.move", "exe") == null && PackSlots.fileName("../x", "wav") == null, "file names come only from checked parts");
        check(PackSlots.folder(ID1).equals("vl-" + ID1) && PackSlots.isPresetFolder("vl-" + ID1) && !PackSlots.isPresetFolder("vl-xyz") && !PackSlots.isPresetFolder("mine") && !PackSlots.isPresetFolder(null), "preset folder names");
    }

    static void paths() {
        section("2.26 PackSlots.parsePath: routes and path tricks");
        PackSlots.Path p = PackSlots.parsePath("/packs");
        check(p.shape == PackSlots.Path.LIST, "/packs");
        p = PackSlots.parsePath("/packs/" + ID1);
        check(p.shape == PackSlots.Path.PRESET && p.id.equals(ID1), "/packs/ID");
        p = PackSlots.parsePath("/packs/" + ID1 + "/sound.note");
        check(p.shape == PackSlots.Path.SLOT && p.slot.equals("sound.note"), "/packs/ID/SLOT");
        p = PackSlots.parsePath("/packs/" + ID1 + "/icon.com.netflix.ninja");
        check(p.shape == PackSlots.Path.SLOT && p.slot.equals("icon.com.netflix.ninja"), "an icon slot with dots");
        p = PackSlots.parsePath("/packs/" + ID1 + "/activate");
        check(p.shape == PackSlots.Path.ACTION && p.action.equals("activate"), "activate");
        p = PackSlots.parsePath("/packs/" + ID1 + "/favorite");
        check(p.shape == PackSlots.Path.ACTION && p.action.equals("favorite"), "favorite");
        check(PackSlots.parsePath("/packs/deactivate").shape == PackSlots.Path.DEACTIVATE, "deactivate");
        String[] bad = {"/packs/", "/packs//" + ID1, "/packs/" + ID1 + "/", "/packs/" + ID1 + "//sound.note", "/packs/../" + ID1, "/packs/" + ID1 + "/../../x", "/packs/" + ID1 + "/..",
                "/packs/%2e%2e/" + ID1, "/packs/" + ID1 + "/sound%2enote", "/packs/" + ID1 + "\\sound.note", "/packs/" + ID1 + "/sound.note/x", "/packs/" + ID1 + "/sound.nope",
                "/packs/xyz", "/packs/" + ID1 + "/icon.../x", "/packs/" + ID1 + "/sound.note\0", "/packs/" + ID1 + "/sound.note ", "/packs/" + ID1 + "/sound.note?x=1", "/packsx", "/pack", "/packs/./" + ID1,
                "/packs/" + ID1 + "/" + "a".repeat(300), "/packs/" + ID1 + "/icon." + "a".repeat(250), null, "", "/packs/" + ID1.toUpperCase(java.util.Locale.ROOT)};
        boolean allBad = true;
        String which = "";
        for (String s : bad) if (PackSlots.parsePath(s).shape != PackSlots.Path.BAD) { allBad = false; which += " " + s; }
        check(allBad, "tricks and wrong shapes are all BAD:" + which);
        check(PackSlots.isPacksPath("/packs") && PackSlots.isPacksPath("/packs/x") && !PackSlots.isPacksPath("/note") && !PackSlots.isPacksPath("/packsx") && !PackSlots.isPacksPath(null), "which paths belong to packs");
    }

    static void sniff() {
        section("2.26 PackSniff");
        boolean ok = true;
        for (String e : new String[]{"png", "jpg", "wav", "webp", "ogg", "mp3", "m4a"}) ok &= PackSniff.head(e, fake(e, 20), 16);
        check(ok, "each type is recognised by its first bytes");
        check(!PackSniff.head("png", fake("jpg", 20), 16) && !PackSniff.head("wav", fake("webp", 20), 16) && !PackSniff.head("m4a", fake("wav", 20), 16) && !PackSniff.head("jpg", new byte[20], 16), "a wrong type is refused");
        check(!PackSniff.head("png", new byte[0], 0) && !PackSniff.head("exe", fake("png", 20), 16) && !PackSniff.head(null, fake("png", 20), 16), "empty and unknown");
        check(PackSniff.head("mp3", new byte[]{(byte) 0xFF, (byte) 0xFB, 0, 0}, 4), "an mp3 frame without ID3");
        byte[] t = THEME.getBytes(StandardCharsets.UTF_8);
        check(PackSniff.text("json", t, t.length) && !PackSniff.text("json", "{}".getBytes(StandardCharsets.UTF_8), 2) && !PackSniff.text("json", "hello".getBytes(StandardCharsets.UTF_8), 5), "a theme must be a readable Visor theme");
        check(PackSniff.text("obj", obj(), obj().length) && !PackSniff.text("obj", "v 1 2 3\n".getBytes(StandardCharsets.UTF_8), 8) && !PackSniff.text("obj", new byte[100], 100), "an OBJ needs vertices and faces and no NUL bytes");
    }

    static long dirBytes(File d) {
        long t = 0;
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) t += f.isDirectory() ? dirBytes(f) : f.length();
        return t;
    }

    static PackStore.Res put(PackStore s, String id, String slot, String ext, byte[] b) {
        return s.putFile(id, slot, ext, new ByteArrayInputStream(b), b.length);
    }

    static void store() throws IOException {
        section("2.26 PackStore: presets, files, budget, part files, reload");
        File base = LogicTests.tempDir();
        PackStore s = newStore(base);
        long[] now = {1000};
        s.clock = () -> now[0];
        check(s.list().isEmpty() && s.used() == 0 && s.free() == PackStore.DEFAULT_BUDGET, "a new store is empty with a 64 MB budget");
        check(s.putPreset("zz", "x").status == 400 && s.putPreset(ID1, "../x").status == 400 && s.putPreset(ID1, null).status == 400, "bad id and bad name are 400");
        PackStore.Res r = s.putPreset(ID1, "Night Drive");
        check(r.ok() && r.created && s.get(ID1).name.equals("Night Drive"), "a preset is created");
        r = s.putPreset(ID1, "Night 2");
        check(r.ok() && !r.created && s.get(ID1).name.equals("Night 2") && s.count() == 1, "the same id renames");
        check(put(s, ID2, "sound.note", "m4a", fake("m4a", 100)).status == 404, "a file for a preset that is not there is 404");
        check(put(s, ID1, "sound.nope", "wav", fake("wav", 100)).status == 400 && put(s, ID1, "sound.note", "flac", fake("wav", 100)).status == 400
                && put(s, ID1, "../x", "wav", fake("wav", 100)).status == 400 && put(s, "zz", "sound.note", "wav", fake("wav", 100)).status == 400, "bad slot, extension or id are 400");
        check(s.putFile(ID1, "sound.note", "wav", new ByteArrayInputStream(new byte[0]), 0).status == 411 && s.putFile(ID1, "sound.note", "wav", new ByteArrayInputStream(new byte[0]), -1).status == 411, "no length is 411");
        r = s.putFile(ID1, "sound.move", "wav", new ByteArrayInputStream(new byte[10]), 1048577);
        check(r.status == 413 && r.max == 1048576 && s.used() == 0, "over the cap is 413 and nothing is read");
        r = put(s, ID1, "sound.note", "m4a", fake("m4a", 5000));
        File f = s.slotFile(ID1, "sound.note");
        check(r.ok() && r.bytes == 5000 && f != null && f.getName().equals("note.m4a") && f.length() == 5000 && s.used() == 5000, "a sound is written into soundpacks/vl-ID");
        check(f.getParentFile().getName().equals("vl-" + ID1) && f.getParentFile().getParentFile().getName().equals("soundpacks"), "in the folder the old loader reads");
        File pj = new File(f.getParentFile(), "pack.json");
        try {
            JSONObject o = new JSONObject(new String(Files.readAllBytes(pj.toPath()), StandardCharsets.UTF_8));
            check(o.getString("name").equals("Night 2") && o.getJSONObject("map").getString("note").equals("note.m4a"), "pack.json maps the note event to the m4a file");
            SoundMap m = SoundMap.resolve("x", f.getParentFile().list(), new String(Files.readAllBytes(pj.toPath()), StandardCharsets.UTF_8));
            check(m.file[SoundMap.NOTE] != null && m.file[SoundMap.NOTE].equals("note.m4a") && m.name.equals("Night 2"), "Visor's own sound loader resolves the note file from it");
        } catch (Exception e) {
            check(false, "pack.json " + e);
        }
        r = put(s, ID1, "sound.note", "wav", fake("wav", 3000));
        check(r.ok() && s.used() == 3000 && !new File(f.getParentFile(), "note.m4a").exists() && new File(f.getParentFile(), "note.wav").isFile(), "a new file in the same slot replaces the old one, even with another extension");
        check(put(s, ID1, "sound.select", "wav", fake("png", 100)).status == 415 && s.used() == 3000, "bytes that do not look like the type are 415");
        File[] left = f.getParentFile().listFiles((d, n) -> n.endsWith(".part"));
        check(left != null && left.length == 0, "a refused file leaves no part file");
        r = s.putFile(ID1, "sound.select", "wav", new ByteArrayInputStream(fake("wav", 100)), 5000);
        check(r.status == 400 && s.used() == 3000 && s.slotFile(ID1, "sound.select") == null && f.getParentFile().listFiles((d, n) -> n.endsWith(".part")).length == 0, "a cut body is refused and cleaned up");
        r = put(s, ID1, "icon.com.netflix.ninja", "png", fake("png", 2000));
        check(r.ok() && s.slotFile(ID1, "icon.com.netflix.ninja").getParentFile().getParentFile().getName().equals("icons") && s.slotFile(ID1, "icon.com.netflix.ninja").getName().equals("com.netflix.ninja.png"), "an icon goes into icons/vl-ID as PACKAGE.png");
        check(IconPacks.image(s.slotFile(ID1, "icon.com.netflix.ninja").getParentFile(), "com.netflix.ninja") != null, "Visor's icon loader finds it");
        r = put(s, ID1, "wallpaper.image", "jpg", fake("jpg", 4000));
        check(r.ok() && s.slotFile(ID1, "wallpaper.image").getParentFile().getParentFile().getName().equals("wallpapers"), "a wallpaper goes into wallpapers/vl-ID");
        WallpaperSpec ws = Wallpapers.read(s.slotFile(ID1, "wallpaper.image").getParentFile());
        check(ws.error == null, "Visor's wallpaper loader accepts the single image folder: " + ws.error);
        r = put(s, ID1, "theme", null, THEME.getBytes(StandardCharsets.UTF_8));
        check(r.ok() && s.slotFile(ID1, "theme").getName().equals("theme.json"), "a theme is stored");
        check(put(s, ID1, "theme", null, "nope".getBytes(StandardCharsets.UTF_8)).status == 415 && s.slotFile(ID1, "theme") != null, "a theme the TV cannot read is 415 and the old one stays");
        r = put(s, ID1, "model.dualsense", null, obj());
        check(r.ok() && s.modelsDir(ID1) != null && new File(s.modelsDir(ID1), "dualsense.obj").isFile(), "a model goes into packs/ID/models");
        check(put(s, ID1, "model.xbox", null, new byte[50]).status == 415, "a model that is not OBJ text is 415");
        long used = s.used();
        check(used == 3000 + 2000 + 4000 + THEME.getBytes(StandardCharsets.UTF_8).length + obj().length, "used counts every slot once: " + used);
        // reload from disk
        PackStore s2 = newStore(base);
        PackStore.Preset p = s2.get(ID1);
        check(p != null && p.name.equals("Night 2") && p.slots.size() == 5 && s2.used() == used, "a new store on the same folders reads the presets back");
        new File(s.soundPackDir(ID1), "note.wav").delete();
        PackStore s3 = newStore(base);
        check(s3.get(ID1).slots.size() == 4 && s3.used() == used - 3000, "a slot whose file is gone is dropped on load");
        // delete
        check(s.deleteSlot(ID1, "icon.com.netflix.ninja").ok() && s.slotFile(ID1, "icon.com.netflix.ninja") == null && s.deleteSlot(ID1, "icon.com.netflix.ninja").status == 404, "a slot can be removed once");
        check(s.setFavorite(ID1, true).ok() && s.deletePreset(ID1, false).status == 409 && s.get(ID1) != null, "a favorite is not deleted without force");
        check(s.deletePreset(ID1, true).ok() && s.get(ID1) == null && !new File(base, "packs/" + ID1).exists() && !new File(base, "soundpacks/vl-" + ID1).exists()
                && !new File(base, "icons/vl-" + ID1).exists() && !new File(base, "wallpapers/vl-" + ID1).exists() && s.deletePreset(ID1, true).status == 404, "delete removes every folder of the preset");
        // sweep
        new File(base, "soundpacks/vl-" + ID3).mkdirs();
        new File(base, "soundpacks/mine").mkdirs();
        new File(base, "soundpacks/vl-" + ID3 + "/x.wav").createNewFile();
        new File(base, "packs/" + ID3).mkdirs();
        newStore(base);
        check(!new File(base, "soundpacks/vl-" + ID3).exists() && !new File(base, "packs/" + ID3).exists() && new File(base, "soundpacks/mine").isDirectory(), "the sweep removes orphan preset folders and leaves other packs alone");

        section("2.26 PackStore: budget and reservation");
        File b2 = LogicTests.tempDir();
        PackStore t = newStore(b2);
        t.budget = 10000;
        t.putPreset(ID1, "One");
        check(put(t, ID1, "sound.move", "wav", fake("wav", 6000)).ok() && t.free() == 4000, "free shrinks");
        r = put(t, ID1, "sound.back", "wav", fake("wav", 5000));
        check(r.status == 507 && r.code.equals("budget") && r.need == 5000 && r.free == 4000 && t.used() == 6000 && t.slotFile(ID1, "sound.back") == null, "over the budget is 507 with need and free, nothing written");
        check(put(t, ID1, "sound.move", "wav", fake("wav", 9500)).ok() && t.used() == 9500, "replacing a slot counts only the difference");
        check(put(t, ID1, "sound.move", "wav", fake("wav", 10001)).status == 507, "one byte over is refused");
        check(put(t, ID1, "sound.move", "wav", fake("wav", 10000)).ok() && t.free() == 0, "exactly the budget is fine");
        t.budget = 5000;
        check(t.free() == 0 && put(t, ID1, "sound.back", "wav", fake("wav", 100)).status == 507, "a smaller budget than used leaves no room and never goes negative");
        t.budget = PackStore.DEFAULT_BUDGET;
        for (int i = 2; i <= PackStore.MAX_PRESETS; i++) check(t.putPreset(String.format("%08x", i), "P" + i).ok(), "preset " + i);
        r = t.putPreset(ID3, "Nine");
        check(r.status == 507 && r.code.equals("count") && t.count() == PackStore.MAX_PRESETS, "the ninth preset is refused as count");
        check(t.putPreset(String.format("%08x", 3), "Renamed").ok(), "renaming a preset on a full TV is fine");
        for (int i = 0; i < PackSlots.MAX_ICONS; i++) put(t, String.format("%08x", 3), "icon.p" + i, "png", fake("png", 20));
        check(put(t, String.format("%08x", 3), "icon.extra", "png", fake("png", 20)).status == 400 && put(t, String.format("%08x", 3), "icon.p5", "png", fake("png", 30)).ok(), "200 icons at most, replacing one is fine");
        // two uploads at once cannot both pass the budget
        File b3 = LogicTests.tempDir();
        final PackStore u = newStore(b3);
        u.budget = 1500;
        u.putPreset(ID1, "One");
        final int[] okN = {0};
        Thread[] th = new Thread[4];
        final java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        for (int i = 0; i < th.length; i++) {
            final int k = i;
            th[i] = new Thread(() -> {
                try {
                    go.await();
                    byte[] data = fake("wav", 1000);
                    PackStore.Res rr = u.putFile(ID1, "sound." + SoundMap.EVENTS[k], "wav", new ByteArrayInputStream(data) {
                        @Override public synchronized int read(byte[] b, int off, int len) { try { Thread.sleep(30); } catch (InterruptedException ignored) { /* test */ } return super.read(b, off, len); }
                    }, data.length);
                    if (rr.ok()) synchronized (okN) { okN[0]++; }
                } catch (InterruptedException ignored) { /* test */ }
            });
            th[i].start();
        }
        go.countDown();
        for (Thread x : th) { try { x.join(); } catch (InterruptedException ignored) { /* test */ } }
        check(okN[0] == 1 && u.used() <= 1500, "four uploads at once with room for one: " + okN[0] + " got in, used " + u.used());
    }

    static PackStore.Preset mk(String id, boolean fav, long used, long bytes) {
        PackStore.Preset p = new PackStore.Preset();
        p.id = id;
        p.name = id;
        p.favorite = fav;
        p.used = used;
        p.created = used;
        p.slots.put("sound.move", new PackStore.Slot("wav", bytes));
        return p;
    }

    static void eviction() {
        section("2.26 favorites and eviction order");
        PackStore.Preset a = mk("00000001", false, 100, 1000), b = mk("00000002", false, 50, 2000), c = mk("00000003", true, 10, 3000), d = mk("00000004", true, 200, 4000), e = mk("00000005", false, 300, 500);
        List<PackStore.Preset> all = Arrays.asList(a, b, c, d, e);
        List<PackStore.Preset> o = PackStore.evictionOrder(all, "00000001");
        String ids = "";
        for (PackStore.Preset p : o) ids += p.id.substring(7);
        check(ids.equals("25134"), "not favorite first by oldest use, then the active one, then favorites oldest first: " + ids);
        o = PackStore.evictionOrder(all, "00000004");
        ids = "";
        for (PackStore.Preset p : o) ids += p.id.substring(7);
        check(ids.equals("21534".replace("21534", "21534")) || ids.equals("21534"), "active favorite is last: " + ids);
        PackStore.Res r = new PackStore.Res();
        PackStore.suggest(all, "", 1500, false, "", r);
        check(r.evict.equals(Arrays.asList("00000002")) && r.swap.equals(Arrays.asList("00000003", "00000004")), "the oldest non favorite that frees enough, favorites listed for a swap: " + r.evict);
        PackStore.suggest(all, "", 2500, false, "", r);
        check(r.evict.equals(Arrays.asList("00000002", "00000001")), "two when one is not enough");
        PackStore.suggest(all, "", 3501, false, "", r);
        check(r.evict.isEmpty() && r.swap.size() == 2, "non favorites cannot free enough: no eviction suggested, the phone must ask which favorite to swap");
        PackStore.suggest(all, "", 0, true, "", r);
        check(r.evict.equals(Arrays.asList("00000002")), "a free place needs one preset out");
        PackStore.suggest(all, "", 100, false, "00000002", r);
        check(!r.evict.contains("00000002") && r.evict.equals(Arrays.asList("00000001")), "the preset being sent to is never suggested");
        PackStore.suggest(all, "00000002", 100, false, "", r);
        check(r.evict.equals(Arrays.asList("00000001")), "the active preset is the last non favorite to be offered");
        PackStore.suggest(Arrays.asList(c, d), "", 100, false, "", r);
        check(r.evict.isEmpty() && r.swap.equals(Arrays.asList("00000003", "00000004")), "all favorites: only swap choices");
    }

    static void apply() throws IOException {
        section("2.26 PackApply: what activation changes and what comes back");
        File base = LogicTests.tempDir();
        PackStore s = newStore(base);
        s.putPreset(ID1, "Night");
        s.putPreset(ID2, "Day");
        put(s, ID1, "sound.note", "m4a", fake("m4a", 100));
        put(s, ID1, "icon.com.a", "png", fake("png", 100));
        put(s, ID1, "theme", null, THEME.getBytes(StandardCharsets.UTF_8));
        put(s, ID1, "model.xbox", null, obj());
        put(s, ID2, "wallpaper.image", "jpg", fake("jpg", 100));
        final HashMap<String, String> m = new HashMap<>();
        PackApply.KV kv = new PackApply.KV() {
            @Override public String get(String k) { String v = m.get(k); return v == null ? "" : v; }
            @Override public void put(String k, String v) { m.put(k, v); }
        };
        m.put("soundPack", "mine");
        m.put("iconPack", "");
        m.put("wallpaper", "pack:Neon");
        File def = new File(base, "models");
        PackApply.Out o = PackApply.activate(kv, s, ID1, def);
        check(m.get("soundPack").equals("vl-" + ID1) && m.get("iconPack").equals("vl-" + ID1) && m.get("wallpaper").equals("pack:Neon") && m.get("packActive").equals(ID1), "a preset sets what it holds and leaves the wallpaper alone");
        check(o.themeJson != null && ThemeSpec.parse(o.themeJson) != null && o.modelsDir.equals(s.modelsDir(ID1)) && o.active.equals(ID1), "the theme and the models folder are returned");
        o = PackApply.activate(kv, s, ID2, def);
        check(m.get("soundPack").equals("mine") && m.get("iconPack").equals("") && m.get("wallpaper").equals("pack:vl-" + ID2) && o.themeJson == null && o.modelsDir.equals(def), "switching to another preset gives back the sound and icon choices the first one took");
        o = PackApply.activate(kv, s, "", def);
        check(m.get("soundPack").equals("mine") && m.get("wallpaper").equals("pack:Neon") && m.get("packActive").equals("") && m.get("packPrev").equals("") && o.active.isEmpty(), "none gives back what you had before the first preset");
        PackApply.activate(kv, s, ID1, def);
        PackApply.activate(kv, s, "ffffffffffff", def);
        check(m.get("soundPack").equals("mine") && m.get("packActive").equals(""), "an id that is not there counts as none");
        PackApply.activate(kv, s, "", def);
        check(m.get("soundPack").equals("mine") && m.get("wallpaper").equals("pack:Neon"), "none twice changes nothing");
        check(s.get(ID1).used >= s.get(ID1).created, "activation marks the preset as used");
        check(PackApply.budgetBytes(16) == 16L * 1048576 && PackApply.budgetBytes(256) == 256L * 1048576 && PackApply.budgetBytes(7) == PackStore.DEFAULT_BUDGET && PackApply.budgetBytes(64) == 64L * 1048576, "budget choices");
    }

    // ------------------------------------------------------------------ HTTP over a real socket

    static final String TOKEN = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    static final class FakeHost implements PackRoutes.Host {
        String active = "";
        int calls;
        @Override public String active() { return active; }
        @Override public void activate(String id) { active = id; calls++; }
    }

    static final class Server {
        final ServerSocket ss;
        final Thread t;
        volatile boolean run = true;
        Server(final PackStore st, final PackRoutes.Host host) throws IOException {
            ss = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
            t = new Thread(() -> {
                while (run) {
                    try (Socket c = ss.accept()) {
                        c.setSoTimeout(3000);
                        InputStream in = new java.io.BufferedInputStream(c.getInputStream(), 2048);
                        ByteArrayOutputStream hb = new ByteArrayOutputStream();
                        int mm = 0;
                        while (true) {
                            int x = in.read();
                            if (x < 0) break;
                            hb.write(x);
                            if ((mm == 0 || mm == 2) && x == '\r') mm++; else if ((mm == 1 || mm == 3) && x == '\n') mm++; else mm = x == '\r' ? 1 : 0;
                            if (mm == 4) break;
                        }
                        byte[] a = hb.toByteArray();
                        NoteHttp.Head h = NoteHttp.parseHead(new String(a, 0, Math.max(0, a.length - 4), StandardCharsets.ISO_8859_1));
                        String body;
                        int status;
                        if (h == null) { status = 400; body = "{}"; }
                        else if (!TOKEN.equals(h.header("X-Visor-Token"))) { status = 401; body = "{\"error\":\"unpaired\"}"; }
                        else if (!PackSlots.isPacksPath(h.path)) { status = 404; body = "{}"; }
                        else { PackRoutes.Reply r = PackRoutes.handle(st, host, h, in); status = r.status; body = r.json; }
                        OutputStream out = c.getOutputStream();
                        out.write(NoteHttp.response(status, body).getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    } catch (IOException e) {
                        // the test client went away
                    }
                }
            });
            t.setDaemon(true);
            t.start();
        }
        int port() { return ss.getLocalPort(); }
        void stop() { run = false; try { ss.close(); } catch (IOException ignored) { /* test */ } }
    }

    static final class Resp {
        int status;
        JSONObject json;
        String raw;
    }

    static Resp call(Server sv, String method, String path, String token, String[] headers, byte[] body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) java.net.URI.create("http://127.0.0.1:" + sv.port() + path).toURL().openConnection(java.net.Proxy.NO_PROXY);
        c.setConnectTimeout(3000);
        c.setReadTimeout(5000);
        c.setRequestMethod(method);
        if (token != null) c.setRequestProperty("X-Visor-Token", token);
        for (int i = 0; headers != null && i + 1 < headers.length; i += 2) c.setRequestProperty(headers[i], headers[i + 1]);
        if (body != null) {
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream o = c.getOutputStream()) { o.write(body); }
        }
        Resp r = new Resp();
        r.status = c.getResponseCode();
        InputStream in = r.status >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        if (in != null) { byte[] buf = new byte[4096]; int n; while ((n = in.read(buf)) > 0) b.write(buf, 0, n); }
        r.raw = new String(b.toByteArray(), StandardCharsets.UTF_8);
        try { r.json = new JSONObject(r.raw); } catch (Exception e) { r.json = null; }
        c.disconnect();
        return r;
    }

    static byte[] js(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    static void routes() throws Exception {
        section("2.26 PackRoutes over a real socket");
        File base = LogicTests.tempDir();
        PackStore st = newStore(base);
        st.budget = 200000;
        FakeHost host = new FakeHost();
        Server sv = new Server(st, host);
        try {
            check(call(sv, "GET", "/packs", null, null, null).status == 401 && call(sv, "GET", "/packs", "0".repeat(64), null, null).status == 401, "no token or a wrong token is 401");
            Resp r = call(sv, "GET", "/packs", TOKEN, null, null);
            check(r.status == 200 && r.json.getInt("v") == 1 && r.json.getLong("budget") == 200000 && r.json.getLong("free") == 200000 && r.json.getInt("maxPresets") == 8 && r.json.getString("active").isEmpty()
                    && r.json.getJSONArray("presets").length() == 0 && r.json.getJSONObject("caps").getLong("call") == 2097152, "GET /packs on an empty TV");
            check(call(sv, "POST", "/packs", TOKEN, null, js("{}")).status == 405, "POST /packs is 405");
            r = call(sv, "PUT", "/packs/" + ID1, TOKEN, null, js("{\"v\":1,\"name\":\"Night Drive\"}"));
            check(r.status == 200 && r.json.getBoolean("created"), "PUT /packs/ID creates");
            check(call(sv, "PUT", "/packs/" + ID1, TOKEN, null, js("{\"v\":1,\"name\":\"../evil\"}")).status == 400 && call(sv, "PUT", "/packs/" + ID1, TOKEN, null, js("nope")).status == 400
                    && call(sv, "PUT", "/packs/" + ID1, TOKEN, null, js("{\"v\":2,\"name\":\"x\"}")).status == 400 && call(sv, "PUT", "/packs/" + ID1, TOKEN, null, js("{\"v\":1}")).status == 400, "bad names, bodies and versions are 400");
            byte[] snd = fake("m4a", 5000);
            r = call(sv, "PUT", "/packs/" + ID1 + "/sound.note", TOKEN, new String[]{"X-Pack-Ext", "m4a"}, snd);
            check(r.status == 200 && r.json.getLong("bytes") == 5000 && r.json.getLong("used") == 5000 && r.json.getLong("free") == 195000 && st.slotFile(ID1, "sound.note").length() == 5000, "PUT a sound");
            check(call(sv, "PUT", "/packs/" + ID1 + "/sound.note", TOKEN, null, snd).status == 400, "a sound without X-Pack-Ext is 400");
            check(call(sv, "PUT", "/packs/" + ID1 + "/sound.note", TOKEN, new String[]{"X-Pack-Ext", "wav"}, snd).status == 415, "bytes that do not match the declared type are 415");
            r = call(sv, "PUT", "/packs/" + ID1 + "/sound.move", TOKEN, new String[]{"X-Pack-Ext", "wav"}, new byte[2 * 1024 * 1024]);
            check(r.status == 413 && r.json != null && r.json.getLong("max") == 1048576, "a 2 MB sound is 413 and the answer still arrives");
            r = call(sv, "PUT", "/packs/" + ID1 + "/sound.move", TOKEN, new String[]{"X-Pack-Ext", "wav"}, fake("wav", 300000));
            check(r.status == 413 || r.status == 507, "over the cap or the budget is refused: " + r.status);
            st.budget = 100000;
            r = call(sv, "PUT", "/packs/" + ID1 + "/sound.move", TOKEN, new String[]{"X-Pack-Ext", "wav"}, fake("wav", 98000));
            check(r.status == 507 && r.json.getString("code").equals("budget") && r.json.getLong("need") == 98000 && r.json.getLong("free") == 95000 && r.json.has("evict") && r.json.has("swap") && r.json.getLong("budget") == 100000, "507 says need, free, budget and what could go: " + r.raw);
            st.budget = 200000;
            check(call(sv, "PUT", "/packs/" + ID2 + "/sound.note", TOKEN, new String[]{"X-Pack-Ext", "m4a"}, snd).status == 404, "a file for a missing preset is 404");
            String[] tricks = {"/packs/" + ID1 + "/..%2f..%2fx", "/packs/" + ID1 + "/../../x", "/packs/../x", "/packs/" + ID1 + "/sound.note/..", "/packs/%2e%2e/x"};
            boolean noPath = true;
            for (String t : tricks) {
                try { int sc = call(sv, "PUT", t, TOKEN, new String[]{"X-Pack-Ext", "wav"}, fake("wav", 50)).status; noPath &= sc == 404 || sc == 400; } catch (Exception e) { /* the URL class may refuse it */ }
            }
            check(noPath && new File(base, "x").exists() == false, "path tricks reach nothing");
            r = call(sv, "POST", "/packs/" + ID1 + "/favorite", TOKEN, null, js("{\"v\":1,\"favorite\":true}"));
            check(r.status == 200 && st.get(ID1).favorite && call(sv, "POST", "/packs/" + ID1 + "/favorite", TOKEN, null, js("{\"favorite\":\"yes\"}")).status == 400
                    && call(sv, "POST", "/packs/" + ID2 + "/favorite", TOKEN, null, js("{\"favorite\":true}")).status == 404, "favorite on, bad value 400, missing preset 404");
            r = call(sv, "GET", "/packs", TOKEN, null, null);
            JSONObject p0 = r.json.getJSONArray("presets").getJSONObject(0);
            check(p0.getString("id").equals(ID1) && p0.getBoolean("favorite") && !p0.getBoolean("active") && p0.getLong("bytes") == 5000 && p0.getJSONArray("slots").getString(0).equals("sound.note"), "GET /packs lists the preset with its filled slots");
            r = call(sv, "POST", "/packs/" + ID1 + "/activate", TOKEN, null, null);
            check(r.status == 200 && host.active.equals(ID1) && call(sv, "POST", "/packs/" + ID2 + "/activate", TOKEN, null, null).status == 404 && call(sv, "GET", "/packs/" + ID1 + "/activate", TOKEN, null, null).status == 405, "activate, missing preset 404, wrong method 405");
            check(call(sv, "GET", "/packs", TOKEN, null, null).json.getJSONArray("presets").getJSONObject(0).getBoolean("active") && call(sv, "GET", "/packs", TOKEN, null, null).json.getString("active").equals(ID1), "the list shows the active preset");
            r = call(sv, "DELETE", "/packs/" + ID1, TOKEN, null, null);
            check(r.status == 409 && r.json.getString("code").equals("favorite") && st.get(ID1) != null, "a favorite is not deleted without the force header");
            r = call(sv, "DELETE", "/packs/" + ID1 + "/sound.note", TOKEN, null, null);
            check(r.status == 200 && st.slotFile(ID1, "sound.note") == null && call(sv, "DELETE", "/packs/" + ID1 + "/sound.note", TOKEN, null, null).status == 404, "delete one slot");
            r = call(sv, "DELETE", "/packs/" + ID1, TOKEN, new String[]{"X-Pack-Force", "1"}, null);
            check(r.status == 200 && st.get(ID1) == null && host.active.isEmpty(), "force deletes a favorite, and the active preset is deactivated");
            check(call(sv, "DELETE", "/packs/" + ID1, TOKEN, null, null).status == 404, "delete twice is 404");
            call(sv, "PUT", "/packs/" + ID2, TOKEN, null, js("{\"v\":1,\"name\":\"Two\"}"));
            call(sv, "POST", "/packs/" + ID2 + "/activate", TOKEN, null, null);
            r = call(sv, "POST", "/packs/deactivate", TOKEN, null, null);
            check(r.status == 200 && host.active.isEmpty() && call(sv, "GET", "/packs/deactivate", TOKEN, null, null).status == 405, "deactivate");
            r = call(sv, "PUT", "/packs/" + ID2 + "/theme", TOKEN, null, js(THEME));
            check(r.status == 200 && st.slotFile(ID2, "theme") != null, "a theme without a header");
            r = call(sv, "PUT", "/packs/" + ID2 + "/model.dualsense", TOKEN, new String[]{"X-Pack-Ext", "obj"}, obj());
            check(r.status == 200 && st.modelsDir(ID2) != null, "a model");
            check(call(sv, "DELETE", "/packs", TOKEN, null, null).status == 405 && call(sv, "PUT", "/packs/" + ID2 + "/activate", TOKEN, null, js("{}")).status == 405, "wrong methods are 405");
            // fill the TV to the preset limit
            for (int i = 3; i <= PackStore.MAX_PRESETS + 2; i++) {
                r = call(sv, "PUT", "/packs/" + String.format("%08x", i), TOKEN, null, js("{\"v\":1,\"name\":\"P" + i + "\"}"));
                if (i <= PackStore.MAX_PRESETS + 1) check(r.status == 200, "preset " + i);
                else check(r.status == 507 && r.json.getString("code").equals("count") && r.json.getJSONArray("evict").length() == 1, "one past the limit: 507 count with one suggested to go: " + r.raw);
            }
        } finally {
            sv.stop();
        }
    }

    static void rows() throws IOException {
        section("2.26 Setup rows have help");
        String[] labels = {"PACK PRESET", "PACK BUDGET", "PACKS ON TV", "MANAGE PRESETS", "PACK LINK", "ABOUT PACKS", "NO PRESETS YET"};
        boolean ok = true;
        String miss = "";
        for (String l : labels) if (RowHelp.of("sysadv", l) == null) { ok = false; miss += " " + l; }
        check(ok, "every packs row has a sentence:" + miss);
        check(RowHelp.covers("sysadv") && RowHelp.covers("packlist") && RowHelp.of("packlist", "SOME PRESET") != null && RowHelp.of("packlist", "DELETE  SOME PRESET") != null, "the preset list rows are covered");
        String dir = System.getProperty("deck.src");
        if (dir != null) {
            String home = new String(Files.readAllBytes(new File(dir, "HomeActivity.java").toPath()), StandardCharsets.UTF_8);
            boolean src = true;
            for (String l : labels) if (!l.equals("NO PRESETS YET")) src &= home.contains("Row(\"" + l + "\")");
            check(src && home.contains("PackHost.listener") && home.contains("packsChanged"), "HomeActivity builds the rows and listens for changes");
            String srv = new String(Files.readAllBytes(new File(dir, "NoteServer.java").toPath()), StandardCharsets.UTF_8);
            check(srv.contains("PackSlots.isPacksPath") && srv.contains("hub.auth(head.header(\"X-Visor-Token\"))"), "the receiver sends /packs through the token check");
            File doc = new File(dir, "../../../../../docs/packs-protocol.md");
            check(doc.isFile(), "docs/packs-protocol.md exists");
            String dc = new String(Files.readAllBytes(doc.toPath()), StandardCharsets.UTF_8);
            boolean allSlots = true;
            for (String s : PackSlots.soundSlots()) allSlots &= dc.contains("`" + s + "`");
            check(allSlots, "the protocol doc names every sound slot");
        }
        section("2.26 with 2.23.1: which NOTE sound plays");
        check(!NoteSoundFile.useFile(true) && NoteSoundFile.useFile(false), "the preset NOTE slot wins over NOTE SOUND FILE, else NOTE SOUND FILE applies");
        if (dir != null) {
            String hub = new String(Files.readAllBytes(new File(dir, "NoteHub.java").toPath()), StandardCharsets.UTF_8);
            check(hub.contains("NoteSoundFile.useFile(PackHost.get(app).noteFile() != null)") && hub.contains("sounds.loadPack(pack, false);")
                    && hub.indexOf("sounds.loadPack(pack, false);") < hub.indexOf("NoteSoundFile.useFile("), "NoteHub loads the pack first, then applies NOTE SOUND FILE only when the preset has no NOTE sound");
            check(hub.contains("playNoteSound();") && hub.contains("PackRingtone.play(ring"), "a call still prefers the preset CALL sound, every other note goes through the one NOTE sound path");
        }
    }
}
