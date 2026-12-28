package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.65 TV STEPS: the list, the desk, the routes against a fake TV, the report scrubbing and the wiring. */
final class Tests265 {
    private Tests265() {}

    static void run() {
        try {
            list();
            desk();
            routes();
            guide();
            scrub();
            guards();
        } catch (Exception e) {
            check(false, "2.65 tests threw " + e);
        }
    }

    private static void list() {
        section("2.65 TV STEPS: the list");
        List<String> ids = new ArrayList<>();
        for (TvStep s : TvStep.all()) {
            ids.add(s.id);
            check(!s.title.isEmpty() && !s.about.isEmpty() && s.about.length() <= 150, "words for " + s.id);
        }
        check(ids.size() == new java.util.HashSet<>(ids).size(), "ids are unique");
        for (AdbSetupList.Item it : AdbSetupList.ITEMS) check(ids.contains("setup." + it.id) && TvStep.find("setup." + it.id).item() == it, "a button for " + it.id);
        check(ids.containsAll(Arrays.asList("setup.all", "test.mouse", "test.play", "test.iphone", "test.iphone.broadcast", "open.adblab",
                "open.remotes", "open.wireless", "deck.restart", "tv.picture", "tv.report", "adb.pair", "adb.connect", "setup.overlay")), "all steps");
        check(TvStep.find("shell") == null && TvStep.find("rm") == null, "only ids of the list");

        TvStep.Env e = new TvStep.Env();
        for (String id : new String[]{"test.play", "test.iphone", "open.adblab", "open.remotes", "open.wireless", "deck.restart", "adb.pair"}) {
            check(TvStep.find(id).why(e).isEmpty() && !TvStep.find(id).shell(e), id + " needs no adb and no allowing");
        }
        check("notallowed".equals(TvStep.find("tv.picture").why(e)) && "notallowed".equals(TvStep.find("tv.report").why(e))
                && "notallowed".equals(TvStep.find("setup.mic").why(e)), "shell, picture and log steps need ALLOWED PHONES");
        e.allowed = true;
        check(TvStep.find("tv.report").why(e).isEmpty(), "the report works without adb");
        check("adbunpaired".equals(TvStep.find("setup.mic").why(e)), "no adb yet");
        e.adb = TvStep.WIFI_OFF;
        check("wifioff".equals(TvStep.find("setup.mic").why(e)), "wireless debugging off");
        e.writes = true;
        e.shoots = true;
        check(!TvStep.find("setup.listener").shell(e) && !TvStep.find("setup.overlay").shell(e) && !TvStep.find("tv.picture").shell(e), "what Visor can do itself asks no shell");
        check(TvStep.find("tv.picture").why(e).isEmpty() && TvStep.find("setup.listener").why(e).isEmpty(), "and runs with no adb");
        e.sdk = 30;
        check("android".equals(TvStep.find("test.iphone").why(e)), "old Android");
    }

    private static void desk() throws Exception {
        section("2.65 TV STEPS: the desk");
        TvStepDesk d = new TvStepDesk();
        TvStepDesk.Run a = d.begin("a", "one", "test.play", 0);
        check(a != null && d.begin("b", "two", "test.play", 1) == null, "one step at a time");
        check(d.find("a", "two", 1) == null && d.find("a", "one", 1) == a, "a run belongs to its phone");
        check(d.running(TvStepDesk.RUN_LIMIT_MS) == null && "timeout".equals(a.code), "a run over its time fails");
        d.end(a, true, "", "late", null, TvStepDesk.RUN_LIMIT_MS + 1);
        check(TvStepDesk.FAILED.equals(a.state), "a late answer is dropped");
        File f = File.createTempFile("step", ".png");
        TvStepDesk.Run b = d.begin("b", "one", "tv.picture", 200_000);
        d.file(b, f, "image/png", "x.png");
        d.end(b, true, "", "ok", null, 200_001);
        check(d.find("b", "one", 200_002 + TvStepDesk.KEEP_MS) == null && !f.exists(), "kept ten minutes, the file goes too");

        check(d.ask("q", "one", "Phone", "AAAA BBBB", 0) != null && d.ask("r", "two", "Other", "c", 1) == null, "one question");
        check("q".equals(d.ask("s", "one", "Phone", "c", 2).id), "the same phone gets the same question");
        check(d.answer("nope", true, 3) == null && d.answer("q", false, 3) != null && d.answer("q", true, 4) == null, "answered once");
        check(d.ask("t", "one", "Phone", "c", 5) == null && d.waitSeconds(5) > 0, "a pause after no");
        d.ask("u", "one", "Phone", "c", 100_000);
        d.answer("u", false, 100_001);
        check(d.waitSeconds(100_002) > 500, "two refusals block for ten minutes");
        TvStepDesk e = new TvStepDesk();
        e.ask("v", "one", "Phone", "c", 0);
        check("expired".equals(e.current(TvStepDesk.ASK_MS).why) && e.answer("v", true, TvStepDesk.ASK_MS) == null, "a question expires");
    }

