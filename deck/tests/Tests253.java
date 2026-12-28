package com.nokoding.deck;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.53: the one tap for the phone's ADB terminal. */
final class Tests253 {
    private Tests253() {}

    private static final String TOKEN = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    static void run() throws Exception {
        KeyPair keys = pair(), other = pair();
        keys(keys, other);
        desk(keys, other);
        rule();
        wire();
        book();
        routes(keys);
        portSearch();
        sources();
    }

    static KeyPair pair() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return g.generateKeyPair();
    }

    /** adb's own form of the public key, from Deck's copy of the encoder. */
    static String b64(KeyPair k) { return Base64.getEncoder().encodeToString(AdbCPubkey.encode((RSAPublicKey) k.getPublic())); }

    private static void keys(KeyPair keys, KeyPair other) throws Exception {
        section("2.53 keys: an adb public key, the check code, OAEP");
        String b64 = b64(keys);
        TvAdbKey k = TvAdbKey.parse(b64);
        check(k != null && TvAdbKey.parse(b64 + " visorlink@phone") != null, "a phone's key parses, with or without its name");
        check(k != null && k.code.matches("[0-9A-F]{4} [0-9A-F]{4} [0-9A-F]{4}") && !k.code.equals(TvAdbKey.parse(b64(other)).code), "a check code per key");
        check(k != null && k.fingerprint.matches("([0-9A-F]{2}:){15}[0-9A-F]{2}"), "the fingerprint has Android's shape");
        byte[] blob = Base64.getDecoder().decode(b64);
        boolean refused = TvAdbKey.parse(null) == null && TvAdbKey.parse("") == null && TvAdbKey.parse("abc") == null && TvAdbKey.parse("!!!!") == null
                && TvAdbKey.parse(Base64.getEncoder().encodeToString(new byte[524])) == null && TvAdbKey.parse(new String(new char[2000]).replace('\0', 'A')) == null;
        check(refused, "text that is not a key is refused");
        for (int at : new int[]{4, 8 + 256 + 7, 520}) {
            byte[] bad = blob.clone();
            bad[at] ^= 2;
            check(TvAdbKey.parse(Base64.getEncoder().encodeToString(bad)) == null, "a key with byte " + at + " changed is refused (no free bytes to shape the code with)");
        }
    }

    private static void desk(KeyPair keys, KeyPair other) {
        section("2.53 desk: one request, time limits, refusals");
        TvAdbKey k = TvAdbKey.parse(b64(keys)), k2 = TvAdbKey.parse(b64(other));
        TvAdbDesk d = new TvAdbDesk();
        TvAdbDesk.Request r = d.begin("a1", "dev1", "P", k, 1000);
        check(r != null && r.state == TvAdbDesk.CHECKING && d.busy(1000), "a request starts");
        check(d.begin("a2", "dev2", "Q", k2, 1001) == null, "one request at a time");
        check(d.begin("a3", "dev1", "P", k, 1002) == r, "the same phone and key asking again gets the same request");
        check(d.begin("a4", "dev1", "P", k2, 1003) == null, "the same phone with another key does not");
        check(d.find("a1", "dev2", 1004) == null && d.find("zz", "dev1", 1004) == null, "another phone cannot read it");
        check(d.allow("a1", 1005) == null, "OK does nothing before the card is up");
        check(d.asking("a1", 2000) && d.find("a1", "dev1", 2000).state == TvAdbDesk.ASKING, "the card");
        check(!d.ready("a1", 1, 2, "s", "x", 2001) && !d.paired("a1", 2001), "no pairing without the OK");
        check(d.find("a1", "dev1", 2000 + TvAdbDesk.CARD_MS - 1).state == TvAdbDesk.ASKING, "the card stays 60 seconds");
        check(d.find("a1", "dev1", 2000 + TvAdbDesk.CARD_MS).state == TvAdbDesk.FAILED && "noanswer".equals(r.why), "then it fails");
        check(d.allow("a1", 2000 + TvAdbDesk.CARD_MS + 1) == null, "a late OK does nothing");
        long t = 200_000;
        d.begin("b", "dev1", "P", k, t);
        d.asking("b", t);
        TvAdbDesk.Request b = d.allow("b", t + 5);
        check(b != null && b.state == TvAdbDesk.OPENING && d.ready("b", 40000, 41000, "deck-1", "SECRET", t + 10) && "SECRET".equals(b.secret), "OK opens the window");
        check(d.begin("c", "dev2", "Q", k2, t + 20) == null, "no second request while the window is open");
        check(d.find("b", "dev1", t + 10 + TvAdbDesk.WINDOW_MS).state == TvAdbDesk.FAILED && b.secret.isEmpty() && "window".equals(b.why), "the window closes after 60 seconds and the secret goes");
        t = 500_000;
        d.begin("e", "dev1", "P", k, t);
        check(d.find("e", "dev1", t + TvAdbDesk.CHECK_MS).state == TvAdbDesk.FAILED, "checks that hang end");
        check(d.find("e", "dev1", t + TvAdbDesk.CHECK_MS + TvAdbDesk.KEEP_MS + 1) == null, "an ended request is forgotten later");

        d = new TvAdbDesk();
        t = 1_000_000;
        for (int i = 0; i < 2; i++) {
            d.begin("r" + i, "dev1", "P", k, t + i);
            d.asking("r" + i, t + i);
            check(d.refuse("r" + i, t + i), "Back refuses");
        }
        check(d.begin("r2", "dev2", "Q", k2, t + 100) == null && d.blocked(t + 100) && d.waitSeconds(t + 100) > 590, "after two refusals no card, for any phone");
        check(d.begin("r3", "dev2", "Q", k2, t + 1 + TvAdbDesk.BLOCK_MS) != null, "ten minutes later it asks again");
        d = new TvAdbDesk();
        d.begin("g", "dev1", "P", k, 10);
        d.asking("g", 10);
        check(d.cardGone("g", 20) && d.begin("h", "dev1", "P", k, 30) == null && !d.blocked(30) && d.begin("h", "dev1", "P", k, 20 + TvAdbDesk.QUIET_MS) != null,
                "a closed card is no refusal, but the next one waits a little");
        d.forget(k.fingerprint, 20 + TvAdbDesk.QUIET_MS + 1);
        check(d.current(20 + TvAdbDesk.QUIET_MS + 2).state == TvAdbDesk.FAILED, "forgetting a phone ends its request");
    }

    private static void rule() {
        section("2.53 card keys: only a real remote or gamepad answers");
        check(TvAdbKeyRule.trusted(true, 8, false, true, "Onn-Remote Keyboard"), "the onn Bluetooth remote");
        check(!TvAdbKeyRule.trusted(true, 6, false, false, "virtual-remote") && !TvAdbKeyRule.trusted(true, 6, false, true, "virtual-remote")
                && !TvAdbKeyRule.trusted(true, 7, false, false, "virtual-search"), "the Google TV phone app's virtual remote is refused");
        check(!TvAdbKeyRule.trusted(true, -1, true, false, "Virtual") && !TvAdbKeyRule.trusted(false, -1, false, false, null), "adb input and software keys are refused");
        check(!TvAdbKeyRule.trusted(true, 3, false, false, "cec_input") && !TvAdbKeyRule.trusted(true, 4, false, false, "gpio_keypad"), "what Visor cannot tell is refused");
        int ok = TvAdbKeyRule.DPAD_CENTER, back = TvAdbKeyRule.BACK;
        TvAdbKeyRule r = new TvAdbKeyRule(1000);
        r.key(ok, true, true, false, 8, true, 1100);
        check(r.key(ok, false, false, true, 8, true, 1200) == TvAdbKeyRule.NONE, "a press right as the card appears does nothing");
        long t = 1000 + TvAdbKeyRule.ARM_MS;
        check(r.key(ok, false, false, true, 8, true, t) == TvAdbKeyRule.NONE, "an up with no down does nothing");
        check(r.key(ok, true, false, false, 8, true, t) == TvAdbKeyRule.NONE && r.key(ok, false, false, true, 8, true, t + 1) == TvAdbKeyRule.NONE, "a held OK from before does nothing");
        r.key(ok, true, true, false, 8, true, t);
        check(r.key(ok, false, false, true, 9, true, t + 1) == TvAdbKeyRule.NONE, "down and up from two devices do nothing");
        r.key(ok, true, true, false, 8, true, t);
        check(r.key(ok, false, false, false, 8, true, t + 1) == TvAdbKeyRule.NONE, "a canceled press does nothing");
        r.key(ok, true, true, false, 8, true, t);
        check(r.key(ok, false, false, true, 8, true, t + 1) == TvAdbKeyRule.ALLOW, "OK allows");
        r.key(back, true, true, false, 8, true, t);
        check(r.key(back, false, false, true, 8, true, t + 1) == TvAdbKeyRule.REFUSE, "Back refuses");
        check(r.key(ok, true, true, false, 6, false, t) == TvAdbKeyRule.UNTRUSTED && r.key(ok, false, false, true, 6, false, t + 1) == TvAdbKeyRule.NONE, "a virtual remote's OK only shows the note");
        check(r.key(back, true, true, false, -1, false, t) == TvAdbKeyRule.UNTRUSTED && r.key(back, false, false, true, -1, false, t + 1) == TvAdbKeyRule.NONE, "its Back answers nothing either");
        r.key(TvAdbKeyRule.BUTTON_A, true, true, false, 12, true, t);
        check(r.key(TvAdbKeyRule.BUTTON_A, false, false, true, 12, true, t + 1) == TvAdbKeyRule.ALLOW, "a gamepad's A or Cross");
    }

    private static void wire() {
        section("2.53 helper: command line, password, service name, names and log words");
        SecureRandom rnd = new SecureRandom();
        String password = TvAdbWire.password(rnd), token = TvAdbWire.hex(rnd, 16), service = TvAdbWire.serviceName(rnd);
        check(password.matches("[A-Za-z0-9_-]{32}") && !password.equals(TvAdbWire.password(rnd)), "a 192 bit password, new every time");
        String cmd = TvAdbWire.command("/data/app/~~ab==/com.nokoding.deck-1==/base.apk", 40000, token);
        check(cmd != null && cmd.contains("com.nokoding.deck.TvAdbHelper 40000 " + token) && !cmd.contains(password), "the command line has a port and a token only");
        check(cmd != null && AdbShellGuard.check(cmd) == null && AdbArgs.checkShell(cmd) == null, "Visor's own shell guard lets it through");
        check(TvAdbWire.command("/a b/base.apk", 4, token) == null && TvAdbWire.command("/a.apk", 0, token) == null && TvAdbWire.command("/a.apk", 4, "x;reboot") == null, "odd values make no command");
        check(TvAdbWire.sameService(service, service) && TvAdbWire.sameService(service + " (2)", service) && !TvAdbWire.sameService(service + "0", service)
                && !TvAdbWire.sameService("adb-123", service) && !TvAdbWire.sameService(null, service), "the announced name must be ours");
        check(TvAdbWire.openPort("OPEN 37123 0") == 37123 && TvAdbWire.openPort("FAIL wifioff") == 0 && TvAdbWire.openPort("OPEN x 0") == 0 && TvAdbWire.openKnown("OPEN 5 1"), "the helper's answer");
        check("A PHONE".equals(TvAdbText.name("\n\t")) && !TvAdbText.name("Bob\nOK TO ALL?!").contains("\n") && TvAdbText.name(new String(new char[99]).replace('\0', 'x')).length() == TvAdbText.NAME_MAX,
                "a phone's name is one short plain line");
        check(TvAdbText.question("Galaxy A15").equals("LET GALAXY A15 RUN COMMANDS ON THIS TV?"), "the card's question");
        boolean words = true;
        for (String why : new String[]{"noadb", "wifioff", "noport", "nocheck", "nocard", "closed", "noanswer", "helper", "window", "pairfail", "forgotten", "unpaired", "slow"})
            words &= TvAdbText.reason(why).length() > 10;
        check(words && TvAdbText.reason("noadb").contains("ADB LAB, START PAIRING"), "every reason is a plain line");
    }

    private static void book() {
        section("2.53 allowed phones");
        TvAdbBook b = new TvAdbBook();
        b.remember("d1", "AA", "1111", "one");
        b.remember("d2", "BB", "2222", "two\ttab");
        b.remember("d1", "CC", "3333", "one again");
        TvAdbBook c = TvAdbBook.load(b.save());
        check(c.phones.size() == 2 && c.knows("d1") && c.knows("d2") && !c.knows("d3"), "saved and loaded, one entry per phone");
        check(c.remove("CC") && !c.knows("d1") && !c.remove("CC"), "forget");
        for (int i = 0; i < 30; i++) c.remember("x" + i, "F" + i, "c", "n");
        check(c.phones.size() == TvAdbBook.MAX, "the list is capped");
        check(TvAdbBook.load(null).phones.isEmpty() && TvAdbBook.load("junk\n\n").phones.isEmpty(), "junk loads as empty");
    }

    /** The routes' Android side, faked. */
    static class Fake implements TvAdbRoutes.Host {
        volatile long now = 100_000;
        final TvAdbDesk desk = new TvAdbDesk();
        final List<String> log = new ArrayList<>();
        final List<TvAdbDesk.Request> started = new ArrayList<>(), ended = new ArrayList<>();
        final TvAdbBook book = new TvAdbBook();
        int connect = 37000, labs;
        private int ids;

        @Override public long now() { return now; }
        @Override public String newId() { return "0000000000000000000000000000000" + (ids++ % 10); }
        @Override public void start(TvAdbDesk.Request r) { started.add(r); }
        @Override public void done(TvAdbDesk.Request r, boolean ok) {
            ended.add(r);
            if (ok && desk.paired(r.id, now)) book.remember(r.deviceId, r.key.fingerprint, r.key.code, r.name);
            else if (!ok) desk.fail(r.id, "pairfail", now);
        }
        @Override public int connectPort() { return connect; }
        @Override public void openLab() { labs++; }
        @Override public boolean allowed(String deviceId) { return book.knows(deviceId); }
        @Override public void log(String line) { synchronized (log) { log.add(line); } }
    }

    private static void routes(KeyPair keys) {
        section("2.53 routes");
        Fake f = new Fake();
        TvAdbRoutes routes = new TvAdbRoutes(f.desk, f);
        String body = "{\"v\":1,\"key\":\"" + b64(keys) + "\",\"name\":\"A15\"}";
        check(routes.handle("POST", "/adb/pair", "{\"key\":\"nope\"}", "d1", "A").status == 400 && routes.handle("POST", "/adb/pair", "x", "d1", "A").status == 400, "not a key, not a body");
        check(routes.handle("GET", "/adb/pair", "", "d1", "A").status == 405 && routes.handle("GET", "/adb/nothing", "", "d1", "A").status == 404, "wrong method, unknown route");
        check(routes.handle("GET", "/adb/port", "", "d1", "A").status == 404, "a phone that was never allowed gets no port");
        PackRoutes.Reply r = routes.handle("POST", "/adb/pair", body, "d1", "A");
        check(r.status == 202 && f.started.size() == 1, "202 and the checks start");
        String id = f.started.get(0).id;
        check(routes.handle("POST", "/adb/pair", body, "d1", "A").status == 202 && f.started.size() == 1, "asking twice makes one card");
        check(routes.handle("POST", "/adb/pair", body, "d2", "B").status == 409, "busy for another phone");
        check(routes.handle("GET", "/adb/pair/" + id, "", "d2", "B").status == 404, "another phone cannot poll it");
        check(routes.handle("GET", "/adb/pair/" + id, "", "d1", "A").json.contains("waiting"), "waiting");
        f.desk.asking(id, f.now);
        for (String path : new String[]{"/adb/pair/" + id + "/allow", "/adb/pair/" + id + "/ok", "/adb/allow", "/adb/pair/" + id})
            routes.handle("POST", path, "{\"ok\":true}", "d1", "A");
        check(routes.handle("POST", "/adb/pair/" + id + "/done", "{\"ok\":true}", "d1", "A").status == 409 && f.desk.find(id, "d1", f.now).state == TvAdbDesk.ASKING,
                "no route allows: only the card on the TV does");
        check(routes.handle("POST", "/adb/lab", "{}", "d1", "A").status == 409, "the lab is not opened over a waiting card");
        f.desk.refuse(id, f.now);
        check(routes.handle("GET", "/adb/pair/" + id, "", "d1", "A").json.contains("refused"), "refused");
        check(routes.handle("POST", "/adb/lab", "{}", "d1", "A").status == 200 && routes.handle("POST", "/adb/lab", "{}", "d1", "A").status == 429 && f.labs == 1, "the lab opens, not again at once");
        routes.handle("POST", "/adb/pair", body, "d1", "A");
        String id2 = f.started.get(1).id;
        f.desk.asking(id2, f.now);
        f.desk.refuse(id2, f.now);
        r = routes.handle("POST", "/adb/pair", body, "d1", "A");
        check(r.status == 429 && r.json.contains("wait"), "429 after two refusals");
        f.book.remember("d1", "AA", "c", "n");
        check(routes.handle("GET", "/adb/port", "", "d1", "A").json.contains("37000"), "an allowed phone gets the port");
        f.connect = 0;
        check(routes.handle("GET", "/adb/port", "", "d1", "A").json.contains("wifioff"), "wireless debugging off");
        f.connect = TvAdbWire.PORT_UNKNOWN;
        check(routes.handle("GET", "/adb/port", "", "d1", "A").json.contains("noport"), "a port that is not found is not called off");
        f.connect = -1;
        check(routes.handle("GET", "/adb/port", "", "d1", "A").json.contains("noadb"), "no adb connection");
    }

    /** 2.59.2: the port came from a property the shell may not read, so every TV looked switched off. */
    private static void portSearch() throws IOException {
        section("2.59.2 the wireless debugging port");
        check(TvAdbWire.parcelPort("Result: Parcel(00000000 0000a1b3   '........')") == 41395 && TvAdbWire.parcelPort("Result: Parcel(00000000 00009088 '........')\n") == 37000, "the port out of the call's answer");
        check(TvAdbWire.parcelPort("Result: Parcel(00000000 00000000   '........')") == 0 && TvAdbWire.parcelPort("Result: Parcel(00000000 ffffffff   '........')") == 0, "no port, minus one");
        check(TvAdbWire.parcelPort("Result: Parcel(\n  0x00000000: ffffffff 00000032 'x')") == 0 && TvAdbWire.parcelPort("Result: Parcel(ffffffff 0000a1b3 'x')") == 0 && TvAdbWire.parcelPort("") == 0 && TvAdbWire.parcelPort(null) == 0, "a refusal is not a port");
        check(TvAdbWire.ownPort("192.168.1.23:41395") == 41395 && TvAdbWire.ownPort("192.168.1.23:5555") == 0 && TvAdbWire.ownPort("") == 0 && TvAdbWire.ownPort(null) == 0, "the port of Visor's own connection");
        check(TvAdbWire.noPort("0\n") == 0 && TvAdbWire.noPort("1") == TvAdbWire.PORT_UNKNOWN && TvAdbWire.noPort("") == TvAdbWire.PORT_UNKNOWN && TvAdbWire.noPort("null") == TvAdbWire.PORT_UNKNOWN, "off only when Android says off");
        check(AdbShellGuard.check(TvAdbWire.PORT_CALL) == null && AdbShellGuard.check(TvAdbWire.WIFI_CALL) == null && AdbArgs.checkShell(TvAdbWire.PORT_CALL) == null, "the guard lets both questions through");
        String dir = System.getProperty("deck.src");
        if (dir != null) for (File f : new File(dir).listFiles()) if (f.getName().endsWith(".java")) check2(f);
    }

    private static void check2(File f) throws IOException {
        if (read(f).contains("getprop service.adb.tls")) check(false, f.getName() + " reads a property the shell may not read");
    }

    private static String read(File f) throws IOException { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }

    private static void sources() throws IOException {
        section("2.53 guards");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        File deck = new File(dir, "../../../..");
        String card = read(new File(dir, "TvAdbAskActivity.java")), serve = read(new File(dir, "TvAdbServe.java")), helper = read(new File(dir, "TvAdbHelper.java"));
        check(!card.contains("OnClickListener") && !card.contains("setClickable") && !card.contains("new Button") && card.contains("TvAdbKeyRule.trusted("), "the card has nothing to tap and checks every key");
        int allows = 0, deskAllows = 0;
        for (File f : new File(dir).listFiles()) {
            String s = read(f);
            if (s.contains("serve.allow(")) allows += f.getName().equals("TvAdbAskActivity.java") ? 1 : 100;
            if (s.contains("desk.allow(")) deskAllows += f.getName().equals("TvAdbServe.java") ? 1 : 100;
        }
        check(allows == 1 && deskAllows == 1, "only the card can allow");
        boolean quiet = true;
        for (String line : serve.split("\n")) if (line.contains("log(") && (line.contains("password") || line.contains("token") || line.contains("secret") || line.contains("command"))) quiet = false;
        check(quiet && !helper.contains("Log.") && !helper.contains("System.out"), "no password, key or token is logged");
        check(read(new File(deck, "tools/build.sh")).contains("! -name 'TvAdb*.java'"), "the public build leaves the one tap out");
        String mf = read(new File(deck, "AndroidManifest.xml"));
        int at = mf.indexOf("android:name=\".TvAdbAskActivity\"");
        check(at > 0 && mf.substring(at, mf.indexOf("/>", at)).contains("android:exported=\"false\"") && !Guards27.publicManifest(mf).contains("TvAdb"), "the card is not exported and not in the public manifest");
        boolean named = true;
        for (File f : new File(dir).listFiles()) {
            if (f.getName().startsWith("TvAdb") || f.getName().startsWith("Spot") || f.getName().startsWith("Vmk") || f.getName().startsWith("Ptv") || f.getName().startsWith("TvStep")) continue;   // 2.55, 2.62, 2.63, 2.65: left out of the public build too
            for (String line : read(f).split("\n")) {
                String code = line.trim();
                if (code.startsWith("*") || code.startsWith("/")) continue;
                if (code.matches(".*(?<![\"\\w.])TvAdb[A-Za-z]*\\b.*") ) named = false;
            }
        }
        check(named, "no file of the public build names a TvAdb class in code");
    }
}
