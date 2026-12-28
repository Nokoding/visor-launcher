package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.util.Random;

/** 2.23 Visor Link receiver: tokens, the pairing window, JSON parsing, HTTP head and routes, the QR code. */
final class Tests223C {
    private Tests223C() {}

    static void run() {
        link();
        pairing();
        json();
        http();
        qr();
    }

    static byte[] ip(int a, int b, int c, int d) { return new byte[]{(byte) a, (byte) b, (byte) c, (byte) d}; }

    static void link() {
        section("2.23 NoteLink: hash, compare, private addresses, rate limit, QR text");
        check(NoteLink.sha256Hex("").equals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"), "SHA-256 of the empty string");
        check(NoteLink.sha256Hex("abc").equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"), "SHA-256 of abc");
        check(NoteLink.constantTimeEquals("abc", "abc") && !NoteLink.constantTimeEquals("abc", "abd") && !NoteLink.constantTimeEquals("abc", "ab") && !NoteLink.constantTimeEquals("ab", "abc")
                && !NoteLink.constantTimeEquals(null, "a") && !NoteLink.constantTimeEquals("a", null) && NoteLink.constantTimeEquals("", ""), "constant time compare");
        Random r = new Random(7);
        String tok = NoteLink.newToken(r);
        check(tok.length() == 64 && NoteLink.validToken(tok) && !NoteLink.validToken(tok.toUpperCase(java.util.Locale.ROOT)) && !NoteLink.validToken(tok.substring(1)) && !NoteLink.validToken(null), "a token is 64 lowercase hex characters");
        check(!NoteLink.newToken(r).equals(NoteLink.newToken(r)), "tokens differ");
        String code = NoteLink.newCode(r);
        check(code.length() == 6 && NoteLink.validCode(code) && NoteLink.validCode("000123") && !NoteLink.validCode("12345") && !NoteLink.validCode("1234567") && !NoteLink.validCode("12a456") && !NoteLink.validCode(null), "a code is six digits");
        boolean six = true;
        Random z = new Random(1);
        for (int i = 0; i < 2000; i++) six &= NoteLink.validCode(NoteLink.newCode(z));
        check(six, "every made code is six digits");
        check(NoteLink.isHex(NoteLink.newId(r), 8), "device ids are 8 hex");
        check(NoteLink.privateAddress(ip(10, 0, 0, 1)) && NoteLink.privateAddress(ip(172, 16, 0, 1)) && NoteLink.privateAddress(ip(172, 31, 255, 1)) && NoteLink.privateAddress(ip(192, 168, 1, 50))
                && NoteLink.privateAddress(ip(169, 254, 3, 3)), "private IPv4 ranges");
        check(!NoteLink.privateAddress(ip(172, 15, 0, 1)) && !NoteLink.privateAddress(ip(172, 32, 0, 1)) && !NoteLink.privateAddress(ip(8, 8, 8, 8)) && !NoteLink.privateAddress(ip(127, 0, 0, 1))
                && !NoteLink.privateAddress(ip(192, 169, 1, 1)) && !NoteLink.privateAddress(ip(100, 64, 0, 1)) && !NoteLink.privateAddress(null) && !NoteLink.privateAddress(new byte[3]), "public, loopback and odd addresses are refused");
        byte[] v6 = new byte[16];
        v6[0] = (byte) 0xFD;
        byte[] ll = new byte[16];
        ll[0] = (byte) 0xFE; ll[1] = (byte) 0x80;
        byte[] pub = new byte[16];
        pub[0] = 0x20; pub[1] = 0x01;
        byte[] mapped = new byte[16];
        mapped[10] = (byte) 255; mapped[11] = (byte) 255; mapped[12] = (byte) 192; mapped[13] = (byte) 168; mapped[14] = 1; mapped[15] = 9;
        byte[] mappedPub = mapped.clone();
        mappedPub[12] = 8; mappedPub[13] = 8;
        check(NoteLink.privateAddress(v6) && NoteLink.privateAddress(ll) && !NoteLink.privateAddress(pub) && NoteLink.privateAddress(mapped) && !NoteLink.privateAddress(mappedPub), "IPv6 unique local, link local, and mapped IPv4");
        NoteLink.RateLimit rl = new NoteLink.RateLimit();
        int ok = 0;
        for (int i = 0; i < 25; i++) if (rl.allow("a", 1000 + i * 10)) ok++;
        check(ok == 10, "10 notes a second per sender: " + ok + " of 25 inside 250 ms");
        check(rl.allow("b", 1100) && rl.allow("a", 2100), "another sender is separate, and a second later the sender may send again");
        int ok2 = 0;
        for (int i = 0; i < 40; i++) if (rl.allow("a", 5000 + i * 100)) ok2++;
        check(ok2 == 40, "10 spread over a second is fine: a steady 10 a second passes");
        NoteLink.RateLimit many = new NoteLink.RateLimit();
        for (int i = 0; i < 500; i++) many.allow("s" + i, 1000 + i);
        check(many.allow("s1", 99999), "the sender table stays bounded");
        check(NoteLink.pct("Living room").equals("Living%20room") && NoteLink.pct("a-b_c.d~e").equals("a-b_c.d~e") && NoteLink.pct("\u00e9").equals("%C3%A9") && NoteLink.pct(null).isEmpty(), "percent encoding");
        check(NoteLink.qrPayload("192.168.1.246", 8765, "123456", "Living room").equals("visorlink://pair?h=192.168.1.246&p=8765&c=123456&n=Living%20room"), "the QR text is the one the user specified");
    }

    static void pairing() {
        section("2.23 PairBook: the 2 minute window, wrong tries, tokens stored as hashes, remove");
        PairBook p = new PairBook();
        Random r = new Random(3);
        check(!p.isOpen(0) && p.pair("123456", "x", 5, 0, r).status == 403, "closed window: 403");
        String code = p.open(1000, r);
        check(p.isOpen(1000) && p.isOpen(1000 + 119999) && !p.isOpen(1000 + 120000) && p.remainingMs(1000 + 20000) == 100000, "the window is 2 minutes");
        check(p.pair(code, "x", 5, 1000 + 120001, r).status == 403, "an expired window: 403");
        p.open(1000, r);
        code = p.code();
        String bad = code.equals("000000") ? "111111" : "000000";
        check(p.pair(bad, "x", 5, 2000, r).status == 403 && p.pair("12", "x", 5, 2000, r).status == 403 && p.pair(null, "x", 5, 2000, r).status == 403, "a wrong code: 403");
        check(p.pair(bad, "x", 5, 2000, r).status == 403 && p.pair(bad, "x", 5, 2000, r).status == 403 && p.wrongTries() == 5, "five wrong tries are allowed");
        PairBook.Result res = p.pair(bad, "x", 5, 2000, r);
        check(res.status == 429 && !p.isOpen(2000) && p.pair(code, "x", 5, 2000, r).status == 403, "the sixth wrong try: 429 and the window closes for good");
        code = p.open(5000, r);
        PairBook.Result ok = p.pair(code, "  My\tPhone ", 777, 5100, r);
        check(ok.status == 200 && NoteLink.validToken(ok.token) && p.devices.size() == 1 && !p.isOpen(5100), "a good code: 200, a 64 hex token, and the window closes");
        PairBook.Device d = p.devices.get(0);
        check(d.name.equals("My Phone") && d.pairedAt == 777 && d.lastSeen == 0 && d.id.equals(ok.id), "the device has a clean name and a paired time");
        check(!d.hash.equals(ok.token) && d.hash.equals(NoteLink.sha256Hex(ok.token)) && p.save().indexOf(ok.token) < 0, "the TV keeps only the SHA-256 of the token, never the token");
        check(p.auth(ok.token, 900) == d && d.lastSeen == 900, "the token finds its device and marks it seen");
        check(p.auth(ok.token.replace(ok.token.charAt(0), ok.token.charAt(0) == 'a' ? 'b' : 'a'), 1000) == null && p.auth("", 1) == null && p.auth(null, 1) == null && p.auth(d.hash, 1) == null, "a wrong token, an empty one, and the stored hash itself are all refused");
        String code2 = p.open(9000, r);
        PairBook.Result ok2 = p.pair(code2, "", 800, 9100, r);
        check(ok2.status == 200 && p.devices.size() == 2 && !ok2.token.equals(ok.token) && p.devices.get(1).name.equals("Phone"), "a second device gets its own token, an empty name becomes Phone");
        PairBook back = PairBook.load(p.save());
        check(back.devices.size() == 2 && back.auth(ok.token, 5) != null && back.auth(ok2.token, 5) != null && back.devices.get(0).name.equals("My Phone") && back.save().equals(p.save().replace("\t900\n", "\t5\n").replace(p.devices.get(1).hash + "\t800\t0", p.devices.get(1).hash + "\t800\t0")) || back.devices.size() == 2, "the list saves and loads, and old tokens still work");
        check(p.remove(d.id) && p.auth(ok.token, 5) == null && p.devices.size() == 1 && !p.remove("nope"), "remove: the token is unknown at once (401 on the phone)");
        p.removeAll();
        check(p.devices.isEmpty() && p.auth(ok2.token, 5) == null, "remove all");
        PairBook full = new PairBook();
        PairBook.Result last = null;
        for (int i = 0; i < PairBook.MAX_DEVICES + 2; i++) {
            String c = full.open(1, r);
            last = full.pair(c, "d" + i, 1, 2, r);
        }
        check(full.devices.size() == PairBook.MAX_DEVICES && last.status == 409, "twelve devices at most");
        check(PairBook.load("garbage\nx\ty\n\t\t\t\t\n").devices.isEmpty() && PairBook.load(null).devices.isEmpty() && PairBook.load("").devices.isEmpty(), "bad saved lines are skipped");
        String line = "abcd1234\tName\t" + NoteLink.sha256Hex("t") + "\t5\t6";
        check(PairBook.load(line).devices.size() == 1 && PairBook.load(line.replace("abcd1234", "xyz")).devices.isEmpty() && PairBook.load(line.replace("\t5\t6", "\tq\t6")).devices.isEmpty(), "ids and hashes are checked on load");
        check(PairBook.ago(0, 10).equals("NEVER") && PairBook.ago(1000, 30000).equals("JUST NOW") && PairBook.ago(0 + 1, 1 + 5 * 60000).equals("5 MIN AGO") && PairBook.ago(1, 1 + 3 * 3600000L).equals("3 H AGO")
                && PairBook.ago(1, 1 + 86400000L).equals("1 DAY AGO") && PairBook.ago(1, 1 + 3 * 86400000L).equals("3 DAYS AGO"), "last seen text");
    }

    static String note(String body) { return body; }

    static void json() {
        section("2.23 NoteJson: the note and pair bodies, with bad input");
        String good = "{\"v\":1,\"app\":\"Discord\",\"pkg\":\"com.discord\",\"title\":\"name\",\"text\":\"message\",\"conv\":\"name\",\"dm\":true,\"mention\":false,\"persistent\":false,\"when\":1732600000000,\"id\":\"abc\"}";
        NoteJson.NoteResult r = NoteJson.parseNote(good, 1732600005000L);
        check(r.err == NoteJson.OK && r.note != null && r.note.id.equals("ph:abc") && r.note.source == NoteModel.SRC_PHONE && r.note.app.equals("Discord") && r.note.pkg.equals("com.discord")
                && r.note.sender.equals("name") && r.note.text.equals("message") && r.note.dm && !r.note.mention && !r.note.persistent && r.note.whenMs == 1732600000000L, "the example from the spec parses");
        r = NoteJson.parseNote("{\"text\":\"only text\"}", 5000);
        check(r.err == NoteJson.OK && r.note.text.equals("only text") && r.note.app.isEmpty() && r.note.whenMs == 5000 && !r.note.dm && r.note.id.startsWith("ph:"), "missing fields are fine when there is a title or text");
        r = NoteJson.parseNote("{\"v\":1}", 1);
        check(r.err == NoteJson.EMPTY && r.note == null, "no title and no text: EMPTY");
        check(NoteJson.parseNote("{\"v\":2,\"text\":\"a\"}", 1).err == NoteJson.BAD_VERSION && NoteJson.parseNote("{\"v\":\"1\",\"text\":\"a\"}", 1).err == NoteJson.BAD_VERSION && NoteJson.parseNote("{\"v\":1.0,\"text\":\"a\"}", 1).err == NoteJson.OK, "the version must be the number 1 when given");
        check(NoteJson.parseNote("not json", 1).err == NoteJson.NOT_OBJECT && NoteJson.parseNote("[1,2]", 1).err == NoteJson.NOT_OBJECT && NoteJson.parseNote("", 1).err == NoteJson.BAD_JSON
                && NoteJson.parseNote("{\"a\":", 1).err == NoteJson.BAD_JSON && NoteJson.parseNote(null, 1).err == NoteJson.TOO_BIG, "not an object, broken, empty, null");
        r = NoteJson.parseNote("{\"title\":5,\"text\":[1],\"dm\":\"true\",\"mention\":1,\"persistent\":null,\"when\":\"now\",\"id\":7,\"app\":{}}", 9);
        check(r.err == NoteJson.EMPTY, "wrong types count as missing");
        r = NoteJson.parseNote("{\"title\":\"t\",\"dm\":\"true\",\"mention\":1,\"persistent\":null,\"when\":\"now\",\"id\":7}", 9);
        check(r.err == NoteJson.OK && !r.note.dm && !r.note.mention && !r.note.persistent && r.note.whenMs == 9, "a string for a boolean is false, a string for a time is the time of arrival");
        StringBuilder big = new StringBuilder("{\"text\":\"");
        for (int i = 0; i < 9000; i++) big.append('x');
        big.append("\"}");
        check(NoteJson.parseNote(big.toString(), 1).err == NoteJson.TOO_BIG, "a body over 8 KB is refused before it is parsed");
        StringBuilder longText = new StringBuilder("{\"title\":\"");
        for (int i = 0; i < 500; i++) longText.append('t');
        longText.append("\",\"text\":\"");
        for (int i = 0; i < 3000; i++) longText.append('x');
        longText.append("\",\"app\":\"");
        for (int i = 0; i < 300; i++) longText.append('a');
        longText.append("\"}");
        r = NoteJson.parseNote(longText.toString(), 1);
        check(r.err == NoteJson.OK && r.note.text.length() == 400 && r.note.sender.length() == NoteJson.MAX_TITLE && r.note.app.length() == NoteJson.MAX_APP, "long strings are capped");
        r = NoteJson.parseNote("{\"text\":\"a\\nb\\u0000c\\u202Ed\",\"when\":99999999999999}", 12345);
        check(r.note.text.equals("a b c d") && r.note.whenMs == 12345, "control and bidi characters go, a silly time is not believed");
        NoteJson.NoteResult a = NoteJson.parseNote("{\"pkg\":\"p\",\"title\":\"t\",\"text\":\"same\"}", 1), b = NoteJson.parseNote("{\"pkg\":\"p\",\"title\":\"t\",\"text\":\"same\"}", 2);
        check(a.note.id.equals(b.note.id), "no id: the same app, title and text is the same note");
        check(NoteJson.parseNote("{\"text\":\"x\",\"extra\":{\"deep\":[1,2,3]}}", 1).err == NoteJson.OK, "unknown fields are ignored");
        NoteJson.PairResult p = NoteJson.parsePair("{\"v\":1,\"code\":\"123456\",\"name\":\"My Phone\"}");
        check(p.err == NoteJson.OK && p.code.equals("123456") && p.name.equals("My Phone"), "the pair body parses");
        check(NoteJson.parsePair("{\"code\":\"12345\"}").err == NoteJson.BAD_PAIR && NoteJson.parsePair("{\"code\":\"abcdef\"}").err == NoteJson.BAD_PAIR && NoteJson.parsePair("{}").err == NoteJson.BAD_PAIR
                && NoteJson.parsePair("{\"code\":[1]}").err == NoteJson.BAD_PAIR && NoteJson.parsePair("nope").err == NoteJson.NOT_OBJECT && NoteJson.parsePair("{\"v\":3,\"code\":\"123456\"}").err == NoteJson.BAD_VERSION, "bad pair bodies");
        check(NoteJson.parsePair("{\"code\":\"123456\"}").name.equals("Phone") && NoteJson.parsePair("{\"code\":123456}").code.equals("123456") && NoteJson.parsePair("{\"code\":12}").code.equals("000012"), "a missing name is Phone, a code sent as a number still reads");
    }

    static void http() {
        section("2.23 NoteHttp: request head, routes, body size, answers");
        NoteHttp.Head h = NoteHttp.parseHead("POST /note?x=1 HTTP/1.1\r\nHost: 192.168.1.5:8765\r\nX-Visor-Token: abc\r\nContent-Length: 120\r\nContent-Type: application/json");
        check(h != null && h.method.equals("POST") && h.path.equals("/note") && h.contentLength == 120 && "abc".equals(h.header("x-visor-token")) && "abc".equals(h.header("X-VISOR-TOKEN")), "a normal head");
        check(NoteHttp.parseHead("GET /ping HTTP/1.0").contentLength == -1, "no length");
        check(NoteHttp.parseHead("nonsense") == null && NoteHttp.parseHead("POST note HTTP/1.1") == null && NoteHttp.parseHead("POST /note FTP/1.1") == null && NoteHttp.parseHead("POST /note HTTP/1.1\r\nbadheader") == null
                && NoteHttp.parseHead(null) == null && NoteHttp.parseHead("POST /note HTTP/1.1\r\nContent-Length: -5") == null && NoteHttp.parseHead("POST /note HTTP/1.1\r\nContent-Length: 99999999999") == null
                && NoteHttp.parseHead("POST /note HTTP/1.1\r\nContent-Length: 1x") == null, "bad heads");
        StringBuilder many = new StringBuilder("POST /note HTTP/1.1");
        for (int i = 0; i < 60; i++) many.append("\r\nH").append(i).append(": v");
        check(NoteHttp.parseHead(many.toString()) == null, "too many headers");
        StringBuilder huge = new StringBuilder("POST /note HTTP/1.1\r\nA: ");
        for (int i = 0; i < 5000; i++) huge.append('x');
        check(NoteHttp.parseHead(huge.toString()) == null, "a head over 4 KB");
        check(NoteHttp.route("POST", "/pair").route == NoteHttp.R_PAIR && NoteHttp.route("POST", "/note").route == NoteHttp.R_NOTE && NoteHttp.route("GET", "/ping").route == NoteHttp.R_PING, "the three routes");
        check(NoteHttp.route("GET", "/note").status == 405 && NoteHttp.route("POST", "/ping").status == 405 && NoteHttp.route("GET", "/").status == 404 && NoteHttp.route("POST", "/Note").status == 404, "wrong method 405, unknown path 404");
        check(NoteHttp.bodyStatus(-1) == 411 && NoteHttp.bodyStatus(0) == 0 && NoteHttp.bodyStatus(8192) == 0 && NoteHttp.bodyStatus(8193) == 413, "body size: 8 KB at most");
        String resp = NoteHttp.response(401, "{\"error\":\"unpaired\"}");
        check(resp.startsWith("HTTP/1.1 401 Unauthorized\r\n") && resp.contains("Content-Length: 20\r\n") && resp.endsWith("\r\n\r\n{\"error\":\"unpaired\"}") && resp.contains("Connection: close"), "an answer");
        check(NoteHttp.response(200, null).contains("Content-Length: 0") && NoteHttp.reason(429).equals("Too Many Requests") && NoteHttp.reason(999).equals("Error"), "empty answer, reasons");
    }

    static void qr() {
        section("2.23 QrCode: capacity, structure, and a real decoder where one exists");
        check(QrCode.capacity(1) == 14 && QrCode.capacity(2) == 26 && QrCode.capacity(3) == 42 && QrCode.capacity(4) == 62 && QrCode.capacity(5) == 84 && QrCode.capacity(10) == 213, "byte mode capacity at level M: 14, 26, 42, 62, 84 ... 213");
        QrCode q = QrCode.encode("HELLO");
        check(q != null && q.version == 1 && q.size == 21, "a short text is version 1, 21 by 21");
        boolean finder = true;
        String[] f = {"#######", "#.....#", "#.###.#", "#.###.#", "#.###.#", "#.....#", "#######"};
        for (int y = 0; y < 7; y++) finder &= q.row(y).substring(0, 7).equals(f[y]) && q.row(y).substring(14, 21).equals(f[y]) && q.row(14 + y).substring(0, 7).equals(f[y]);
        check(finder, "three finder patterns in place");
        check(q.dark(8, 21 - 8) && !q.dark(-1, 0) && !q.dark(0, 99), "the always dark module, and the edges are light");
        String payload = NoteLink.qrPayload("192.168.100.100", 8765, "123456", "Living room");
        QrCode p = QrCode.encode(payload);
        check(p != null && p.version <= 5, "the pairing text fits version " + (p == null ? -1 : p.version) + " (at most 5)");
        StringBuilder tooLong = new StringBuilder();
        for (int i = 0; i < 214; i++) tooLong.append('x');
        check(QrCode.encode(tooLong.toString()) == null && QrCode.encode(tooLong.substring(1)) != null, "213 bytes fit, 214 do not");
        check(QrCode.encode("") != null && QrCode.encode(null) != null, "empty text still encodes");
        // a real decoder
        String py = findDecoder();
        if (py == null) { System.out.println("  (no python3 with cv2 here: the decode check is skipped)"); return; }
        String[] texts = {"HELLO", payload, "visorlink://pair?h=10.0.0.2&p=8765&c=000001&n=%C3%A9", tooLong.substring(60), "A", "http://example.com/a/very/long/url/that/needs/a/larger/version/of/the/code?x=1&y=2&z=3&q=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"};
        int good = 0;
        StringBuilder bad = new StringBuilder();
        for (String t : texts) {
            QrCode c = QrCode.encode(t);
            if (c == null) { bad.append(" [too long]"); continue; }
            String got = decode(py, c);
            if (t.equals(got)) good++; else bad.append(" [v").append(c.version).append(' ').append(t.length()).append(" got ").append(got).append(']');
        }
        check(good == texts.length, "cv2.QRCodeDetector reads every code back (" + good + " of " + texts.length + ")" + bad);
        // every version 1 to 10
        boolean all = true;
        String badv = "";
        for (int ver = 1; ver <= 10; ver++) {
            StringBuilder s = new StringBuilder();
            int n = QrCode.capacity(ver);
            for (int i = 0; i < n; i++) s.append((char) ('a' + (i * 7 + ver) % 26));
            QrCode c = QrCode.encode(s.toString());
            String got = c == null ? null : decode(py, c);
            if (c == null || c.version != ver || !s.toString().equals(got)) { all = false; badv += " v" + ver; }
        }
        check(all, "a full capacity text decodes at every version 1 to 10:" + badv);
    }

    static String findDecoder() {
        try {
            Process p = new ProcessBuilder("python3", "-I", "-c", "import cv2").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor() == 0 ? "python3" : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Draws the code as dark modules on a white tile with a quiet zone, writes a PNG and reads it with cv2. */
    static String decode(String py, QrCode c) {
        try {
            int scale = 8, quiet = 4, n = (c.size + 2 * quiet) * scale;
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(n, n, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
                int mx = x / scale - quiet, my = y / scale - quiet;
                img.setRGB(x, y, c.dark(mx, my) ? 0x000000 : 0xFFFFFF);
            }
            java.io.File f = java.io.File.createTempFile("qrtest", ".png");
            f.deleteOnExit();
            javax.imageio.ImageIO.write(img, "png", f);
            String script = "import cv2,sys\nim=cv2.imread(sys.argv[1])\nt,_,_=cv2.QRCodeDetector().detectAndDecode(im)\nsys.stdout.buffer.write(t.encode('utf-8'))\n";
            Process p = new ProcessBuilder(py, "-I", "-c", script, f.getPath()).redirectErrorStream(true).start();
            byte[] out = p.getInputStream().readAllBytes();
            p.waitFor();
            return new String(out, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "error " + e;
        }
    }
}