    private static final class Fake implements TvStepRoutes.Host {
        long t = 1000;
        int n;
        final TvStep.Env env = new TvStep.Env();
        TvStepDesk.Run started;
        TvStepDesk.Ask card;
        boolean busyCard;

        @Override public long now() { return t; }
        @Override public String newId() { return String.format("%016x", ++n * 0x1111111111L); }
        @Override public String version() { return "2.65"; }
        @Override public TvStep.Env env(String d) { return env; }
        @Override public String kept(String id) { return id.equals("test.play") ? "NOT RUN YET" : ""; }
        @Override public void start(TvStep s, TvStepDesk.Run r) { started = r; }
        @Override public boolean cardBusy() { return busyCard; }
        @Override public void card(TvStepDesk.Ask a) { card = a; }
        final TvStepGuide.Facts facts = new TvStepGuide.Facts();
        String did = "";
        @Override public TvStepGuide.Facts facts(String d) { return facts; }
        @Override public void guide(String id) { did = id; }
    }

    private static JSONObject body(StepAnswer a) throws Exception { return new JSONObject(a.json); }

    private static void routes() throws Exception {
        section("2.65 TV STEPS: the routes");
        Fake h = new Fake();
        TvStepDesk d = new TvStepDesk();
        TvStepRoutes r = new TvStepRoutes(d, h);
        JSONObject o = body(r.handle("GET", "/steps", "p1", "Pixel"));
        JSONArray steps = o.getJSONArray("steps");
        check(o.getInt("v") == 1 && !o.getBoolean("allowed") && steps.length() == TvStep.all().size() && "unpaired".equals(o.getString("adb")), "the list");
        JSONObject first = steps.getJSONObject(0);
        for (String k : new String[]{"id", "group", "title", "about", "shell", "allow", "ok", "why", "whyText", "gives", "tv"}) check(first.has(k), "field " + k);

        check(r.handle("POST", "/steps/nothing", "p1", "Pixel").status == 404, "unknown id");
        check(r.handle("GET", "/steps/test.play", "p1", "Pixel").status == 405, "a step is a POST");
        StepAnswer no = r.handle("POST", "/steps/tv.picture", "p1", "Pixel");
        check(no.status == 403 && "notallowed".equals(body(no).getString("code")), "not allowed yet");

        StepAnswer ask = r.handle("POST", "/steps/allow", "p1", "Pixel");
        String id = body(ask).getString("id");
        check(ask.status == 202 && body(ask).getString("code").matches("[0-9A-F]{4} [0-9A-F]{4}") && h.card != null, "a card");
        check(r.handle("POST", "/steps/allow", "p2", "Other").status == 409, "one card");
        check("waiting".equals(body(r.handle("GET", "/steps/allow/" + id, "p1", "Pixel")).getString("state")), "waiting");
        check(r.handle("GET", "/steps/allow/" + id, "p2", "Other").status == 404, "not yours");
        check(!h.env.allowed, "no route allows a phone");
        d.answer(id, true, h.t);
        check("allowed".equals(body(r.handle("GET", "/steps/allow/" + id, "p1", "Pixel")).getString("state")), "allowed");
        h.env.allowed = true;
        check(r.handle("POST", "/steps/allow", "p1", "Pixel").status == 200, "already on the list");

        StepAnswer un = r.handle("POST", "/steps/setup.mic", "p1", "Pixel");
        check(un.status == 503 && "adbunpaired".equals(body(un).getString("code")), "no adb");
        h.env.adb = TvStep.READY;
        StepAnswer go = r.handle("POST", "/steps/tv.picture", "p1", "Pixel");
        String run = body(go).getString("run");
        check(go.status == 202 && h.started != null, "started");
        check(r.handle("POST", "/steps/test.play", "p1", "Pixel").status == 409, "busy");
        check(run.equals(body(r.handle("GET", "/steps", "p1", "Pixel")).getString("run")) && body(r.handle("GET", "/steps", "p2", "x")).getString("run").isEmpty(), "only the starter sees the run id");
        check("running".equals(body(r.handle("GET", "/steps/run/" + run, "p1", "Pixel")).getString("state")), "running");
        check(r.handle("GET", "/steps/run/" + run + "/file", "p1", "Pixel").status == 404, "no file yet");
        File f = File.createTempFile("step", ".png");
        try (FileOutputStream out = new FileOutputStream(f)) { out.write("PNGDATA".getBytes(StandardCharsets.US_ASCII)); }
        d.file(h.started, f, "image/png", "deck-tv.png");
        d.end(h.started, true, "", "Picture taken", Arrays.asList("one"), h.t);
        JSONObject v = body(r.handle("GET", "/steps/run/" + run, "p1", "Pixel"));
        check("done".equals(v.getString("state")) && v.getJSONObject("file").getInt("size") == 7 && v.getJSONArray("lines").length() == 1, "done with a file");
        check(r.handle("GET", "/steps/run/" + run + "/file", "p2", "x").status == 404, "the file is the starter's only");
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        StepAnswer.write(wire, r.handle("GET", "/steps/run/" + run + "/file", "p1", "Pixel"));
        String s = new String(wire.toByteArray(), StandardCharsets.ISO_8859_1);
        check(s.startsWith("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: 7\r\n") && s.endsWith("\r\n\r\nPNGDATA"), "the bytes");
        h.busyCard = true;
        h.env.allowed = false;
        check(r.handle("POST", "/steps/allow", "p3", "x").status == 409, "not over another card");
        d.find(run, "p1", h.t + TvStepDesk.KEEP_MS + 1);
        check(!f.exists(), "cleaned up");
    }

