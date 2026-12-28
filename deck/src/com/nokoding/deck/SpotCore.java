package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * 2.55 SPOTIFY: when to ask Spotify and what the answers mean. Pure Java, the clock, the network and the thread are
 * passed in, so the tests run it against a stand in.
 *
 * Nothing is asked unless the tile is on screen and calls tick(), or a key was pressed. One request runs at a time. A
 * 429 stops everything for as long as Spotify says. This class writes no log at all.
 */
final class SpotCore {
    static final long OPEN_MS = 5000, CLOSED_MS = 20_000, AFTER_KEY_MS = 900, OFFLINE_MS = 10_000, FORBIDDEN_MS = 30_000, STALE_MS = 60_000;
    /** 2.56: between two volume requests, after a volume change before a poll is believed, the old song's second ask. */
    static final long VOLUME_GAP_MS = 340, VOLUME_SETTLE_MS = 1500, AGAIN_MS = 1500;
    static final int SKIPS_MAX = 5;
    static final int PLAYER_MAX = 512 * 1024, COVER_MAX = 600 * 1024, TOKEN_MAX = 16 * 1024;

    // what to tell, see SpotText
    static final int OK = 0, SIGNED_OUT = 1, FORBIDDEN = 2, WAIT = 3, OFFLINE = 4, DOWN = 5, NO_DEVICE = 6, NOT_NOW = 7,
            REFUSED = 8, BAD_CLIENT = 9, BAD_ANSWER = 10;

    interface Clock { long now(); }

    interface Host {
        /** Something a view shows changed. May come on the worker thread. */
        void changed();
        /** 2.56: run this once, about ms from now. For a volume that has to wait its turn. */
        void later(Runnable r, long ms);
        /** Turns a cover's bytes into something drawable, or null. Worker thread, decoded with bounds. */
        Object decode(byte[] picture);
    }

    /** What a view reads. All fields are copies. */
    static final class View {
        boolean signedIn, revoked;
        /** True once Spotify has answered since the tile last came on screen with old data. */
        boolean asked;
        /** Null when nothing plays. */
        SpotModel.Now now;
        long nowAt;
        /** Null while the list is being fetched. */
        List<SpotModel.Device> devices;
        int problem;
        long retryUntil;
        Object cover;
    }

    private final SpotStore store;
    private final SpotWire.Net net;
    private final Executor worker;
    private final Clock clock;
    private final Host host;
    private final String api, accounts;

    private SpotStore.Login login;
    private String access;
    private long accessUntil;
    /** Goes up when the sign in changes, so an answer for the old one is dropped. */
    private int generation;

    private boolean visible, open, busy, revoked, asked;
    private SpotModel.Now now;
    private long nowAt, nextAt, retryUntil;
    private List<SpotModel.Device> devices;
    private boolean wantDevices;
    private static final int C_NONE = 0, C_PLAY = 1, C_PAUSE = 2, C_MOVE = 3;
    private int command;
    private String moveTo;
    /** 2.58: PLAY ON THIS TV asks and moves also while the tile is off screen. */
    private SpotTv.Listed tvList;
    private SpotTv.Moved tvMove;
    private String tvTo;
    private int problem, commandProblem;
    private Object cover;
    private String coverUrl = "", coverTried = "";
    /** 2.56: skips waiting (true is next), and how many are waiting or being sent. */
    private final java.util.ArrayDeque<Boolean> skips = new java.util.ArrayDeque<>();
    private int skipCount;
    private String skipFrom;
    private boolean checkSkip;
    /** The volume not yet sent (-1 none), the one the user set, whose device, and when. */
    private int volWant = -1, volSet = -1;
    private String volDevice = "";
    private boolean volSending, laterSet;
    private long volSentAt = Long.MIN_VALUE / 2, volDoneAt = Long.MIN_VALUE / 2;

    SpotCore(SpotStore store, SpotWire.Net net, Executor worker, Clock clock, Host host) {
        this(store, net, worker, clock, host, SpotWire.API, SpotWire.ACCOUNTS);
    }

    SpotCore(SpotStore store, SpotWire.Net net, Executor worker, Clock clock, Host host, String api, String accounts) {
        this.store = store;
        this.net = net;
        this.worker = worker;
        this.clock = clock;
        this.host = host;
        this.api = api;
        this.accounts = accounts;
        this.login = store.load();
    }

