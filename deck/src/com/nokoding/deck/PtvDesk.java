package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;

/**
 * 2.63 PLAY ON TV: what happens with a request. Pure Java, the TV comes in as Host and the clock with every call. One card
 * at a time: the same phone's next request replaces its own, another phone is told busy.
 */
final class PtvDesk {
    static final String ASKING = "asking", CHOOSING = "choosing", OPENED = "opened", CANCELLED = "cancelled", EXPIRED = "expired",
            FAILED = "failed";
    static final String ASK_EVERY = "ask", TEST = "test";
    static final long CARD_MS = 60_000, SEEN_MS = 8_000;
    /** 2.67: a phone that was asking GET /play and stopped is gone after this long, and its card closes. */
    static final long GONE_MS = 15_000;

    interface Host {
        /** The players for this type, known ones first. */
        List<PtvList.App> players(String type);
        /** 2.67: every TV app that opens this site link, the known ones first. Empty when there is none. */
        List<PtvList.App> siteApps(PtvWire.Site site);
        String chosen();
        void choose(String value);
        /** 2.67: the same two for a site's own apps. site is the Site's name. */
        String chosenSite(String site);
        void chooseSite(String site, String pkg);
        /** "game", "call", "cast", or "" when nothing would be in the way. */
        String blocker(String target);
        /** False when Android would silently refuse to open anything from here. */
        boolean canShow();
        /** from is the card when it is up, else null. */
        boolean open(Req r, Object from);
        /** Puts the card up for this request. */
        void card(int id);
        /** Puts the store hint up, under this number (storeUp). */
        void offerStore(int id);
        /** A request ended, for the test line. */
        void ended(Req r);
    }

    static final class Req {
        int id;
        String device = "", name = "", state = "", why = "", error = "";
        PtvWire.Item item;
        PtvList.App app;
        /** What the player is told the type is. */
        String type = "";
        List<PtvList.App> list;
        boolean test, seen;
        long until;
        /** 2.67: when its phone last asked GET /play, 0 when it never did. */
        long polled;
    }

    private final Host host;
    private final HashMap<String, Req> last = new HashMap<>();
    private Req card;
    private int next;
    /** 2.67: the store hint that is up (0 none) and whose it is. */
    private int store;
    private String storeDevice = "";
    private long storePolled, storeUntil;
    /** 2.67: when each phone last took its request back, so a POST it cancelled while the TV still read it does nothing. */
    private final HashMap<String, Long> withdrawn = new HashMap<>();

    PtvDesk(Host host) { this.host = host; }

    private static boolean waiting(Req r) { return r != null && (r.state.equals(ASKING) || r.state.equals(CHOOSING)); }

    private void end(Req r, String state, String error) {
        r.state = state;
        r.error = error;
        if (card == r) card = null;
        host.ended(r);
    }

    synchronized void expire(long now) {
        if (waiting(card) && now >= card.until) end(card, EXPIRED, "");
        if (waiting(card) && card.polled > 0 && now - card.polled >= GONE_MS) end(card, CANCELLED, "");
        if (store != 0 && (now >= storeUntil || (storePolled > 0 && now - storePolled >= GONE_MS))) closeStore();
    }

    private void closeStore() {
        store = 0;
        storeDevice = "";
        storePolled = 0;
    }

    /** True while this store hint should stay up. */
    synchronized boolean storeUp(int id, long now) {
        expire(now);
        return store != 0 && store == id;
    }

    /** NOT NOW or Back on the store hint. */
    synchronized void storeClosed(int id) {
        if (store == id) closeStore();
    }

    /** 2.67 DELETE /play: everything this phone put on the TV's screen goes. Never another phone's, never a video. */
    synchronized PackRoutes.Reply withdraw(String device, long now) {
        expire(now);
        withdrawn.put(device, now);
        if (card != null && card.device.equals(device)) {
            int id = card.id;
            end(card, CANCELLED, "");
            return new PackRoutes.Reply(200, json("state", CANCELLED, "id", id));
        }
        if (store != 0 && storeDevice.equals(device)) {
            closeStore();
            return new PackRoutes.Reply(200, json("state", CANCELLED, "id", 0));
        }
        return new PackRoutes.Reply(200, json("state", "none"));
    }