    private static String current(TvStepGuide.Facts f) { return TvStepGuide.current(TvStepGuide.steps(f)); }

    private static void guide() throws Exception {
        section("2.65 TV STEPS: the guided setup");
        TvStepGuide.Facts f = new TvStepGuide.Facts();
        check("allow".equals(current(f)), "allow first");
        f.allowed = true;
        check("developer".equals(current(f)), "then developer options");
        f.developer = true;
        check("overlay".equals(current(f)), "then the overlay");
        f.overlay = true;
        check("wireless".equals(current(f)), "then wireless debugging");
        f.wifi = true;
        check("pair".equals(current(f)) && !TvStepGuide.ready(f), "then pairing");
        f.pairing = TvStepGuide.AT_DIALOG;
        TvStepGuide.Step p = TvStepGuide.steps(f).get(4);
        check("working".equals(p.state) && p.button.isEmpty() && p.say.contains("Pair device"), "waits for the user");
        f.pairing = TvStepGuide.IDLE;
        f.failedStep = "pair";
        f.failed = "paircode";
        p = TvStepGuide.steps(f).get(4);
        check("failed".equals(p.state) && !p.why.isEmpty() && !p.button.isEmpty() && "pair".equals(p.act), "a failure has its fix");
        f.paired = true;
        f.failedStep = "connect";
        f.failed = "noadb";
        TvStepGuide.Step c = TvStepGuide.steps(f).get(5);
        check("connect".equals(current(f)) && "pair".equals(c.act) && "PAIR AGAIN".equals(c.button), "no connect: pair again");
        f.pairing = TvStepGuide.AT_DIALOG;
        check("working".equals(TvStepGuide.steps(f).get(4).state), "pair again shows");
        f.connected = true;
        check(TvStepGuide.ready(f) && current(f).isEmpty(), "done");
        for (TvStepGuide.Step s : TvStepGuide.steps(new TvStepGuide.Facts())) check(s.say.indexOf('.') == s.say.length() - 1 && !s.page.isEmpty() && !s.row.isEmpty(), "one sentence and a drawing: " + s.id);

        Fake h = new Fake();
        TvStepRoutes r = new TvStepRoutes(new TvStepDesk(), h);
        JSONObject o = body(r.handle("GET", "/steps/setup", "p1", "x"));
        check(!o.getBoolean("ready") && "allow".equals(o.getString("current")) && o.getJSONArray("steps").length() == 6
                && "allow".equals(o.getJSONArray("steps").getJSONObject(0).getString("do")), "the guide");
        check(r.handle("POST", "/steps/setup/pair", "p1", "x").status == 403 && h.did.isEmpty(), "allowed phones only");
        h.env.allowed = true;
        check(r.handle("POST", "/steps/setup/pair", "p1", "x").status == 202 && "pair".equals(h.did), "the button");
        check(r.handle("POST", "/steps/setup/allow", "p1", "x").status == 404 && r.handle("POST", "/steps/setup/rm", "p1", "x").status == 404, "only guide ids");
    }