    // ------------------------------------------------------------------ what a view does

    synchronized View view() {
        View v = new View();
        v.signedIn = login != null;
        v.revoked = revoked;
        v.asked = asked;
        v.now = now == null ? null : now.copy();
        v.nowAt = nowAt;
        v.devices = devices;
        v.problem = commandProblem != OK ? commandProblem : problem;
        v.retryUntil = retryUntil;
        if (v.problem == WAIT && clock.now() >= retryUntil) v.problem = OK;
        v.cover = now != null && now.cover.equals(coverUrl) ? cover : null;
        return v;
    }

    /** Where the song is now: it runs on by itself between answers and stops at the end. */
    static long position(View v, long at) {
        if (v.now == null) return 0;
        long p = v.now.posMs + (v.now.playing ? Math.max(0, at - v.nowAt) : 0);
        return v.now.durMs > 0 ? Math.min(p, v.now.durMs) : p;
    }

    /** The tile came on screen (true) or left it (false). Off screen nothing is asked and the cover is let go. */
    void visible(boolean on) {
        synchronized (this) {
            if (visible == on) return;
            visible = on;
            if (on) {
                long t = clock.now();
                if (asked && t - nowAt > STALE_MS) { asked = false; now = null; }
                if (t - nowAt >= AFTER_KEY_MS) nextAt = Math.min(nextAt, t);
            } else {
                open = false;
                wantDevices = false;
                devices = null;
                cover = null;
                coverUrl = "";
                coverTried = "";
                commandProblem = OK;
            }
        }
    }

    void open(boolean on) {
        synchronized (this) {
            if (open == on) return;
            open = on;
            if (on) {
                long t = clock.now();
                if (t - nowAt >= OPEN_MS) nextAt = Math.min(nextAt, t);
                else nextAt = Math.min(nextAt, nowAt + OPEN_MS);
            } else {
                wantDevices = false;
                commandProblem = OK;
            }
        }
    }

    /** Called about twice a second while the tile is on screen. */
    void tick() { pump(); }

    /** OK on PLAY or PAUSE. Nothing playing counts as paused: Spotify resumes where it was, on the active device. */
    void toggle() {
        synchronized (this) {
            if (login == null) return;
            if (now != null && (now.restricted || (now.playing ? now.noPause : now.noResume))) return;
            command = now != null && now.playing ? C_PAUSE : C_PLAY;
            commandProblem = OK;
            if (clock.now() < retryUntil) { command = C_NONE; commandProblem = WAIT; }
        }
        pump();
        host.changed();
    }

    /** 2.56: PREVIOUS or NEXT. Presses are sent one after another, five at most. */
    void skip(boolean next) {
        synchronized (this) {
            if (login == null || !canChange() || (next ? now.noNext : now.noPrev)) return;
            commandProblem = OK;
            if (clock.now() < retryUntil) { commandProblem = WAIT; }
            else if (skipCount < SKIPS_MAX) {
                if (skipCount == 0) skipFrom = now.id.isEmpty() ? now.title : now.id;
                checkSkip = false;
                skips.add(next);
                skipCount++;
            }
        }
        pump();
        host.changed();
    }

    /** 2.56: the volume by a step. Shown at once, sent when its turn comes, the last value always. */
    void volume(int step) {
        synchronized (this) {
            if (login == null || !canChange() || now.volumeFixed || now.volume < 0) return;
            if (clock.now() < retryUntil) { commandProblem = WAIT; }
            else {
                int to = Math.max(0, Math.min(100, now.volume + step));
                if (to == now.volume) return;
                now.volume = to;
                volWant = to;
                volSet = to;
                volDevice = now.deviceId;
                commandProblem = OK;
            }
        }
        pump();
        host.changed();
    }

    /** Lock held: something plays on a device that takes commands. */
    private boolean canChange() {
        return now != null && now.hasDevice && !now.restricted && commandProblem != NO_DEVICE && problem != NO_DEVICE;
    }

    private void dropQueued() {
        skips.clear();
        skipCount = 0;
        checkSkip = false;
        volWant = -1;
        volDoneAt = Long.MIN_VALUE / 2;
    }

