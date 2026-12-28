package com.nokoding.deck;

import org.json.JSONObject;

/**
 * 2.23: reads the JSON a phone sends. Nothing in the body is trusted: a wrong type counts as missing, strings are
 * cleaned and capped, a huge body is refused before parsing. Never throws. Uses only org.json, so the JVM tests run it.
 *
 * Note: {"v":1,"app":"Discord","pkg":"com.discord","title":"name","text":"message","conv":"name","dm":true,
 * "mention":false,"persistent":false,"when":1732600000000,"id":"abc"}
 * 2.38 adds optional "sub", "canReply", "replyKey" and "replyV":1 (docs/voice-reply.md).
 * Pair: {"v":1,"code":"123456","name":"My Phone"}
 */
final class NoteJson {
    private NoteJson() {}

    static final int OK = 0, TOO_BIG = 1, BAD_JSON = 2, NOT_OBJECT = 3, BAD_VERSION = 4, EMPTY = 5, BAD_PAIR = 6;
    static final int MAX_APP = 60, MAX_PKG = 200, MAX_TITLE = 120, MAX_CONV = 120, MAX_ID = 200, MAX_SUB = 120, MAX_ACTION = 200;
    /** A "when" more than this far from now is not believed. */
    static final long WHEN_SLACK_MS = 2L * 86400_000L;

    static final class NoteResult {
        int err = OK;
        NoteModel.Note note;
    }

    static final class PairResult {
        int err = OK;
        String code = "", name = "";
    }

    private static String str(JSONObject o, String key, int max) {
        Object v = o.opt(key);
        return v instanceof String ? NoteModel.clean((String) v, max) : "";
    }

    private static boolean bool(JSONObject o, String key) {
        Object v = o.opt(key);
        return v instanceof Boolean && (Boolean) v;
    }

    /** True when v is a number with the value 1 (JSON 1, 1.0 and so on). */
    private static boolean isOne(Object v) {
        return v instanceof Number && ((Number) v).doubleValue() == 1.0;
    }

    private static JSONObject object(String body, NoteResult nr, PairResult pr) {
        int err;
        JSONObject o = null;
        if (body == null || body.length() > NoteLink.BODY_MAX) err = TOO_BIG;
        else {
            String t = body.trim();
            if (!t.startsWith("{")) err = t.isEmpty() ? BAD_JSON : NOT_OBJECT;
            else {
                try {
                    o = new JSONObject(t);
                    err = OK;
                } catch (Exception e) {
                    err = BAD_JSON;
                }
            }
        }
        if (nr != null) nr.err = err;
        if (pr != null) pr.err = err;
        return o;
    }

    /** One note. @param wallNow wall clock now, used when "when" is missing or silly. */
    static NoteResult parseNote(String body, long wallNow) {
        NoteResult r = new NoteResult();
        JSONObject o = object(body, r, null);
        if (o == null) return r;
        if (o.has("v") && !isOne(o.opt("v"))) { r.err = BAD_VERSION; return r; }
        String title = str(o, "title", MAX_TITLE), text = str(o, "text", NoteModel.MAX_TEXT);
        if (title.isEmpty() && text.isEmpty()) { r.err = EMPTY; return r; }
        String id = str(o, "id", MAX_ID);
        NoteModel.Note n = new NoteModel.Note();
        n.source = NoteModel.SRC_PHONE;
        n.pkg = str(o, "pkg", MAX_PKG);
        n.app = str(o, "app", MAX_APP);
        if (n.app.isEmpty()) n.app = n.pkg;
        n.sender = title;
        n.text = text;
        n.conv = str(o, "conv", MAX_CONV);
        if (n.conv.isEmpty()) n.conv = title;
        n.dm = bool(o, "dm");
        n.mention = bool(o, "mention");
        n.persistent = bool(o, "persistent");
        n.call = bool(o, "call");   // 2.26: optional, the phone says this note is a call (plays the CALL sound of the active preset)
        n.group = false;
        // 2.38, all optional: an older Visor Link sends none of them and its notes have no reply
        n.sub = str(o, "sub", MAX_SUB);
        n.replyKey = str(o, "replyKey", MAX_ACTION);
        n.canReply = bool(o, "canReply") && !n.replyKey.isEmpty() && !id.isEmpty();
        n.replyCollects = n.canReply && isOne(o.opt("replyV"));
        // 2.43: Visor Link 1.4 says its version code, that it can open apps, and why a note has no reply
        Object lv = o.opt("linkV");
        n.linkV = lv instanceof Number ? Math.max(0, ((Number) lv).intValue()) : 0;
        n.phoneOpens = isOne(o.opt("openV")) && !id.isEmpty() && !n.pkg.isEmpty();
        n.noReply = str(o, "noReply", 8);
        Object w = o.opt("when");
        long when = w instanceof Number ? ((Number) w).longValue() : 0;
        n.whenMs = when > 0 && Math.abs(when - wallNow) <= WHEN_SLACK_MS ? when : wallNow;
        // no id: the same app, title and text is the same note
        n.id = "ph:" + (id.isEmpty() ? n.pkg + "|" + title + "|" + Integer.toHexString(text.hashCode()) : id);
        r.note = n;
        return r;
    }

    static final class AckResult {
        int err = OK;
        String id = "";
        boolean ok, tap;
    }

    /** 2.38: the POST /replies/ack body: {"v":1,"id":"r...","ok":true}. */
    static AckResult parseAck(String body) {
        AckResult r = new AckResult();
        PairResult pr = new PairResult();
        JSONObject o = object(body, null, pr);
        if (o == null) { r.err = pr.err; return r; }
        if (o.has("v") && !isOne(o.opt("v"))) { r.err = BAD_VERSION; return r; }
        r.id = str(o, "id", MAX_ID);
        r.ok = bool(o, "ok");
        r.tap = bool(o, "tap");   // 2.43: an open request: the phone posted a notification to tap
        if (r.id.isEmpty()) r.err = EMPTY;
        return r;
    }

    /** The /pair body. The code must be 6 digits, the name is cleaned (or "Phone"). */
    static PairResult parsePair(String body) {
        PairResult r = new PairResult();
        JSONObject o = object(body, null, r);
        if (o == null) return r;
        if (o.has("v") && !isOne(o.opt("v"))) { r.err = BAD_VERSION; return r; }
        Object c = o.opt("code");
        String code = c instanceof String ? ((String) c).trim() : (c instanceof Number && ((Number) c).longValue() >= 0 ? String.format(java.util.Locale.ROOT, "%06d", ((Number) c).longValue()) : "");
        if (!NoteLink.validCode(code)) { r.err = BAD_PAIR; return r; }
        r.code = code;
        r.name = PairBook.deviceName(str(o, "name", PairBook.MAX_NAME));
        return r;
    }
}
