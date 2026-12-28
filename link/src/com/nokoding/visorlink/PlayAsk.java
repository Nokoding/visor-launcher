package com.nokoding.visorlink;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.13 PLAY ON TV: POST /play, then GET /play while the TV asks something, with plain words for every answer
 * (docs/specs/play-on-tv.md). Pure Java: the requests and the wait come in from outside. It logs nothing.
 */
final class PlayAsk {
    private PlayAsk() {}

    static final String PATH = "/play";
    /** 1.17 POST here stops what this phone started. The TV may take a few seconds over it. */
    static final String STOP_PATH = "/play/stop", STOP_BODY = "{\"v\":1}";
    static final int STOP_MS = 15000;
    static final int BODY_MAX = 8192;
    /** A card on the TV lasts 60 seconds. */
    static final int MOST_ASKS = 75;

    static final int OPENED = 0, CHOOSING = 1, ASKING = 2, NO_PLAYER = 3, NO_APP = 4, OLD = 5, UNPAIRED = 6, NOT_FOUND = 7,
            REFUSED = 8, BAD_PLAYER = 9, BUSY = 10, OVERLAY = 11, CANCELLED = 12, EXPIRED = 13, FAILED = 14, ERROR = 15, STOPPED = 16;
    /** 1.17 how STOP and CANCEL ended. */
    static final int ON_TV = 17, NOTHING_THERE = 18, STILL_PLAYING = 19, TAKEN_BACK = 20;

    static final class Answer {
        final int what;
        final String title, help;
        int id;
        /** The player that opened it, "" when unknown. */
        String player = "";

        Answer(int what, String title, String help) {
            this.what = what;
            this.title = title;
            this.help = help;
        }

        boolean waiting() { return what == CHOOSING || what == ASKING; }
    }

    interface Tv {
        PlayHttp.Reply post();
        PlayHttp.Reply get();
        /** Waits a second. False when nobody wants the answer any more. */
        boolean second();
        /** The TV shows a question: show what. */
        void waiting(Answer a);
    }

    static final class Player {
        final String name, pkg;

        Player(String name, String pkg) {
            this.name = name;
            this.pkg = pkg;
        }
    }

    /** The answer of GET /play. */
    static final class Menu {
        final List<Player> players = new ArrayList<Player>();
        /** The one the TV remembers, "" when none. */
        String chosen = "";
        /** The TV asks every time. */
        boolean ask;
    }

    private static Answer of(int what, String title, String help) { return new Answer(what, title, help); }

    static String body(String url, String title, String type, String player) {
        try {
            JSONObject o = new JSONObject().put("v", 1).put("url", url);
            if (!title.isEmpty()) o.put("title", title);
            if (!type.isEmpty()) o.put("type", type);
            if (!player.isEmpty()) o.put("player", player);
            // Android's JSONObject writes "\/", which is still JSON, but it wastes room
            return o.toString().replace("\\/", "/");
        } catch (JSONException e) {
            throw new IllegalStateException(e); // only for numbers that are not numbers, we put none
        }
    }

