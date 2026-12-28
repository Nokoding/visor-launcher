package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 2.26: the /packs routes of the Visor Link receiver, pure Java. NoteServer (the socket side) has already checked the
 * sender address, the rate and the X-Visor-Token header. This class gets the parsed head and the body stream, does the
 * work on a PackStore and returns a status and a JSON text. docs/packs-protocol.md lists every route and answer.
 */
final class PackRoutes {
    private PackRoutes() {}

    /** What Deck's Android side does. Tests use a fake. */
    interface Host {
        /** The active preset id, or "". */
        String active();
        /** Makes a preset the active one ("" for none). The preset exists. Applies the choices to Deck's settings. */
        void activate(String id);
        /** 2.50: this Deck takes PUT /zip. */
        default boolean zips() { return false; }
        /** 2.66: the packs made from zips, or null on a Deck without them. */
        default Shelf shelf() { return null; }
    }

    /** 2.66: what the zip routes do. ZipShelf is the one implementation; the public build has none. */
    interface Shelf {
        int NOT_FOUND = 0, GONE = 1, STAYED = 2;
        JSONArray list() throws org.json.JSONException;
        boolean use(String id);
        boolean stop(String id);
        int delete(String id);
    }

    static final class Reply {
        final int status;
        final String json;
        Reply(int status, String json) { this.status = status; this.json = json; }
    }

    /** Most bytes read and thrown away after a refused upload, so the phone can read the answer. */
    static final long DRAIN_MAX = 8L * 1024 * 1024;

    private static final class Counting extends InputStream {
        private final InputStream in;
        long n;
        Counting(InputStream in) { this.in = in; }
        @Override public int read() throws IOException { int b = in.read(); if (b >= 0) n++; return b; }
        @Override public int read(byte[] b, int off, int len) throws IOException { int k = in.read(b, off, len); if (k > 0) n += k; return k; }
    }

    private static Reply err(int status, String code, String msg) {
        try {
            JSONObject o = new JSONObject();
            o.put("error", msg);
            o.put("code", code);
            return new Reply(status, o.toString());
        } catch (Exception e) {
            return new Reply(status, "{\"error\":\"error\"}");
        }
    }

    private static Reply ok(JSONObject o) {
        try { o.put("ok", true); } catch (Exception ignored) { /* never */ }
        return new Reply(200, o.toString());
    }

    private static Reply fromRes(PackStore.Res r, JSONObject okBody) {
        if (r.ok()) return ok(okBody);
        try {
            JSONObject o = new JSONObject();
            o.put("error", r.msg);
            o.put("code", r.code);
            if (r.status == 507 || r.status == 413) {
                o.put("need", r.need);
                o.put("free", r.free);
                if (r.status == 413) o.put("max", r.max);
                if (r.status == 507) {
                    o.put("budget", r.max);
                    o.put("evict", new JSONArray(r.evict));
                    o.put("swap", new JSONArray(r.swap));
                }
            }
            return new Reply(r.status, o.toString());
        } catch (Exception e) {
            return new Reply(r.status, "{\"error\":\"error\"}");
        }
    }

    private static JSONObject space(PackStore st) throws org.json.JSONException {
        JSONObject o = new JSONObject();
        o.put("used", st.used());
        o.put("free", st.free());
        return o;
    }

    /** The GET /packs body. */
    static String state(PackStore st, String active) { return state(st, active, false); }