    void askDevices() {
        synchronized (this) {
            devices = null;
            if (login == null) return;
            wantDevices = true;
            commandProblem = OK;
            if (clock.now() < retryUntil) { wantDevices = false; commandProblem = WAIT; devices = new ArrayList<>(); }
        }
        pump();
        host.changed();
    }

    /** SWITCH DEVICE: the one thing that moves playback. */
    void moveTo(String deviceId) {
        synchronized (this) {
            if (login == null || deviceId == null || deviceId.isEmpty()) return;
            command = C_MOVE;
            moveTo = deviceId;
            // a volume or a skip still waiting was meant for the old device
            dropQueued();
            commandProblem = OK;
            if (clock.now() < retryUntil) { command = C_NONE; commandProblem = WAIT; }
        }
        pump();
        host.changed();
    }

    /** 2.58: the device list once, for PLAY ON THIS TV. The answer comes through Host.later. */
    void listOnce(SpotTv.Listed l) {
        synchronized (this) {
            if (login == null) host.later(() -> l.got(null, SIGNED_OUT, 0), 0);
            else if (clock.now() < retryUntil) { long u = retryUntil; host.later(() -> l.got(null, WAIT, u), 0); }
            else tvList = l;
        }
        pump();
    }

    /** 2.58: move playback there once, as SWITCH DEVICE does, and say how it went. */
    void moveOnce(String deviceId, SpotTv.Moved m) {
        synchronized (this) {
            if (login == null) host.later(() -> m.done(SIGNED_OUT, 0), 0);
            else if (clock.now() < retryUntil) { long u = retryUntil; host.later(() -> m.done(WAIT, u), 0); }
            else {
                tvTo = deviceId;
                tvMove = m;
                // what still waits was meant for the old device
                dropQueued();
            }
        }
        pump();
    }

    synchronized boolean playing() { return now != null && now.playing; }

    /** Lock held: whatever waits for its turn is told why it will not come. */
    private void flushTv(int why) {
        final SpotTv.Listed l = tvList;
        final SpotTv.Moved m = tvMove;
        final long u = retryUntil;
        tvList = null;
        tvMove = null;
        if (l != null) host.later(() -> l.got(null, why, u), 0);
        if (m != null) host.later(() -> m.done(why, u), 0);
    }

    boolean signIn(String clientId, String refresh) {
        synchronized (this) {
            if (!store.save(clientId, refresh)) return false;
            forget();
            login = new SpotStore.Login(clientId, refresh);
        }
        host.changed();
        return true;
    }

    void signOut() {
        synchronized (this) {
            store.clear();
            forget();
            login = null;
        }
        host.changed();
    }

    synchronized boolean signedIn() { return login != null; }

    private void forget() {
        generation++;
        flushTv(SIGNED_OUT);
        access = null;
        revoked = false;
        asked = false;
        now = null;
        nowAt = 0;
        nextAt = 0;
        devices = null;
        wantDevices = false;
        command = C_NONE;
        problem = OK;
        commandProblem = OK;
        cover = null;
        coverUrl = "";
        coverTried = "";
        dropQueued();
        volSending = false;
    }

    // ------------------------------------------------------------------ one request at a time