    /** received is when the request reached the TV: one the phone has taken back since then does nothing. */
    synchronized PackRoutes.Reply submit(String device, String name, PtvWire.Item item, long received, long now) {
        Long gone = withdrawn.get(device);
        if (gone != null && gone >= received) return error(409, CANCELLED);
        return submit(device, name, item, now);
    }

    synchronized PackRoutes.Reply submit(String device, String name, PtvWire.Item item, long now) {
        expire(now);
        if (card != null && !card.device.equals(device)) return error(503, "busy");
        if (!host.canShow()) return error(503, "overlay");
        // a newer request from the same phone takes its old card and hint away
        if (card != null) end(card, CANCELLED, "");
        if (storeDevice.equals(device)) closeStore();
        Req r = new Req();
        r.device = device;
        r.name = name;
        r.item = item;
        if (item.site != null) {
            r.list = host.siteApps(item.site);
            if (r.list.isEmpty()) return new PackRoutes.Reply(404, json("error", "noapp", "hint", title(item.site.name)));
            r.app = r.list.size() == 1 ? r.list.get(0) : PtvList.find(r.list, host.chosenSite(item.site.name));
        } else {
            r.type = item.type;
            r.list = host.players(r.type);
            PtvList.App asked = item.player.isEmpty() ? null : PtvList.find(r.list, item.player);
            // a player that does not name this type still plays it when it is told video/*
            String kept = asked != null || !item.player.isEmpty() ? item.player : host.chosen();
            if (r.list.isEmpty() || (PtvList.find(r.list, kept) == null && !kept.isEmpty() && !kept.equals(ASK_EVERY))) {
                List<PtvList.App> any = host.players("video/*");
                if (r.list.isEmpty() || PtvList.find(any, kept) != null) {
                    r.type = "video/*";
                    r.list = any;
                }
            }
            if (r.list.isEmpty()) {
                store = ++next;
                storeDevice = device;
                storeUntil = now + CARD_MS;
                storePolled = 0;
                host.offerStore(store);
                return new PackRoutes.Reply(404, json("error", "noplayer", "hint", "VLC"));
            }
            if (!item.player.isEmpty()) {
                if (PtvList.find(r.list, item.player) == null) return error(400, "player");
                if (!ASK_EVERY.equals(host.chosen())) host.choose(item.player);
            }
        }
        r.id = ++next;
        last.put(device, r);
        r.why = host.blocker(r.app != null ? r.app.pkg : "");
        if (!r.why.isEmpty()) {
            up(r, ASKING, now);
            return new PackRoutes.Reply(409, json("state", ASKING, "id", r.id, "why", r.why));
        }
        if (go(r, null, now)) return opened(r);
        if (waiting(r)) return new PackRoutes.Reply(202, json("state", CHOOSING, "id", r.id));
        return error(500, "open");
    }

    private void up(Req r, String state, long now) {
        r.state = state;
        r.until = now + CARD_MS;
        r.seen = false;
        card = r;
        host.card(r.id);
    }

    /** Opens it, or asks which player. True when it opened. */
    private boolean go(Req r, Object from, long now) {
        if (r.app == null && r.item.site == null) {
            String kept = r.item.player.isEmpty() ? host.chosen() : r.item.player;
            r.app = PtvList.find(r.list, kept);
        }
        if (r.app == null) {
            if (from == null) up(r, CHOOSING, now);
            else {
                // the card that asked goes straight on to the list
                r.state = CHOOSING;
                r.until = now + CARD_MS;
                card = r;
            }
            return false;
        }
        return start(r, from);
    }

    private boolean start(Req r, Object from) {
        boolean ok = host.open(r, from);
        end(r, ok ? OPENED : FAILED, ok ? "" : "open");
        return ok;
    }

