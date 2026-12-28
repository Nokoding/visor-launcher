package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONObject;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.38: the voice reply state machine, the hint swap, the reply outbox and the link fields. Nothing here ran on a TV. */
final class Tests238A {
    private Tests238A() {}

    static void run() throws Exception {
        machine();
        failures();
        keys();
        hint();
        link();
        outbox();
    }

    private static VoiceReply listening(boolean skip) {
        VoiceReply v = new VoiceReply();
        v.start("n1", skip, 1000);
        return v;
    }

    private static void machine() {
        section("2.38 reply: hold, release, review, send");
        VoiceReply v = new VoiceReply();
        check(!v.active() && v.nextTick() == -1 && v.tick(99999) == VoiceReply.ACT_NONE, "idle does nothing");
        check(v.start("n1", false, 1000) && v.state == VoiceReply.LISTENING && v.held && v.is("n1") && !v.is("n2"), "the key down starts listening on that note");
        check(!v.start("n2", false, 1001), "no second recording while one runs");
        v.partial(v.session, "hel");
        check(v.text.equals("hel"), "partial words show");
        v.partial(v.session - 1, "old");
        check(v.text.equals("hel"), "an old session is ignored");
        check(v.release(1500) == VoiceReply.ACT_STOP && !v.held, "release stops listening");
        check(v.result(v.session, " hello there ", 1600) == VoiceReply.ACT_NONE && v.state == VoiceReply.REVIEW && v.text.equals("hello there"), "the result goes to review");
        check(v.ok(2000) == VoiceReply.ACT_SEND && v.state == VoiceReply.SENDING, "OK sends");
        check(!v.start("n1", false, 2001), "no new recording while sending");
        v.sent(true, "", 2100);
        check(v.state == VoiceReply.DONE && v.tick(2100 + VoiceReply.DONE_MS - 1) == VoiceReply.ACT_NONE, "done shows for a moment");
        check(v.tick(2100 + VoiceReply.DONE_MS) == VoiceReply.ACT_SENT_CLOSE && !v.active(), "then the card closes");

        v = listening(false);
        check(v.result(v.session, "early", 1100) == VoiceReply.ACT_NONE && v.state == VoiceReply.LISTENING, "an answer while the key is held waits for the release");
        check(v.release(1400) == VoiceReply.ACT_NONE && v.state == VoiceReply.REVIEW, "and the release moves on");

        v = listening(true);
        v.release(1400);
        check(v.result(v.session, "go", 1500) == VoiceReply.ACT_SEND && v.state == VoiceReply.SENDING, "SEND WITHOUT REVIEW sends at once");

        v = listening(false);
        check(v.back() == VoiceReply.ACT_CANCEL && !v.active(), "Back while listening cancels the recognizer");
        v = listening(false);
        v.release(1100);
        v.result(v.session, "x", 1200);
        check(v.back() == VoiceReply.ACT_CLOSE && !v.active(), "Back in review only closes");
        check(v.back() == VoiceReply.ACT_NONE, "Back when idle does nothing");
        v = listening(false);
        v.release(1100);
        v.result(v.session, "x", 1200);
        int s = v.session;
        check(v.start("n1", false, 1300) && v.session == s + 1 && v.text.isEmpty(), "the mic key in review records again");
        check(v.result(s, "late", 1400) == VoiceReply.ACT_NONE && v.text.isEmpty(), "a late answer of the old recording is dropped");
        check(v.ok(1500) == VoiceReply.ACT_NONE && v.state == VoiceReply.LISTENING, "OK while listening does nothing");
    }