    /** zips (2.50): adds "zip":1, which is how Visor Link knows it can send one. */
    static String state(PackStore st, String active, boolean zips) {
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            if (zips) o.put("zip", 1);
            o.put("budget", st.budget);
            o.put("used", st.used());
            o.put("free", st.free());
            o.put("maxPresets", PackStore.MAX_PRESETS);
            o.put("active", active == null ? "" : active);
            JSONObject caps = new JSONObject();
            caps.put("sound", PackSlots.CAP_SOUND);
            caps.put("call", PackSlots.CAP_CALL);
            caps.put("icon", PackSlots.CAP_ICON);
            caps.put("theme", PackSlots.CAP_THEME);
            caps.put("wallpaper", PackSlots.CAP_WALL);
            caps.put("model", PackSlots.CAP_MODEL);
            caps.put("icons", PackSlots.MAX_ICONS);
            o.put("caps", caps);
            JSONArray arr = new JSONArray();
            List<PackStore.Preset> list = st.list();
            for (PackStore.Preset p : list) {
                JSONObject j = new JSONObject();
                j.put("id", p.id);
                j.put("name", p.name);
                j.put("bytes", p.bytes());
                j.put("favorite", p.favorite);
                j.put("used", p.used);
                j.put("active", p.id.equals(active));
                JSONArray sl = new JSONArray();
                synchronized (st) { for (String k : p.slots.keySet()) sl.put(k); }
                j.put("slots", sl);
                arr.put(j);
            }
            o.put("presets", arr);
            return o.toString();
        } catch (Exception e) {
            return "{\"v\":1,\"presets\":[]}";
        }
    }

    private static String readBody(InputStream in, int len) throws IOException {
        byte[] b = new byte[len];
        int n = 0;
        while (n < len) {
            int r = in.read(b, n, len - n);
            if (r < 0) return null;
            n += r;
        }
        return new String(b, StandardCharsets.UTF_8);
    }

    private static void drain(InputStream in, long left) {
        try {
            byte[] buf = new byte[8192];
            long end = Math.min(left, DRAIN_MAX);
            while (end > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, end));
                if (n < 0) return;
                end -= n;
            }
        } catch (IOException ignored) {
            // the phone went away
        }
    }

    /** A small JSON body of at most BODY_MAX bytes. Returns the object, or a Reply to send in e[0]. */
    private static JSONObject json(NoteHttp.Head head, InputStream in, Reply[] e) throws IOException {
        int bs = NoteHttp.bodyStatus(head.contentLength);
        if (bs != 0) {
            e[0] = err(bs, bs == 413 ? "too_big" : "no_length", bs == 413 ? "body too big" : "length required");
            if (bs == 413) drain(in, head.contentLength);
            return null;
        }
        String body = readBody(in, (int) head.contentLength);
        if (body == null) { e[0] = err(400, "bad_body", "short body"); return null; }
        try {
            String t = body.trim();
            if (!t.startsWith("{")) throw new org.json.JSONException("not an object");
            return new JSONObject(t);
        } catch (org.json.JSONException ex) {
            e[0] = err(400, "bad_body", "the body is not a JSON object");
            return null;
        }
    }

    private static void skipBody(NoteHttp.Head head, InputStream in) {
        if (head.contentLength > 0) drain(in, Math.min(head.contentLength, NoteLink.BODY_MAX));
    }

    /** Handles one request. Never throws. */
    static Reply handle(PackStore st, Host host, NoteHttp.Head head, InputStream raw) {
        try {
            return route(st, host, head, raw);
        } catch (Throwable t) {
            return err(500, "error", "the TV could not handle this");
        }
    }

    private static Reply route(PackStore st, Host host, NoteHttp.Head head, InputStream raw) throws Exception {
        PackSlots.Path p = PackSlots.parsePath(head.path);
        String m = head.method;
        Counting in = new Counting(raw);
        st.active = host.active();
        switch (p.shape) {
            case PackSlots.Path.LIST:
                if (!m.equals("GET")) return err(405, "method", "use GET");
                Shelf have = host.shelf();
                String body = state(st, host.active(), host.zips());
                return new Reply(200, have == null ? body : new JSONObject(body).put("zips", have.list()).toString());
            case PackSlots.Path.DEACTIVATE:
                if (!m.equals("POST")) return err(405, "method", "use POST");
                skipBody(head, in);
                host.activate("");
                return ok(new JSONObject().put("active", ""));
            case PackSlots.Path.PRESET: {
                if (m.equals("PUT")) {
                    Reply[] e = new Reply[1];
                    JSONObject o = json(head, in, e);
                    if (o == null) return e[0];
                    if (o.has("v") && !(o.opt("v") instanceof Number && ((Number) o.opt("v")).intValue() == 1)) return err(400, "bad_body", "unknown version");
                    Object nm = o.opt("name");
                    PackStore.Res r = st.putPreset(p.id, nm instanceof String ? (String) nm : null);
                    return fromRes(r, new JSONObject().put("created", r.created));
                }
                if (m.equals("DELETE")) {
                    skipBody(head, in);
                    boolean force = "1".equals(head.header("X-Pack-Force"));
                    boolean wasActive = p.id.equals(host.active());
                    PackStore.Res r = st.deletePreset(p.id, force);
                    if (r.ok() && wasActive) host.activate("");
                    return fromRes(r, space(st));
                }
                return err(405, "method", "use PUT or DELETE");
            }
            case PackSlots.Path.SLOT: {
                if (m.equals("PUT")) {
                    PackStore.Res r = st.putFile(p.id, p.slot, head.header("X-Pack-Ext"), in, head.contentLength);
                    if (!r.ok()) drain(in, head.contentLength - in.n);
                    return fromRes(r, space(st).put("bytes", r.bytes));
                }
                if (m.equals("DELETE")) {
                    skipBody(head, in);
                    PackStore.Res r = st.deleteSlot(p.id, p.slot);
                    return fromRes(r, space(st));
                }
                return err(405, "method", "use PUT or DELETE");
            }
            case PackSlots.Path.ACTION: {
                if (!m.equals("POST")) return err(405, "method", "use POST");
                if (p.action.equals("activate")) {
                    skipBody(head, in);
                    if (st.get(p.id) == null) return err(404, "not_found", "no such preset");
                    host.activate(p.id);
                    return ok(new JSONObject().put("active", p.id));
                }
                Reply[] e = new Reply[1];
                JSONObject o = json(head, in, e);
                if (o == null) return e[0];
                if (!(o.opt("favorite") instanceof Boolean)) return err(400, "bad_body", "favorite must be true or false");
                boolean fav = o.getBoolean("favorite");
                PackStore.Res r = st.setFavorite(p.id, fav);
                return fromRes(r, new JSONObject().put("favorite", fav));
            }
            case PackSlots.Path.ZIP: {
                Shelf shelf = host.shelf();
                if (shelf == null) return err(404, "no_route", "no such route");
                if (p.action.isEmpty()) {
                    if (!m.equals("DELETE")) return err(405, "method", "use DELETE");
                    skipBody(head, in);
                    int r = shelf.delete(p.id);
                    if (r == Shelf.NOT_FOUND) return err(404, "not_found", "no such pack");
                    return r == Shelf.GONE ? ok(new JSONObject().put("id", p.id)) : err(500, "error", "THE TV COULD NOT DELETE IT");
                }
                if (!m.equals("POST")) return err(405, "method", "use POST");
                skipBody(head, in);
                boolean use = p.action.equals("activate");
                if (!(use ? shelf.use(p.id) : shelf.stop(p.id))) return err(404, "not_found", "no such pack");
                return ok(new JSONObject().put("id", p.id).put("active", use));
            }
            default:
                return err(404, "no_route", "no such route");
        }
    }
}
