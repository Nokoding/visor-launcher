package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.concurrent.ConcurrentHashMap;

/** 2.25 self update: UpdateNet against a local HTTP server, and the guards on sources, manifest, scripts and docs. */
final class Tests225B {
    private Tests225B() {}

    /** Local test policy: plain http to 127.0.0.1, any hop, token allowed on the first hop. */
    static final UpdateNet.Policy LOCAL = new UpdateNet.Policy() {
        @Override public boolean allowed(URL u, boolean first) { return "http".equals(u.getProtocol()) && "127.0.0.1".equals(u.getHost()); }
        @Override public boolean sendAuth(URL u) { return true; }
    };

    static void run() {
        try {
            net();
        } catch (Exception e) {
            check(false, "the network tests crashed: " + e);
        }
        guards();
    }

    private static void reply(HttpExchange x, int code, byte[] body, String... headers) throws java.io.IOException {
        for (int i = 0; i + 1 < headers.length; i += 2) x.getResponseHeaders().add(headers[i], headers[i + 1]);
        if (body == null) { x.sendResponseHeaders(code, -1); x.close(); return; }
        x.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
        if (body.length > 0) try (OutputStream o = x.getResponseBody()) { o.write(body); }
        x.close();
    }

    private static String sha(byte[] b) throws Exception { return NoteLink.hex(MessageDigest.getInstance("SHA-256").digest(b)); }