    private static void failures() {
        section("2.38 reply: nothing heard, errors, timeouts, retry");
        VoiceReply v = listening(false);
        v.release(1100);
        v.result(v.session, "  ", 1200);
        check(v.state == VoiceReply.FAILED && v.message.equals(VoiceReply.NOTHING_HEARD), "an empty answer fails");
        check(v.ok(1300) == VoiceReply.ACT_CLOSE && !v.active(), "OK on it closes");

        v = listening(false);
        v.error(v.session, VoiceReply.errorText(2), 1100);
        check(v.state == VoiceReply.FAILED && v.message.contains("INTERNET") && v.release(1200) == VoiceReply.ACT_NONE, "an error while held fails at once");
        check(v.start("n1", false, 1300), "and the mic key tries again");

        v = listening(true);
        v.partial(v.session, "half a sen");
        v.error(v.session, "X", 1100);
        check(v.release(1200) == VoiceReply.ACT_NONE && v.state == VoiceReply.REVIEW, "words before an error are kept and never sent without a look");

        v = listening(false);
        v.release(2000);
        check(v.tick(2000 + VoiceReply.ANSWER_MS - 1) == VoiceReply.ACT_NONE, "waits for the speech service");
        v.tick(2000 + VoiceReply.ANSWER_MS);
        check(v.state == VoiceReply.FAILED && v.message.equals(VoiceReply.NO_ANSWER), "then says it did not answer");

        v = listening(false);
        check(v.tick(1000 + VoiceReply.LISTEN_MAX_MS) == VoiceReply.ACT_STOP && !v.held, "a key that never comes up stops after a minute");

        v = listening(false);
        v.release(1100);
        v.result(v.session, "keep me", 1200);
        v.ok(1300);
        v.sent(false, VoiceReply.UPDATE_LINK, 1400);
        check(v.state == VoiceReply.FAILED && v.message.equals("UPDATE VISOR LINK TO REPLY") && v.text.equals("keep me"), "an old phone app keeps the text and says why");
        check(v.ok(1500) == VoiceReply.ACT_SEND && v.state == VoiceReply.SENDING, "OK tries again");
        v.tick(1500 + VoiceReply.SEND_MS);
        check(v.state == VoiceReply.FAILED && v.message.equals(VoiceReply.NOT_PICKED_UP) && v.text.equals("keep me"), "a phone that does not answer times out, the text stays");
        check(v.tick(1500 + VoiceReply.SEND_MS + VoiceReply.FAILED_MS) == VoiceReply.ACT_CLOSE, "the message closes by itself");
        v = listening(false);
        v.release(1100);
        v.result(v.session, "x", 1200);
        check(v.tick(1200 + VoiceReply.REVIEW_MS) == VoiceReply.ACT_CLOSE, "an ignored review closes");
    }

    private static void keys() {
        section("2.38 reply keys and words");
        check(VoiceReply.isReplyKey(84, 0) && VoiceReply.isReplyKey(231, 0) && VoiceReply.isReplyKey(219, 0) && !VoiceReply.isReplyKey(23, 0), "mic and search by default");
        check(VoiceReply.isReplyKey(172, 172) && !VoiceReply.isReplyKey(84, 172), "a learned key replaces them");
        check(VoiceReply.validReplyKey(84) && VoiceReply.validReplyKey(231) && VoiceReply.validReplyKey(172), "mic keys can be learned");
        boolean bad = false;
        for (int k : new int[]{0, 4, 3, 24, 25, 164, 23, 66, 19, 20, 21, 22, 96}) bad |= VoiceReply.validReplyKey(k);
        check(!bad, "keys the flyout needs cannot be learned");
        check(VoiceReply.LANG_NAMES.length == VoiceReply.LANG_TAGS.length && VoiceReply.LANG_TAGS[0].isEmpty() && VoiceReply.clampLang(99) == 0 && VoiceReply.clampLang(-1) == 0, "languages");
        check(VoiceReply.errorText(9).equals("NO MIC FOUND") && VoiceReply.errorText(7).equals(VoiceReply.NOTHING_HEARD) && VoiceReply.errorText(99).contains("99"), "errors in words");
    }

    private static void hint() {
        section("2.43 the hint stands still");
        check(VoiceHint.line(null, "OK").equals("HOLD OK TO REPLY"), "the hint is plain text, HOLD OK TO REPLY");
    }

