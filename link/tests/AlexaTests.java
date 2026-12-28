package com.nokoding.visorlink;

import com.sun.net.httpserver.HttpServer;

import org.json.JSONObject;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 1.11: Discord on the Echo: the words, the queue, the people, the rules and Voice Monkey's answers against a fake server. */
public final class AlexaTests {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static AlexaSpeech.Item item(String who, String text, long at) { return new AlexaSpeech.Item("k" + who, who, text, 0, at); }

    private static String[] say(AlexaSpeech.Item... i) { return AlexaSpeech.compose(Arrays.asList(i)); }

    public static void main(String[] args) throws Exception {
        String[] s = say(item("Sam", "hi there", 0));
        check(s[0].equals("Sam messaged you on Discord. Do you want me to read it?") && s[1].equals("Sam says: hi there."), "one message: " + s[0] + " | " + s[1]);
        s = say(item("Sam", "hi", 0), item("Sam", "you up?", 0));
        check(s[0].equals("Sam sent you 2 messages on Discord. Do you want me to read them?") && s[1].equals("Sam says: hi. Then: you up?"), "two from one person");
        s = say(item("Sam", "a", 0), item("Kim", "b", 0));
        check(s[0].startsWith("Sam and Kim messaged you on Discord.") && s[1].equals("Sam says: a. Kim says: b."), "two people");
        check(say(item("A", "a", 0), item("B", "b", 0), item("C", "c", 0))[0].startsWith("A, B and 1 other person messaged"), "three people");
        List<AlexaSpeech.Item> many = new ArrayList<>();
        for (int i = 0; i < 9; i++) many.add(item("Sam", "word " + i, 0));
        check(AlexaSpeech.compose(many)[1].endsWith("And 4 more on your phone."), "five are read at most");
        many.clear();
        for (int i = 0; i < 5; i++) many.add(item("Sam", AlexaSpeech.clean(new String(new char[900]).replace("\0", "ab "), AlexaSpeech.ONE_MAX), 0));
        check(AlexaSpeech.compose(many)[1].length() < 1024, "the text stays under Voice Monkey's 1024");
        check(AlexaSpeech.clean("<audio src='x'/> {DISCORD_ASK} a & b **bold**", 200).equals("audio src='x'/ DISCORD ASK a and b bold"), "a sender cannot add markup or placeholders: " + AlexaSpeech.clean("<audio src='x'/> {DISCORD_ASK} a & b **bold**", 200));
        check(AlexaSpeech.clean("look https://a.b/c?d=e&f now", 200).equals("look a link now"), "links are not spelled out");
        check(AlexaSpeech.clean("line\none\u202e", 200).equals("line one") && AlexaSpeech.clean(null, 9).isEmpty(), "breaks and hidden signs");
        check(AlexaSpeech.person("Sam (#general, My Server)").equals("Sam") && AlexaSpeech.person("").equals("Someone") && AlexaSpeech.person("Sam").equals("Sam"), "the sender's name");
        s = AlexaSpeech.compose(Arrays.asList(new AlexaSpeech.Item("k", "Sam", "hi", 1, 0)));
        check(s[0].startsWith("<audio src=\"soundbank://soundlibrary/") && s[0].contains("/> Sam messaged"), "a sound goes before the question");
        check(AlexaSpeech.sound(99) == 0 && AlexaSpeech.sound(-1) == 0 && AlexaSpeech.sound(6) == 6 && AlexaSpeech.SOUND_NAMES.length == 7, "sound numbers");

        AlexaQueue q = new AlexaQueue();
        check(q.dueIn(0) == -1 && q.take(0).isEmpty(), "nothing waits");
        q.add(item("Sam", "a", 1000));
        check(q.dueIn(1000) == AlexaQueue.SETTLE_MS && q.take(1000).isEmpty(), "a burst is waited for");
        q.add(item("Sam", "b", 3000));
        check(q.dueIn(5000) == 0 && q.take(5000).size() == 2 && q.dueIn(5000) == -1, "and taken together");
        q.add(item("Kim", "c", 6000));
        check(q.dueIn(10_000) == 55_000 && q.dueIn(65_000) == 0, "the next question waits a minute");
        q.remove("kKim");
        check(q.dueIn(65_000) == -1, "read on the phone: not asked");
        q.add(item("Kim", "c", 70_000));
        check(q.dueIn(70_001 + AlexaQueue.OLD_MS) == -1, "an old one is dropped");
        for (int i = 0; i < 100; i++) q.add(item("P" + i, "x", 1_000_000));
        check(q.take(1_100_000).size() == AlexaQueue.MAX, "the queue is capped");

        AlexaPeople p = new AlexaPeople();
        p.saw("Sam", 1);
        p.saw("sam", 2);
        p.saw("Kim", 3);
        check(p.list.size() == 2 && p.allows("Sam") && p.allows("New"), "names once, everyone by default");
        p.find("SAM").ticked = true;
        p.mode = AlexaPeople.ONLY;
        check(p.allows("sam") && !p.allows("Kim") && !p.allows("New"), "only ticked");
        p.mode = AlexaPeople.EXCEPT;
        check(!p.allows("Sam") && p.allows("Kim") && p.allows("New"), "everyone except ticked");
        check(p.soundForTicked(2) == 1 && p.find("Sam").sound == 2 && p.find("Kim").sound == 0, "one sound for everyone ticked");
        AlexaPeople l = AlexaPeople.load(p.save());
        check(l.mode == AlexaPeople.EXCEPT && l.list.size() == 2 && l.find("Sam").ticked && l.find("Sam").sound == 2 && AlexaPeople.load("junk").list.isEmpty() && AlexaPeople.load(null).mode == 0, "saved and loaded");
        for (int i = 0; i < 200; i++) p.saw("N" + i, 10 + i);
        check(p.list.size() == AlexaPeople.MAX && p.find("Sam") != null && p.find("N199") != null && p.find("N0") == null, "a full list keeps the chosen and the newest");
        p.tickAll(true);
        check(!p.saw("One more", 999), "a full list of chosen people takes no more");

        AlexaRules.Config c = new AlexaRules.Config();
        NoteInput n = new NoteInput("com.discord", "msg", "Sam", "hi");
        check(AlexaRules.decide(n, c, false, false, true, 0).equals("off"), "off by default");
        c.on = true;
        check(AlexaRules.decide(n, c, false, false, true, 0).equals("not set up"), "needs the setup");
        c.ready = true;
        check(AlexaRules.decide(n, c, false, false, true, 0).equals("ok"), "a dm");
        check(AlexaRules.decide(n, c, true, false, true, 0).equals("do not disturb") && AlexaRules.decide(n, c, false, true, true, 0).equals("screen on") && AlexaRules.decide(n, c, false, false, false, 0).equals("not on wifi"), "dnd, screen, wifi");
        check(AlexaRules.decide(new NoteInput("com.discord", "msg", "Sam (#general, S)", "hi"), c, false, false, true, 0).equals("not a dm or mention"), "a channel");
        check(AlexaRules.decide(new NoteInput("com.whatsapp", "msg", "Sam", "hi"), c, false, false, true, 0).equals("not a message") && AlexaRules.decide(new NoteInput("com.discord", "call", "Sam", "Incoming call"), c, false, false, true, 0).equals("not a message"), "other apps and calls");
        c.quiet = true;
        check(AlexaRules.decide(n, c, false, false, true, 30).equals("quiet hours") && AlexaRules.decide(n, c, false, false, true, 12 * 60).equals("ok"), "quiet through midnight");
        check(AlexaRules.quiet(60, 120, 60) && !AlexaRules.quiet(60, 120, 120) && !AlexaRules.quiet(5, 5, 5), "quiet edges");
        c.people.mode = AlexaPeople.ONLY;
        check(AlexaRules.decide(n, c, false, false, true, 12 * 60).equals("person not wanted"), "a person not on the list");

        check(AlexaClient.token("  abcDEF123456  ").equals("abcDEF123456") && AlexaClient.token("two words here").isEmpty() && AlexaClient.token("short").isEmpty() && AlexaClient.token(null).isEmpty(), "the shape of a token");
        check(AlexaClient.BASE.startsWith("https://"), "https only");
        final String[] got = new String[3];
        final int[] code = {200};
        final String[] reply = {"{\"success\":true}"};
        HttpServer h = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        h.createContext("/", x -> {
            got[0] = x.getRequestMethod() + " " + x.getRequestURI();
            got[1] = x.getRequestHeaders().getFirst("Authorization");
            got[2] = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] o = reply[0].getBytes(StandardCharsets.UTF_8);
            if (code[0] == 302) x.getResponseHeaders().set("Location", "/elsewhere");
            x.sendResponseHeaders(code[0], o.length);
            x.getResponseBody().write(o);
            x.close();
        });
        h.start();
        AlexaClient v = new AlexaClient("http://127.0.0.1:" + h.getAddress().getPort(), "tok12345");
        check(v.start("1234", new String[]{"ask", "text \"quoted\""}, 0).result == AlexaClient.OK && got[0].equals("POST /flow") && got[1].equals("Bearer tok12345") && !got[2].contains("tok12345"), "the token is in the header only");
        JSONObject b = new JSONObject(got[2]);
        check(b.getString("flow").equals("1234") && b.getString("var-DISCORD_ASK").equals("ask") && b.getString("var-DISCORD_TEXT").equals("text \"quoted\""), "the flow and both texts");
        reply[0] = "{\"data\":[{\"requestRef\":\"1\",\"name\":\"Lights\",\"isEnabled\":true},{\"requestRef\":\"2\",\"name\":\"old discord\",\"isEnabled\":false},{\"requestRef\":\"3\",\"name\":\"Visor Discord\",\"isEnabled\":true}]}";
        check(v.flow(0).ref.equals("3") && got[0].equals("GET /flows"), "finds the switched on flow by its name");
        reply[0] = "{\"data\":[{\"requestRef\":\"2\",\"name\":\"discord\",\"isEnabled\":false}]}";
        check(v.flow(0).words.contains("SWITCHED OFF"), "a flow that is off");
        reply[0] = "{\"data\":[]}";
        check(v.flow(0).words.contains("NO FLOW") && v.flow(0).result == AlexaClient.SETUP, "no flow yet");
        reply[0] = "{\"data\":{\"limit\":200,\"remaining\":143}}";
        check(v.left().equals("143 OF 200 LEFT THIS MONTH"), "what is left");
        reply[0] = "{\"data\":{\"limit\":null,\"remaining\":null}}";
        check(v.left().equals("NO MONTHLY LIMIT"), "an unlimited plan");
        code[0] = 429;
        reply[0] = "{\"error\":\"MONTHLY_QUOTA_EXCEEDED\",\"periodEnd\":\"2027-01-07T00:00:00.000Z\"}";
        AlexaClient.Answer a = v.start("1", new String[]{"", ""}, 1000);
        check(a.result == AlexaClient.WAIT && a.until == 1799280000000L, "the month is used up until it ends: " + a.until);
        reply[0] = "{\"error\":\"THROTTLED\"}";
        check(v.start("1", new String[]{"", ""}, 1000).until == 301_000, "a break without a time is five minutes");
        code[0] = 401;
        reply[0] = "{\"error\":\"INVALID_TOKEN\"}";
        check(v.flow(0).words.contains("DOES NOT KNOW THIS TOKEN") && v.left().isEmpty(), "a wrong token");
        code[0] = 500;
        check(v.start("1", new String[]{"", ""}, 0).result == AlexaClient.RETRY, "a server error is tried again");
        code[0] = 302;
        check(v.start("1", new String[]{"", ""}, 0).result == AlexaClient.SETUP && got[0].equals("POST /flow"), "a redirect is not followed");
        code[0] = 404;
        reply[0] = "{\"error\":\"FLOW_NOT_FOUND\"}";
        check(v.start("1", new String[]{"", ""}, 0).words.contains("GONE"), "the flow was deleted");
        h.stop(0);
        check(v.start("1", new String[]{"", ""}, 0).result == AlexaClient.RETRY, "offline");

        String src = System.getProperty("link.root") + "/src/com/nokoding/visorlink/";
        boolean quiet = true;
        for (String line : new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(src + "AlexaHub.java")), StandardCharsets.UTF_8).split("\n"))
            if (line.contains("LinkLog.add(") && (line.contains("who") || line.contains("token") || line.contains("said[") || line.contains("person") || line.contains(".text"))) quiet = false;
        check(quiet, "no name, message or token in the log");
        System.out.println(pass + " passed, " + fail + " failed (Alexa tests)");
        if (fail > 0) System.exit(1);
    }
}
