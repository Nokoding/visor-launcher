package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * 2.65 TV STEPS: the routes of docs/specs/tv-steps.md, after NoteServer has checked the address, the rate and the token.
 * Pure Java. No route runs a command and no route answers the card.
 */
final class TvStepRoutes {
    interface Host {
        long now();
        /** A random hex id of 16 characters. */
        String newId();
        String version();
        /** What the TV has for this phone. */
        TvStep.Env env(String deviceId);
        /** The last result line a test kept, or "". */
        String kept(String stepId);
        /** Runs the step on another thread. It ends the run through the desk. */
        void start(TvStep step, TvStepDesk.Run run);
        /** True when some other card is on the TV. */
        boolean cardBusy();
        /** Shows the card for this question. */
        void card(TvStepDesk.Ask ask);
        /** What the guided setup sees now. It may also start what Deck can do by itself. */
        TvStepGuide.Facts facts(String deviceId);
        /** One button of the guided setup, on another thread. */
        void guide(String id);
    }

    private final TvStepDesk desk;
    private final Host host;

    TvStepRoutes(TvStepDesk desk, Host host) {
        this.desk = desk;
        this.host = host;
    }

    StepAnswer handle(String method, String path, String deviceId, String deviceName) {
        try {
            if ("/steps".equals(path)) return "GET".equals(method) ? list(deviceId) : method405();
            if ("/steps/allow".equals(path)) return "POST".equals(method) ? allow(deviceId, deviceName) : method405();
            if (path.startsWith("/steps/allow/")) return "GET".equals(method) ? allowed(path.substring(13), deviceId) : method405();
            if ("/steps/setup".equals(path)) return "GET".equals(method) ? guide(deviceId) : method405();
            if (path.startsWith("/steps/setup/")) return "POST".equals(method) ? guideDo(path.substring(13), deviceId) : method405();
            if (path.startsWith("/steps/run/")) {
                if (!"GET".equals(method)) return method405();
                String rest = path.substring("/steps/run/".length());
                boolean file = rest.endsWith("/file");
                if (file) rest = rest.substring(0, rest.length() - "/file".length());
                TvStepDesk.Run r = desk.find(rest, deviceId, host.now());
                if (r == null) return err(404, "gone", "That result is gone");
                if (!file) return view(r);
                if (!TvStepDesk.DONE.equals(r.state) || r.file == null || !r.file.isFile()) return err(404, "gone", "That file is gone");
                return StepAnswer.file(r.file, r.type, r.name);
            }
            return "POST".equals(method) ? run(path.substring("/steps/".length()), deviceId) : method405();
        } catch (JSONException e) {
            return err(500, "error", "Visor could not build the answer");
        }
    }

    private StepAnswer list(String deviceId) throws JSONException {
        TvStep.Env env = host.env(deviceId);
        TvStepDesk.Run busy = desk.running(host.now());
        JSONArray steps = new JSONArray();
        for (TvStep s : TvStep.all()) {
            String why = s.why(env);
            if (why.isEmpty() && busy != null) why = "busy";
            steps.put(new JSONObject().put("id", s.id).put("group", s.group).put("title", s.title).put("about", s.about)
                    .put("shell", s.shell(env)).put("allow", s.allow).put("ok", why.isEmpty()).put("why", why)
                    .put("whyText", TvStep.words(why)).put("gives", s.gives).put("tv", host.kept(s.id)));
        }
        return ok(200, new JSONObject().put("v", 1).put("deck", host.version()).put("allowed", env.allowed).put("adb", env.adb)
                .put("run", busy != null && busy.device.equals(deviceId) ? busy.id : "").put("steps", steps));
    }

    private StepAnswer guide(String deviceId) throws JSONException {
        TvStepGuide.Facts f = host.facts(deviceId);
        java.util.List<TvStepGuide.Step> list = TvStepGuide.steps(f);
        JSONArray steps = new JSONArray();
        for (TvStepGuide.Step s : list) {
            steps.put(new JSONObject().put("id", s.id).put("title", s.title).put("say", s.say).put("button", s.button).put("do", s.act)
                    .put("state", s.state).put("code", s.code).put("why", s.why).put("page", s.page).put("row", s.row));
        }
        boolean ready = TvStepGuide.ready(f);
        return ok(200, new JSONObject().put("v", 1).put("ready", ready).put("current", ready ? "" : TvStepGuide.current(list)).put("steps", steps));
    }

