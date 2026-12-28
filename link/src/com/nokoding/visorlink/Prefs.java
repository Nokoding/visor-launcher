package com.nokoding.visorlink;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** Private SharedPreferences for the pairing details, the toggles and the last result. */
final class Prefs {
    static final String FILE = "visorlink";
    static final String K_HOST = "host";
    static final String K_PORT = "port";
    static final String K_TOKEN = "token";
    static final String K_TV_HOST = "tv_host";
    static final String K_TV_PORT = "tv_port";
    static final String K_TV_NAME = "tv_name";
    static final String K_APPS = "apps";
    static final String K_APPS_SET = "apps_set";
    static final String K_DISCORD_ONLY = "discord_only";
    static final String K_SKIP_SCREEN = "skip_screen";
    static final String K_WIFI_ONLY = "wifi_only";
    static final String K_RESULT = "last_result";
    static final String K_RESULT_AT = "last_result_at";
    /** 1.2 SETTINGS switches. */
    static final String K_LOW_LATENCY = "low_latency";
    static final String K_ANIMATIONS = "animations";
    /** 1.3 */
    static final String K_FORWARD = "forward";
    static final String K_DND = "dnd";
    static final String K_VOICE_REPLY = "voice_reply";
    static final String K_KEEP_ALIVE = "keep_alive";
    static final String K_APP_RULES = "app_rules";
    static final String K_AUTO_CHECK = "auto_check";
    static final String K_CHECK_HOURLY = "auto_check_hourly";
    /** 1.7: off until switched on, and offered once on the home screen. */
    static final String K_PHONE_MUSIC = "phone_music";
    static final String K_MUSIC_OFFERED = "phone_music_offered";
    static final String K_UP_OK = "up_ok";
    static final String K_UP_TRY = "up_try";
    static final String K_UP_VERSION = "up_version";
    static final String K_UP_TOLD = "up_told";
    static final String K_UP_SIZE = "up_size", K_UP_DATE = "up_date", K_UP_NOTES = "up_notes", K_UP_BEHIND = "up_behind";

    private Prefs() {}

    static SharedPreferences of(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static NoteRules.Config config(SharedPreferences sp) {
        NoteRules.Config c = new NoteRules.Config();
        Set<String> s = sp.getStringSet(K_APPS, null);
        c.apps = s == null ? new HashSet<String>() : new HashSet<String>(s); // never edit the stored set in place
        c.discordOnlyDmMention = sp.getBoolean(K_DISCORD_ONLY, true);
        c.skipWhileScreenOn = sp.getBoolean(K_SKIP_SCREEN, true);
        c.onlyOnWifi = sp.getBoolean(K_WIFI_ONLY, true);
        c.forward = forward(sp);
        c.dnd = dnd(sp);
        c.rules = rules(sp);
        return c;
    }

    static AppRules rules(SharedPreferences sp) {
        return AppRules.load(sp.getString(K_APP_RULES, ""));
    }

    static void saveRules(SharedPreferences sp, AppRules r) {
        sp.edit().putString(K_APP_RULES, r.save(System.currentTimeMillis())).apply();
    }

    static boolean forward(SharedPreferences sp) { return sp.getBoolean(K_FORWARD, true); }
    static boolean dnd(SharedPreferences sp) { return sp.getBoolean(K_DND, false); }
    static boolean voiceReply(SharedPreferences sp) { return sp.getBoolean(K_VOICE_REPLY, true); }
    static boolean keepAlive(SharedPreferences sp) { return sp.getBoolean(K_KEEP_ALIVE, true); }
    static boolean autoCheck(SharedPreferences sp) { return sp.getBoolean(K_AUTO_CHECK, true); }
    static boolean phoneMusic(SharedPreferences sp) { return sp.getBoolean(K_PHONE_MUSIC, false); }
    static boolean checkHourly(SharedPreferences sp) { return sp.getBoolean(K_CHECK_HOURLY, false); }

    /** The port typed in the screen's port box. */
    static int port(SharedPreferences sp) {
        return Address.parsePort(sp.getString(K_PORT, ""), Address.DEFAULT_PORT);
    }

    /** The stored token when it is well formed, otherwise null. */
    static String token(SharedPreferences sp) {
        return Token.headerValue(sp.getString(K_TOKEN, ""));
    }

    static String tvHost(SharedPreferences sp) {
        return sp.getString(K_TV_HOST, "");
    }

    static int tvPort(SharedPreferences sp) {
        return sp.getInt(K_TV_PORT, Address.DEFAULT_PORT);
    }

    static String tvName(SharedPreferences sp) {
        return sp.getString(K_TV_NAME, "");
    }

    /** Stores the token and the TV it belongs to after a good pairing. */
    static void savePairing(SharedPreferences sp, String token, String host, int port, String name) {
        sp.edit().putString(K_TOKEN, token).putString(K_TV_HOST, host).putInt(K_TV_PORT, port)
                .putString(K_TV_NAME, name == null ? "" : name).apply();
    }

    /** Forgets the token. The TV address and name stay as a hint for the fields. Returns true when it was stored. */
    static synchronized boolean clearToken(SharedPreferences sp) {
        boolean had = sp.contains(K_TOKEN);
        sp.edit().remove(K_TOKEN).apply();
        return had;
    }

    /**
     * Forgets the token only if it is still the one that got the 401. A newer pairing that finished
     * while the request was in flight stays.
     */
    static synchronized void clearTokenIf(SharedPreferences sp, String used) {
        if (used != null && used.equals(sp.getString(K_TOKEN, null))) sp.edit().remove(K_TOKEN).apply();
    }

    /** 1.2: the TV moved. Stores the new address the search found, the name and the token stay. */
    static synchronized void saveAddress(SharedPreferences sp, String host, int port) {
        sp.edit().putString(K_TV_HOST, host).putInt(K_TV_PORT, port).apply();
    }

    /** CONNECTION, LOW LATENCY. On by default. */
    static boolean lowLatency(SharedPreferences sp) {
        return sp.getBoolean(K_LOW_LATENCY, true);
    }

    /** SETTINGS, REDUCE EFFECTS is the opposite of this. On by default. */
    static boolean animations(SharedPreferences sp) {
        return sp.getBoolean(K_ANIMATIONS, true);
    }

    static void setResult(SharedPreferences sp, String result) {
        sp.edit().putString(K_RESULT, result).putLong(K_RESULT_AT, System.currentTimeMillis()).apply();
    }
}
