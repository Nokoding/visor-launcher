package com.nokoding.deck;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 2.63 PLAY ON TV, the Android side of PtvDesk: POST and GET /play, the players of this TV, the card (PtvActivity) and
 * PLAY TEST. Created by name (PlayDoors, kept by proguard-rules.pro). The public build leaves every Ptv file out. A title
 * or an address is never written anywhere. Not run on a TV.
 */
final class PtvServe implements PlayDoor, PtvDesk.Host {
    static final String PREF_PLAYER = "playPlayer", PREF_TEST = "playTest";
    /** 2.67: the app picked per site, the players that failed PLAY TEST, and what Deck last opened for a phone. */
    static final String PREF_SITE = "playApp", PREF_FAILED = "playFailed", PREF_OPENED = "playOpened";
    private static final long OPENED_MS = 12 * 60 * 60 * 1000L;
    static final String EXTRA_ID = "request", EXTRA_STORE = "store";
    private static final long TEST_WATCH_MS = 20_000, TEST_GONE_MS = 180_000;

    final PtvDesk desk = new PtvDesk(this);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final VmkMark mark = new VmkMark();
    private volatile Context app;
    private volatile PtvClipServer clip;
    private Consumer<String> testSaid;

    PtvServe() {}

    private static long now() { return SystemClock.elapsedRealtime(); }

    private void log(String line) {
        Context c = app;
        if (c != null) LinkLog.get(c).add(LinkLogFmt.K_NOTE, "PLAY ON TV: " + line);
    }

    private SharedPreferences prefs() { return app.getSharedPreferences("deck", Context.MODE_PRIVATE); }

    // ------------------------------------------------------------------ the route

    @Override public boolean takes(String path) { return "/play".equals(path) || "/play/stop".equals(path); }

    @Override public PackRoutes.Reply take(Context c, String method, String path, String body, InetAddress peer, String deviceId,
                                           String deviceName) {
        app = c.getApplicationContext();
        if ("/play/stop".equals(path)) return "POST".equals(method) ? stop(deviceId, body) : PtvDesk.error(405, "wrong method");
        if ("GET".equals(method)) return new PackRoutes.Reply(200, desk.status(deviceId, players("video/mp4"), now()));
        if ("DELETE".equals(method)) return desk.withdraw(deviceId, now());
        if (!"POST".equals(method)) return PtvDesk.error(405, "wrong method");
        long received = now();
        PtvWire.Item item = new PtvWire.Item();
        String bad = PtvWire.read(body, peer, InetAddress::getAllByName, item);
        if (bad != null) return PtvDesk.error(400, bad);
        return desk.submit(deviceId, TvAdbText.name(deviceName), item, received, now());
    }

    // ------------------------------------------------------------------ 2.67 STOP

    /** One stop at a time: it takes a few seconds. */
    private synchronized PackRoutes.Reply stop(String deviceId, String body) {
        try {
            if (new JSONObject(body).getInt("v") != 1) return PtvDesk.error(400, "version");
        } catch (JSONException e) {
            return PtvDesk.error(400, "request");
        }
        PackRoutes.Reply withdrawn = desk.withdraw(deviceId, now());
        String card = withdrawn.json.contains("\"cancelled\"") ? "withdrawn" : "nothing";
        // "package name time device": only the phone that started it stops it
        String[] o = prefs().getString(PREF_OPENED, "").split("\n", 4);
        long age = o.length == 4 ? System.currentTimeMillis() - Long.parseLong(o[2]) : -1;
        if (o.length != 4 || !o[3].equals(deviceId) || age > OPENED_MS || age < -OPENED_MS || o[0].equals(app.getPackageName())
                || PerfRunner.isGame(app, o[0])) {
            return reply(card, "", "");
        }
        PtvStop.Result r = PtvStop.run(o[0], tv());
        log("STOP FOR " + o[1] + ": " + r.state.toUpperCase(Locale.ROOT) + (r.how.isEmpty() ? "" : " (" + r.how.toUpperCase(Locale.ROOT) + ")"));
        if (!r.state.equals(PtvStop.STILL)) prefs().edit().remove(PREF_OPENED).apply();
        if (r.state.equals(PtvStop.NOTHING)) return reply(card, "", "");
        return reply(r.state, r.how, o[1]);
    }

