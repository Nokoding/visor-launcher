package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.43: hold OK to reply, the lab line, OPEN APP on the phone, the timers and the drain fill. Nothing here ran on a TV. */
final class Tests243 {
    private Tests243() {}

    static void run() throws Exception {
        hold();
        words();
        info();
        open();
        timers();
        drain();
        guards();
    }

    private static void hold() {
        section("2.43 tap or hold OK");
        OkHold h = new OkHold();
        h.down(23, 1000);
        check(h.pending() && h.holds(23) && !h.timer(1599), "not before 0.6 s");
        check(h.up(23, 1200) == OkHold.SHORT && !h.pending(), "a short press is a tap");
        h.down(23, 2000);
        check(h.timer(2600) && !h.timer(2700) && !h.pending(), "a hold starts the recording once");
        check(h.up(66, 2800) == OkHold.NONE && h.up(23, 2900) == OkHold.END_HOLD, "letting go of that key ends it");
        h.down(23, 3000);
        h.cancel();
        check(!h.timer(9000) && h.up(23, 9000) == OkHold.NONE, "a cancelled press does nothing");
    }

    private static void words() {
        section("2.43 the words");
        check(VoiceHint.line(null, "CROSS").equals("HOLD CROSS TO REPLY") && VoiceHint.line("SEARCH", "OK").equals("HOLD SEARCH TO REPLY"), "the learned key is named");
        check(VoiceHint.reviewKeys(0, "OK").equals("OK SENDS   HOLD OK REDOES   BACK CANCELS") && VoiceHint.retryKeys(0, "OK").equals("HOLD OK TO TRY AGAIN   BACK CLOSES"), "the panel's key lines");
        check(VoiceReply.errorText(3).equals("NO MIC FOUND") && VoiceReply.errorText(9, true).equals("NO MIC FOUND"), "errors 3 and 9");
        check(VoiceReply.errorText(6, false).equals("NO MIC FOUND") && VoiceReply.errorText(6, true).equals(VoiceReply.NOTHING_HEARD)
                && VoiceReply.errorText(7, false).equals(VoiceReply.NOTHING_HEARD), "a timeout with no sound at all is no mic");
    }

    private static NoteModel.Note phone(String body) { return NoteJson.parseNote(body, 1000).note; }

    private static void info() {
        section("2.43 the lab's reply line");
        NoteModel.Note old = phone("{\"v\":1,\"pkg\":\"com.discord\",\"title\":\"a\",\"text\":\"b\",\"id\":\"k\"}");
        check(!old.canReply && old.linkV == 0 && !old.phoneOpens, "an old Visor Link sends none of it");
        check(ReplyInfo.source(true, false, "", old.linkV, old.noReply, false).contains("OLDER THAN 1.3"), "the lab says why");
        NoteModel.Note n = phone("{\"v\":1,\"pkg\":\"com.discord\",\"title\":\"a\",\"text\":\"b\",\"id\":\"k\",\"linkV\":5,\"openV\":1,\"noReply\":\"off\"}");
        check(n.linkV == 5 && n.phoneOpens && ReplyInfo.source(true, false, "", 5, n.noReply, false).contains("OFF IN VISOR LINK"), "1.4 says it is off");
        check(ReplyInfo.source(true, false, "", 5, "none", false).contains("NO REPLY ACTION"), "or that the app has none");
        check(ReplyInfo.source(false, true, ReplyInfo.TV_CAR, 0, "", false).equals(ReplyInfo.TV_CAR) && ReplyInfo.source(false, false, "", 0, "", false).startsWith("TV, NO"), "TV sources");
        check(ReplyInfo.line(true, "PHONE", true, true, false).equals("REPLY  canReply=true  FROM PHONE  HINT YES  MICROPHONE ACCESS OFF"), "the line");
        check(ReplyInfo.line(true, "PHONE", true, false, true).contains("VOICE REPLY IS OFF") && ReplyInfo.line(true, "PHONE", false, true, false).contains("PUBLIC BUILD"), "why there is no hint");
        NoteModel.Store s = new NoteModel.Store();
        NoteModel.Note first = new NoteModel.Note(NoteModel.SRC_PHONE, "k");
        s.post(first, 0, true, 6000);
        NoteModel.Note later = new NoteModel.Note(NoteModel.SRC_PHONE, "k");
        later.canReply = true;
        check(s.post(later, 4000, true, 6000) == NoteModel.UPDATED && s.list.size() == 1 && s.list.get(0).canReply, "a reply action that arrives later updates the same card");
        NoteModel.Note tv = new NoteModel.Note(NoteModel.SRC_TV, "t");
        tv.canReply = true;
        tv.replyHandle = "h";
        s.post(tv, 5000, true, 6000);
        s.post(new NoteModel.Note(NoteModel.SRC_TV, "t"), 5100, true, 6000);
        check(s.find("tv:t").canReply && "h".equals(s.find("tv:t").replyHandle), "a TV update without the action keeps it");
    }