    private static JSONObject json(String body) {
        try {
            return new JSONObject(body);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static String word(String s) { return PlayFile.plain(s).toUpperCase(java.util.Locale.ROOT); }

    private static Answer asking(String why) {
        String what = "call".equals(why) ? "A CALL IS ON THE TV" : "cast".equals(why) ? "A CAST IS ON THE TV" : "A GAME IS ON THE TV";
        return of(ASKING, what, "PRESS PLAY IT ON THE TV WITH ITS REMOTE OR GAMEPAD.");
    }

    private static Answer choosing() { return of(CHOOSING, "PICK A PLAYER ON THE TV", "THE TV SHOWS ITS PLAYERS. PICK ONE WITH ITS REMOTE."); }

    private static Answer opened(int id, String player) {
        String p = word(player);
        Answer a = of(OPENED, p.isEmpty() ? "PLAYING ON THE TV" : "PLAYING IN " + p, "");
        a.id = id;
        a.player = p;
        return a;
    }

    private static Answer failed() { return of(FAILED, "THE PLAYER DID NOT START", "TRY AGAIN, OR CHANGE THE PLAYER."); }

    private static Answer expired() { return of(EXPIRED, "NO ANSWER ON THE TV", "NOBODY ANSWERED ON THE TV IN TIME."); }

    private static Answer cancelled() { return of(CANCELLED, "CANCELLED ON THE TV", "NOTHING WAS STARTED."); }

    static Answer notFound() { return of(NOT_FOUND, "TV NOT FOUND", "CHECK THAT THE TV IS ON AND ON THE SAME WIFI."); }

    /** What the TV said to POST /play. status -1 is no answer. */
    static Answer read(int status, String body) {
        JSONObject o = json(body);
        String error = o.optString("error", "");
        Answer a;
        switch (status) {
            case 200:
                return opened(o.optInt("id"), o.optString("player"));
            case 202:
                a = choosing();
                a.id = o.optInt("id");
                return a;
            case 409:
                // this phone's own DELETE came while the TV was still reading
                if ("cancelled".equals(error)) return of(CANCELLED, "CANCELLED", "NOTHING WAS STARTED.");
                a = asking(o.optString("why"));
                a.id = o.optInt("id");
                return a;
            case 401:
                return of(UNPAIRED, "NOT PAIRED ANY MORE", "THE TV REMOVED THIS PHONE. PAIR AGAIN.");
            case 404: {
                if ("noplayer".equals(error)) return of(NO_PLAYER, "NO VIDEO PLAYER ON THE TV", "INSTALL VLC, MX PLAYER OR NOVA ON THE TV. THE TV OFFERS THE STORE.");
                if ("noapp".equals(error)) {
                    String app = word(o.optString("hint"));
                    if (app.isEmpty()) app = "THAT";
                    return of(NO_APP, "NO " + app + " APP ON THE TV", "INSTALL THE APP ON THE TV, THEN TRY AGAIN.");
                }
                return of(OLD, "VISOR IS TOO OLD", "THE TV NEEDS VISOR 2.67 OR NEWER.");
            }
            case 400:
                if ("player".equals(error)) return of(BAD_PLAYER, "THAT PLAYER IS GONE", "PICK ANOTHER PLAYER.");
                if ("host".equals(error)) return of(REFUSED, "THE TV REFUSED THE LINK", "IT DOES NOT OPEN HTTP LINKS TO OTHER DEVICES AT HOME.");
                if ("type".equals(error)) return of(REFUSED, "THE TV REFUSED IT", "THE TV DOES NOT SEE A VIDEO THERE.");
                if ("url".equals(error)) return of(REFUSED, "THE TV REFUSED THE LINK", "THE LINK HAS SOMETHING IN IT THAT THE TV DOES NOT TAKE.");
                return of(ERROR, "THE TV DID NOT UNDERSTAND", "UPDATE VISOR AND VISOR LINK.");
            case 503:
                if ("busy".equals(error)) return of(BUSY, "THE TV IS BUSY", "ANOTHER PHONE HAS A QUESTION UP ON IT.");
                return of(OVERLAY, "THE TV CANNOT SHOW IT", "OPEN VISOR ON THE TV, OR TURN ON ITS PS MENU SERVICE.");
            case 500:
                return failed();
            default:
                if (status < 0) return notFound();
                return of(ERROR, "TV ERROR " + status, "TRY AGAIN.");
        }
    }

    /** What GET /play says about request id. Null while the TV still asks, or when the answer could not be used. */
    static Answer poll(int status, String body, int id) {
        if (status == 401) return read(401, "");
        if (status != 200) return null;
        JSONObject last = json(body).optJSONObject("last");
        // no record or an older one: Deck restarted on the TV, the card is gone
        if (last == null || last.optInt("id") < id) return expired();
        if (last.optInt("id") > id) return cancelled();
        switch (last.optString("state")) {
            case "opened": return opened(id, last.optString("player"));
            case "cancelled": return cancelled();
            case "expired": return expired();
            case "failed": return failed();
            default: return null;
        }
    }

    /** The waiting answer for the state in GET /play: the card moves from "may it" to "which player". */
    private static Answer still(String body) {
        JSONObject last = json(body).optJSONObject("last");
        return last != null && "choosing".equals(last.optString("state")) ? choosing() : null;
    }

    /** Sends and waits for a final answer. */
    static Answer run(Tv tv) {
        PlayHttp.Reply r = tv.post();
        for (int i = 0; i < 2 && r.status == 429; i++) {
            if (!tv.second()) return of(STOPPED, "", "");
            r = tv.post();
        }
        Answer a = read(r.status, r.body);
        if (!a.waiting()) return a;
        int id = a.id, silent = 0;
        tv.waiting(a);
        for (int i = 0; i < MOST_ASKS; i++) {
            if (!tv.second()) return of(STOPPED, "", "");
            PlayHttp.Reply g = tv.get();
            if (g.status < 0) {
                if (++silent >= 5) return notFound();
                continue;
            }
            silent = 0;
            Answer done = poll(g.status, g.body, id);
            if (done != null) return done;
            Answer now = still(g.body);
            if (now != null && a.what != CHOOSING) {
                now.id = id;
                a = now;
                tv.waiting(a);
            }
        }
        return expired();
    }

    /** 1.17 what the TV said to POST /play/stop, the STOP button. */
    static Answer stopped(int status, String body) {
        JSONObject o = json(body);
        if (status == 200) {
            switch (o.optString("state")) {
                case "stopped": return of(ON_TV, "STOPPED ON THE TV", "");
                case "withdrawn": return of(ON_TV, "STOPPED ON THE TV", "NOTHING HAD STARTED YET.");
                case "nothing": return of(NOTHING_THERE, "NOTHING OF YOURS WAS PLAYING", "IT WAS ALREADY CLOSED ON THE TV.");
                case "still": return of(STILL_PLAYING, "THE TV COULD NOT STOP IT", "STOP IT WITH THE TV REMOTE.");
                default: break;
            }
        }
        if (status == 401) return read(401, "");
        if (status == 404 || status == 405) return of(OLD, "NOT STOPPED ON THE TV", "STOPPING THE TV FROM HERE NEEDS VISOR 2.67.");
        if (status < 0) return of(NOT_FOUND, "TV NOT FOUND", "IF THE VIDEO STILL PLAYS, STOP IT WITH THE TV REMOTE.");
        return of(ERROR, "THE TV DID NOT STOP IT", "STOP IT WITH THE TV REMOTE.");
    }

    /** 1.17 what the TV said to DELETE /play, the CANCEL button. */
    static Answer takenBack(int status, String body) {
        String state = json(body).optString("state");
        if (status == 200 && "cancelled".equals(state)) return of(TAKEN_BACK, "CANCELLED", "THE CARD ON THE TV IS CLOSED.");
        if (status == 200 && "none".equals(state)) return of(TAKEN_BACK, "CANCELLED", "NOTHING WAS STARTED.");
        if (status == 401) return read(401, "");
        if (status == 404 || status == 405) return of(OLD, "CANCELLED", "CLOSING THE TV'S CARD NEEDS VISOR 2.67, SO PRESS NOT NOW THERE.");
        if (status < 0) return of(NOT_FOUND, "CANCELLED", "THE TV DID NOT ANSWER. IF IT STILL ASKS, PRESS NOT NOW THERE.");
        return of(ERROR, "CANCELLED", "IF THE TV STILL ASKS, PRESS NOT NOW THERE.");
    }

    /** 1.17 the two requests that take something back. */
    interface Back {
        PlayHttp.Reply delete();
        PlayHttp.Reply stop();
    }

    /**
     * 1.17 CANCEL or STOP was pressed while POST /play was on its way, and has now been answered: the TV is told once more.
     * stop false is CANCEL, and a video that started all the same is stopped.
     */
    static Answer again(Back tv, boolean stop, PlayHttp.Reply posted) {
        if (stop || posted.status == 200) {
            PlayHttp.Reply r = tv.stop();
            return stopped(r.status, r.body);
        }
        PlayHttp.Reply r = tv.delete();
        return takenBack(r.status, r.body);
    }

    /** Null when this is not the answer to GET /play. */
    static Menu menu(int status, String body) {
        if (status != 200) return null;
        JSONObject o = json(body);
        JSONArray list = o.optJSONArray("players");
        if (list == null) return null;
        Menu m = new Menu();
        for (int i = 0; i < list.length() && m.players.size() < 20; i++) {
            JSONObject p = list.optJSONObject(i);
            if (p == null) continue;
            String name = PlayFile.plain(p.optString("name")), pkg = p.optString("package");
            if (!name.isEmpty() && pkg.matches("[A-Za-z0-9_.]{1,200}")) m.players.add(new Player(name.toUpperCase(java.util.Locale.ROOT), pkg));
        }
        m.chosen = o.optString("player", "");
        m.ask = o.optBoolean("ask", false);
        return m;
    }
}