    private static PackRoutes.Reply reply(String state, String how, String player) {
        try {
            JSONObject j = new JSONObject().put("state", state);
            if (!how.isEmpty()) j.put("how", how);
            if (!player.isEmpty()) j.put("player", player);
            return new PackRoutes.Reply(200, j.toString());
        } catch (JSONException e) {
            return PtvDesk.error(500, "open");
        }
    }

    private List<MediaController> sessions(String pkg) {
        MediaSessionManager m = (MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE);
        List<MediaController> out = new ArrayList<>();
        // answers only while Deck's notification listener is on, else SecurityException
        for (MediaController c : m.getActiveSessions(new ComponentName(app, DeckNoteService.class))) {
            if (pkg.equals(c.getPackageName())) out.add(c);
        }
        return out;
    }

    private PtvStop.Tv tv() {
        return new PtvStop.Tv() {
            @Override public int session(String pkg) {
                try {
                    int worst = PtvStop.NONE;
                    for (MediaController c : sessions(pkg)) {
                        PlaybackState s = c.getPlaybackState();
                        int st = s == null ? PlaybackState.STATE_NONE : s.getState();
                        if (DimBusy.anyPlaying(new int[]{st}, 1)) return PtvStop.PLAYING;
                        worst = PtvStop.QUIET;
                    }
                    return worst;
                } catch (RuntimeException off) {
                    return PtvStop.UNKNOWN;
                }
            }

            @Override public void tell(String pkg, boolean stop) {
                try {
                    for (MediaController c : sessions(pkg)) {
                        if (stop) c.getTransportControls().stop();
                        else c.getTransportControls().pause();
                    }
                } catch (RuntimeException gone) {
                    // checked again right after
                }
            }

            @Override public String front() {
                if (HomeActivity.front != null) return app.getPackageName();
                PsService s = PsService.live;
                return s == null ? null : s.frontPackage();
            }

            @Override public boolean home() {
                PsService s = PsService.live;
                return s != null && s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
            }

            @Override public boolean sound() {
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                return am != null && am.isMusicActive();
            }

            @Override public boolean forceStop(String pkg) {
                String command = KillCmd.forceStopShell(pkg);
                return command != null && AdbAutoConnect.paired(app) && AdbAutoConnect.retry(app) && AdbBridges.shell(command).isOk();
            }

            @Override public void sleep(long ms) { SystemClock.sleep(ms); }
        };
    }

    // ------------------------------------------------------------------ the desk's host