    private void pump() {
        final Runnable job;
        synchronized (this) {
            if (busy || login == null) return;
            long t = clock.now();
            if (t < retryUntil) return;
            final int gen = generation;
            if (command != C_NONE) {
                final int c = command;
                final String to = moveTo;
                command = C_NONE;
                job = () -> send(gen, c, to);
            } else if (tvMove != null) {
                final SpotTv.Moved m = tvMove;
                final String to = tvTo;
                tvMove = null;
                job = () -> tvTransfer(gen, to, m);
            } else if (tvList != null) {
                final SpotTv.Listed l = tvList;
                tvList = null;
                job = () -> tvDevices(gen, l);
            } else if (!skips.isEmpty()) {
                final boolean next = skips.poll();
                job = () -> sendSkip(gen, next);
            } else if (volWant >= 0 && t - volSentAt >= VOLUME_GAP_MS) {
                final int v = volWant;
                volWant = -1;
                volSentAt = t;
                volSending = true;
                job = () -> sendVolume(gen, v);
            } else if (volWant >= 0 && !laterSet) {
                // its turn comes in a moment; this also works after the tile has left the screen
                laterSet = true;
                final long wait = volSentAt + VOLUME_GAP_MS - t;
                host.later(() -> { synchronized (SpotCore.this) { laterSet = false; } pump(); }, wait);
                if (!visible) return;
                if (t < nextAt) return;
                job = () -> poll(gen);
            } else if (!visible) {
                return;
            } else if (wantDevices) {
                wantDevices = false;
                job = () -> fetchDevices(gen);
            } else if (now != null && !now.cover.isEmpty() && !now.cover.equals(coverUrl) && !now.cover.equals(coverTried)) {
                final String url = now.cover;
                coverTried = url;
                job = () -> fetchCover(gen, url);
            } else if (t >= nextAt) {
                job = () -> poll(gen);
            } else {
                return;
            }
            busy = true;
        }
        try {
            worker.execute(() -> {
                try {
                    job.run();
                } catch (RuntimeException broken) {
                    synchronized (SpotCore.this) { problem = BAD_ANSWER; nextAt = clock.now() + OFFLINE_MS; }
                } finally {
                    synchronized (SpotCore.this) { busy = false; }
                }
                host.changed();
                pump();
            });
        } catch (RuntimeException refused) {
            synchronized (this) { busy = false; }
        }
    }

    private synchronized boolean current(int gen) { return gen == generation; }

    private void sendSkip(int gen, boolean next) {
        SpotWire.Answer a = authed(gen, "POST", api + "/me/player/" + (next ? "next" : "previous"), new byte[0]);
        synchronized (this) {
            if (gen != generation) return;
            // none left when a device switch or a 429 dropped them
            if (skipCount > 0) skipCount--;
            long t = clock.now();
            if (a == null) { dropQueued(); return; }
            if (a.status >= 200 && a.status < 300) {
                commandProblem = OK;
                if (skipCount == 0) {
                    checkSkip = true;
                    nextAt = t + AFTER_KEY_MS;
                }
            } else {
                dropQueued();
                fail(a, true);
                if (a.status != 429) nextAt = t + AFTER_KEY_MS;
            }
        }
    }

    private void sendVolume(int gen, int percent) {
        SpotWire.Answer a = authed(gen, "PUT", api + "/me/player/volume?volume_percent=" + percent, new byte[0]);
        synchronized (this) {
            if (gen != generation) return;
            volSending = false;
            long t = clock.now();
            if (a != null && a.status >= 200 && a.status < 300) {
                commandProblem = OK;
                volDoneAt = t;
                if (volWant < 0) nextAt = t + VOLUME_SETTLE_MS;
                return;
            }
            // it did not take: the next answer says what the volume really is
            volWant = -1;
            volDoneAt = Long.MIN_VALUE / 2;
            if (a == null) return;
            fail(a, true);
            if (a.status != 429) nextAt = t + AFTER_KEY_MS;
        }
    }

    private void poll(int gen) {
        final long start = clock.now();
        SpotWire.Answer a = authed(gen, "GET", api + "/me/player?additional_types=track,episode", null);
        if (a == null) return;
        synchronized (this) {
            if (gen != generation) return;
            long t = clock.now();
            long wait = open ? OPEN_MS : CLOSED_MS;
            nextAt = t + wait;
            if (a.status == 204) {
                now = null;
                nowAt = t;
                asked = true;
                checkSkip = false;
                problem = OK;
                return;
            }
            if (a.status == 200) {
                SpotModel.Now n = SpotModel.parsePlayer(a.text());
                if (n == null) { problem = BAD_ANSWER; return; }
                // an answer that may be older than the last volume change does not move the number back
                if (volSet >= 0 && n.deviceId.equals(volDevice) && n.volume >= 0
                        && (volWant >= 0 || volSending || start - volDoneAt < VOLUME_SETTLE_MS)) n.volume = volSet;
                else if (volWant >= 0 && !n.deviceId.equals(volDevice)) volWant = -1;
                boolean again = checkSkip && (n.id.isEmpty() ? n.title : n.id).equals(skipFrom);
                checkSkip = false;
                now = n;
                nowAt = t;
                asked = true;
                problem = OK;
                if (commandProblem == NO_DEVICE) commandProblem = OK;
                // the next song shows soon after this one ends
                if (n.playing && n.durMs > 0) nextAt = Math.min(nextAt, t + Math.max(1500, n.durMs - n.posMs + 800));
                // still the old song right after a skip: once more, not in a loop
                if (again) nextAt = Math.min(nextAt, t + AGAIN_MS);
                return;
            }
            fail(a, false);
        }
    }

