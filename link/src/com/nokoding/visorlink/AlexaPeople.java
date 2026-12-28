package com.nokoding.visorlink;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 1.11: who may be announced on the Echo, and with which sound. Learned from the notifications or typed. Pure Java. */
final class AlexaPeople {
    static final int EVERYONE = 0, ONLY = 1, EXCEPT = 2;
    static final String[] MODES = {"EVERYONE", "ONLY TICKED PEOPLE", "EVERYONE EXCEPT TICKED"};
    static final int MAX = 80;

    static final class Person {
        final String name;
        boolean ticked;
        int sound;
        long seen;
        Person(String name) { this.name = name; }
        private boolean chosen() { return ticked || sound != 0; }
    }

    int mode;
    final List<Person> list = new ArrayList<>();

    static AlexaPeople load(String s) {
        AlexaPeople p = new AlexaPeople();
        try {
            JSONObject o = new JSONObject(s == null ? "" : s);
            int m = o.optInt("mode", 0);
            p.mode = m >= EVERYONE && m <= EXCEPT ? m : EVERYONE;
            JSONArray a = o.optJSONArray("people");
            for (int i = 0; a != null && i < a.length() && p.list.size() < MAX; i++) {
                JSONObject x = a.optJSONObject(i);
                String name = x == null ? "" : AlexaSpeech.clean(x.optString("n", ""), AlexaSpeech.NAME_MAX);
                if (name.isEmpty() || p.find(name) != null) continue;
                Person q = new Person(name);
                q.ticked = x.optBoolean("t", false);
                q.sound = AlexaSpeech.sound(x.optInt("s", 0));
                q.seen = x.optLong("at", 0);
                p.list.add(q);
            }
        } catch (JSONException e) {
            // nothing saved, or damaged: start empty
        }
        return p;
    }

    String save() {
        try {
            JSONArray a = new JSONArray();
            for (Person q : list) a.put(new JSONObject().put("n", q.name).put("t", q.ticked).put("s", q.sound).put("at", q.seen));
            return new JSONObject().put("mode", mode).put("people", a).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    Person find(String name) {
        for (Person q : list) if (AlexaSpeech.id(q.name).equals(AlexaSpeech.id(name))) return q;
        return null;
    }

    boolean allows(String name) {
        Person q = find(name);
        boolean t = q != null && q.ticked;
        return mode == EVERYONE || (mode == ONLY) == t;
    }

    /** Adds or refreshes a name. A full list drops the person seen longest ago that nobody chose anything for. False when full. */
    boolean saw(String name, long now) {
        Person q = find(name);
        if (q == null) {
            if (list.size() >= MAX) {
                Person old = null;
                for (Person x : list) if (!x.chosen() && (old == null || x.seen < old.seen)) old = x;
                if (old == null) return false;
                list.remove(old);
            }
            q = new Person(name);
            list.add(q);
        }
        q.seen = now;
        return true;
    }

    void tickAll(boolean on) { for (Person q : list) q.ticked = on; }

    /** The bulk action: one sound for everyone who is ticked. Returns how many. */
    int soundForTicked(int sound) {
        int n = 0;
        for (Person q : list) if (q.ticked) { q.sound = AlexaSpeech.sound(sound); n++; }
        return n;
    }
}
