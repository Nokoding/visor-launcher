package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/**
 * 2.38: replies waiting for a paired phone to fetch them (GET /replies). The TV cannot call the phone, so the phone asks.
 * In memory only, at most MAX, each kept for KEEP_MS or until the phone acknowledges it. Callers may be on any thread.
 */
final class ReplyOutbox {
    static final int MAX = 20;
    static final long KEEP_MS = 3600_000L;
    /** 2.43: a request to open an app is stale after a minute. */
    static final long OPEN_KEEP_MS = 60_000L;

    static final class Entry {
        String id = "", device = "", key = "", action = "", text = "";
        /** 2.43: "reply" or "open". pkg is only for open. */
        String type = "reply", pkg = "";
        long at;
    }

    private final ArrayList<Entry> list = new ArrayList<>();
    private int serial;

    /** Adds a reply, or finds the same one already waiting. wallNow makes the id unique across restarts. */
    synchronized Entry add(String device, String key, String action, String text, long wallNow) {
        expire(wallNow);
        for (Entry e : list) if (e.type.equals("reply") && e.device.equals(device) && e.key.equals(key) && e.text.equals(text)) return e;
        Entry e = new Entry();
        e.id = "r" + wallNow + "-" + (++serial);
        e.device = device;
        e.key = key;
        e.action = action;
        e.text = text;
        e.at = wallNow;
        list.add(e);
        while (list.size() > MAX) list.remove(0);
        return e;
    }

    /** 2.43: asks the phone to open an app. One waiting request per note. */
    synchronized Entry addOpen(String device, String key, String pkg, long wallNow) {
        expire(wallNow);
        for (Entry e : list) if (e.type.equals("open") && e.device.equals(device) && e.key.equals(key)) return e;
        Entry e = new Entry();
        e.id = "o" + wallNow + "-" + (++serial);
        e.type = "open";
        e.device = device;
        e.key = key;
        e.pkg = pkg;
        e.at = wallNow;
        list.add(e);
        while (list.size() > MAX) list.remove(0);
        return e;
    }

    private void expire(long wallNow) {
        for (int i = list.size() - 1; i >= 0; i--) {
            Entry e = list.get(i);
            if (wallNow - e.at >= (e.type.equals("open") ? OPEN_KEEP_MS : KEEP_MS)) list.remove(i);
        }
    }

    synchronized int count(String device, long wallNow) {
        expire(wallNow);
        int n = 0;
        for (Entry e : list) if (e.device.equals(device)) n++;
        return n;
    }

    /** The phone is done with this reply (sent or not). Only the phone it belongs to may remove it. */
    synchronized boolean ack(String device, String id) {
        for (int i = 0; i < list.size(); i++) {
            Entry e = list.get(i);
            if (e.id.equals(id) && e.device.equals(device)) { list.remove(i); return true; }
        }
        return false;
    }

    /** The body of GET /replies for one phone. */
    synchronized String json(String device, long wallNow) {
        expire(wallNow);
        try {
            JSONArray a = new JSONArray();
            for (Entry e : list) {
                if (!e.device.equals(device)) continue;
                JSONObject o = new JSONObject();
                o.put("type", e.type);
                o.put("id", e.id);
                o.put("key", e.key);
                if (e.type.equals("open")) {
                    o.put("v", 1);
                    o.put("pkg", e.pkg);
                } else {
                    o.put("action", e.action);
                    o.put("text", e.text);
                }
                o.put("when", e.at);
                a.put(o);
            }
            JSONObject out = new JSONObject();
            out.put("replies", a);
            return out.toString();
        } catch (Exception e) {
            return "{\"replies\":[]}";
        }
    }
}