    private void send(int gen, int what, String to) {
        String url = api + "/me/player" + (what == C_PLAY ? "/play" : what == C_PAUSE ? "/pause" : "");
        byte[] body = new byte[0];
        if (what == C_MOVE) {
            try {
                // no "play" key: what plays keeps playing and what is paused stays paused
                body = new JSONObject().put("device_ids", new JSONArray().put(to)).toString().getBytes(StandardCharsets.UTF_8);
            } catch (JSONException e) {
                return;
            }
        }
        SpotWire.Answer a = authed(gen, "PUT", url, body);
        if (a == null) return;
        synchronized (this) {
            if (gen != generation) return;
            long t = clock.now();
            if (a.status >= 200 && a.status < 300) {
                commandProblem = OK;
                if (now != null && what != C_MOVE) {
                    now.posMs = position(view(), t);
                    nowAt = t;
                    now.playing = what == C_PLAY;
                    // what Spotify disallowed was said about the old state
                    now.noPause = false;
                    now.noResume = false;
                }
                nextAt = t + AFTER_KEY_MS;
            } else {
                fail(a, true);
                if (a.status != 429) nextAt = t + AFTER_KEY_MS;
            }
        }
    }

    private void fetchDevices(int gen) {
        SpotWire.Answer a = authed(gen, "GET", api + "/me/player/devices", null);
        synchronized (this) {
            if (gen != generation) return;
            List<SpotModel.Device> l = a != null && a.status == 200 ? SpotModel.parseDevices(a.text()) : null;
            if (l != null) {
                devices = l;
                commandProblem = OK;
                return;
            }
            devices = new ArrayList<>();
            if (a != null) {
                if (a.status == 200) commandProblem = BAD_ANSWER; else fail(a, true);
            }
        }
    }

    private void tvDevices(int gen, SpotTv.Listed l) {
        SpotWire.Answer a = authed(gen, "GET", api + "/me/player/devices", null);
        synchronized (this) {
            List<SpotModel.Device> list = null;
            int why = OK;
            if (gen != generation) why = SIGNED_OUT;
            else if (a == null) why = problem == OK ? OFFLINE : problem;
            else if (a.status == 200) {
                list = SpotModel.parseDevices(a.text());
                if (list == null) why = BAD_ANSWER; else devices = list;
            } else {
                fail(a, true);
                why = a.status == 429 ? WAIT : commandProblem;
                commandProblem = OK;
            }
            final List<SpotModel.Device> got = list;
            final int w = why;
            final long u = retryUntil;
            host.later(() -> l.got(got, w, u), 0);
        }
    }

    private void tvTransfer(int gen, String to, SpotTv.Moved m) {
        byte[] body;
        try {
            body = new JSONObject().put("device_ids", new JSONArray().put(to)).toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException e) {
            return;
        }
        SpotWire.Answer a = authed(gen, "PUT", api + "/me/player", body);
        synchronized (this) {
            int why = OK;
            if (gen != generation) why = SIGNED_OUT;
            else if (a == null) why = problem == OK ? OFFLINE : problem;
            else if (a.status >= 200 && a.status < 300) {
                commandProblem = OK;
                nextAt = clock.now() + AFTER_KEY_MS;
                if (visible) wantDevices = true;
            } else {
                fail(a, true);
                why = a.status == 429 ? WAIT : commandProblem;
                commandProblem = OK;
            }
            final int w = why;
            final long u = retryUntil;
            host.later(() -> m.done(w, u), 0);
        }
    }

    private void fetchCover(int gen, String url) {
        if (!SpotWire.coverUrl(url)) return;
        SpotWire.Answer a = net.call("GET", url, null, null, null, COVER_MAX);
        Object pic = a.status == 200 && a.body.length > 0 ? host.decode(a.body) : null;
        synchronized (this) {
            if (gen != generation || !visible || pic == null) return;
            cover = pic;
            coverUrl = url;
        }
    }

