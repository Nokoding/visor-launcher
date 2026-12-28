package com.nokoding.visorlink;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;

/** 1.3 JVM tests: picking a release, the download against a local server, the kept APKs. */
public final class UpdateTests {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static final String SHA = "4acf5364169e503f8419ee45919f06e44f494f754ea79f1f961a1d0b01f516ca";

    private static String release(String asset, String notes, boolean draft) {
        return "{\"draft\":" + draft + ",\"prerelease\":false,\"body\":\"" + notes + "\",\"assets\":[" + asset(asset, 1) + "]}";
    }

    private static String asset(String name, int id) {
        return "{\"name\":\"" + name + "\",\"url\":\"https://api.github.com/repos/x/y/releases/assets/" + id + "\",\"size\":10}";
    }

    private static final String OTHER = "1111111111111111111111111111111111111111111111111111111111111111";

    /** A release as the public repo has it: one tag, the TV app, this app, the iPhone app and the checksums. */
    private static void oneReleaseForAll() {
        String apk = "visor-link-v1.17.apk";
        String lines = OTHER + "  visor-launcher-v2.67.apk\\r\\n" + SHA + "  " + apk + "\\r\\n" + OTHER + "  visor-link-v1.17.ipa";
        String notes = "Visor 2.67\\n\\nNew:\\n- a thing, version code 81\\n\\nSHA-256:\\n```\\n" + lines + "\\n```\\n";
        String full = "{\"tag_name\":\"v2.67\",\"draft\":false,\"prerelease\":false,\"body\":\"" + notes + "\",\"assets\":["
                + asset("visor-launcher-v2.67.apk", 1) + "," + asset("visor-link-v1.17.ipa", 2) + "," + asset(apk, 3) + "," + asset("SHA256SUMS.txt", 4) + "]}";
        String old = "{\"tag_name\":\"v2.19-beta\",\"draft\":false,\"body\":\"SHA-256: " + OTHER + "\",\"assets\":[" + asset("visor-launcher-v2.19-beta.apk", 5) + "]}";
        ReleasePick.Pick p = ReleasePick.newest("[" + full + "," + old + "]", null);
        check(p != null && p.version.equals("1.17") && p.url.endsWith("/3"), "its own APK, the version from the file name and not the tag");
        check(p != null && p.sha256.equals(SHA) && p.sumsUrl.endsWith("/4"), "its own checksum line among several, and the sums file");
        check(ReleasePick.isNewer(p, "1.16") && !ReleasePick.isNewer(p, "1.17"), "offered to 1.16, not to 1.17");
        check(ReleasePick.newest("[" + old + "]", null) == null, "a release with no Visor Link file is passed over");
        check(ReleasePick.newest("[" + old + "," + full + "]", null).version.equals("1.17"), "in either order");
        check(ReleasePick.sha256(OTHER + "  visor-link-v1.17.ipa\n" + SHA + " *" + apk + "\n", apk).equals(SHA), "sha256sum's binary mark");
        check(ReleasePick.sha256(SHA + "  " + apk + ".old", apk).isEmpty() && ReleasePick.sha256("SHA-256: " + SHA, apk).isEmpty(), "another name or no name: none");
        check(ReleasePick.sha256(SHA + "  " + apk + "\n" + OTHER + "  " + apk, apk).isEmpty(), "two different ones for the file: none");
        check(UpdateLines.notes("New:\n- x\n```\n" + SHA + "  " + apk + "\n```").equals(java.util.Arrays.asList("New:", "- x")), "checksum lines are not news");
    }

    public static void main(String[] args) throws Exception {
        pick();
        oneReleaseForAll();
        keep();
        net();
        lines();
        System.out.println(pass + " passed, " + fail + " failed (update tests)");
        if (fail > 0) System.exit(1);
    }

