package com.nokoding.visorlink;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** One answer from the TV's /packs routes. status is -1 when the TV did not answer. Pure Java. */
final class PackReply {
    int status = -1;
    String code = "", error = "", body = "";
    long need, free, budget, max, bytes, used;
    final List<String> evict = new ArrayList<String>(), swap = new ArrayList<String>();

    boolean answered() { return status >= 0; }

    boolean ok() { return status == 200; }

    static PackReply none() { return new PackReply(); }

    static PackReply parse(int status, String body) {
        PackReply r = new PackReply();
        r.status = status;
        r.body = body == null ? "" : body;
        try {
            JSONObject o = new JSONObject(r.body);
            r.code = o.optString("code", "");
            r.error = o.optString("error", "");
            r.need = o.optLong("need");
            r.free = o.optLong("free");
            r.budget = o.optLong("budget");
            r.max = o.optLong("max");
            r.bytes = o.optLong("bytes");
            r.used = o.optLong("used");
            JSONArray e = o.optJSONArray("evict");
            if (e != null) for (int i = 0; i < e.length(); i++) r.evict.add(e.optString(i, ""));
            JSONArray w = o.optJSONArray("swap");
            if (w != null) for (int i = 0; i < w.length(); i++) r.swap.add(w.optString(i, ""));
        } catch (JSONException ignored) {
            // an answer that is not JSON still has a status
        }
        return r;
    }

    /** A line for the screen. */
    String say() {
        if (status < 0) return "TV NOT FOUND";
        if (ok()) return "OK";
        switch (status) {
            case 401: return "UNPAIRED. PAIR AGAIN IN VISOR LINK";
            case 403: return "THE TV ONLY TALKS TO THE HOME NETWORK";
            case 404: return code.equals("not_found") ? "THE PRESET IS NOT ON THE TV" : "PACKS NEED VISOR 2.67, THE TV HAS AN OLDER ONE";
            case 409: return "THIS PRESET IS A FAVORITE ON THE TV";
            case 413: return "FILE TOO BIG FOR THIS SLOT";
            case 415: return "THE TV CANNOT READ THIS FILE: " + error.toUpperCase(java.util.Locale.ROOT);
            case 429: return "THE TV SAYS SLOW DOWN";
            case 507: return code.equals("count") ? "THE TV HOLDS ENOUGH PRESETS ALREADY" : "THE TV IS FULL";
            default: return error.isEmpty() ? "TV ERROR " + status : "TV: " + error.toUpperCase(java.util.Locale.ROOT);
        }
    }
}