    /** Call with the lock held. A command's trouble stays until the next key, a poll's until the next good answer. */
    private void fail(SpotWire.Answer a, boolean fromKey) {
        long t = clock.now();
        int p;
        if (a.status == 429) {
            long s = a.retryAfterS > 0 ? a.retryAfterS : 30;
            retryUntil = t + s * 1000;
            problem = WAIT;
            commandProblem = OK;
            command = C_NONE;
            dropQueued();
            flushTv(WAIT);
            return;
        }
        String why = SpotModel.reason(a.text());
        if (a.status == 0) p = OFFLINE;
        else if (a.status == 401) p = REFUSED;
        else if (a.status == 403) p = why.contains("Restriction") ? NOT_NOW : FORBIDDEN;
        else if (a.status == 404 && fromKey) p = NO_DEVICE;
        else if (a.status >= 500) p = DOWN;
        else p = BAD_ANSWER;
        // the newest trouble is the one shown
        if (fromKey) commandProblem = p; else { problem = p; commandProblem = OK; }
        nextAt = t + (p == OFFLINE || p == DOWN ? OFFLINE_MS : p == FORBIDDEN || p == REFUSED ? FORBIDDEN_MS : open ? OPEN_MS : CLOSED_MS);
    }

    /** One API call with a token, renewing it once when Spotify says it is old. Null when there is no token to use. */
    private SpotWire.Answer authed(int gen, String method, String url, byte[] body) {
        for (int attempt = 0; ; attempt++) {
            String token = token(gen);
            if (token == null) return null;
            SpotWire.Answer a = net.call(method, url, token, body != null && body.length > 0 ? "application/json" : null, body, PLAYER_MAX);
            if (a.status != 401 || attempt > 0) return a;
            synchronized (this) { if (token.equals(access)) access = null; }
        }
    }

    /** The access token, renewed when needed. Null when it cannot be had, and the reason is then set. */
    private String token(int gen) {
        final SpotStore.Login l;
        synchronized (this) {
            if (gen != generation || login == null) return null;
            if (access != null && clock.now() < accessUntil) return access;
            l = login;
        }
        String form = "grant_type=refresh_token&refresh_token=" + enc(l.refresh) + "&client_id=" + enc(l.clientId);
        SpotWire.Answer a = net.call("POST", accounts, null, "application/x-www-form-urlencoded", form.getBytes(StandardCharsets.UTF_8), TOKEN_MAX);
        synchronized (this) {
            // signed out or in again while this ran: nothing from the old sign in is kept
            if (gen != generation) return null;
            long t = clock.now();
            if (a.status == 200) {
                try {
                    JSONObject o = new JSONObject(a.text());
                    String at = o.optString("access_token", ""), rt = o.optString("refresh_token", "");
                    if (!at.isEmpty() && at.length() <= 4000 && at.matches("[\\x21-\\x7e]+")) {
                        // a new refresh token is stored before anything else happens
                        if (SpotStore.refreshShaped(rt) && !rt.equals(l.refresh)) {
                            login = new SpotStore.Login(l.clientId, rt);
                            store.save(l.clientId, rt);
                        }
                        access = at;
                        long life = Math.max(120, Math.min(24 * 3600, o.optLong("expires_in", 3600)));
                        accessUntil = t + (life - 60) * 1000;
                        return access;
                    }
                } catch (JSONException ignored) {
                    // falls through to BAD_ANSWER
                }
                problem = BAD_ANSWER;
                nextAt = t + OFFLINE_MS;
                return null;
            }
            String error = "";
            try { error = new JSONObject(a.text()).optString("error", ""); } catch (JSONException ignored) { /* not JSON */ }
            if (a.status == 400 && "invalid_grant".equals(error)) {
                store.clear();
                forget();
                login = null;
                revoked = true;
                return null;
            }
            if ((a.status == 400 || a.status == 401) && "invalid_client".equals(error)) {
                problem = BAD_CLIENT;
                nextAt = t + FORBIDDEN_MS;
                return null;
            }
            fail(a, false);
            return null;
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
