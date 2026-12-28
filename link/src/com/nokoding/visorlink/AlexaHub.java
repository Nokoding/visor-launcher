package com.nokoding.visorlink;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/**
 * 1.11: Discord messages to the Echo. The message goes over HTTPS to Voice Monkey, which hands it to Alexa. One thread, only
 * while something waits. The log gets counts and reasons, never a name or a word of a message. NOT tried on a phone.
 */
final class AlexaHub {
    static final String K_ON = "alexa_on", K_TOKEN = "alexa_token_sealed", K_FLOW = "alexa_flow", K_PEOPLE = "alexa_people", K_ONLY_DM = "alexa_only_dm",
            K_SCREEN = "alexa_screen_off", K_WIFI = "alexa_wifi", K_QUIET = "alexa_quiet", K_FROM = "alexa_quiet_from", K_TO = "alexa_quiet_to",
            K_UNTIL = "alexa_until", K_STATUS = "alexa_status";
    private static final AlexaQueue QUEUE = new AlexaQueue();
    private static final Dedupe SEEN = new Dedupe();
    private static final Object LOCK = new Object();
    private static boolean running;

    interface Said {
        void said(AlexaClient.Answer a, String left);
    }

    private AlexaHub() {}

    // ---- the token, sealed with a key of its own

    private static AesGcmBox box() { return new AesGcmBox(new AndroidKeySource("visorlink_alexa_token_v1"), "visorlink.alexa.token.v1"); }

    static boolean hasToken(SharedPreferences sp) { return !sp.getString(K_TOKEN, "").isEmpty(); }

    static boolean saveToken(SharedPreferences sp, String token) {
        try {
            byte[] sealed = box().seal(token.getBytes(StandardCharsets.UTF_8));
            sp.edit().putString(K_TOKEN, Base64.getEncoder().encodeToString(sealed)).remove(K_FLOW).remove(K_UNTIL).apply();
            return true;
        } catch (GeneralSecurityException | RuntimeException e) {
            return false;
        }
    }

    private static String token(SharedPreferences sp) {
        try {
            return AlexaClient.token(new String(box().open(Base64.getDecoder().decode(sp.getString(K_TOKEN, ""))), StandardCharsets.UTF_8));
        } catch (GeneralSecurityException | RuntimeException e) {
            return "";
        }
    }

    static void forget(SharedPreferences sp) {
        QUEUE.clear();
        SharedPreferences.Editor e = sp.edit();
        for (String k : new String[]{K_ON, K_TOKEN, K_FLOW, K_PEOPLE, K_UNTIL, K_STATUS}) e.remove(k);
        e.apply();
        box().destroy();
    }

    // ---- settings

    static AlexaRules.Config config(SharedPreferences sp) {
        AlexaRules.Config c = new AlexaRules.Config();
        c.on = sp.getBoolean(K_ON, false);
        c.ready = hasToken(sp) && !sp.getString(K_FLOW, "").isEmpty();
        c.onlyDm = sp.getBoolean(K_ONLY_DM, true);
        c.screenOff = sp.getBoolean(K_SCREEN, true);
        c.wifiOnly = sp.getBoolean(K_WIFI, true);
        c.quiet = sp.getBoolean(K_QUIET, false);
        c.quietFrom = sp.getInt(K_FROM, c.quietFrom);
        c.quietTo = sp.getInt(K_TO, c.quietTo);
        c.people = AlexaPeople.load(sp.getString(K_PEOPLE, ""));
        return c;
    }

    // ---- from the notification listener

