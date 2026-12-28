package com.nokoding.visorlink;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.3 voice reply, the wire part (Deck's docs/voice-reply.md). Reads GET /replies, builds the POST /replies/ack body and reads
 * the "replies": n hint of /note and /ping answers. Pure Java. Bad input never throws.
 */
final class ReplyModel {
    static final int MAX_REPLIES = 20, MAX_ID = 200, MAX_TEXT = 2000;

    private ReplyModel() {}

    static final class Reply {
        String id = "", key = "", action = "", text = "";
        /** 1.4: "reply", or "open" with the package. */
        String type = "reply", pkg = "";
    }

    static List<Reply> parse(String body) {
        ArrayList<Reply> out = new ArrayList<Reply>();
        if (body == null || body.isEmpty()) return out;
        try {
            JSONArray a = new JSONObject(body).optJSONArray("replies");
            if (a == null) return out;
            for (int i = 0; i < a.length() && out.size() < MAX_REPLIES; i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                Reply r = new Reply();
                String type = str(o, "type");
                if (!type.isEmpty()) r.type = type;
                r.pkg = str(o, "pkg");
                r.id = str(o, "id");
                r.key = str(o, "key");
                r.action = str(o, "action");
                r.text = Payload.cap(str(o, "text"), MAX_TEXT);
                if (!r.id.isEmpty() && r.id.length() <= MAX_ID) out.add(r);
            }
        } catch (JSONException e) {
            out.clear();
        }
        return out;
    }

    private static String str(JSONObject o, String k) {
        Object v = o.opt(k);
        return v instanceof String ? (String) v : "";
    }

    static String ackBody(String id, boolean ok) {
        return ackBody(id, ok, false);
    }

    /** 1.4: tap means the app was not opened yet, a notification on the phone waits to be tapped. */
    static String ackBody(String id, boolean ok, boolean tap) {
        try {
            JSONObject o = new JSONObject().put("v", 1).put("id", id == null ? "" : id).put("ok", ok);
            if (tap) o.put("tap", true);
            return o.toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** How many replies the TV says are waiting, 0 when it says nothing. */
    static int hint(String body) {
        if (body == null || body.indexOf("\"replies\"") < 0) return 0;
        try {
            Object v = new JSONObject(body).opt("replies");
            return v instanceof Number ? Math.max(0, ((Number) v).intValue()) : 0;
        } catch (JSONException e) {
            return 0;
        }
    }

    /** 1.9: true when Deck's answer asks for a Spotify sign in ("asks":["spotify"]). Anything else in there is ignored. */
    static boolean asksSpotify(String body) {
        if (body == null) return false;
        try {
            org.json.JSONArray a = new org.json.JSONObject(body).optJSONArray("asks");
            for (int i = 0; a != null && i < Math.min(a.length(), 8); i++) if ("spotify".equals(a.opt(i))) return true;
        } catch (Exception e) {   // JSONException is checked on Android and unchecked in the test jar
            return false;
        }
        return false;
    }
}
