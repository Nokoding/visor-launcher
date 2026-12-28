package com.nokoding.visorlink;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 1.3 JVM tests: the voice reply relay, the poll timing, the per app rules and the new note fields. */
public final class ReplyTests {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    public static void main(String[] args) throws Exception {
        model();
        book();
        relay();
        plan();
        payload();
        rules();
        appRules();
        log();
        open();
        System.out.println(pass + " passed, " + fail + " failed (reply and rule tests)");
        if (fail > 0) System.exit(1);
    }

    private static final String LIST = "{\"replies\":[{\"type\":\"reply\",\"id\":\"r1-1\",\"key\":\"note\",\"action\":\"a0:k\",\"text\":\"on my way\",\"when\":1}]}";

    private static void model() throws Exception {
        List<ReplyModel.Reply> l = ReplyModel.parse(LIST);
        check(l.size() == 1 && l.get(0).id.equals("r1-1") && l.get(0).key.equals("note") && l.get(0).action.equals("a0:k") && l.get(0).text.equals("on my way"), "the list Visor sends is read");
        check(ReplyModel.parse(null).isEmpty() && ReplyModel.parse("junk").isEmpty() && ReplyModel.parse("{}").isEmpty() && ReplyModel.parse("{\"replies\":[1,{}]}").isEmpty(), "bad input gives nothing");
        JSONObject a = new JSONObject(ReplyModel.ackBody("r1-1", false));
        check(a.getInt("v") == 1 && a.getString("id").equals("r1-1") && !a.getBoolean("ok"), "ack body");
        check(ReplyModel.hint("{\"ok\":true,\"replies\":2}") == 2 && ReplyModel.hint("{\"ok\":true}") == 0 && ReplyModel.hint(null) == 0
                && ReplyModel.hint("{\"replies\":\"x\"}") == 0 && ReplyModel.hint("\"replies\"") == 0, "the replies hint");
    }

    private static void book() {
        ReplyBook b = new ReplyBook();
        check(b.isEmpty() && b.lastRepliableAt() == -1, "starts empty");
        b.refresh("n", "a0:k", "h0");
        check(b.isEmpty(), "a refresh never adds a note the TV does not have");
        b.put("n", "a0:k", "h1", 100);
        check(b.find("n", "a0:k").handle.equals("h1") && b.lastRepliableAt() == 100, "stored with its time");
        b.refresh("n", "a0:k", "h2");
        check(b.find("n", "a0:k").handle.equals("h2"), "a repost keeps the newest action");
        check(b.find("n", "a1:k") == null && b.find("x", "a0:k") == null, "another action or note finds nothing");
        b.remove("n");
        check(b.find("n", "a0:k") == null, "a removed notification is forgotten");
        b.sentText("n", "hi", 1000);
        check(b.isEcho("n", " hi ", 2000) && !b.isEcho("n", "hello", 2000) && !b.isEcho("m", "hi", 2000) && !b.isEcho("n", "hi", 1000 + ReplyBook.ECHO_MS), "our own reply coming back is an echo for a minute");
        for (int i = 0; i < ReplyBook.MAX_NOTES + 5; i++) b.put("k" + i, "a", "h", i);
        check(b.size() == ReplyBook.MAX_NOTES && b.find("k0", "a") == null, "the map is capped");
    }

    private static final class FakeTv implements ReplyRelay.Tv {
        String list = LIST;
        int getStatus = 200, ackStatus = 200;
        final List<String> acks = new ArrayList<String>();
        @Override public Http.Reply get() { return new Http.Reply(getStatus, list); }
        @Override public Http.Reply ack(String json) { acks.add(json); return new Http.Reply(ackStatus, ""); }
    }

    private static void relay() throws Exception {
        ReplyBook b = new ReplyBook();
        b.put("note", "a0:k", "handle", 0);
        ReplyRelay relay = new ReplyRelay(b);
        final List<String> fired = new ArrayList<String>();
        ReplyRelay.Fire fire = new ReplyRelay.Fire() {
            @Override public boolean fire(Object h, String text) { fired.add(h + ":" + text); return true; }
        };
        FakeTv tv = new FakeTv();
        tv.ackStatus = -1;
        ReplyRelay.Round r = relay.round(tv, fire, 5);
        check(r.sent == 1 && r.unacked == 1 && fired.equals(Arrays.asList("handle:on my way")), "a reply is fired");
        check(new JSONObject(tv.acks.get(0)).getBoolean("ok"), "and acked ok");
        tv.ackStatus = 200;
        r = relay.round(tv, fire, 6);
        check(r.repeated == 1 && fired.size() == 1 && new JSONObject(tv.acks.get(1)).getBoolean("ok"), "a repeat is not sent twice, only acked again");
        check(b.isEcho("note", "on my way", 7), "the sent text is remembered");
        tv.list = LIST.replace("r1-1", "r1-2").replace("\"note\"", "\"gone\"");
        r = relay.round(tv, fire, 8);
        check(r.failed == 1 && !new JSONObject(tv.acks.get(2)).getBoolean("ok"), "a gone note is acked false");
        tv.list = LIST.replace("r1-1", "r1-3");
        r = relay.round(tv, new ReplyRelay.Fire() {
            @Override public boolean fire(Object h, String t) { throw new IllegalStateException(); }
        }, 9);
        check(r.failed == 1, "a throwing action is a failed send");
        tv.getStatus = 401;
        int before = tv.acks.size();
        check(relay.round(tv, fire, 10).status == 401 && tv.acks.size() == before, "nothing happens on a refused GET");
    }