    static void note(Context context, NoteInput n, boolean screenOn, boolean wifi) {
        final Context app = context.getApplicationContext();
        SharedPreferences sp = Prefs.of(app);
        if (!sp.getBoolean(K_ON, false) || !AlexaRules.message(n)) return;
        long wall = System.currentTimeMillis();
        AlexaRules.Config c = config(sp);
        String who = AlexaSpeech.person(n.title);
        if (!SEEN.accept(n.key, n.title, n.text, wall)) return;
        if (c.people.saw(who, wall)) sp.edit().putString(K_PEOPLE, c.people.save()).apply();
        Calendar cal = Calendar.getInstance();
        String d = AlexaRules.decide(n, c, Prefs.dnd(sp), screenOn, wifi, cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE));
        if (!"ok".equals(d)) {
            LinkLog.add(app, "ALEXA: SKIPPED, " + d.toUpperCase(java.util.Locale.ROOT));
            return;
        }
        if (wall < sp.getLong(K_UNTIL, 0)) {
            LinkLog.add(app, "ALEXA: SKIPPED, WAITING FOR VOICE MONKEY");
            return;
        }
        AlexaPeople.Person p = c.people.find(who);
        QUEUE.add(new AlexaSpeech.Item(n.key, who, AlexaSpeech.clean(n.text, AlexaSpeech.ONE_MAX), p == null ? 0 : p.sound, SystemClock.elapsedRealtime()));
        kick(app);
    }

    static void gone(String key) {
        SEEN.forget(key);
        QUEUE.remove(key);
    }

    private static void kick(final Context app) {
        synchronized (LOCK) {
            if (running) return;
            running = true;
        }
        Thread t = new Thread(new Runnable() {
            @Override public void run() { loop(app); }
        }, "visorlink-alexa");
        t.setDaemon(true);
        t.start();
    }

    private static void loop(Context app) {
        PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wake = pm == null ? null : pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "visorlink:alexa");
        if (wake != null) wake.setReferenceCounted(false);
        try {
            while (true) {
                long wait;
                synchronized (LOCK) {
                    wait = QUEUE.dueIn(SystemClock.elapsedRealtime());
                    if (wait < 0) { running = false; return; }
                }
                if (wake != null) wake.acquire(wait + 60_000L);
                if (wait > 0) {
                    Thread.sleep(wait);
                    continue;
                }
                List<AlexaSpeech.Item> batch = QUEUE.take(SystemClock.elapsedRealtime());
                if (!batch.isEmpty()) send(app, batch);
            }
        } catch (InterruptedException | RuntimeException e) {
            synchronized (LOCK) { running = false; }
        } finally {
            if (wake != null && wake.isHeld()) wake.release();
        }
    }

    private static AlexaClient.Answer send(Context app, List<AlexaSpeech.Item> batch) throws InterruptedException {
        SharedPreferences sp = Prefs.of(app);
        String[] said = AlexaSpeech.compose(batch);
        AlexaClient client = new AlexaClient(AlexaClient.BASE, token(sp));
        AlexaClient.Answer a = client.start(sp.getString(K_FLOW, ""), said, System.currentTimeMillis());
        if (a.result == AlexaClient.RETRY) {
            Thread.sleep(8_000);
            a = client.start(sp.getString(K_FLOW, ""), said, System.currentTimeMillis());
        }
        SharedPreferences.Editor e = sp.edit().putString(K_STATUS, a.words);
        if (a.until > 0) e.putLong(K_UNTIL, a.until); else e.remove(K_UNTIL);
        e.apply();
        LinkLog.add(app, "ALEXA: " + a.words + (a.result == AlexaClient.OK ? ", " + batch.size() + (batch.size() == 1 ? " MESSAGE" : " MESSAGES") : ""));
        return a;
    }

    // ---- from the screen

    /** Looks the flow up. With test it then asks a made up question on the Echo, with the given sound. */
    static void check(Context context, final boolean test, final String person, final int sound, final Said done) {
        final Context app = context.getApplicationContext();
        final SharedPreferences sp = Prefs.of(app);
        new Thread(new Runnable() {
            @Override public void run() {
                AlexaClient client = new AlexaClient(AlexaClient.BASE, token(sp));
                AlexaClient.Answer a = client.flow(System.currentTimeMillis());
                if (a.result == AlexaClient.OK) {
                    sp.edit().putString(K_FLOW, a.ref).remove(K_UNTIL).apply();
                    if (test) {
                        try {
                            a = send(app, Collections.singletonList(new AlexaSpeech.Item("test", person, "This is a test from Visor Link. It works", sound, 0)));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                } else if (a.result == AlexaClient.SETUP) {
                    sp.edit().remove(K_FLOW).apply();
                }
                final AlexaClient.Answer out = a;
                final String left = a.result == AlexaClient.OK ? client.left() : "";
                sp.edit().putString(K_STATUS, out.words).apply();
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override public void run() { done.said(out, left); }
                });
            }
        }, "visorlink-alexa-check").start();
    }
}