    private static void link() throws Exception {
        section("2.38 link fields, old phone apps and the ack");
        NoteModel.Note old = NoteJson.parseNote("{\"v\":1,\"title\":\"a\",\"text\":\"b\",\"id\":\"k\"}", 5).note;
        check(!old.canReply && !old.replyCollects && old.replyKey.isEmpty() && old.sub.isEmpty(), "an old Visor Link means no reply");
        NoteModel.Note n = NoteJson.parseNote("{\"v\":1,\"title\":\"a\",\"text\":\"b\",\"id\":\"k\",\"sub\":\"Server #general\",\"canReply\":true,\"replyKey\":\"0\",\"replyV\":1}", 5).note;
        check(n.canReply && n.replyCollects && n.replyKey.equals("0") && n.sub.equals("Server #general"), "the new fields are read");
        check(!NoteJson.parseNote("{\"title\":\"a\",\"id\":\"k\",\"canReply\":true}", 5).note.canReply, "no action key, no reply");
        check(!NoteJson.parseNote("{\"title\":\"a\",\"canReply\":true,\"replyKey\":\"x\"}", 5).note.canReply, "no note id, no reply");
        n = NoteJson.parseNote("{\"title\":\"a\",\"id\":\"k\",\"canReply\":true,\"replyKey\":\"x\"}", 5).note;
        check(n.canReply && !n.replyCollects, "a phone app that does not collect replies is marked");
        NoteModel.Store st = new NoteModel.Store();
        st.post(NoteJson.parseNote("{\"title\":\"a\",\"id\":\"k\"}", 5).note, 0, true, 0);
        st.post(n, 10, true, 0);
        NoteModel.Note got = st.find("ph:k");
        check(got.canReply && got.replyKey.equals("x"), "an updated card takes the reply fields");
        NoteJson.AckResult a = NoteJson.parseAck("{\"v\":1,\"id\":\"r1\",\"ok\":true}");
        check(a.err == NoteJson.OK && a.ok && a.id.equals("r1"), "ack");
        check(NoteJson.parseAck("{}").err != NoteJson.OK && NoteJson.parseAck("nope").err != NoteJson.OK && NoteJson.parseAck("{\"v\":2,\"id\":\"r\"}").err != NoteJson.OK, "bad acks");
        check(NoteHttp.route("GET", "/replies").route == NoteHttp.R_REPLIES && NoteHttp.route("POST", "/replies/ack").route == NoteHttp.R_REPLY_ACK
                && NoteHttp.route("POST", "/replies").status == 405, "the two new routes");
    }

    private static void outbox() throws Exception {
        section("2.38 the reply outbox");
        ReplyOutbox o = new ReplyOutbox();
        ReplyOutbox.Entry e = o.add("d1", "note1", "act", "hi \"there\"", 1000);
        check(o.add("d1", "note1", "act", "hi \"there\"", 2000) == e && o.count("d1", 2000) == 1 && o.count("d2", 2000) == 0, "a retry does not double it");
        JSONArray a = new JSONObject(o.json("d1", 2000)).getJSONArray("replies");
        JSONObject r = a.getJSONObject(0);
        check(a.length() == 1 && r.getString("type").equals("reply") && r.getString("key").equals("note1") && r.getString("action").equals("act") && r.getString("text").equals("hi \"there\"") && r.getString("id").equals(e.id), "the message a phone gets");
        check(new JSONObject(o.json("d2", 2000)).getJSONArray("replies").length() == 0, "another phone gets nothing");
        check(!o.ack("d2", e.id) && o.ack("d1", e.id) && !o.ack("d1", e.id) && o.count("d1", 2000) == 0, "only its own phone removes it, once");
        o.add("d1", "n", "a", "old", 1000);
        check(o.count("d1", 1000 + ReplyOutbox.KEEP_MS) == 0, "gone after an hour");
        for (int i = 0; i < ReplyOutbox.MAX + 5; i++) o.add("d1", "n" + i, "a", "t", 5000);
        check(o.count("d1", 5000) == ReplyOutbox.MAX, "never more than " + ReplyOutbox.MAX);
    }
}