    private StepAnswer guideDo(String id, String deviceId) throws JSONException {
        boolean known = false;
        for (String s : TvStepGuide.IDS) known |= s.equals(id) && !s.equals("allow");
        if (!known) return err(404, "nostep", "Visor does not know that step");
        if (!host.env(deviceId).allowed) return err(403, "notallowed", TvStep.words("notallowed"));
        host.guide(id);
        return ok(202, new JSONObject().put("ok", 1));
    }

    private StepAnswer run(String id, String deviceId) throws JSONException {
        TvStep s = TvStep.find(id);
        if (s == null) return err(404, "nostep", "Visor does not know that step");
        String why = s.why(host.env(deviceId));
        if ("notallowed".equals(why)) return err(403, why, TvStep.words(why));
        if ("android".equals(why)) return err(422, why, TvStep.words(why));
        if (!why.isEmpty()) return err(503, why, TvStep.words(why));
        TvStepDesk.Run r = desk.begin(host.newId(), deviceId, s.id, host.now());
        if (r == null) return err(409, "busy", TvStep.words("busy"));
        host.start(s, r);
        return ok(202, new JSONObject().put("run", r.id).put("id", s.id).put("state", TvStepDesk.RUNNING));
    }

    private StepAnswer view(TvStepDesk.Run r) throws JSONException {
        synchronized (desk) {
            JSONObject o = new JSONObject().put("run", r.id).put("id", r.step).put("state", r.state).put("code", r.code).put("text", r.text);
            JSONArray lines = new JSONArray();
            for (String l : r.lines) lines.put(l);
            o.put("lines", lines);
            if (TvStepDesk.DONE.equals(r.state) && r.file != null) o.put("file", new JSONObject().put("name", r.name).put("type", r.type).put("size", r.size));
            return ok(200, o);
        }
    }

    private StepAnswer allow(String deviceId, String deviceName) throws JSONException {
        if (host.env(deviceId).allowed) return ok(200, new JSONObject().put("state", TvStepDesk.ALLOWED));
        long now = host.now();
        TvStepDesk.Ask up = desk.current(now);
        boolean mine = up != null && TvStepDesk.WAITING.equals(up.state) && up.device.equals(deviceId);
        if (!mine && host.cardBusy()) return err(409, "busy", "The TV is asking something else. Answer it first");
        String code = host.newId().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
        TvStepDesk.Ask a = desk.ask(host.newId(), deviceId, TvAdbText.name(deviceName), code.substring(0, 4) + " " + code.substring(4), now);
        if (a == null) {
            int s = desk.waitSeconds(now);
            if (s > 0) return ok(429, new JSONObject().put("error", "The TV just asked. Wait a bit").put("code", "wait").put("wait", s));
            return err(409, "busy", "The TV is asking something else. Answer it first");
        }
        if (!mine) host.card(a);
        return ok(202, new JSONObject().put("id", a.id).put("code", a.code).put("state", TvStepDesk.WAITING));
    }

    private StepAnswer allowed(String id, String deviceId) throws JSONException {
        TvStepDesk.Ask a = desk.current(host.now());
        if (a == null || !a.id.equals(id) || !a.device.equals(deviceId)) return err(404, "gone", "That request is gone");
        JSONObject o = new JSONObject().put("state", a.state);
        if (TvStepDesk.FAILED.equals(a.state)) o.put("code", a.why).put("why", "expired".equals(a.why) ? "Nobody answered the card" : "The TV could not show the card");
        return ok(200, o);
    }

    private static StepAnswer ok(int status, JSONObject o) { return StepAnswer.json(status, o.toString()); }

    private static StepAnswer method405() { return err(405, "method", "wrong method"); }

    static StepAnswer err(int status, String code, String words) {
        return StepAnswer.json(status, "{\"error\":" + JSONObject.quote(words) + ",\"code\":\"" + code + "\"}");
    }
}