    private static void scrub() {
        section("2.65 TV report scrubbing");
        String in = "  name: Sams Room TV\n    AA:BB:CC:DD:EE:FF [ DUAL ] Johns iPhone\n  XX:XX:XX:XX:12:34 DualSense\n"
                + "peer 192.168.1.23 token=abc123def456ghi789 ok\nfe80::1c2d:3e4f:5a6b:7c8d\n"
                + "pairing code 123456\nTEXT: see you at five\n\"password\": \"hunter2\"\nssid=\"HomeNet\"\nPixel 8 of Sam sent a note\n"
                + "key 0f9a8b7c6d5e4f3a2b1c0d9e\n12:34:56.789 D DeckAirPlay: started versionCode=79\n";
        String out = TvStepScrub.clean(in, Arrays.asList("Pixel 8 of Sam", "ab", null));
        for (String bad : new String[]{"Sams Room", "AA:BB", "Johns", "12:34 Dual", "DualSense", "192.168", "abc123def", "fe80", "123456", "see you", "hunter2", "HomeNet", "Sam", "0f9a8b7c"}) {
            check(!out.contains(bad), "the report has no " + bad);
        }
        check(out.contains("12:34:56.789 D DeckAirPlay: started versionCode=79"), "a normal log line stays");
        check(TvStepScrub.clean(null, null).isEmpty(), "null");
    }

    private static String text(String name) throws Exception {
        return new String(Files.readAllBytes(new File(System.getProperty("deck.src"), name).toPath()), StandardCharsets.UTF_8);
    }

    private static void guards() throws Exception {
        if (System.getProperty("deck.src") == null) return;
        section("2.65 TV STEPS: wiring");
        String build = text("../../../../tools/build.sh"), mf = text("../../../../AndroidManifest.xml");
        check(build.contains("! -name 'TvStep*.java'"), "the public build leaves it out");
        int a = mf.indexOf(".TvStepAskActivity"), from = mf.lastIndexOf("VISOR_NET:BEGIN", a), to = mf.lastIndexOf("VISOR_NET:END", a);
        check(a > 0 && from > to, "the card is in the private block");
        check(text("../../../../proguard-rules.pro").contains("com.nokoding.deck.TvStepServe"), "kept by name");
        for (File f : new File(System.getProperty("deck.src")).listFiles()) {
            if (f.getName().startsWith("TvStep")) continue;
            for (String line : text(f.getName()).split("\n")) {
                String code = line.trim();
                if (!code.startsWith("*") && !code.startsWith("/")) check(!code.matches(".*(?<![\"\\w.])TvStep[A-Za-z0-9]*\\b.*"), f.getName() + " names no TvStep class");
            }
        }
        String card = text("TvStepAskActivity.java"), serve = text("TvStepServe.java"), routes = text("TvStepRoutes.java");
        check(card.contains("TvAdbKeyRule.trusted(") && serve.contains("void permit(String id)") && !routes.contains(".answer("), "only the card answers");
    }
}