    @Override public List<PtvList.App> players(String type) {
        String ext = type.equals(PtvWire.HLS) ? ".m3u8" : type.equals(PtvWire.DASH) ? ".mpd" : type.equals("video/x-matroska") ? ".mkv"
                : type.equals("video/webm") ? ".webm" : ".mp4";
        // only asks who could open such an address, nothing is fetched
        return ask(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("http://192.168.0.2/video" + ext), type));
    }

    private List<PtvList.App> ask(Intent view) { return PtvList.order(answering(view), browsers(), app.getPackageName()); }

    private List<PtvList.Found> answering(Intent view) {
        PackageManager pm = app.getPackageManager();
        List<PtvList.Found> found = new ArrayList<>();
        try {
            for (ResolveInfo r : pm.queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY)) {
                if (r.activityInfo == null) continue;
                found.add(new PtvList.Found(r.activityInfo.packageName, r.activityInfo.name,
                        String.valueOf(r.activityInfo.applicationInfo.loadLabel(pm)),
                        r.activityInfo.exported && r.activityInfo.enabled && r.activityInfo.applicationInfo.enabled));
            }
        } catch (RuntimeException ignored) {
            // what was read stays
        }
        return found;
    }

    private Set<String> browsers() {
        PackageManager pm = app.getPackageManager();
        Set<String> browsers = new HashSet<>();
        try {
            Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.example.com/")).addCategory(Intent.CATEGORY_BROWSABLE);
            for (ResolveInfo r : pm.queryIntentActivities(web, PackageManager.MATCH_ALL)) {
                if (r.activityInfo != null) browsers.add(r.activityInfo.packageName);
            }
        } catch (RuntimeException ignored) {
            // what was read stays
        }
        return browsers;
    }

    @Override public List<PtvList.App> siteApps(PtvWire.Site site) {
        Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(site.url));
        List<PtvList.Found> found = new ArrayList<>();
        // by name first: Android 12 and newer hide a link handler it has not verified from the open question
        for (String pkg : site.packages) found.addAll(answering(new Intent(view).setPackage(pkg)));
        found.addAll(answering(view));
        return PtvList.site(found, browsers(), app.getPackageName(), site.packages, site.names);
    }

    @Override public String chosenSite(String site) { return prefs().getString(PREF_SITE + site, ""); }

    @Override public void chooseSite(String site, String value) { prefs().edit().putString(PREF_SITE + site, value).apply(); }

    @Override public String chosen() { return prefs().getString(PREF_PLAYER, ""); }

    @Override public void choose(String value) { prefs().edit().putString(PREF_PLAYER, value).apply(); }

    @Override public String blocker(String target) {
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        int mode = am == null ? AudioManager.MODE_NORMAL : am.getMode();
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION) return "call";
        if (CastState.NOW.on) return "cast";
        PsService s = PsService.live;
        if (s == null || HomeActivity.front != null) return "";
        String front = s.frontPackage();
        if (front == null || front.equals(app.getPackageName()) || front.equals(target) || PtvList.find(players("video/*"), front) != null) return "";
        boolean game = PerfRunner.isGame(app, front) || s.marked(front)
                || GameProfiles.parse(prefs().getString(ProfileRunner.PREF_PROFILES, "")).get(front) != null;
        return game ? "game" : "";
    }

    @Override public boolean canShow() { return PsService.live != null || HomeActivity.front != null; }

    private Context starter() {
        PsService s = PsService.live;
        if (s != null) return s;
        HomeActivity home = HomeActivity.front;
        return home != null ? home : app;
    }

    /**
     * 2.67: VLC's front door (StartActivity) waits for the storage permission before it loads even a network address, and
     * stays black on a TV where that was never given (read in its source). Its player takes the address itself.
     */
    private boolean vlcPlayer() {
        try {
            return app.getPackageManager().getActivityInfo(new ComponentName(PtvList.VLC, PtvList.VLC_PLAYER), 0).exported;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    @Override public boolean open(PtvDesk.Req r, Object from) {
        boolean vlc = r.item.site == null && PtvList.VLC.equals(r.app.pkg) && vlcPlayer();
        Intent i = new Intent(Intent.ACTION_VIEW).setClassName(r.app.pkg, vlc ? PtvList.VLC_PLAYER : r.app.cls)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (r.item.site != null) i.setData(Uri.parse(r.item.url));
        else {
            i.setDataAndType(Uri.parse(r.item.url), r.type);
            if (vlc) i.putExtra("from_external", true);
            for (Map.Entry<String, Object> e : PtvList.extras(r.app.pkg, r.item.title, r.item.pos).entrySet()) {
                Object v = e.getValue();
                if (v instanceof String) i.putExtra(e.getKey(), (String) v);
                else if (v instanceof Long) i.putExtra(e.getKey(), (long) (Long) v);
                else if (v instanceof Integer) i.putExtra(e.getKey(), (int) (Integer) v);
                else if (v instanceof Boolean) i.putExtra(e.getKey(), (boolean) (Boolean) v);
            }
        }
        wake();
        // the user said yes on the card: the cast ends, so two sounds never mix
        if ("cast".equals(r.why)) main.post(() -> AirControl.event(app, AirControl.EVENT_END, null));
        try {
            (from instanceof Context ? (Context) from : starter()).startActivity(i);
        } catch (RuntimeException refused) {
            // the message of this one holds the address, so only its kind is kept
            log("ANDROID DID NOT OPEN " + r.app.name + " (" + refused.getClass().getSimpleName() + ")");
            return false;
        }
        log("OPENED IN " + r.app.name);
        if (!r.test) {
            mark.say(app, "PLAYING FROM " + r.name);
            prefs().edit().putString(PREF_OPENED, r.app.pkg + "\n" + r.app.name + "\n" + System.currentTimeMillis() + "\n" + r.device).apply();
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private void wake() {
        try {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "deck:play").acquire(3000);
            }
        } catch (RuntimeException ignored) {
            // a sleeping TV stays asleep
        }
    }

    private boolean show(Intent i) {
        try {
            starter().startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            return true;
        } catch (RuntimeException refused) {
            return false;
        }
    }

    @Override public void card(int id) {
        wake();   // a card that starts with the screen off is stopped at once, which would count as leaving it
        main.post(() -> {
            if (!show(new Intent(app, PtvActivity.class).putExtra(EXTRA_ID, id))) desk.unseen(id, now());
        });
        main.postDelayed(() -> desk.unseen(id, now()), PtvDesk.SEEN_MS);
        main.postDelayed(() -> desk.expire(now()), PtvDesk.CARD_MS + 500);
    }

    @Override public void offerStore(int id) {
        log("NO PLAYER ON THIS TV");
        main.post(() -> show(new Intent(app, PtvActivity.class).putExtra(EXTRA_STORE, true).putExtra(EXTRA_ID, id)));
    }

    /** 2.67: the players that did not get the test clip. The chooser says so. */
    boolean failed(String pkg) { return prefs().getStringSet(PREF_FAILED, new HashSet<>()).contains(pkg); }

    private void mark(String pkg, boolean bad) {
        Set<String> set = new HashSet<>(prefs().getStringSet(PREF_FAILED, new HashSet<>()));
        if (bad ? set.add(pkg) : set.remove(pkg)) prefs().edit().putStringSet(PREF_FAILED, set).apply();
    }

    @Override public void ended(PtvDesk.Req r) {
        if (!r.state.equals(PtvDesk.OPENED)) log(r.state.toUpperCase(Locale.ROOT));
        if (!r.test) return;
        if (r.app == null) {
            report(r.error.equals("card") ? "THE CARD DID NOT COME UP" : "NO PLAYER PICKED");
            return;
        }
        final PtvClipServer server = clip;
        final boolean opened = r.state.equals(PtvDesk.OPENED);
        final String name = r.app.name, pkg = r.app.pkg;
        main.postDelayed(() -> {
            if (server != clip || server == null) return;
            mark(pkg, !opened || server.asked() == 0 || server.percent() == 0);
            report(PtvClipServer.line(name, opened, server.asked(), server.percent()));
        }, opened ? TEST_WATCH_MS : 0);
    }

    private void report(String line) {
        main.post(() -> {
            prefs().edit().putString(PREF_TEST, line).apply();
            log("TEST, " + line);
            Consumer<String> said = testSaid;
            if (said != null) said.accept(line);
        });
    }

    // ------------------------------------------------------------------ Setup

    @Override public List<String[]> players(Context c) {
        app = c.getApplicationContext();
        List<String[]> out = new ArrayList<>();
        for (PtvList.App a : players("video/mp4")) out.add(new String[]{a.pkg, a.name});
        return out;
    }

    @Override public String chosen(Context c) {
        app = c.getApplicationContext();
        return chosen();
    }

    @Override public void choose(Context c, String value) {
        app = c.getApplicationContext();
        choose(value);
    }

    @Override public List<String[]> siteApps(Context c, String site) {
        app = c.getApplicationContext();
        List<String[]> out = new ArrayList<>();
        PtvWire.Url u = PtvWire.url(site.equals("TWITCH") ? "https://www.twitch.tv/twitch" : "https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        for (PtvList.App a : siteApps(PtvWire.site(u, 0))) out.add(new String[]{a.pkg, a.name});
        return out;
    }

    @Override public String chosenSite(Context c, String site) {
        app = c.getApplicationContext();
        return chosenSite(site);
    }

    @Override public void chooseSite(Context c, String site, String value) {
        app = c.getApplicationContext();
        chooseSite(site, value);
    }

    @Override public void test(Context c, Consumer<String> said) {
        app = c.getApplicationContext();
        testSaid = said;
        Thread t = new Thread(() -> {
            try {
                PtvWire.Item item = new PtvWire.Item();
                PtvClipServer server = new PtvClipServer(PtvMp4.wrap(asset("castcheck/1080p30.h264"), 1920, 1080, 30, 10));
                main.post(() -> {
                    if (clip != null) clip.close();
                    clip = server;
                    main.postDelayed(server::close, TEST_GONE_MS);
                    item.url = server.url();
                    item.type = "video/mp4";
                    item.title = "VISOR PLAY TEST";
                    if (desk.test(item, now()) == 0) {
                        report("NO PLAYER ON THIS TV");
                        offerStore(desk.testStore(now()));
                    }
                });
            } catch (IOException | RuntimeException e) {
                report("THE TEST COULD NOT START: " + e.getClass().getSimpleName());
            }
        }, "deck-play-make");
        t.setDaemon(true);
        t.start();
    }

    private byte[] asset(String name) throws IOException {
        try (InputStream in = app.getAssets().open(name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        }
    }
}
