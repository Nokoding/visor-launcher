package com.nokoding.visorlink;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Builds the JSON body for POST /note. Protocol v1:
 * {"v":1,"app":"Discord","pkg":"com.discord","title":"name","text":"message","conv":"name",
 *  "dm":true,"mention":false,"persistent":false,"when":1732600000000,"id":"abc"}
 * 1.3 adds the optional "sub", and "canReply", "replyKey" and "replyV":1 for a note the phone can answer (Deck 2.38).
 * Every string is capped so the body stays far below the TV's 8 KB limit.
 */
final class Payload {
    /** 1.4: the versionCode sent as linkV, so the TV can say what this phone can do. */
    static final int LINK_V = 5;
    static final int MAX_TEXT = 400;
    static final int MAX_TITLE = 120;
    static final int MAX_CONV = 120;
    static final int MAX_APP = 60;
    static final int MAX_PKG = 200;
    static final int MAX_ID = 200;
    static final int MAX_SUB = 120;
    static final int MAX_REPLY_KEY = 200;
    static final int MAX_BODY_BYTES = 8 * 1024;

    private Payload() {}

    /** Cuts to at most max UTF-16 units without splitting a surrogate pair. Null becomes "". */
    static String cap(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        int end = max;
        if (end > 0 && Character.isHighSurrogate(s.charAt(end - 1))) end--;
        return s.substring(0, end);
    }

    static String build(NoteInput n, NoteRules.Decision d, long nowMs) {
        return build(n, d, nowMs, null);
    }

    /** The note id the TV gets, and sends back as "key" with a reply. */
    static String noteId(NoteInput n) {
        return cap(n.key, MAX_ID);
    }

    /** replyKey is null or empty for a note with no reply action. */
    static String build(NoteInput n, NoteRules.Decision d, long nowMs, String replyKey) {
        return build(n, d, nowMs, replyKey, "none");
    }

    /** noReply says why there is no reply: "off" (VOICE REPLY is off here) or "none" (the notification has no reply action). */
    static String build(NoteInput n, NoteRules.Decision d, long nowMs, String replyKey, String noReply) {
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("app", cap(n.appLabel, MAX_APP));
            o.put("pkg", cap(n.pkg, MAX_PKG));
            o.put("title", cap(n.title, MAX_TITLE));
            o.put("text", cap(n.text, MAX_TEXT));
            String conv = n.conv != null && !n.conv.isEmpty() ? n.conv : n.title;
            o.put("conv", cap(conv, MAX_CONV));
            o.put("dm", d.dm);
            o.put("mention", d.mention);
            o.put("persistent", d.persistent);
            if (d.call) o.put("call", true);
            o.put("when", n.whenMs > 0 ? n.whenMs : nowMs);
            o.put("id", noteId(n));
            if (n.sub != null && !n.sub.isEmpty()) o.put("sub", cap(n.sub, MAX_SUB));
            if (replyKey != null && !replyKey.isEmpty() && !noteId(n).isEmpty()) {
                o.put("canReply", true);
                o.put("replyKey", cap(replyKey, MAX_REPLY_KEY));
                o.put("replyV", 1);
            } else {
                o.put("noReply", noReply);
            }
            o.put("linkV", LINK_V);
            if (!noteId(n).isEmpty() && n.pkg != null && !n.pkg.isEmpty()) o.put("openV", 1);
            return o.toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e); // only thrown for NaN numbers, which we never put
        }
    }

    /** The note the TEST button sends. It skips every filter. */
    static String test(long nowMs) {
        NoteInput n = new NoteInput("com.nokoding.visorlink", "msg", "Visor Link", "Test note from your phone");
        n.appLabel = "Visor Link";
        n.key = "visorlink-test-" + nowMs;
        n.whenMs = nowMs;
        NoteRules.Decision d = new NoteRules.Decision();
        d.dm = true;
        return build(n, d, nowMs);
    }
}
