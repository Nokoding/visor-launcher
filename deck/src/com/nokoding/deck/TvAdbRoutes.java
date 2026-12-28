package com.nokoding.deck;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 2.53: the one tap routes, after NoteServer has checked the address, the rate and the token. Pure Java.
 * POST /adb/pair asks (202 and a request id), GET /adb/pair/id says how it stands, POST /adb/pair/id/done reports the
 * pairing, GET /adb/port gives an allowed phone the connect port, POST /adb/lab opens the ADB LAB. None of them allows
 * anything: only the card on the TV does (TvAdbDesk.allow).
 */
final class TvAdbRoutes {
    static final int BODY_MAX = 2048;
    static final long LAB_GAP_MS = 20_000;

    interface Host {
        long now();
        String newId();
        /** Starts the checks and then the card for a new request. */
        void start(TvAdbDesk.Request r);
        /** The pairing window of this request must close: ok says whether the phone paired. */
        void done(TvAdbDesk.Request r, boolean ok);
        /** The connect port of Wireless debugging now, 0 when it is off, -1 without an adb connection, -2 (PORT_UNKNOWN) when it cannot be found. Blocks. */
        int connectPort();
        void openLab();
        boolean allowed(String deviceId);
        void log(String line);
    }

    private final TvAdbDesk desk;
    private final Host host;
    private long labAt = -LAB_GAP_MS;

    TvAdbRoutes(TvAdbDesk desk, Host host) {
        this.desk = desk;
        this.host = host;
    }

    PackRoutes.Reply handle(String method, String path, String body, String deviceId, String deviceName) {
        if ("/adb/pair".equals(path)) return "POST".equals(method) ? ask(body, deviceId, deviceName) : err(405, "method", "wrong method");
        if ("/adb/port".equals(path)) return "GET".equals(method) ? port(deviceId) : err(405, "method", "wrong method");
        if ("/adb/lab".equals(path)) return "POST".equals(method) ? lab(deviceName) : err(405, "method", "wrong method");
        if (path.startsWith("/adb/pair/")) {
            String rest = path.substring("/adb/pair/".length());
            boolean done = rest.endsWith("/done");
            if (done) rest = rest.substring(0, rest.length() - "/done".length());
            if (!(done ? "POST" : "GET").equals(method)) return err(405, "method", "wrong method");
            TvAdbDesk.Request r = desk.find(rest, deviceId, host.now());
            if (r == null) return err(404, "gone", "that request is gone");
            return done ? finish(r, body) : view(r);
        }
        return err(404, "route", "no such route");
    }

    private PackRoutes.Reply ask(String body, String deviceId, String deviceName) {
        String key, name;
        try {
            JSONObject o = new JSONObject(body == null ? "" : body);
            key = o.optString("key", "");
            name = o.optString("name", "");
        } catch (JSONException e) {
            return err(400, "body", "bad request");
        }
        TvAdbKey k = TvAdbKey.parse(key);
        if (k == null) return err(400, "key", "that is not an adb key");
        long now = host.now();
        String id = host.newId();
        TvAdbDesk.Request r = desk.begin(id, deviceId, TvAdbText.name(name.trim().isEmpty() ? deviceName : name), k, now);
        if (r == null) {
            if (!desk.busy(now) && desk.waitSeconds(now) > 0) {
                int s = desk.waitSeconds(now);
                return reply(429, obj("error", desk.blocked(now) ? "the TV said no twice" : "the TV just asked", "code", "wait").add("wait", s));
            }
            return err(409, "busy", "the TV is busy with another request");
        }
        if (r.id.equals(id)) {
            host.log(TvAdbText.log("ASKED", r.name));
            host.start(r);
        }
        return reply(202, obj("id", r.id, "check", k.code));
    }

    private PackRoutes.Reply view(TvAdbDesk.Request r) {
        switch (r.state) {
            case TvAdbDesk.READY:
                return reply(200, obj("state", "ready", "service", r.service, "secret", r.secret).add("pair", r.pairPort).add("connect", r.connectPort));
            case TvAdbDesk.DONE:
                return reply(200, obj("state", "done"));
            case TvAdbDesk.REFUSED:
                return reply(200, obj("state", "refused"));
            case TvAdbDesk.FAILED:
                return reply(200, obj("state", "failed", "code", r.why, "why", TvAdbText.reason(r.why)));
            default:
                return reply(200, obj("state", "waiting").add("card", r.state == TvAdbDesk.ASKING ? 1 : 0));
        }
    }

    private PackRoutes.Reply finish(TvAdbDesk.Request r, String body) {
        boolean ok;
        try {
            ok = new JSONObject(body == null ? "" : body).getBoolean("ok");
        } catch (JSONException e) {
            return err(400, "body", "bad request");
        }
        if (r.state != TvAdbDesk.READY && r.state != TvAdbDesk.DONE) return err(409, "state", "no pairing is open");
        host.done(r, ok);
        return reply(200, obj().add("ok", 1));
    }

    private PackRoutes.Reply port(String deviceId) {
        if (!host.allowed(deviceId)) return err(404, "unknown", "this phone is not allowed yet");
        int p = host.connectPort();
        if (p == TvAdbWire.PORT_UNKNOWN) return err(503, "noport", TvAdbText.reason("noport"));
        if (p < 0) return err(503, "noadb", TvAdbText.reason("noadb"));
        if (p == 0) return err(503, "wifioff", TvAdbText.reason("wifioff"));
        host.log(TvAdbText.log("CONNECT PORT GIVEN", ""));
        return reply(200, obj().add("port", p));
    }

    private synchronized PackRoutes.Reply lab(String deviceName) {
        long now = host.now();
        if (now - labAt < LAB_GAP_MS) return err(429, "wait", "just opened");
        if (desk.busy(now)) return err(409, "busy", "the TV is busy with another request");
        labAt = now;
        host.log(TvAdbText.log("OPEN ADB LAB ASKED", TvAdbText.name(deviceName)));
        host.openLab();
        return reply(200, obj().add("ok", 1));
    }

    /** A JSONObject that does not throw: its values here are never NaN. */
    private static final class Obj {
        final JSONObject o = new JSONObject();

        Obj add(String k, Object v) {
            try { o.put(k, v); } catch (JSONException e) { throw new IllegalStateException(e); }
            return this;
        }
    }

    private static Obj obj(String... pairs) {
        Obj o = new Obj();
        for (int i = 0; i + 1 < pairs.length; i += 2) o.add(pairs[i], pairs[i + 1]);
        return o;
    }

    private static PackRoutes.Reply reply(int status, Obj o) { return new PackRoutes.Reply(status, o.o.toString()); }

    private static PackRoutes.Reply err(int status, String code, String words) { return reply(status, obj("error", words, "code", code)); }
}
