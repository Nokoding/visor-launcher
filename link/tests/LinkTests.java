package com.nokoding.visorlink;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** JVM tests for the pure Visor Link classes. Run with link/tools/test.sh. */
public final class LinkTests {
    private static int pass;
    private static int fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static void section(String s) { System.out.println("[" + s + "]"); }

    public static void main(String[] args) throws Exception {
        token();
        code();
        address();
        privateHosts();
        deepLink();
        results();
        discord();
        rules();
        payload();
        dedupe();
        http();
        System.out.println(pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    private static final String TOKEN = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    private static void token() {
        section("token header");
        check(Token.valid(TOKEN), "64 lowercase hex is a token");
        check(Token.valid("0000000000000000000000000000000000000000000000000000000000000000"), "all zeros is still well formed");
        check(!Token.valid(TOKEN.toUpperCase(java.util.Locale.ROOT)), "uppercase is not accepted, the TV sends lowercase");
        check(!Token.valid(TOKEN.substring(1)) && !Token.valid(TOKEN + "a"), "63 and 65 characters");
        check(!Token.valid("g" + TOKEN.substring(1)), "a non hex character");
        check(!Token.valid("") && !Token.valid(null), "empty and null");
        check(!Token.valid(" " + TOKEN.substring(1)), "a space inside");
        check(TOKEN.equals(Token.headerValue(TOKEN)), "the header carries the stored token as is");
        check(Token.headerValue("") == null && Token.headerValue(null) == null && Token.headerValue("abc") == null, "no header value for a missing or bad token");
        check("X-Visor-Token".equals(Token.HEADER), "header name");
    }

    private static void code() {
        section("pairing code");
        check(Code.valid("123456") && Code.valid("000000") && Code.valid(" 123456\n"), "six digits, trimmed");
        check(!Code.valid("12345") && !Code.valid("1234567") && !Code.valid("12345a") && !Code.valid("12 456"), "wrong length or characters");
        check(!Code.valid("") && !Code.valid(null), "empty and null");
        check(!Code.valid("\u0661\u0662\u0663\u0664\u0665\u0666"), "non ASCII digits are refused");
        check("123456".equals(Code.normalize(" 123456 ")) && "".equals(Code.normalize(null)), "normalize");
    }

    private static void address() {
        section("address");
        check("192.168.1.50".equals(Address.cleanHost(" 192.168.1.50 ")), "trim");
        check("192.168.1.50".equals(Address.cleanHost("http://192.168.1.50:8765/note")), "scheme, port and path dropped");
        check("onn-tv.local".equals(Address.cleanHost("onn-tv.local")), "host name kept");
        check("".equals(Address.cleanHost("")) && "".equals(Address.cleanHost(null)), "empty and null");
        check("".equals(Address.cleanHost("192.168 1.5")), "space inside is refused");
        check("".equals(Address.cleanHost("a;b")), "odd characters refused");
        check(8000 == Address.portInHost("192.168.1.5:8000"), "port after the host");
        check(-1 == Address.portInHost("192.168.1.5"), "no port typed");
        check(-1 == Address.portInHost("fe80::1"), "an IPv6 style string is not read as host:port");
        check(8765 == Address.parsePort("", 8765) && 8765 == Address.parsePort("abc", 8765), "bad port falls back");
        check(8765 == Address.parsePort("0", 8765) && 8765 == Address.parsePort("65536", 8765) && 8765 == Address.parsePort("123456", 8765), "port range");
        check(65535 == Address.parsePort("65535", 1) && 1 == Address.parsePort(" 1 ", 9), "port edges");
        check("http://192.168.1.50:8765/note".equals(Address.noteUrl("192.168.1.50", 8765)), "url");
        check(Address.noteUrl("", 8765) == null && Address.noteUrl("x", 0) == null, "no url without a host or port");
        check("http://192.168.1.50:8765/pair".equals(Address.url("192.168.1.50", 8765, "/pair")), "pair url");
        check("http://192.168.1.50:8765/ping".equals(Address.url("192.168.1.50", 8765, "/ping")), "ping url");
        check(Address.url("x", 65536, "/pair") == null && Address.url("x", 1, null) == null && Address.url(null, 1, "/p") == null, "url refuses a bad port, path or host");
    }

    private static void privateHosts() {
        section("address validation");
        String[] ok = {"192.168.1.50", "192.168.0.1", "10.0.0.5", "10.255.255.255", "172.16.0.1", "172.31.255.254", "169.254.3.4",
            "onn-tv", "onn-tv.local", "Living-Room.LAN", "tv.home.arpa", "box.home", "box.internal", "ONN-TV.LOCAL"};
        for (String h : ok) check(Address.isPrivateHost(h), "private: " + h);
        String[] bad = {"8.8.8.8", "1.1.1.1", "172.15.0.1", "172.32.0.1", "192.167.1.1", "193.168.1.1", "11.0.0.1", "127.0.0.1", "0.0.0.0",
            "example.com", "tv.example.com", "evil.local.example.com", "999.168.1.1", "192.168.1", "192.168.1.1.1", "192.168.1.256",
            "", "   ", "a b", ".local", "tv..local", "-tv", "fe80::1", "[::1]"};
        for (String h : bad) check(!Address.isPrivateHost(h), "refused: " + h);
        check(!Address.isPrivateHost(null), "null is refused");
        check(Address.isPrivateHost("http://192.168.1.50:8765/pair"), "a pasted url is cleaned first");
        StringBuilder long1 = new StringBuilder();
        for (int i = 0; i < 300; i++) long1.append('a');
        check(!Address.isPrivateHost(long1.toString()), "a 300 character name is refused");
    }

    private static void deepLink() {
        section("deep link");
        DeepLink d = DeepLink.parse("visorlink://pair?h=192.168.1.50&p=8765&c=123456&n=Living%20room");
        check(d.problem == DeepLink.NONE && "192.168.1.50".equals(d.host) && d.port == 8765 && "123456".equals(d.code) && "Living room".equals(d.name) && d.canPair(), "the example from the TV");
        d = DeepLink.parse("visorlink://pair?n=Den+TV&c=000001&p=9000&h=onn-tv.local");
        check(d.canPair() && d.port == 9000 && "Den TV".equals(d.name) && "onn-tv.local".equals(d.host), "any order, plus as a space, host name");
        d = DeepLink.parse("VISORLINK://PAIR?h=10.0.0.2&c=123456");
        check(d.canPair() && d.port == Address.DEFAULT_PORT && d.name.isEmpty(), "case does not matter, port and name optional");
        d = DeepLink.parse("visorlink://pair?h=192.168.1.5&p=8765");
        check(d.problem == DeepLink.NONE && d.code.isEmpty() && !d.canPair(), "no code: fill the fields, do not pair");
        d = DeepLink.parse("visorlink://pair?h=192.168.1.5&c=12345");
        check(d.problem == DeepLink.NONE && d.code.isEmpty() && !d.canPair(), "a 5 digit code is not used");
        d = DeepLink.parse("visorlink://pair?h=192.168.1.5&c=12ab56");
        check(!d.canPair(), "a code with letters is not used");
        d = DeepLink.parse("visorlink://pair?c=123456&p=8765");
        check(d.problem == DeepLink.BAD_HOST && !d.canPair(), "no host");
        d = DeepLink.parse("visorlink://pair?h=&c=123456");
        check(d.problem == DeepLink.BAD_HOST, "empty host");
        d = DeepLink.parse("visorlink://pair?h=8.8.8.8&c=123456");
        check(d.problem == DeepLink.BAD_HOST && !d.canPair(), "a public address is refused");
        d = DeepLink.parse("visorlink://pair?h=evil.example.com&c=123456");
        check(d.problem == DeepLink.BAD_HOST, "an internet name is refused");
        d = DeepLink.parse("visorlink://pair?h=192.168.1.5%2Fx&c=123456");
        check(d.problem == DeepLink.BAD_HOST || d.host.equals("192.168.1.5"), "a slash in the host never ends up in the host");
        d = DeepLink.parse("visorlink://pair?h=192.168.1.5&p=0&c=123456");
        check(d.problem == DeepLink.BAD_PORT, "port 0");
        d = DeepLink.parse("visorlink://pair?h=192.168.1.5&p=65536&c=123456");
        check(d.problem == DeepLink.BAD_PORT, "port 65536");
        d = DeepLink.parse("visorlink://pair?h=192.168.1.5&p=abc&c=123456");
        check(d.problem == DeepLink.BAD_PORT, "port abc");
        d = DeepLink.parse("visorlink://pair?h=192.168.1.5&p=-1&c=123456");
        check(d.problem == DeepLink.BAD_PORT, "negative port");
        d = DeepLink.parse("visorlink://pair?h=192.168.1.5&p=65535&c=123456");
        check(d.canPair() && d.port == 65535, "port 65535");
        d = DeepLink.parse("visorlink://pair?h=192.168.1.5&p=&c=123456");
        check(d.canPair() && d.port == Address.DEFAULT_PORT, "an empty port means the default");
        d = DeepLink.parse("visorlink://other?h=192.168.1.5&c=123456");
        check(d.problem == DeepLink.NOT_OURS, "another host");
        d = DeepLink.parse("http://pair?h=192.168.1.5&c=123456");
        check(d.problem == DeepLink.NOT_OURS, "another scheme");
        check(DeepLink.parse(null).problem == DeepLink.NOT_OURS && DeepLink.parse("").problem == DeepLink.NOT_OURS && DeepLink.parse("not a url").problem == DeepLink.NOT_OURS, "null, empty and junk");
        check(DeepLink.parse("visorlink://pair").problem == DeepLink.BAD_HOST, "no query at all");
        check(DeepLink.parse("visorlink://pair?").problem == DeepLink.BAD_HOST && DeepLink.parse("visorlink://pair?&&=&h").problem == DeepLink.BAD_HOST, "odd queries do not crash");
        check(!DeepLink.parse("visorlink://pair?h=192.168.1.5&n=%ZZ&c=123456").canPair(), "a broken escape makes the whole link BAD LINK, no crash");
        check(DeepLink.parse("visorlink://pair?h=%ZZ&c=123456").problem == DeepLink.NOT_OURS, "a broken escape in the host");
        d = DeepLink.parse("visorlink://pair?h=192.168.1.5&h=8.8.8.8&c=123456");
        check("192.168.1.5".equals(d.host), "the first value of a repeated name wins");
        StringBuilder huge = new StringBuilder("visorlink://pair?h=192.168.1.5&c=123456&n=");
        for (int i = 0; i < 3000; i++) huge.append('x');
        check(DeepLink.parse(huge.toString()).problem == DeepLink.NOT_OURS, "a link over 2000 characters is refused");
        StringBuilder nm = new StringBuilder();
        for (int i = 0; i < 100; i++) nm.append('n');
        d = DeepLink.parse("visorlink://pair?h=192.168.1.5&c=123456&n=" + nm);
        check(d.name.length() == DeepLink.MAX_NAME, "the TV name is cut to 40");
        check("a b".equals(DeepLink.cleanName("a\nb")) && "".equals(DeepLink.cleanName(null)), "control characters in the name become spaces");
        check(LinkResult.BAD_LINK_HOST.equals(LinkResult.fromLink(DeepLink.BAD_HOST)) && LinkResult.BAD_LINK_PORT.equals(LinkResult.fromLink(DeepLink.BAD_PORT))
                && LinkResult.BAD_LINK.equals(LinkResult.fromLink(DeepLink.NOT_OURS)), "problems map to screen words");
    }

    private static void results() {
        section("results");
        check(LinkResult.PAIRED.equals(LinkResult.fromPair(200)), "pair 200 is PAIRED");
        check("WRONG OR EXPIRED CODE".equals(LinkResult.fromPair(403)), "pair 403 is WRONG OR EXPIRED CODE");
        check("TOO MANY TRIES".equals(LinkResult.fromPair(429)), "pair 429 is TOO MANY TRIES");
        check("TV ERROR 500".equals(LinkResult.fromPair(500)) && "TV ERROR 401".equals(LinkResult.fromPair(401)) && "TV ERROR 204".equals(LinkResult.fromPair(204)), "other pair answers keep their number");
        check(LinkResult.SENT.equals(LinkResult.fromNote(200)) && LinkResult.SENT.equals(LinkResult.fromNote(204)), "note 2xx is SENT");
        check(LinkResult.UNPAIRED.equals(LinkResult.fromNote(401)), "note 401 is UNPAIRED");
        check("TV ERROR 403".equals(LinkResult.fromNote(403)) && "TV ERROR 413".equals(LinkResult.fromNote(413)) && "TV ERROR 500".equals(LinkResult.fromNote(500)), "other note codes keep their number");
        check(LinkResult.PAIRED.equals(LinkResult.fromPing(200)) && LinkResult.UNPAIRED.equals(LinkResult.fromPing(401)) && "TV ERROR 503".equals(LinkResult.fromPing(503)), "ping mapping");
        check(LinkResult.unreachable(LinkResult.TV_NOT_FOUND) && !LinkResult.unreachable(LinkResult.UNPAIRED), "only TV NOT FOUND counts as unreachable");
        check(LinkResult.good(LinkResult.PAIRED) && LinkResult.good(LinkResult.SENT) && !LinkResult.good(LinkResult.UNPAIRED) && !LinkResult.good(LinkResult.TOO_MANY), "green words");
    }

    private static void discord() {
        section("discord guess");
        check(DiscordGuess.isDiscord("com.discord") && !DiscordGuess.isDiscord("com.discordish") && !DiscordGuess.isDiscord(null), "package match");
        check(DiscordGuess.dm("msg", "alex", null, false), "plain message with no channel marker is a DM");
        check(DiscordGuess.dm(null, "alex", null, false), "a missing category counts as a message");
        check(!DiscordGuess.dm("msg", "alex (#general, My Server)", null, false), "# in the title means a channel");
        check(!DiscordGuess.dm("msg", "alex", "#general", false), "# in the conversation title means a channel");
        check(!DiscordGuess.dm("msg", "alex", null, true), "group conversation is not a DM");
        check(!DiscordGuess.dm("call", "alex", null, false), "a call is not a DM");
        check(DiscordGuess.mention("alex", null, "alex mentioned you in #general"), "mentioned you in text");
        check(DiscordGuess.mention("Alex Mentioned You", null, "hi"), "case does not matter");
        check(DiscordGuess.mention("x", "y", "z mentioned you") && !DiscordGuess.mention("x", "y", "hello there"), "no mention");
        check(!DiscordGuess.mention(null, null, null), "nulls are safe");
    }

    private static NoteRules.Config cfg(String... pkgs) {
        NoteRules.Config c = new NoteRules.Config();
        c.apps = new HashSet<>(java.util.Arrays.asList(pkgs));
        c.discordOnlyDmMention = true;
        c.skipWhileScreenOn = true;
        c.onlyOnWifi = true;
        return c;
    }

    private static NoteRules.Env env(boolean screenOn, boolean wifi) {
        NoteRules.Env e = new NoteRules.Env();
        e.ownPkg = "com.nokoding.visorlink";
        e.screenOn = screenOn;
        e.onWifi = wifi;
        return e;
    }

    private static void rules() {
        section("filter rules");
        NoteRules.Config c = cfg("com.discord", "com.whatsapp");
        NoteRules.Env e = env(false, true);
        NoteRules.Decision d = NoteRules.decide(new NoteInput("com.discord", "msg", "alex", "hey"), c, e);
        check(d.send && d.dm && !d.mention && !d.persistent, "Discord DM goes through with dm set");
        d = NoteRules.decide(new NoteInput("com.discord", "msg", "alex (#general, Srv)", "hey all"), c, e);
        check(!d.send, "Discord channel chatter is dropped when the DM and mention toggle is on");
        d = NoteRules.decide(new NoteInput("com.discord", "msg", "alex (#general, Srv)", "alex mentioned you"), c, e);
        check(d.send && d.mention && !d.dm, "Discord mention in a channel goes through with mention set");
        c.discordOnlyDmMention = false;
        d = NoteRules.decide(new NoteInput("com.discord", "msg", "alex (#general, Srv)", "hey all"), c, e);
        check(d.send && !d.dm && !d.mention, "with the toggle off everything from Discord goes through, flags false");
        c.discordOnlyDmMention = true;

        d = NoteRules.decide(new NoteInput("com.whatsapp", "msg", "Mum", "dinner?"), c, e);
        check(d.send && d.dm, "other apps are not held to the Discord rule, and a message counts as dm");
        NoteInput grp = new NoteInput("com.whatsapp", "msg", "Group", "hi");
        grp.isGroup = true;
        check(!NoteRules.decide(grp, c, e).dm, "group message is not dm");
        check(!NoteRules.decide(new NoteInput("com.other", "msg", "a", "b"), c, e).send, "an app that is not ticked is dropped");
        check(!NoteRules.decide(new NoteInput("com.nokoding.visorlink", "msg", "a", "b"), cfg("com.nokoding.visorlink"), e).send, "own notifications are never mirrored, even if ticked");
        check(!NoteRules.decide(new NoteInput("android", "msg", "a", "b"), cfg("android"), e).send, "android system package dropped");
        check(!NoteRules.decide(new NoteInput("com.android.systemui", "msg", "a", "b"), cfg("com.android.systemui"), e).send, "system ui dropped");
        NoteInput ong = new NoteInput("com.whatsapp", "msg", "a", "b");
        ong.ongoing = true;
        check(!NoteRules.decide(ong, c, e).send, "ongoing dropped");
        check(!NoteRules.decide(new NoteInput("com.whatsapp", "transport", "Song", "Artist"), c, e).send, "media transport dropped");
        check(!NoteRules.decide(new NoteInput("com.whatsapp", "progress", "Download", "50%"), c, e).send, "progress dropped");
        check(!NoteRules.decide(new NoteInput("com.whatsapp", "sys", "x", "y"), c, e).send, "sys category dropped");
        NoteInput sum = new NoteInput("com.whatsapp", "msg", "3 messages", "x");
        sum.groupSummary = true;
        check(!NoteRules.decide(sum, c, e).send, "group summary dropped");
        check(!NoteRules.decide(new NoteInput("com.whatsapp", "msg", "", "  "), c, e).send, "blank note dropped");
        check(NoteRules.decide(new NoteInput("com.whatsapp", "msg", "", "text only"), c, e).send, "text without a title is fine");
        check(!NoteRules.decide(new NoteInput("com.whatsapp", "msg", "a", "b"), c, env(true, true)).send, "screen on drops it when skip is on");
        c.skipWhileScreenOn = false;
        check(NoteRules.decide(new NoteInput("com.whatsapp", "msg", "a", "b"), c, env(true, true)).send, "screen on is fine when skip is off");
        check(!NoteRules.decide(new NoteInput("com.whatsapp", "msg", "a", "b"), c, env(false, false)).send, "off wifi drops it when wifi only is on");
        c.onlyOnWifi = false;
        check(NoteRules.decide(new NoteInput("com.whatsapp", "msg", "a", "b"), c, env(false, false)).send, "off wifi is fine when wifi only is off");
        NoteInput call = new NoteInput("com.whatsapp", "call", "Mum", "Incoming call");
        d = NoteRules.decide(call, c, e);
        check(d.send && d.persistent, "a call is sent as persistent");
        check(NoteRules.decide(new NoteInput("com.whatsapp", "alarm", "Alarm", "7:00"), c, e).persistent, "an alarm is persistent");
        check(!NoteRules.decide(new NoteInput("com.whatsapp", "email", "a", "b"), c, e).persistent, "other categories are not persistent");
        check(!NoteRules.decide(null, c, e).send && !NoteRules.decide(new NoteInput("", "msg", "a", "b"), c, e).send, "null and empty package");
    }

    private static void payload() throws Exception {
        section("payload");
        NoteInput n = new NoteInput("com.discord", "msg", "alex", "hello");
        n.appLabel = "Discord";
        n.key = "0|com.discord|7|null|10234";
        n.whenMs = 1732600000000L;
        NoteRules.Decision d = new NoteRules.Decision();
        d.dm = true;
        JSONObject o = new JSONObject(Payload.build(n, d, 5L));
        check(o.getInt("v") == 1 && "Discord".equals(o.getString("app")) && "com.discord".equals(o.getString("pkg")), "v, app, pkg");
        check("alex".equals(o.getString("title")) && "hello".equals(o.getString("text")), "title and text");
        check("alex".equals(o.getString("conv")), "conv falls back to the title");
        check(o.getBoolean("dm") && !o.getBoolean("mention") && !o.getBoolean("persistent"), "flags");
        check(o.getLong("when") == 1732600000000L && "0|com.discord|7|null|10234".equals(o.getString("id")), "when and id");
        check(o.length() == 14, "the eleven protocol fields, and noReply, linkV and openV");
        n.conv = "#general";
        check("#general".equals(new JSONObject(Payload.build(n, d, 5L)).getString("conv")), "conv kept when set");
        n.whenMs = 0;
        check(new JSONObject(Payload.build(n, d, 777L)).getLong("when") == 777L, "when falls back to now");

        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 1000; i++) big.append('x');
        n.text = big.toString();
        check(new JSONObject(Payload.build(n, d, 1L)).getString("text").length() == Payload.MAX_TEXT, "text capped at 400");
        // A cut must not split an emoji (surrogate pair).
        StringBuilder em = new StringBuilder();
        for (int i = 0; i < 399; i++) em.append('a');
        em.append("😀😀");
        String cut = Payload.cap(em.toString(), 400);
        check(cut.length() == 399 && !Character.isHighSurrogate(cut.charAt(cut.length() - 1)), "no split surrogate pair");
        check("".equals(Payload.cap(null, 5)) && "abc".equals(Payload.cap("abc", 5)), "cap on null and short strings");

        // Worst case: every field full of characters that JSON escapes to six bytes.
        NoteInput w = new NoteInput();
        String bad = "\u0001\"\\ é中";
        StringBuilder s = new StringBuilder();
        while (s.length() < 1000) s.append(bad);
        w.pkg = s.toString(); w.appLabel = s.toString(); w.title = s.toString(); w.text = s.toString();
        w.conv = s.toString(); w.key = s.toString(); w.whenMs = Long.MAX_VALUE;
        String body = Payload.build(w, d, 1L);
        check(body.getBytes(StandardCharsets.UTF_8).length < Payload.MAX_BODY_BYTES, "worst case body stays under 8 KB");
        check(new JSONObject(body).has("text"), "worst case body still parses");

        JSONObject t = new JSONObject(Payload.test(123456L));
        check("Visor Link".equals(t.getString("app")) && t.getBoolean("dm") && t.getLong("when") == 123456L, "test note");
        check(t.getString("id").startsWith("visorlink-test-"), "test note id");
        NoteInput nul = new NoteInput();
        nul.pkg = null; nul.appLabel = null; nul.title = null; nul.text = null; nul.key = null;
        check(new JSONObject(Payload.build(nul, new NoteRules.Decision(), 1L)).getString("title").isEmpty(), "null fields become empty strings");
    }

    private static void dedupe() {
        section("dedupe");
        Dedupe dd = new Dedupe();
        check(dd.accept("k1", "a", "hi", 1000), "first sight is sent");
        check(!dd.accept("k1", "a", "hi", 2000), "same key and same content is a repeat");
        check(dd.accept("k1", "a", "hi again", 3000), "same key with new text is sent");
        check(dd.accept("k2", "a", "hi again", 3000), "another key is sent");
        check(dd.accept("k1", "a", "hi again", 3000 + Dedupe.TTL_MS), "a repeat after the time window is sent");
        dd.forget("k2");
        check(dd.accept("k2", "a", "hi again", 3100), "a removed key is sent again");
        check(dd.accept(null, "a", "b", 1) && dd.accept("", "a", "b", 1), "no key means no dedupe");
        check(dd.accept("k3", null, null, 10) && !dd.accept("k3", null, null, 11), "null text is safe");
        check(dd.accept("k4", "a", "b", 5000) && dd.accept("k4", "a", "b", 4000), "a clock that went backwards does not block");
        Dedupe many = new Dedupe();
        for (int i = 0; i < 1000; i++) many.accept("key" + i, "t", "x", i);
        check(many.size() <= Dedupe.MAX_KEYS, "memory is bounded");
        check(many.accept("key0", "t", "x", 2000), "an evicted old key is accepted again");
    }

    private static final class Seen {
        final AtomicReference<String> token = new AtomicReference<>();
        final AtomicReference<String> body = new AtomicReference<>();
        final AtomicReference<String> type = new AtomicReference<>();
        final AtomicReference<String> method = new AtomicReference<>();
        final AtomicReference<String> path = new AtomicReference<>();
        final AtomicInteger calls = new AtomicInteger();
    }

    private static com.sun.net.httpserver.HttpHandler handler(final Seen seen, final int code, final String answer) {
        return new com.sun.net.httpserver.HttpHandler() {
            @Override public void handle(HttpExchange x) throws IOException {
                seen.calls.incrementAndGet();
                seen.method.set(x.getRequestMethod());
                seen.path.set(x.getRequestURI().getPath());
                seen.token.set(x.getRequestHeaders().getFirst("X-Visor-Token"));
                seen.type.set(x.getRequestHeaders().getFirst("Content-Type"));
                seen.body.set(read(x.getRequestBody()));
                writeAnswer(x, code, answer);
            }
        };
    }

    private static void writeAnswer(HttpExchange x, int code, String answer) throws IOException {
        byte[] resp = answer.getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(code, resp.length);
        x.getResponseBody().write(resp);
        x.close();
    }

    private static void http() throws Exception {
        section("http round trip");
        final Seen note = new Seen();
        final Seen ping = new Seen();
        final Seen pair = new Seen();
        HttpServer srv = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        // /note and /ping answer 200 for the right token and 401 for anything else, like the TV does.
        srv.createContext("/note", new com.sun.net.httpserver.HttpHandler() {
            @Override public void handle(HttpExchange x) throws IOException {
                note.calls.incrementAndGet();
                note.method.set(x.getRequestMethod());
                note.path.set(x.getRequestURI().getPath());
                note.token.set(x.getRequestHeaders().getFirst("X-Visor-Token"));
                note.type.set(x.getRequestHeaders().getFirst("Content-Type"));
                note.body.set(read(x.getRequestBody()));
                writeAnswer(x, TOKEN.equals(note.token.get()) ? 200 : 401, "{}");
            }
        });
        srv.createContext("/ping", new com.sun.net.httpserver.HttpHandler() {
            @Override public void handle(HttpExchange x) throws IOException {
                ping.calls.incrementAndGet();
                ping.method.set(x.getRequestMethod());
                ping.path.set(x.getRequestURI().getPath());
                ping.token.set(x.getRequestHeaders().getFirst("X-Visor-Token"));
                writeAnswer(x, TOKEN.equals(ping.token.get()) ? 200 : 401, "{}");
            }
        });
        // /pair: code 123456 is good, 000000 is "too many tries", 777777 is a 200 with a broken token, the rest is 403.
        srv.createContext("/pair", new com.sun.net.httpserver.HttpHandler() {
            @Override public void handle(HttpExchange x) throws IOException {
                pair.calls.incrementAndGet();
                pair.method.set(x.getRequestMethod());
                pair.path.set(x.getRequestURI().getPath());
                pair.token.set(x.getRequestHeaders().getFirst("X-Visor-Token"));
                pair.type.set(x.getRequestHeaders().getFirst("Content-Type"));
                String b = read(x.getRequestBody());
                pair.body.set(b);
                String code;
                try { code = new JSONObject(b).getString("code"); } catch (Exception e) { code = ""; }
                if ("123456".equals(code)) writeAnswer(x, 200, "{\"token\":\"" + TOKEN + "\"}");
                else if ("000000".equals(code)) writeAnswer(x, 429, "{\"error\":\"too many\"}");
                else if ("777777".equals(code)) writeAnswer(x, 200, "{\"token\":\"short\"}");
                else if ("888888".equals(code)) writeAnswer(x, 200, "not json");
                else writeAnswer(x, 403, "{\"error\":\"no\"}");
            }
        });
        srv.start();
        try {
            int port = srv.getAddress().getPort();
            String h = "127.0.0.1";

            section("http /pair");
            TvClient.PairOutcome o = TvClient.pair(h, port, "123456", "Galaxy A15", 2000);
            check(LinkResult.PAIRED.equals(o.result) && TOKEN.equals(o.token), "good code gives PAIRED and the 64 hex token");
            check("POST".equals(pair.method.get()) && "/pair".equals(pair.path.get()), "POST to /pair");
            check(pair.token.get() == null, "the pair request has no token header");
            check(pair.type.get() != null && pair.type.get().startsWith("application/json"), "json content type");
            JSONObject pb = new JSONObject(pair.body.get());
            check(pb.getInt("v") == 1 && "123456".equals(pb.getString("code")) && "Galaxy A15".equals(pb.getString("name")) && pb.length() == 3, "body is exactly {v, code, name}");
            o = TvClient.pair(h, port, " 123456 ", "x", 2000);
            check(LinkResult.PAIRED.equals(o.result) && "123456".equals(new JSONObject(pair.body.get()).getString("code")), "the code is trimmed before it is sent");
            o = TvClient.pair(h, port, "654321", "Galaxy A15", 2000);
            check(LinkResult.WRONG_OR_EXPIRED.equals(o.result) && o.token == null, "403 gives WRONG OR EXPIRED CODE and no token");
            o = TvClient.pair(h, port, "000000", "Galaxy A15", 2000);
            check(LinkResult.TOO_MANY.equals(o.result) && o.token == null, "429 gives TOO MANY TRIES and no token");
            o = TvClient.pair(h, port, "777777", "Galaxy A15", 2000);
            check(LinkResult.BAD_ANSWER.equals(o.result) && o.token == null, "a 200 with a bad token is not stored");
            o = TvClient.pair(h, port, "888888", "Galaxy A15", 2000);
            check(LinkResult.BAD_ANSWER.equals(o.result) && o.token == null, "a 200 that is not json is not stored");
            int before = pair.calls.get();
            o = TvClient.pair(h, port, "12345", "Galaxy A15", 2000);
            check(LinkResult.BAD_CODE.equals(o.result) && pair.calls.get() == before, "a bad code never leaves the phone");
            check(LinkResult.BAD_ADDRESS.equals(TvClient.pair("", port, "123456", "x", 2000).result), "no host is BAD TV ADDRESS");
            check(TvClient.tokenFrom("{\"token\":\"" + TOKEN + "\"}") != null && TvClient.tokenFrom("{\"token\":5}") == null && TvClient.tokenFrom(null) == null && TvClient.tokenFrom("{}") == null, "token parsing");
            check(TvClient.tokenFrom("{\"token\":\"" + TOKEN.toUpperCase(java.util.Locale.ROOT) + "\"}") == null, "an uppercase token is refused");
            String awkward = new JSONObject(TvClient.pairBody("123456", "Pat's \"phone\"\n\u00e9")).getString("name");
            check("Pat's \"phone\"\n\u00e9".equals(awkward), "odd characters in the phone name survive JSON");
            StringBuilder longName = new StringBuilder();
            for (int i = 0; i < 200; i++) longName.append('m');
            check(new JSONObject(TvClient.pairBody("123456", longName.toString())).getString("name").length() == TvClient.MAX_NAME, "phone name is cut to 60");

            section("http /ping");
            check(LinkResult.PAIRED.equals(TvClient.ping(h, port, TOKEN, 2000)), "right token gives PAIRED");
            check("GET".equals(ping.method.get()) && "/ping".equals(ping.path.get()) && TOKEN.equals(ping.token.get()), "GET /ping with the token header");
            String other = "0000000000000000000000000000000000000000000000000000000000000000";
            check(LinkResult.UNPAIRED.equals(TvClient.ping(h, port, other, 2000)), "401 gives UNPAIRED");
            int pc = ping.calls.get();
            check(LinkResult.NOT_PAIRED.equals(TvClient.ping(h, port, null, 2000)) && LinkResult.NOT_PAIRED.equals(TvClient.ping(h, port, "bad", 2000)) && ping.calls.get() == pc, "no token or a bad token never sends a request");

            section("http /note");
            String body = Payload.test(42L);
            check(LinkResult.SENT.equals(TvClient.note(h, port, TOKEN, body, 2000)), "right token gives SENT");
            check("POST".equals(note.method.get()) && "/note".equals(note.path.get()), "POST to /note");
            check(TOKEN.equals(note.token.get()), "the stored token goes out in X-Visor-Token");
            check(body.equals(note.body.get()), "body arrives unchanged");
            check(note.type.get() != null && note.type.get().startsWith("application/json"), "json content type");
            check(LinkResult.UNPAIRED.equals(TvClient.note(h, port, other, body, 2000)), "401 gives UNPAIRED");
            int nc = note.calls.get();
            check(LinkResult.NOT_PAIRED.equals(TvClient.note(h, port, null, body, 2000)) && note.calls.get() == nc, "no token gives NOT PAIRED and sends nothing");
            check(LinkResult.TV_NOT_FOUND.equals(TvClient.note("", port, TOKEN, body, 2000)), "no host gives TV NOT FOUND");
            check(LinkResult.TV_NOT_FOUND.equals(TvClient.note(h, 0, TOKEN, body, 2000)), "port 0 gives TV NOT FOUND");
        } finally {
            srv.stop(0);
        }
        // Nothing listens on this port any more.
        ServerSocket s = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        int dead = s.getLocalPort();
        s.close();
        check(LinkResult.TV_NOT_FOUND.equals(TvClient.note("127.0.0.1", dead, TOKEN, "{}", 500)), "closed port gives TV NOT FOUND for a note");
        check(LinkResult.TV_NOT_FOUND.equals(TvClient.ping("127.0.0.1", dead, TOKEN, 500)), "closed port gives TV NOT FOUND for a ping");
        check(LinkResult.TV_NOT_FOUND.equals(TvClient.pair("127.0.0.1", dead, "123456", "x", 500).result), "closed port gives TV NOT FOUND for a pair");

        // A server that accepts but never answers must time out near the limit and still say TV NOT FOUND.
        final ServerSocket mute = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try { mute.accept(); Thread.sleep(3000); } catch (Exception ignored) { /* test helper */ }
            }
        });
        t.setDaemon(true);
        t.start();
        long t0 = System.currentTimeMillis();
        String r = TvClient.note("127.0.0.1", mute.getLocalPort(), TOKEN, "{}", 600);
        long took = System.currentTimeMillis() - t0;
        mute.close();
        check(LinkResult.TV_NOT_FOUND.equals(r) && took < 2500, "a silent server times out fast: " + took + " ms");
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[1024];
        int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        return new String(bo.toByteArray(), StandardCharsets.UTF_8);
    }
}