    private static void pick() {
        String notes = "Visor Link 1.4.\\n\\n" + SHA + "  visor-link-v1.4.apk\\n";
        String json = "[" + release("visor-launcher-v9.9.apk", notes, false) + "," + release("visor-link-v1.3.apk", "", false) + ","
                + release("visor-link-v1.4.apk", notes, false) + "," + release("visor-link-v2.0.apk", notes, true) + "]";
        ReleasePick.Pick p = ReleasePick.newest(json, null);
        check(p != null && p.version.equals("1.4") && p.sha256.equals(SHA), "the newest visor-link asset, drafts and the TV app skipped");
        check(ReleasePick.count(json) == 4 && ReleasePick.count("{}") == -1, "page size");
        check(ReleasePick.newest("[" + release("visor-link-v1.2.apk", "", false) + "]", p) == p, "a later page with older ones keeps the best");
        check(ReleasePick.newest("junk", null) == null && ReleasePick.newest(null, null) == null, "bad input");
        check(ReleasePick.versionOfAsset("visor-link-v1.apk").equals("1") && ReleasePick.versionOfAsset("visor-link-v1.3.apk.unsigned-key").isEmpty(), "asset names");
        check(ReleasePick.compareVersions("1.10", "1.9") > 0 && ReleasePick.compareVersions("1", "1.0") == 0, "versions compare by number");
        check(ReleasePick.isNewer(p, "1.3") && !ReleasePick.isNewer(p, "1.4"), "the version in the name decides");
        check(ReleasePick.due(true, false, 0, 0, 100) && !ReleasePick.due(false, false, 0, 0, 100) && !ReleasePick.due(true, false, 0, 50, 100)
                && !ReleasePick.due(true, false, 100, 0, 100 + ReleasePick.DAY_MS - 1) && ReleasePick.due(true, false, 100, 0, 100 + ReleasePick.DAY_MS), "once a day");
        long now = 10 * ReleasePick.DAY_MS, min = 60_000;
        check(ReleasePick.due(true, true, now - 45 * min, now - 45 * min, now) && !ReleasePick.due(true, true, now - 30 * min, now - 30 * min, now)
                && !ReleasePick.due(true, true, 0, now - 30 * min, now) && !ReleasePick.due(false, true, 0, 0, now), "every hour, when Android runs the job a little early");
        check(ReleasePick.versionOfAsset("visor-link-v1.5.1.apk").equals("1.5.1") && ReleasePick.compareVersions("1.5.1", "1.5") > 0, "a small version is newer");
    }

    private static void keep() {
        String[] f = {"visor-link-1.1-c2.apk", "visor-link-1.2-c3.apk", "visor-link-1.3-c4.apk", "other.txt"};
        check(KeepApks.previous(f, 4).equals("visor-link-1.2-c3.apk") && KeepApks.version("visor-link-1.2-c3.apk").equals("1.2"), "previous copy");
        check(KeepApks.delete(f, 4).equals(Arrays.asList("visor-link-1.1-c2.apk")), "older ones go");
        check(KeepApks.previous(null, 4).isEmpty() && KeepApks.name("1.3", 4).equals("visor-link-1.3-c4.apk"), "names");
    }

    private static void net() throws Exception {
        final byte[] data = "apk bytes".getBytes("UTF-8");
        final StringBuilder auth = new StringBuilder();
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final String base = "http://127.0.0.1:" + s.getAddress().getPort();
        s.createContext("/asset", new HttpHandler() {
            @Override public void handle(HttpExchange x) throws IOException {
                auth.append("first=").append(x.getRequestHeaders().getFirst("Authorization"));
                x.getResponseHeaders().set("Location", base + "/file");
                x.sendResponseHeaders(302, -1);
                x.close();
            }
        });
        s.createContext("/file", new HttpHandler() {
            @Override public void handle(HttpExchange x) throws IOException {
                auth.append(" second=").append(x.getRequestHeaders().getFirst("Authorization"));
                x.sendResponseHeaders(200, data.length);
                OutputStream o = x.getResponseBody();
                o.write(data);
                o.close();
            }
        });
        s.start();
        UpdateNet net = new UpdateNet(new UpdateNet.Policy() {
            @Override public boolean allowed(URL u, boolean first) { return u.getHost().equals("127.0.0.1"); }
        }, "t");
        File dest = File.createTempFile("visor", ".apk");
        UpdateNet.Result r = net.download(base + "/asset", dest, 1000, data.length, null);
        check(r.ok && r.sha256.equals(UpdateNet.hex(MessageDigest.getInstance("SHA-256").digest(data))) && Arrays.equals(Files.readAllBytes(dest.toPath()), data), "download with a redirect");
        check(auth.toString().equals("first=null second=null"), "no sign in header is ever sent: " + auth);
        check(net.getFile(base + "/asset", 1000).body.equals("apk bytes"), "a release file read as text");
        check(!net.download(base + "/file", dest, 3, 0, null).ok, "too big is refused");
        check(net.getText(base + "/missing", 100).error.equals("GITHUB ANSWERED 404."), "a plain error");
        check(!UpdateNet.GITHUB.allowed(java.net.URI.create("http://api.github.com/x").toURL(), true) && !UpdateNet.GITHUB.allowed(java.net.URI.create("https://evil.example/x").toURL(), false)
                && UpdateNet.GITHUB.allowed(java.net.URI.create("https://objects.githubusercontent.com/x").toURL(), false), "only GitHub, over https");
        s.stop(0);
        dest.delete();
    }

