package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.66: a pack that came as a zip is listed, used, stopped and deleted over the real routes. */
final class Tests266 {
    private Tests266() {}

    private static final class Tv implements ZipRoute.Host, PackRoutes.Host {
        final File base;
        final HashMap<String, String> prefs = new HashMap<>();
        final PackStore st;
        final ZipShelf shelf;
        int reloads;
        Tv() throws IOException {
            base = Files.createTempDirectory("deck266").toFile();
            st = new PackStore(new File(base, "packs"), new File(base, "soundpacks"), new File(base, "icons"), new File(base, "wallpapers"));
            shelf = new ZipShelf(base, new PackApply.KV() {
                @Override public String get(String k) { String v = prefs.get(k); return v == null ? "" : v; }
                @Override public void put(String k, String v) { prefs.put(k, v); }
            }, () -> reloads++);
        }
        @Override public File base() { return base; }
        @Override public long free() { return 1L << 40; }
        @Override public void installed(String kind, String name, boolean use) { if (use) prefs.put("soundPack", name); }
        @Override public String active() { return ""; }
        @Override public void activate(String id) { }
        @Override public PackRoutes.Shelf shelf() { return shelf; }
        String pref(String k) { String v = prefs.get(k); return v == null ? "" : v; }
    }

    private static NoteHttp.Head head(String method, String path, long len, String... more) {
        StringBuilder b = new StringBuilder(method + " " + path + " HTTP/1.1\r\nContent-Length: " + len);
        for (String m : more) b.append("\r\n").append(m);
        return NoteHttp.parseHead(b.toString());
    }

    private static PackRoutes.Reply ask(Tv tv, String method, String path) {
        return PackRoutes.handle(tv.st, tv, head(method, path, 0), new ByteArrayInputStream(new byte[0]));
    }

    private static JSONArray zips(Tv tv) throws Exception { return new JSONObject(ask(tv, "GET", "/packs").json).getJSONArray("zips"); }

    static void run() throws Exception {
        section("2.66 packs from zips");
        Tv tv = new Tv();
        check(zips(tv).length() == 0, "an empty TV has an empty list");

        ByteArrayOutputStream z = new ByteArrayOutputStream();
        try (ZipOutputStream o = new ZipOutputStream(z)) {
            o.putNextEntry(new ZipEntry("Steam UI/pack.json"));
            o.write("{\"name\":\"Steam\",\"author\":\"Valve\",\"version\":\"2\"}".getBytes(StandardCharsets.UTF_8));
            o.putNextEntry(new ZipEntry("Steam UI/deck_ui_navigation.wav"));
            o.write(new byte[600]);
        }
        byte[] zip = z.toByteArray();
        PackRoutes.Reply r = ZipRoute.handle(tv, head("PUT", "/zip", zip.length, "X-Zip-Name: my-steam.zip", "X-Zip-Use: 1"), new ByteArrayInputStream(zip));
        String id = new JSONObject(r.json).getString("id");
        check(r.status == 200 && PackSlots.validZipId(id), "PUT /zip answers with the id " + r.json);

        JSONObject j = zips(tv).getJSONObject(0);
        check(j.getString("id").equals(id) && j.getString("name").equals("Steam UI") && j.getString("kind").equals("sound")
                && j.getBoolean("active") && j.getString("author").equals("Valve") && j.getString("version").equals("2")
                && j.getString("from").equals("my-steam") && j.getLong("bytes") > 600, "GET /packs lists it: " + j);
        check(new JSONObject(ask(tv, "GET", "/packs").json).getJSONArray("presets").length() == 0, "it is not a preset");

        check(ask(tv, "POST", "/packs/zips/" + id + "/deactivate").status == 200 && tv.pref("soundPack").isEmpty() && !zips(tv).getJSONObject(0).getBoolean("active"), "stop goes back to built in");
        check(ask(tv, "POST", "/packs/zips/" + id + "/activate").status == 200 && tv.pref("soundPack").equals("Steam UI") && tv.reloads == 2, "use writes the same choice as Setup");
        tv.prefs.put("soundPack", "other");
        check(ask(tv, "POST", "/packs/zips/" + id + "/deactivate").status == 200 && tv.pref("soundPack").equals("other"), "stopping a pack that is not in use changes nothing");

        new File(tv.base, "wallpapers/Sea").mkdirs();
        new File(tv.base, "icons/vl-0123456789ab").mkdirs();
        String sea = ZipShelf.id("wallpaper", "Sea");
        check(zips(tv).length() == 2, "a folder copied in is listed, a preset folder is not");
        check(ask(tv, "POST", "/packs/zips/" + sea + "/activate").status == 200 && tv.pref("wallpaper").equals("pack:Sea"), "a wallpaper pack");
        check(ask(tv, "DELETE", "/packs/zips/" + sea).status == 200 && tv.pref("wallpaper").equals("skyline") && !new File(tv.base, "wallpapers/Sea").exists(), "deleting the one in use goes back to the skyline");

        File dropped = new File(tv.base, "soundpacks/Drop.zip");
        try (OutputStream o = new FileOutputStream(dropped)) { o.write(zip); }
        PackZip.extract(dropped, new File(tv.base, "soundpacks"));
        check(ask(tv, "DELETE", "/packs/zips/" + id).status == 200 && !dropped.exists() && zips(tv).length() == 0, "the dropped zip goes too, so it does not come back");
        check(ask(tv, "DELETE", "/packs/zips/" + id).status == 404 && ask(tv, "POST", "/packs/zips/" + id + "/activate").status == 404, "gone is 404");
        for (String bad : new String[]{"/packs/zips", "/packs/zips/..", "/packs/zips/skyline", "/packs/zips/s012345", "/packs/zips/" + id + "/x", "/packs/zips/x0123456789ab", "/packs/zips/../soundpacks"}) {
            check(ask(tv, "DELETE", bad).status == 404, "no route for " + bad);
        }
        check(ask(tv, "GET", "/packs/zips/" + id).status == 405 && ask(tv, "DELETE", "/packs/zips/" + id + "/activate").status == 405, "wrong method");
    }
}