    /** The request this card is for, or null when it no longer asks. */
    synchronized Req card(int id, long now) {
        expire(now);
        return card != null && card.id == id ? card : null;
    }

    synchronized void seen(int id) {
        if (card != null && card.id == id) card.seen = true;
    }

    /** A card that never came up (Android refused it). */
    synchronized void unseen(int id, long now) {
        if (card != null && card.id == id && !card.seen) end(card, FAILED, "card");
        expire(now);
    }

    /** PLAY IT on the card. True when the card stays up, to ask which player. */
    synchronized boolean agree(int id, Object from, long now) {
        Req r = card(id, now);
        if (r == null || !r.state.equals(ASKING)) return false;
        go(r, from, now);
        return waiting(r);
    }

    synchronized void pick(int id, String pkg, Object from, long now) {
        Req r = card(id, now);
        if (r == null || !r.state.equals(CHOOSING)) return;
        PtvList.App a = PtvList.find(r.list, pkg);
        if (a == null) return;
        if (r.item.site != null) {
            if (!ASK_EVERY.equals(host.chosenSite(r.item.site.name))) host.chooseSite(r.item.site.name, a.pkg);
        } else if (!r.test && !ASK_EVERY.equals(host.chosen())) host.choose(a.pkg);
        r.app = a;
        start(r, from);
    }

    synchronized void cancel(int id, long now) {
        Req r = card(id, now);
        if (r != null) end(r, CANCELLED, "");
    }

    /** PLAY TEST: always asks which player and remembers nothing. Returns the request id, or 0 when there is no player. */
    synchronized int test(PtvWire.Item item, long now) {
        expire(now);
        List<PtvList.App> list = host.players(item.type);
        if (list.isEmpty()) return 0;
        if (card != null) end(card, CANCELLED, "");
        Req r = new Req();
        r.id = ++next;
        r.device = TEST;
        r.item = item;
        r.type = item.type;
        r.list = list;
        r.test = true;
        up(r, CHOOSING, now);
        return r.id;
    }

    /** The store hint of PLAY TEST: no phone owns it. */
    synchronized int testStore(long now) {
        store = ++next;
        storeDevice = TEST;
        storeUntil = now + CARD_MS;
        storePolled = 0;
        return store;
    }

    /** GET /play for one phone. */
    synchronized String status(String device, List<PtvList.App> players, long now) {
        expire(now);
        String chosen = host.chosen();
        // this phone is still there
        if (card != null && card.device.equals(device)) card.polled = now;
        if (store != 0 && storeDevice.equals(device)) storePolled = now;
        try {
            JSONArray a = new JSONArray();
            for (PtvList.App p : players) a.put(new JSONObject().put("name", p.name).put("package", p.pkg));
            JSONObject o = new JSONObject().put("v", 1).put("players", a)
                    .put("player", PtvList.find(players, chosen) != null ? chosen : "").put("ask", ASK_EVERY.equals(chosen))
                    .put("can", new JSONArray().put("cancel").put("stop"));
            Req r = last.get(device);
            if (r != null) {
                JSONObject l = new JSONObject().put("id", r.id).put("state", r.state);
                if (r.state.equals(OPENED)) l.put("player", r.app.name).put("package", r.app.pkg);
                if (!r.error.isEmpty()) l.put("error", r.error);
                o.put("last", l);
            }
            return o.toString();
        } catch (JSONException e) {
            return "{\"v\":1}";
        }
    }

    private static PackRoutes.Reply opened(Req r) {
        return new PackRoutes.Reply(200, json("state", OPENED, "id", r.id, "player", r.app.name, "package", r.app.pkg));
    }

    static PackRoutes.Reply error(int status, String word) { return new PackRoutes.Reply(status, json("error", word)); }

    private static String title(String s) { return s.equals("YOUTUBE") ? "YouTube" : s.equals("TWITCH") ? "Twitch" : s; }

    private static String json(Object... kv) {
        try {
            JSONObject o = new JSONObject();
            for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
            return o.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }
}
