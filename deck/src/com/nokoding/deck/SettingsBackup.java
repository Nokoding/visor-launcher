package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 2.40: Deck's settings as a JSON file, so they survive an uninstall. Tokens and pairing are never written: the file sits
 * in shared storage and gets copied to a phone. Uses only org.json, so it runs on the JVM tests.
 */
final class SettingsBackup {
    private SettingsBackup() {}

    static final int MAX_BYTES = 512 * 1024;

    static boolean secret(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        return k.contains("token") || k.equals("linkpairs") || k.contains("secret") || k.contains("password") || k.startsWith("upd");
    }

    static String write(Map<String, ?> all) {
        try {
            JSONObject out = new JSONObject();
            for (Map.Entry<String, ?> e : new TreeMap<String, Object>(all).entrySet()) {
                String k = e.getKey();
                Object v = e.getValue();
                if (secret(k) || v == null) continue;
                String t = v instanceof Boolean ? "b" : v instanceof Integer ? "i" : v instanceof Long ? "l"
                        : v instanceof Float ? "f" : v instanceof String ? "s" : v instanceof Set ? "set" : null;
                if (t == null) continue;
                Object j = v;
                if (v instanceof Set) {
                    JSONArray a = new JSONArray();
                    for (Object o : (Set<?>) v) a.put(String.valueOf(o));
                    j = a;
                } else if (v instanceof Float) {
                    j = (double) (Float) v;
                }
                out.put(k, new JSONArray().put(t).put(j));
            }
            return new JSONObject().put("deckSettings", 1).put("values", out).toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** The values with their Java types, or null when this is not a Deck settings file. Bad entries are skipped. */
    static Map<String, Object> read(String json) {
        try {
            if (json == null || json.length() > MAX_BYTES) return null;
            JSONObject o = new JSONObject(json);
            if (o.optInt("deckSettings") != 1) return null;
            JSONObject vals = o.getJSONObject("values");
            Map<String, Object> out = new LinkedHashMap<>();
            for (Iterator<String> it = vals.keys(); it.hasNext(); ) {
                String k = it.next();
                JSONArray a = vals.optJSONArray(k);
                if (secret(k) || a == null || a.length() != 2) continue;
                String t = a.optString(0);
                switch (t) {
                    case "b": out.put(k, a.getBoolean(1)); break;
                    case "i": out.put(k, a.getInt(1)); break;
                    case "l": out.put(k, a.getLong(1)); break;
                    case "f": out.put(k, (float) a.getDouble(1)); break;
                    case "s": out.put(k, a.getString(1)); break;
                    case "set": {
                        JSONArray s = a.getJSONArray(1);
                        Set<String> set = new HashSet<>();
                        for (int i = 0; i < s.length(); i++) set.add(s.getString(i));
                        out.put(k, set);
                        break;
                    }
                    default: break;
                }
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }
}
