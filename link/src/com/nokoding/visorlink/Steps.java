package com.nokoding.visorlink;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.14 TV STEPS: what Deck says on the /steps routes, and the few rules the phone adds. No Android classes, so the JVM tests
 * run it. The phone only ever sends an id from Deck's own list, never a command. Contract: docs/specs/tv-steps.md.
 */
final class Steps {
    private Steps() {}

    static final String TESTS = "tests", SETUP = "setup", FIX = "fix";

    static final class Step {
        String id, group, title, about, why, whyText, gives, tv;
        boolean ok, allow, shell;
    }

    static final class Board {
        String deck = "", adb = "", run = "";
        boolean allowed;
        final List<Step> steps = new ArrayList<>();

        List<Step> group(String g) {
            List<Step> l = new ArrayList<>();
            for (Step s : steps) if (s.group.equals(g)) l.add(s);
            return l;
        }

        Step find(String id) {
            for (Step s : steps) if (s.id.equals(id)) return s;
            return null;
        }
    }

    static final class Run {
        String run = "", id = "", state = "", code = "", text = "", fileName = "", fileType = "";
        long fileSize;
        final List<String> lines = new ArrayList<>();

        boolean running() { return "running".equals(state); }
        boolean failed() { return "failed".equals(state); }
        boolean hasFile() { return !fileName.isEmpty(); }
    }

    static final class Card {
        String id, title, say, button, act, state, code, why, page, row;
    }

    static final class Guide {
        boolean ready;
        String current = "";
        final List<Card> cards = new ArrayList<>();

        /** The one step to show, or null when there is none. */
        Card now() {
            for (Card c : cards) if (c.id.equals(current)) return c;
            return null;
        }

        /** 1 based place of the step on show, for "STEP 2 OF 6". */
        int place() {
            for (int i = 0; i < cards.size(); i++) if (cards.get(i).id.equals(current)) return i + 1;
            return cards.size();
        }
    }

    static final class Allow {
        String state = "", id = "", code = "", why = "";
    }

    static Board board(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        Board b = new Board();
        b.deck = o.optString("deck");
        b.adb = o.optString("adb");
        b.run = o.optString("run");
        b.allowed = o.optBoolean("allowed");
        JSONArray a = o.getJSONArray("steps");
        for (int i = 0; i < a.length(); i++) {
            JSONObject s = a.getJSONObject(i);
            Step t = new Step();
            t.id = s.getString("id");
            if (!idOk(t.id)) continue;
            t.group = s.optString("group");
            t.title = s.optString("title", t.id);
            t.about = s.optString("about");
            t.ok = s.optBoolean("ok");
            t.allow = s.optBoolean("allow");
            t.shell = s.optBoolean("shell");
            t.why = s.optString("why");
            t.whyText = s.optString("whyText");
            t.gives = s.optString("gives", "text");
            t.tv = s.optString("tv");
            b.steps.add(t);
        }
        return b;
    }

    static Run run(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        Run r = new Run();
        r.run = o.optString("run");
        r.id = o.optString("id");
        r.state = o.getString("state");
        r.code = o.optString("code");
        r.text = o.optString("text");
        JSONArray a = o.optJSONArray("lines");
        if (a != null) for (int i = 0; i < a.length() && i < 40; i++) r.lines.add(a.optString(i));
        JSONObject f = o.optJSONObject("file");
        if (f != null) {
            r.fileName = safeName(f.optString("name"));
            r.fileType = "image/png".equals(f.optString("type")) ? "image/png" : "application/zip";
            r.fileSize = f.optLong("size");
        }
        return r;
    }

    static Guide guide(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        Guide g = new Guide();
        g.ready = o.optBoolean("ready");
        g.current = o.optString("current");
        JSONArray a = o.getJSONArray("steps");
        for (int i = 0; i < a.length(); i++) {
            JSONObject s = a.getJSONObject(i);
            Card c = new Card();
            c.id = s.getString("id");
            c.title = s.optString("title");
            c.say = s.optString("say");
            c.button = s.optString("button");
            c.act = s.optString("do");
            c.state = s.optString("state");
            c.code = s.optString("code");
            c.why = s.optString("why");
            c.page = s.optString("page");
            c.row = s.optString("row");
            g.cards.add(c);
        }
        return g;
    }

    static Allow allow(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        Allow a = new Allow();
        a.state = o.getString("state");
        a.id = o.optString("id");
        a.code = o.optString("code");
        a.why = o.optString("why");
        return a;
    }

    /** True when the guided setup is the answer to this why or run code. */
    static boolean needsGuide(String code) {
        return "notallowed".equals(code) || "adbunpaired".equals(code) || "wifioff".equals(code) || "noadb".equals(code);
    }

    /** An id goes into a path, so only the plain characters Deck uses. */
    static boolean idOk(String id) {
        return id != null && id.matches("[a-z0-9._-]{1,48}");
    }

    /** A file name from the TV, never a path. */
    static String safeName(String n) {
        String s = n == null ? "" : n.replaceAll("[^A-Za-z0-9._-]", "");
        while (s.startsWith(".")) s = s.substring(1);
        return s.length() > 80 ? s.substring(s.length() - 80) : s;
    }
}
