package com.nokoding.deck;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * Deck's side of casting (AirPlay and Miracast): reads the settings and starts or stops the two services, which
 * share their own process (":cast") so nothing of them can slow or crash the home screen. They are named by text
 * only, because the public build has neither; there available() is false. The services never read Deck's
 * settings: two processes must not share one SharedPreferences file, so all they need travels in the start
 * intent. Docs: docs/airplay.md and docs/miracast.md.
 */
final class AirControl {
    private AirControl() {
    }

    static final String SERVICE = "com.nokoding.deck.AirPlayService";
    static final String MIRA_SERVICE = "com.nokoding.deck.MiceService";
    static final String BEACON_STARTER = "com.nokoding.deck.MiceBeaconStarter";
    /** 2.46: the receivers of the ":cast" process speak to the main process through this class, named outright. */
    static final String BRIDGE = "com.nokoding.deck.CastBridge";
    static final String X_WHAT = "what", WHAT_CODE = "code", WHAT_CODE_DONE = "done", WHAT_OPEN = "open";
    static final String X_DIGITS = "digits", X_WHO = "who", X_SERIAL = "serial", X_LEFT = "left";
    /** And the main process answers the AirPlay receiver with a start command that carries this. */
    /** 2.46: the picture settings, in every start intent. A change of these alone never restarts a receiver. */
    static final String X_FIT = "fit", X_OVER = "over";
    static final String X_EVENT = "event", EVENT_ASK = "ask";
    /** 2.46: the cast session, told by ":cast" to Deck, and the two things Deck asks of it for the control center. */
    static final String WHAT_CAST = "cast", X_ON = "on", X_MIRA = "mira", X_W = "w", X_H = "h", X_FRONT = "front",
            X_BOTH = "both", EVENT_END = "end", EVENT_PICTURE = "picture";
    /** 2.47: the mirror screen waits (the control center in Deck's window is open), and now it may open. */
    static final String EVENT_HOLD = "hold", EVENT_SHOW = "show";
    /** 2.48: look at the picture for movement (in every start and picture intent), and "it moved". */
    static final String X_LOOK = "look", WHAT_MOTION = "motion";
    /** 2.49: what plays as AirPlay sound, told by ":cast" to Deck for the music screen. */
    static final String WHAT_MUSIC = "music", X_TITLE = "title", X_ARTIST = "artist", X_ALBUM = "album", X_COVER = "cover",
            X_STAMP = "stamp", X_POS = "pos", X_DUR = "dur", X_PLAYING = "playing";
    static final String ACTIVITY = "com.nokoding.deck.MirrorActivity";
    static final String X_NAME = "name", X_CODE = "code", X_HD = "hd", X_SIXTY = "sixty", X_SMOOTH = "smooth", X_H265 = "h265", X_DELAY = "delay",
            X_DEBUG = "debug", X_ID = "id", X_COLORS = "colors", X_REDUCE = "reduce";
    /** 2.52: what the last Miracast session said about itself: the RESOLUTION, a step down line, a sentence, the numbers. */
    static final String LAST_FILE = "cast-last.txt";
    static final String STATUS_FILE = "airplay-status.txt", LOG_FILE = "airplay-log.txt",
            MIRA_STATUS_FILE = "miracast-status.txt", BEACON_FILE = "miracast-beacon.txt";