    private static void plan() {
        long t = 1_000_000;
        check(PollPlan.delay(t, -1, 0) == PollPlan.STOP, "nothing sent: stop");
        check(PollPlan.delay(t, t, 0) == 1500 && PollPlan.delay(t + 59_999, t, 0) == 1500, "fresh: 1.5 s");
        check(PollPlan.delay(t + 60_000, t, 0) == 5000 && PollPlan.delay(t + 300_000, t, 0) == 15000, "slower later");
        check(PollPlan.delay(t + PollPlan.GIVE_UP_MS, t, 0) == PollPlan.STOP, "an hour: stop");
        check(PollPlan.delay(t, t, 1) == 3000 && PollPlan.delay(t, t, 30) == PollPlan.BACKOFF_MAX_MS, "a silent TV is asked less");
        check(PollPlan.holdAwake(t + 119_999, t) && !PollPlan.holdAwake(t + 120_000, t) && !PollPlan.holdAwake(t, -1), "awake for two minutes");
    }

    private static NoteInput note(String pkg, String cat) {
        NoteInput n = new NoteInput(pkg, cat, "Sam", "hello");
        n.key = "0|" + pkg + "|1";
        return n;
    }

    private static void payload() throws Exception {
        NoteRules.Decision d = new NoteRules.Decision();
        NoteInput n = note("com.a", "msg");
        JSONObject plain = new JSONObject(Payload.build(n, d, 1));
        check(!plain.has("canReply") && !plain.has("replyKey") && !plain.has("replyV") && !plain.has("sub"), "no reply fields without an action");
        n.sub = "#general";
        JSONObject o = new JSONObject(Payload.build(n, d, 1, "a0:k"));
        check(o.getBoolean("canReply") && o.getString("replyKey").equals("a0:k") && o.getInt("replyV") == 1 && o.getString("sub").equals("#general") && o.getString("id").equals(Payload.noteId(n)), "reply fields");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 1000; i++) big.append('\u0001');
        NoteInput w = note(big.toString(), "msg");
        w.title = w.text = w.conv = w.sub = w.appLabel = w.key = big.toString();
        check(Payload.build(w, d, 1, big.toString()).getBytes("UTF-8").length < Payload.MAX_BODY_BYTES * 2, "worst case stays bounded");
        for (int i = 0; i < 1000; i++) big.setCharAt(i, '\u00e9');
        w.title = w.text = w.conv = w.sub = w.appLabel = w.key = w.pkg = big.toString();
        check(Payload.build(w, d, 1, big.toString()).getBytes("UTF-8").length < Payload.MAX_BODY_BYTES, "a long wide text body with reply fields fits 8 KB");
    }

    private static void rules() {
        NoteRules.Config c = new NoteRules.Config();
        c.apps.add("com.a");
        c.apps.add("com.discord");
        NoteRules.Env e = new NoteRules.Env();
        e.onWifi = true;
        e.nowMs = 1000;
        check(NoteRules.decide(note("com.a", "msg"), c, e).send, "sends by default");
        c.forward = false;
        check(NoteRules.decide(note("com.a", "msg"), c, e).reason.equals("forwarding off"), "forwarding off");
        c.forward = true;
        c.dnd = true;
        check(NoteRules.decide(note("com.a", "msg"), c, e).reason.equals("do not disturb"), "do not disturb");
        c.dnd = false;
        c.rules.mute("com.a", 1000);
        check(NoteRules.decide(note("com.a", "msg"), c, e).reason.equals("muted"), "muted");
        e.nowMs = 1000 + AppRules.MUTE_MS;
        check(NoteRules.decide(note("com.a", "msg"), c, e).send, "mute ends after an hour");
        c.rules.setKeep("com.a", true);
        check(NoteRules.decide(note("com.a", "msg"), c, e).persistent, "KEEP marks the note persistent");
        c.rules.setMode("com.a", AppRules.DM_MENTION);
        check(!NoteRules.decide(note("com.a", "email"), c, e).send && NoteRules.decide(note("com.a", "msg"), c, e).send && NoteRules.decide(note("com.a", "call"), c, e).send, "DM and mention only on any app, calls still go");
        NoteInput chan = note("com.discord", "msg");
        chan.conv = "#general";
        check(!NoteRules.decide(chan, c, e).send, "a Discord channel line is held by default");
        c.rules.setMode("com.discord", AppRules.ALL);
        check(NoteRules.decide(chan, c, e).send, "the app's own rule beats the Discord default");
    }

    private static void appRules() {
        AppRules r = new AppRules();
        check(r.mode("com.discord", true) == AppRules.DM_MENTION && r.mode("com.discord", false) == AppRules.ALL && r.mode("com.a", true) == AppRules.ALL, "defaults");
        check(r.save(0).isEmpty(), "defaults are not saved");
        r.setMode("com.b", AppRules.DM_MENTION);
        r.setKeep("com.a", true);
        r.mute("com.c", 5);
        AppRules x = AppRules.load(r.save(6));
        check(x.keep("com.a") && x.mode("com.b", false) == AppRules.DM_MENTION && x.muted("com.c", 6), "round trip");
        x.unmute("com.c");
        check(!x.save(6).contains("com.c"), "an unmuted default goes away");
        check(AppRules.load("junk a=9,0,0 b=1,0 c=x,0,0 =1,0,0").save(0).isEmpty() && AppRules.load(null).save(0).isEmpty(), "bad entries are skipped");
    }

    private static void log() {
        LogRing l = new LogRing();
        for (int i = 0; i < LogRing.MAX + 3; i++) l.add("line " + i);
        check(l.newestFirst().size() == LogRing.MAX && l.newestFirst().get(0).equals("line " + (LogRing.MAX + 2)), "newest first, capped");
        LogRing m = new LogRing();
        m.load(l.save());
        check(m.newestFirst().equals(l.newestFirst()), "survives a save");
        m.add("a\nb");
        check(m.newestFirst().get(0).equals("a b"), "one line each");
    }

    private static void open() throws Exception {
        NoteRules.Decision d = new NoteRules.Decision();
        NoteInput n = note("com.a", "msg");
        JSONObject o = new JSONObject(Payload.build(n, d, 1, null, "off"));
        check(o.getInt("linkV") == 5 && o.getInt("openV") == 1 && o.getString("noReply").equals("off"), "1.4 says what it can do and why there is no reply");
        check(!new JSONObject(Payload.build(n, d, 1, "a0:k")).has("noReply"), "no reason on a repliable note");

        ReplyModel.Reply r = ReplyModel.parse("{\"replies\":[{\"type\":\"open\",\"v\":1,\"id\":\"o1\",\"key\":\"note\",\"pkg\":\"com.a\",\"when\":1}]}").get(0);
        check(r.type.equals("open") && r.pkg.equals("com.a") && ReplyModel.parse(LIST).get(0).type.equals("reply"), "an open request is read");
        check(new JSONObject(ReplyModel.ackBody("o1", true, true)).getBoolean("tap") && !new JSONObject(ReplyModel.ackBody("o1", true)).has("tap"), "the ack's tap flag");

        ReplyBook b = new ReplyBook();
        b.sent("note", "com.a", "tap-action", 500);
        check(b.lastActivityAt() == 500 && b.lastRepliableAt() == -1, "any note starts the polling");
        java.util.Set<String> none = new java.util.HashSet<String>();
        check(b.allows("com.a", none) && !b.allows("com.b", none) && b.allows("com.b", java.util.Collections.singleton("com.b")), "only apps that sent a note or are ticked");
        final List<String> opened = new ArrayList<String>();
        ReplyRelay.Opener opener = new ReplyRelay.Opener() {
            @Override public int open(Object tap, String pkg) { opened.add(tap + " " + pkg); return ReplyRelay.OPEN_TAP; }
        };
        ReplyRelay.Fire never = new ReplyRelay.Fire() {
            @Override public boolean fire(Object h, String t) { throw new IllegalStateException(); }
        };
        ReplyRelay relay = new ReplyRelay(b);
        FakeTv tv = new FakeTv();
        tv.list = "{\"replies\":[{\"type\":\"open\",\"id\":\"o1\",\"key\":\"note\",\"pkg\":\"com.a\"}]}";
        ReplyRelay.Round x = relay.round(tv, never, opener, 600);
        check(x.opened == 1 && opened.equals(Arrays.asList("tap-action com.a")) && new JSONObject(tv.acks.get(0)).getBoolean("tap"), "opened with the note's own action, and acked");
        relay.round(tv, never, opener, 700);
        check(opened.size() == 1 && new JSONObject(tv.acks.get(1)).getBoolean("tap"), "a repeat is only acked");
        b.remove("note");
        tv.list = tv.list.replace("o1", "o2");
        relay.round(tv, never, opener, 800);
        check(opened.get(1).equals("null com.a"), "a gone notification leaves the launcher");

        Dedupe dd = new Dedupe();
        check(dd.accept("k", "t", "x", 1, false) && dd.accept("k", "t", "x", 2, true) && !dd.accept("k", "t", "x", 3, true) && !dd.accept("k", "t", "x", 4, false), "a reply action added later gets through once");
    }
}