    private static void open() throws Exception {
        section("2.43 OPEN APP on the phone");
        check(OpenPlan.choose(true, true, true) == OpenPlan.ON_TV && OpenPlan.choose(false, true, true) == OpenPlan.ON_PHONE, "the TV first, else the phone");
        check(OpenPlan.choose(false, true, false) == OpenPlan.NOWHERE && OpenPlan.choose(false, false, true) == OpenPlan.NOWHERE, "an old link or a TV note: not on the TV");
        check(OpenPlan.answer(true, false).equals("OPENING ON YOUR PHONE") && OpenPlan.answer(true, true).equals(OpenPlan.TAP) && OpenPlan.answer(false, false).equals(OpenPlan.FAILED)
                && OpenPlan.NOT_ON_TV.equals("APP NOT ON THE TV"), "the messages");
        ReplyOutbox o = new ReplyOutbox();
        ReplyOutbox.Entry e = o.addOpen("d", "k", "com.a", 1000);
        check(o.addOpen("d", "k", "com.a", 1001) == e && o.count("d", 1002) == 1, "one request per note");
        JSONObject j = new JSONArray(new JSONObject(o.json("d", 1002)).getJSONArray("replies").toString()).getJSONObject(0);
        check(j.getString("type").equals("open") && j.getInt("v") == 1 && j.getString("pkg").equals("com.a") && j.getString("key").equals("k") && !j.has("text"), "the wire form");
        o.add("d", "k", "a0", "hi", 1003);
        check(o.count("d", 1000 + ReplyOutbox.OPEN_KEEP_MS) == 1, "an open request goes stale after a minute, a reply stays");
        NoteJson.AckResult a = NoteJson.parseAck("{\"v\":1,\"id\":\"o1\",\"ok\":true,\"tap\":true}");
        check(a.ok && a.tap && !NoteJson.parseAck("{\"v\":1,\"id\":\"o1\",\"ok\":true}").tap, "the ack's tap flag");
    }

    private static void timers() {
        section("2.43 every path gives the card its timer back");
        NoteModel.Store s = new NoteModel.Store();
        NoteModel.Note n = new NoteModel.Note(NoteModel.SRC_PHONE, "k");
        s.post(n, 0, true, 6000);
        s.freeze(3000);   // the flyout opens
        check(s.nextExpiry() == -1 && !s.settle(true, 4000, 6000) && n.pausedFrac == 0.5f, "paused while it is open");
        // OPEN fails, the flyout is gone and nothing else armed the card
        check(s.settle(false, 5000, 6000) && s.nextExpiry() == 11000, "APP NOT ON THE TV: the timer runs again");
        check(NoteDrain.fraction(n.shownUntil, n.shownFrom, n.pausedFrac, 5000) == 0.5f, "the fill goes on from where it stopped");
        check(!s.expire(10999) && s.expire(11000) && s.toastCount() == 0, "and the card leaves");
        NoteModel.Note p = new NoteModel.Note(NoteModel.SRC_PHONE, "p");
        p.persistent = true;
        s.post(p, 20000, true, 0);
        check(!s.settle(false, 20000, 6000) && s.nextExpiry() == -1, "a persistent card stays without a timer");
    }

    private static void drain() {
        section("2.43 the drain fill");
        check(NoteDrain.fraction(6000, 0, -1f, 0) == 1f && NoteDrain.fraction(6000, 0, -1f, 1500) == 0.75f && NoteDrain.fraction(6000, 0, -1f, 4500) == 0.25f
                && NoteDrain.fraction(6000, 0, -1f, 9000) == 0f, "a straight line");
        check(NoteDrain.fraction(0, 0, -1f, 10) == -1f && NoteDrain.fraction(0, 0, 0.3f, 10) == 0.3f, "no timer draws nothing, a pause stands still");
        check(NoteDrain.right(100, 400, 1f) == 500 && NoteDrain.right(100, 400, 0.25f) == 200 && NoteDrain.right(100, 400, 0f) == 100, "it empties toward the left");
        check(NoteDrain.ALPHA >= 0.12f && NoteDrain.ALPHA <= 0.18f, "see through");
    }

    private static void guards() throws Exception {
        section("2.43 guards");
        String dir = System.getProperty("deck.src");
        String hub = new String(Files.readAllBytes(Paths.get(dir, "NoteHub.java")), StandardCharsets.UTF_8);
        String view = new String(Files.readAllBytes(Paths.get(dir, "NoteView.java")), StandardCharsets.UTF_8);
        String changed = hub.substring(hub.indexOf("    void changed() {"), hub.indexOf("    private final Runnable tick"));
        check(changed.contains("store.settle(") && changed.contains("store.freeze("), "changed() pauses and resumes the timers");
        check(!view.contains("thin bar along the bottom") && view.indexOf("drawDrain(c, s") < view.indexOf("drawIcon(c, s, x + pad, y + pad + Ui.px(6)"), "the fill is under the pictures and words");
        String man = new String(Files.readAllBytes(Paths.get(dir, "../../../../AndroidManifest.xml")), StandardCharsets.UTF_8);
        String pub = man.replaceAll("(?s)<!-- VISOR_NET:BEGIN.*?VISOR_NET:END -->", "");
        check(!pub.contains("RECORD_AUDIO\" />") && !pub.contains("android.permission.INTERNET\"") && !pub.contains("MicAskActivity"), "the public manifest has no mic and no network");
    }
}