    private static void net() throws Exception {
        section("2.25 UpdateNet: GitHub policy");
        URL ok = new java.net.URI("https://api.github.com/repos/a/b/releases").toURL();
        check(UpdateNet.GITHUB.allowed(ok, true) && UpdateNet.GITHUB.allowed(new java.net.URI("https://github.com/a/b/releases/download/v1/x.apk").toURL(), true), "api.github.com and github.com are fine first");
        check(!UpdateNet.GITHUB.allowed(new java.net.URI("http://api.github.com/x").toURL(), true) && !UpdateNet.GITHUB.allowed(new java.net.URI("https://evil.example/x").toURL(), true) && !UpdateNet.GITHUB.allowed(new java.net.URI("https://api.github.com.evil.example/x").toURL(), false)
                && !UpdateNet.GITHUB.allowed(new java.net.URI("https://api.github.com:8443/x").toURL(), true) && !UpdateNet.GITHUB.allowed(new java.net.URI("https://user@api.github.com/x").toURL(), true) && !UpdateNet.GITHUB.allowed(new java.net.URI("https://githubusercontent.com/x").toURL(), false)
                && !UpdateNet.GITHUB.allowed(new java.net.URI("https://notgithub.com/x").toURL(), true) && !UpdateNet.GITHUB.allowed(null, true), "http, other hosts, look alikes, other ports and user info are refused");
        URL cdn = new java.net.URI("https://objects.githubusercontent.com/x").toURL(), cdn2 = new java.net.URI("https://release-assets.githubusercontent.com/x").toURL();
        check(!UpdateNet.GITHUB.allowed(cdn, true) && UpdateNet.GITHUB.allowed(cdn, false) && UpdateNet.GITHUB.allowed(cdn2, false), "the file host only counts as a redirect target");
        check(UpdateNet.GITHUB.sendAuth(ok) && !UpdateNet.GITHUB.sendAuth(cdn) && !UpdateNet.GITHUB.sendAuth(new java.net.URI("https://github.com/x").toURL()), "the token goes to api.github.com only");

        section("2.25 UpdateNet: check and download against a local server");
        final ConcurrentHashMap<String, String> auth = new ConcurrentHashMap<>();
        final ConcurrentHashMap<String, String> agent = new ConcurrentHashMap<>();
        final byte[] apk = new byte[300_000];
        new java.util.Random(7).nextBytes(apk);
        final String apkSha = sha(apk);
        HttpServer srv = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        srv.createContext("/", x -> {
            String path = x.getRequestURI().getPath();
            auth.put(path, String.valueOf(x.getRequestHeaders().getFirst("Authorization")));
            agent.put(path, String.valueOf(x.getRequestHeaders().getFirst("User-Agent")));
            switch (path) {
                case "/json": reply(x, 200, "[{\"tag_name\":\"v1\"}]".getBytes(StandardCharsets.UTF_8)); break;
                case "/big": reply(x, 200, new byte[5000]); break;
                case "/missing": reply(x, 404, "{}".getBytes(StandardCharsets.UTF_8)); break;
                case "/denied": reply(x, 401, "{}".getBytes(StandardCharsets.UTF_8)); break;
                case "/forbidden": reply(x, 403, "{}".getBytes(StandardCharsets.UTF_8), "X-RateLimit-Remaining", "0"); break;
                case "/forbidden2": reply(x, 403, "{}".getBytes(StandardCharsets.UTF_8)); break;
                case "/toomany": reply(x, 429, "{}".getBytes(StandardCharsets.UTF_8)); break;
                case "/boom": reply(x, 502, "{}".getBytes(StandardCharsets.UTF_8)); break;
                case "/asset": reply(x, 302, null, "Location", "/file"); break;
                case "/loop": reply(x, 302, null, "Location", "/loop"); break;
                case "/nowhere": reply(x, 302, null, "Location", "http://example.invalid/x"); break;
                case "/file": reply(x, 200, apk); break;
                case "/chunked": {
                    x.sendResponseHeaders(200, 0);
                    try (OutputStream o = x.getResponseBody()) { for (int i = 0; i < 40; i++) o.write(new byte[10_000]); }
                    break;
                }
                case "/empty": reply(x, 200, new byte[0]); break;
                case "/cut": {
                    x.sendResponseHeaders(200, 100_000);
                    try (OutputStream o = x.getResponseBody()) { o.write(new byte[1000]); }
                    break;
                }
                default: reply(x, 404, null);
            }
        });
        srv.start();
        String base = "http://127.0.0.1:" + srv.getAddress().getPort();
        File dir = Files.createTempDirectory("deck225").toFile();
        try {
            UpdateNet n = new UpdateNet(LOCAL, "Deck-Updater/test");
            String tok = "test-token-value";
            UpdateNet.Result r = n.getText(base + "/json", tok, 10_000);
            check(r.ok && r.body.contains("\"v1\"") && r.http == 200, "a good JSON answer");
            check(("Bearer " + tok).equals(auth.get("/json")) && "Deck-Updater/test".equals(agent.get("/json")), "the token goes out as a Bearer header and the User-Agent is Visor's own");
            n.getText(base + "/json", "", 10_000);
            check("null".equals(auth.get("/json")), "no token, no Authorization header");
            check(!n.getText(base + "/big", null, 1000).ok && n.getText(base + "/big", null, 5000).ok && !n.getText(base + "/big", null, 4999).ok, "the size cap");
            r = n.getText(base + "/missing", null, 1000);
            check(!r.ok && r.http == 404 && r.error.contains("NOT FOUND") && !r.rateLimited, "404 says the release was not found");
            r = n.getText(base + "/denied", tok, 1000);
            check(!r.ok && r.http == 401 && r.error.contains("REFUSED"), "401 says GitHub refused");
            r = n.getText(base + "/forbidden", null, 1000);
            check(!r.ok && r.rateLimited && r.error.contains("60 AN HOUR"), "403 with no requests left is the rate limit");
            check(n.getText(base + "/toomany", null, 1000).rateLimited && !n.getText(base + "/forbidden2", null, 1000).rateLimited && n.getText(base + "/boom", null, 1000).error.contains("502"), "429 is the rate limit, a plain 403 is not, 502 is GitHub's");
            check(!n.getText(base + "/loop", null, 1000).ok && n.getText(base + "/loop", null, 1000).error.contains("REDIRECTS"), "a redirect loop stops");
            check(n.getText(base + "/nowhere", null, 1000).error.contains("NOT ONE VISOR MAY CALL"), "a redirect to another host is refused by the policy");
            check(!new UpdateNet(UpdateNet.GITHUB, "x").getText(base + "/json", tok, 1000).ok && new UpdateNet(UpdateNet.GITHUB, "x").getText(base + "/json", tok, 1000).error.contains("NOT ONE"), "the real policy refuses a local address");
            r = n.getText("http://127.0.0.1:1/x", tok, 1000);
            check(!r.ok && !r.error.isEmpty() && !r.error.contains(tok), "a closed port gives a sentence");
            r = n.getText("not a url", tok, 1000);
            check(!r.ok && !r.error.contains(tok), "a bad address gives a sentence");
            boolean leak = false;
            for (String p : new String[]{"/missing", "/denied", "/forbidden", "/boom", "/loop", "/nowhere", "/big"}) {
                UpdateNet.Result e = n.getText(base + p, tok, 100);
                leak |= e.error.contains(tok) || e.body.contains(tok);
            }
            check(!leak, "no error text ever holds the token");

            // download
            File dest = new File(dir, "u.apk");
            final long[] last = {0, 0};
            r = n.download(base + "/file", null, dest, 1_000_000, apk.length, (d, t) -> { last[0] = d; last[1] = t; });
            check(r.ok && r.sha256.equals(apkSha) && r.bytes == apk.length && dest.length() == apk.length && !new File(dir, "u.apk.part").exists(), "a good download: size, SHA-256 and no .part left");
            check(last[0] == apk.length && last[1] == apk.length && UpdateNet.sha256(dest).equals(apkSha), "progress ends at the full size, and the file hashes the same again");
            check(UpdateNet.sha256(new File(dir, "nothing")).isEmpty(), "a missing file has no hash");
            dest.delete();
            r = n.download(base + "/asset", tok, dest, 1_000_000, 0, null);
            check(r.ok && r.sha256.equals(apkSha) && "Bearer ".concat(tok).equals(auth.get("/asset")) && "null".equals(auth.get("/file")), "a redirect is followed, and the token is NOT sent to the redirect target");
            dest.delete();
            r = n.download(base + "/file", null, dest, 100_000, 0, null);
            check(!r.ok && r.error.equals(UpdateText.TOO_BIG) && !dest.exists() && !new File(dir, "u.apk.part").exists(), "a file over the cap by its declared length is refused and leaves nothing");
            r = n.download(base + "/chunked", null, dest, 100_000, 0, null);
            check(!r.ok && r.error.equals(UpdateText.TOO_BIG) && !dest.exists() && !new File(dir, "u.apk.part").exists(), "a file with no declared length is cut off at the cap");
            r = n.download(base + "/chunked", null, dest, 1_000_000, 0, null);
            check(r.ok && r.bytes == 400_000 && dest.exists(), "the same chunked file passes under a bigger cap");
            dest.delete();
            r = n.download(base + "/file", null, dest, 1_000_000, apk.length + 1, null);
            check(!r.ok && !dest.exists(), "a different length than the asset says is refused");
            r = n.download(base + "/empty", null, dest, 1_000_000, 0, null);
            check(!r.ok && !dest.exists(), "an empty answer is refused");
            r = n.download(base + "/cut", null, dest, 1_000_000, 0, null);
            check(!r.ok && !dest.exists() && !new File(dir, "u.apk.part").exists(), "a connection that stops early leaves nothing");
            r = n.download(base + "/missing", tok, dest, 1_000_000, 0, null);
            check(!r.ok && r.http == 404 && !dest.exists(), "an HTTP error is passed on");
            File old = new File(dir, "keep.apk");
            Files.write(old.toPath(), new byte[]{1, 2, 3});
            n.download(base + "/file", null, old, 100, 0, null);
            check(old.length() == 3, "a failed download does not touch an existing file");
            n.download(base + "/file", null, old, 1_000_000, 0, null);
            check(old.length() == apk.length, "a good one replaces it");
        } finally {
            srv.stop(0);
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) f.delete();
            dir.delete();
        }
    }

    // ------------------------------------------------------------------ guards

    private static String rd(File f) throws java.io.IOException { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }

    private static void guards() {
        section("2.25 guards: sources, manifest, scripts and docs");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        try {
            File deck = new File(dir, "../../../..");
            String[] names = {"UpdateModel", "UpdateNet", "UpdateService", "UpdateReceiver", "UpdateText", "UpdateNote"};
            boolean noLog = true, noPrint = true, noLab = true;
            for (String nm : names) {
                String s = rd(new File(dir, nm + ".java"));
                noLog &= !s.contains("Log.") && !s.contains("android.util.Log");
                noPrint &= !s.contains("System.out") && !s.contains("System.err") && !s.contains("printStackTrace");
                noLab &= !s.contains("addLab");
            }
            check(noLog && noPrint, "no updater class logs or prints anything");
            check(noLab, "no updater class writes a NOTIFICATION LAB entry");
            String svc = rd(new File(dir, "UpdateService.java"));
            check(!rd(new File(dir, "UpdateNet.java")).contains("getMessage()") || rd(new File(dir, "UpdateNet.java")).split("getMessage\\(\\)", -1).length == 2, "UpdateNet reads an exception message in one place only (the no space check) and never shows it");
            String home = rd(new File(dir, "HomeActivity.java"));
            check(home.contains("openUpdates(") && home.contains("new Panel(this, \"updates\"") && home.contains("\"CHECK NOW\"") && home.contains("\"AUTO CHECK\"") && home.contains("\"BETAS\"") && home.contains("\"AUTO INSTALL\"") && home.contains("onHome(true)") && home.contains("onHome(false)"), "Setup has the UPDATES screen with every row, and Visor home reports when it is in front");
            String hub = rd(new File(dir, "NoteHub.java"));
            check(hub.contains("UpdateNote.isUpdate(n)") && hub.contains("installNow()"), "the UPDATE READY card installs on OK");
            String srv = rd(new File(dir, "NoteServer.java"));
            check(!srv.contains("/token\"") && !new File(dir, "UpdateToken.java").exists() && !home.contains("\"CHANNEL\"") && !home.contains("\"CLEAR TOKEN\""), "no update token route, class or row");
            String mf = rd(new File(deck, "AndroidManifest.xml"));
            String pub = mf.replaceAll("(?s)[^\\n]*VISOR_NET:BEGIN.*?VISOR_NET:END[^\\n]*\\n", "");
            check(mf.contains("REQUEST_INSTALL_PACKAGES") && mf.contains("UPDATE_PACKAGES_WITHOUT_USER_ACTION") && mf.contains(".UpdateReceiver") && mf.contains("MY_PACKAGE_REPLACED"), "the private manifest has both install permissions and the receiver");
            check(!pub.contains("REQUEST_INSTALL_PACKAGES") && !pub.contains("UPDATE_PACKAGES_WITHOUT_USER_ACTION") && !pub.contains("UpdateReceiver") && !pub.contains("MY_PACKAGE_REPLACED") && !pub.contains("android.permission.INTERNET"), "the public build (VISOR_NET=0) has none of them, so the updater is off there");
            check(mf.indexOf("REQUEST_INSTALL_PACKAGES") > mf.indexOf("VISOR_NET:BEGIN") && mf.indexOf(".UpdateReceiver") < mf.lastIndexOf("VISOR_NET:END"), "both sit inside the VISOR_NET markers");
            check(svc.contains("checkSelfPermission(Manifest.permission.INTERNET)") && svc.contains("if (!front || !available()) return;"), "without INTERNET the service says it is not available and does nothing");
            check(svc.contains("USER_ACTION_NOT_REQUIRED") && svc.contains("ST_PENDING") && svc.contains("if (!owner && !idle()) return;") && svc.contains("canRequestPackageInstalls"), "the install asks for no user action, handles the confirm intent, and waits for an idle screen unless the user chose it");

            File sa = new File(deck, "tools/setup-all.sh"), ia = new File(deck, "tools/install-all.sh");
            File ad = new File(deck, "../docs/adb-commands.md"), rm = new File(deck, "../README.md"), ud = new File(deck, "../docs/updates.md");
            check(ud.isFile(), "docs/updates.md exists");
            String c1 = "appops set com.nokoding.deck REQUEST_INSTALL_PACKAGES allow", c2 = "appops set com.nokoding.deck REQUEST_INSTALL_PACKAGES default";
            String sat = rd(sa), iat = rd(ia), adt = rd(ad), rmt = rd(rm), udt = rd(ud);
            check(sat.contains("appops set \"$PKG\" REQUEST_INSTALL_PACKAGES allow") && sat.contains("appops set \"$PKG\" REQUEST_INSTALL_PACKAGES default") && sat.contains("ALL=\"access overlay display saver home notify update power\""), "setup-all.sh has an update group that allows and undoes the appop");
            check(adt.contains(c1) && adt.contains(c2) && rmt.contains(c1) && rmt.contains(c2) && udt.contains(c1) && udt.contains(c2) && UpdateText.ADB_INSTALL_ALLOW.endsWith(c1) && UpdateText.ADB_INSTALL_DEFAULT.endsWith(c2), "the two appops lines are the same in the script's group, the adb doc, the README, updates.md and the app");
            check(iat.contains("REQUEST_INSTALL_PACKAGES") && adt.contains("| update |") && rmt.contains("| update |") && adt.contains("run --only update") && rmt.contains("run --only update"), "install-all.sh says it and both docs list the update group");
            check(rmt.contains("](docs/updates.md)") && rmt.contains("only to GitHub for updates") && udt.contains("SHA256SUMS.txt") && udt.contains("visor-launcher-v") && udt.contains("VISOR_NET"), "the README links updates.md and has the privacy line, and updates.md has the file names and the build flag");
            check(udt.indexOf((char) 8212) < 0 && udt.indexOf((char) 8211) < 0 && rmt.indexOf((char) 8212) < 0 && adt.indexOf((char) 8212) < 0, "no dash characters in the docs");
            check(udt.contains("## Not checked on a TV"), "updates.md is honest about what was not verified");
        } catch (java.io.IOException e) {
            check(false, "reading the sources failed: " + e);
        }
    }
}