    static boolean available(Context c) {
        try {
            c.getPackageManager().getServiceInfo(new ComponentName(c, SERVICE), 0);
            return c.checkSelfPermission(android.Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static int mode(SharedPreferences p) {
        return AirConfig.clampMode(p.getInt(AirConfig.P_MODE, AirConfig.OFF));
    }

    static boolean tileOn(SharedPreferences p) {
        return p.getBoolean(AirConfig.P_ON, false);
    }

    static int miraMode(SharedPreferences p) {
        return AirConfig.clampMode(p.getInt(AirConfig.P_MIRA, AirConfig.OFF));
    }

    static String name(SharedPreferences p) {
        return AirConfig.cleanName(p.getString(AirConfig.P_NAME, AirConfig.NAMES[0]));
    }

    static int fit(SharedPreferences p) {
        return AirMath.clampFit(p.getInt(AirConfig.P_FIT, AirMath.FIT));
    }

    /** Overall size, width, height, in percent. */
    static int[] overscan(SharedPreferences p) {
        return new int[] { AirMath.clampOver(p.getInt(AirConfig.P_OVER, AirMath.OVER_NORMAL)),
                AirMath.clampOver(p.getInt(AirConfig.P_OVER_W, AirMath.OVER_NORMAL)),
                AirMath.clampOver(p.getInt(AirConfig.P_OVER_H, AirMath.OVER_NORMAL)) };
    }

    /** 2.45: carries 2.44's name and tile switch over to the shared keys. Safe to call often. */
    static void migrate(SharedPreferences p) {
        java.util.Map<String, Object> m = AirConfig.migration(p.getAll());
        SharedPreferences.Editor e = p.edit();
        for (java.util.Map.Entry<String, Object> x : m.entrySet()) {
            if (x.getValue() instanceof String) e.putString(x.getKey(), (String) x.getValue());
            else if (x.getValue() instanceof Boolean) e.putBoolean(x.getKey(), (Boolean) x.getValue());
        }
        boolean old = false;
        for (String[] r : AirConfig.RENAMED) {
            if (!p.contains(r[0])) continue;
            e.remove(r[0]);
            old = true;
        }
        if (old || !m.isEmpty()) e.apply();
    }

    static void setMode(Context c, SharedPreferences p, int mode) {
        choose(c, p, AirConfig.P_MODE, mode);
    }

    static void setMiraMode(Context c, SharedPreferences p, int mode) {
        choose(c, p, AirConfig.P_MIRA, mode);
    }

    private static void choose(Context c, SharedPreferences p, String key, int mode) {
        // a fresh CONTROL CENTER TOGGLE choice starts with the tile off, unless the other receiver is using it
        SharedPreferences.Editor e = p.edit().putInt(key, AirConfig.clampMode(mode));
        String other = key.equals(AirConfig.P_MODE) ? AirConfig.P_MIRA : AirConfig.P_MODE;
        if (p.getInt(other, AirConfig.OFF) != AirConfig.TOGGLE) e.putBoolean(AirConfig.P_ON, false);
        e.apply();
        sync(c, p);
    }

    static void toggle(Context c, SharedPreferences p) {
        p.edit().putBoolean(AirConfig.P_ON, !tileOn(p)).apply();
        sync(c, p);
    }

    /** 2.46: a word to the ":cast" process, only when it is there: it must not be started just to hear it. */
    static void event(Context c, String what, Intent extras) {
        if (!available(c)) return;
        if (!running(c)) {
            CastState.NOW.take(false, false, "", 0, 0, false, true);   // no process, so no session either
            return;
        }
        try {
            Intent i = extras != null ? extras : new Intent();
            c.startService(i.setClassName(c, SERVICE).putExtra(X_EVENT, what));
        } catch (Throwable ignored) {
            // refused from the background: the values are saved and the next start carries them
        }
    }

    /** 2.48: UNDIM ON MOVEMENT is on and IDLE DIM TIME is not OFF. */
    static boolean look(SharedPreferences p) {
        return LookPlan.castLooks(p.getInt(DimConfig.K_UNDIM, LookPlan.CASTING),
                DimIdle.TIME_MS[DimIdle.clampIndex(p.getInt(DimConfig.K_IDLE_TIME, DimIdle.TIME_DEFAULT))] > 0);
    }

    /** 2.46: PICTURE FIT or OVERSCAN (2.48: or the movement looks) changed: the screen follows without the receivers restarting. */
    static void picture(Context c, SharedPreferences p) {
        event(c, EVENT_PICTURE, new Intent().putExtra(X_FIT, fit(p)).putExtra(X_OVER, overscan(p)).putExtra(X_LOOK, look(p)));
    }

    /** Makes both services match the settings. Safe to call often: an unchanged service carries on. */
    static void sync(Context c, SharedPreferences p) {
        if (!available(c)) return;
        migrate(p);
        sync(c, SERVICE, AirConfig.shouldRun(mode(p), tileOn(p)) ? startIntent(c, p) : null);
        sync(c, MIRA_SERVICE, AirConfig.shouldRun(miraMode(p), tileOn(p)) ? miraIntent(c, p) : null);
    }

    private static void sync(Context c, String service, Intent start) {
        try {
            if (start != null) c.startForegroundService(start);
            else c.stopService(new Intent().setClassName(c, service));
        } catch (Throwable t) {
            // Android can refuse a start from the background; opening Deck tries again
            android.util.Log.w("DeckCast", "service start refused: " + t);
        }
    }

    /** After a boot (booted true) the tile is off again; after a Deck update it stays as it was. */
    static void onStartUp(Context c, boolean booted) {
        SharedPreferences p = c.getSharedPreferences("deck", Context.MODE_PRIVATE);
        migrate(p);
        if (booted && tileOn(p)) p.edit().putBoolean(AirConfig.P_ON, false).apply();
        if (AirConfig.shouldRun(mode(p), tileOn(p)) || AirConfig.shouldRun(miraMode(p), tileOn(p))) sync(c, p);
    }

    private static Intent miraIntent(Context c, SharedPreferences p) {
        String guid = p.getString(AirConfig.P_GUID, null);
        if (!AirConfig.validGuid(guid)) {
            guid = "{" + java.util.UUID.randomUUID().toString().toUpperCase(java.util.Locale.ROOT) + "}";
            p.edit().putString(AirConfig.P_GUID, guid).apply();
        }
        HomeActivity.themeFromPrefs(p);
        Ui.Theme t = Ui.T;
        return new Intent().setClassName(c, MIRA_SERVICE)
                .putExtra(X_FIT, fit(p))
                .putExtra(X_OVER, overscan(p))
                .putExtra(X_LOOK, look(p))
                .putExtra(X_NAME, name(p))
                .putExtra(X_HD, p.getBoolean(AirConfig.P_HD, false))
                .putExtra(X_SIXTY, p.getBoolean(AirConfig.P_HD60, false))
                .putExtra(X_SMOOTH, p.getBoolean(AirConfig.P_SMOOTH, false))
                .putExtra(X_ID, guid)
                .putExtra(X_COLORS, new int[] { t.a, t.b, t.bg0, t.bg1, t.panel, t.text, t.dim })
                .putExtra(X_REDUCE, p.getBoolean("reduce", false));
    }

    private static Intent startIntent(Context c, SharedPreferences p) {
        String id = p.getString(AirConfig.P_ID, null);
        if (!AirConfig.validId(id)) {
            byte[] random = new byte[6];
            new SecureRandom().nextBytes(random);
            id = AirConfig.newId(random);
            p.edit().putString(AirConfig.P_ID, id).apply();
        }
        HomeActivity.themeFromPrefs(p);
        Ui.Theme t = Ui.T;
        return new Intent().setClassName(c, SERVICE)
                .putExtra(X_FIT, fit(p))
                .putExtra(X_OVER, overscan(p))
                .putExtra(X_LOOK, look(p))
                .putExtra(X_NAME, name(p))
                .putExtra(X_SMOOTH, p.getBoolean(AirConfig.P_SMOOTH, false))
                .putExtra(X_CODE, p.getBoolean(AirConfig.P_CODE, false))
                .putExtra(X_HD, p.getBoolean(AirConfig.P_HD, false))
                .putExtra(X_SIXTY, p.getBoolean(AirConfig.P_HD60, false))
                .putExtra(X_H265, p.getBoolean(AirConfig.P_H265, false))
                .putExtra(X_DELAY, p.getInt(AirConfig.P_DELAY, AirConfig.DELAY_DEFAULT_MS))
                .putExtra(X_DEBUG, p.getBoolean(AirConfig.P_DEBUG, false))
                .putExtra(X_ID, id)
                .putExtra(X_COLORS, new int[] { t.a, t.b, t.bg0, t.bg1, t.panel, t.text, t.dim })
                .putExtra(X_REDUCE, p.getBoolean("reduce", false));
    }

    static boolean running(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null || am.getRunningAppProcesses() == null) return false;
        String process = c.getPackageName() + ":cast";
        for (ActivityManager.RunningAppProcessInfo i : am.getRunningAppProcesses()) {
            if (process.equals(i.processName)) return true;
        }
        return false;
    }

    /** What the two receivers last said about themselves, and the TV's address, for the STATUS row. */
    static String status(Context c, SharedPreferences p) {
        boolean up = running(c);
        String air = one(c, up && AirConfig.shouldRun(mode(p), tileOn(p)), STATUS_FILE);
        String mira = one(c, up && AirConfig.shouldRun(miraMode(p), tileOn(p)), MIRA_STATUS_FILE);
        String beacon = "OFF".equals(mira) ? "" : read(new File(c.getFilesDir(), BEACON_FILE), 256).trim();
        String all = AirConfig.statusLine(air, mira, beacon, NoteNet.address(c));
        String down = stepDown(lastCast(c), res(p));
        return down.isEmpty() ? all : all + ". " + down;
    }

    static int res(SharedPreferences p) {
        return AirConfig.res(p.getBoolean(AirConfig.P_HD, false), p.getBoolean(AirConfig.P_HD60, false));
    }

    static void setRes(Context c, SharedPreferences p, int res) {
        p.edit().putBoolean(AirConfig.P_HD, AirConfig.resHd(res)).putBoolean(AirConfig.P_HD60, AirConfig.resSixty(res)).apply();
        sync(c, p);
    }

    /** The lines of LAST_FILE, or an empty string when no cast has run. */
    static String lastCast(Context c) {
        return read(new File(c.getFilesDir(), LAST_FILE), 1024);
    }

    /** The step down line of the last cast, only while RESOLUTION is still what that cast ran with. */
    static String stepDown(String last, int res) {
        String[] l = last.split("\n", -1);
        return l.length > 1 && l[0].equals(String.valueOf(res)) ? l[1] : "";
    }

    /** 2.46: added to STATUS while a receiver is set to run and the PS menu service is off. */
    static String serviceNote(SharedPreferences p, boolean service) {
        if (service || (mode(p) == AirConfig.OFF && miraMode(p) == AirConfig.OFF)) return "";
        return ". PS menu service off: codes show on Visor home only";
    }

    private static String one(Context c, boolean on, String file) {
        if (!on) return "OFF";
        String s = read(new File(c.getFilesDir(), file), 512).trim();
        return s.isEmpty() ? "STARTING" : s;
    }

    /** The newest lines first. */
    static java.util.ArrayList<String> log(Context c, int max) {
        String[] lines = read(new File(c.getFilesDir(), LOG_FILE), 64 * 1024).split("\n");
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        for (int i = lines.length - 1; i >= 0 && out.size() < max; i--) {
            if (!lines[i].isEmpty()) out.add(lines[i]);
        }
        return out;
    }

    static void clearLog(Context c) {
        new File(c.getFilesDir(), LOG_FILE).delete();
    }

    private static String read(File f, int max) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[max];
            int n = 0, r;
            while (n < max && (r = in.read(b, n, max - n)) > 0) n += r;
            return new String(b, 0, n, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