    private static UpdateLines at(String newer, int behind, int state, long ok, long tried) {
        return new UpdateLines("1.5.1", newer, behind, state, 42, ok, tried, 100_000_000L);
    }

    /** 1.9: installed and available are never mixed up. */
    private static void lines() {
        long ok = 100_000_000L - 3 * 3_600_000L;
        UpdateLines up = at("", 0, UpdateLines.IDLE, ok, ok);
        check(up.home().equals("VERSION 1.5.1. UP TO DATE") && up.heading().equals("VISOR LINK IS UP TO DATE") && up.checked().equals("LAST CHECKED 3 H AGO") && up.button().isEmpty(), "up to date");
        up = at("1.9", 1, UpdateLines.IDLE, ok, ok);
        check(up.home().equals("YOU HAVE 1.5.1\n1.9 IS READY TO INSTALL") && up.heading().equals("VISOR LINK 1.9") && up.button().equals("DOWNLOAD AND INSTALL") && up.behindLine().isEmpty(), "one behind");
        check(at("1.9", 3, UpdateLines.IDLE, ok, ok).behindLine().equals("YOU ARE 3 VERSIONS BEHIND"), "several behind");
        up = at("", 0, UpdateLines.IDLE, 0, 0);
        check(up.home().equals("VERSION 1.5.1\nNOT CHECKED YET") && !up.upToDate() && !up.home().contains("UP TO DATE"), "never checked");
        up = at("", 0, UpdateLines.IDLE, ok, ok + 60_000);
        check(up.home().startsWith("VERSION 1.5.1\nLAST CHECK FAILED") && !up.upToDate() && !up.heading().contains("UP TO DATE"), "check failed after a good one");
        check(at("", 0, UpdateLines.IDLE, 0, ok).checked().equals("LAST CHECK FAILED") && !at("", 0, UpdateLines.CHECKING, ok, ok + 5).upToDate(), "failed with none before, and while checking");
        up = at("1.9", 1, UpdateLines.DOWNLOADING, ok, ok);
        check(up.button().equals("DOWNLOADING 42%") && !up.buttonWorks(), "downloading");
        up = at("1.9", 1, UpdateLines.CONFIRM, ok, ok);
        check(up.button().equals("INSTALL") && up.buttonWorks(), "ready to install");
        check(at("1.9", 1, UpdateLines.INSTALLING, ok, ok).button().equals("INSTALLING"), "installing");
        ReleasePick.Pick p = new ReleasePick.Pick();
        p.version = "1.8";
        check(!ReleasePick.isNewer(p, "1.9"), "installed newer than the newest release: nothing is offered, so the lines say up to date");
        check(UpdateLines.notice("1.5.1", "1.9").equals("Visor Link 1.9 is ready. You have 1.5.1."), "the notification names both");
        check(UpdateLines.notes("Visor Link 1.9. 300,000 bytes.\n\nNew:\n- **One** thing\n- [two](http://x)\n\nSHA-256: ab\nUpgrade:\nadb install").equals(java.util.Arrays.asList("New:", "- One thing", "- two")), "what is new, plain");
        check(UpdateLines.notes(null).isEmpty() && UpdateLines.notes("x\n".repeat(99)).size() == UpdateLines.MAX_NOTES, "notes are capped");
        check(UpdateLines.sizeAndDate(287_073, "2026-12-24T10:00:00Z").equals("287 KB  //  24 DEC 2026") && UpdateLines.sizeAndDate(0, "junk").isEmpty(), "size and date");
        java.util.HashSet<String> set = new java.util.HashSet<String>();
        ReleasePick.newerThan("[" + release("visor-link-v1.9.apk", "", false) + "," + release("visor-link-v1.8.apk", "", false) + "," + release("visor-link-v1.5.apk", "", false) + "," + release("visor-link-v2.0.apk", "", true) + "]", "1.5.1", set);
        check(set.size() == 2, "versions behind are counted, drafts not");
        try {
            String m = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(System.getProperty("link.root", "link"), "AndroidManifest.xml")), "UTF-8");
            for (String sender : new String[]{"Http", "WarmHttp", "MusicFeed", "PackClient"}) {
                String code = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(System.getProperty("link.root", "link"), "src/com/nokoding/visorlink/" + sender + ".java")), "UTF-8");
                check(code.contains("APP_HEADER"), sender + " tells the TV its version");
            }
            check(m.contains("android:versionName=\"" + Http.APP_VERSION + "\""), "the version told to Visor is the app's own");
        } catch (java.io.IOException e) {
            check(false, "manifest " + e);
        }
    }
}
