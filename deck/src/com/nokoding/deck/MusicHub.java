package com.nokoding.deck;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 2.49 music screen: what is playing, for Deck's main process. Two sources: the media sessions (read with Deck's
 * notification listener as the caller, like DimMedia) and the AirPlay audio the ":cast" process reports. No web
 * calls and no accounts. Main thread only. Titles are shown on screen and never written to any log.
 *
 * Covers are only held while a screen listens.
 */
final class MusicHub {
    /** What the screen shows. A new one is made when anything in it changes. */
    static final class Now {
        String id, title = "", artist = "", album = "", app = "";
        Bitmap cover, icon;
        /** Changes with the picture, 0 for none. */
        int coverStamp;
        long durMs, posMs, posAt;
        float speed = 1f;
        boolean playing, airplay, demo;
        /** 2.54: it plays on a paired phone, app is the phone's name. */
        boolean phone;

        long position(long now) {
            long p = posMs + (playing && posAt > 0 ? (long) ((now - posAt) * speed) : 0);
            return Math.max(0, durMs > 0 ? Math.min(durMs, p) : p);
        }

        /** The song, without its cover or its progress. */
        String song() { return id + '\n' + title + '\n' + artist + '\n' + album; }

        private String sign() { return song() + '\n' + playing + ' ' + coverStamp + ' ' + durMs + ' ' + posMs + ' ' + posAt; }
    }

    @android.annotation.SuppressLint("StaticFieldLeak")   // holds the application context only
    private static MusicHub one;
    /** A music screen is up (the screensaver's or the one over another app): idle dim leaves the picture alone. */
    static volatile boolean screenUp;

    static MusicHub get(Context c) {
        if (one == null) one = new MusicHub(c.getApplicationContext());
        return one;
    }

    /** False in the public build, which has no notification listener: no music screen and no rows for it. */
    static boolean available(Context c) {
        try {
            c.getPackageManager().getServiceInfo(new ComponentName(c, DeckNoteService.class), 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static final String AIR = "airplay", PHONE = "phone";

    /** 2.54: where the keys of the music screen go while a phone is shown (PhoneMusicServe). */
    interface PhoneKeys {
        boolean press(int act);
    }

    private final Context app;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final MusicPick pick = new MusicPick();
    private final ArrayList<Runnable> listeners = new ArrayList<>();
    private final Map<MediaSession.Token, Watch> watches = new HashMap<>();
    private final Map<String, Watch> byId = new HashMap<>();
    private final Map<String, String[]> apps = new HashMap<>();
    private final Map<String, Integer> cats = new HashMap<>();
    private final Map<String, Bitmap> icons = new HashMap<>();
    private Now shown;
    private String sign = "";
    private boolean listenerOk, subscribed, videoPlaying;
    // AirPlay
    private Now air;
    private long airCheck;
    // 2.54 the phone. One cover: its bytes, and the picture only while the phone is shown.
    private Now phone;
    private byte[] phoneArt;
    private int phoneStamp;
    private Bitmap phoneCover;
    private PhoneKeys phoneKeys;

    private MusicHub(Context c) { app = c; }

    private final class Watch extends MediaController.Callback {
        final MediaController mc;
        final String pkg;
        String title = "", artist = "", album = "";
        long durMs;
        Bitmap cover;
        int stamp;
        boolean dirty = true, seen;
        PlaybackState state;

        Watch(MediaController mc) {
            this.mc = mc;
            pkg = String.valueOf(mc.getPackageName());
        }

        @Override public void onPlaybackStateChanged(PlaybackState s) { refresh(); }
        @Override public void onMetadataChanged(MediaMetadata m) { dirty = true; refresh(); }
        @Override public void onSessionDestroyed() { refresh(); }
    }

    // ------------------------------------------------------------------ listeners

    void add(Runnable r) {
        if (listeners.contains(r)) return;
        listeners.add(r);
        for (Watch w : watches.values()) w.dirty = true;
        sign = "";
        h.removeCallbacks(poll);
        h.post(poll);
    }

    void remove(Runnable r) {
        if (!listeners.remove(r) || !listeners.isEmpty()) return;
        h.removeCallbacks(poll);
        for (Watch w : watches.values()) { w.cover = null; w.stamp = 0; w.dirty = true; }
        if (air != null) air.cover = airCover = null;
        airWanted = air != null;
        phoneCover = null;
        icons.clear();
        shown = null;
        sign = "";
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (listeners.isEmpty()) return;
            refresh();
            h.postDelayed(this, 1000);
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener changed = l -> refresh();

    /** Watches the sessions from now on, so what was paused when is known. Safe to call again. */
    void start() {
        refresh();
    }

    // ------------------------------------------------------------------ reading

    private int category(String pkg) {
        Integer v = cats.get(pkg);
        if (v != null) return v;
        int cat = -1;
        try { cat = app.getPackageManager().getApplicationInfo(pkg, 0).category; } catch (Throwable ignored) {}
        cats.put(pkg, cat);
        return cat;
    }

    boolean videoApp(String pkg) { return pkg != null && MusicPick.videoApp(pkg, category(pkg)); }

    /** Reads the sessions again and tells the listeners when something changed. */
    void refresh() {
        long now = SystemClock.uptimeMillis();
        List<MediaController> l = null;
        try {
            MediaSessionManager m = (MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (m != null) {
                ComponentName me = new ComponentName(app, DeckNoteService.class);
                l = m.getActiveSessions(me);
                if (!subscribed) {
                    m.addOnActiveSessionsChangedListener(changed, me, h);
                    subscribed = true;
                }
            }
        } catch (Throwable t) {
            l = null;   // SecurityException while the listener is not enabled
        }
        listenerOk = l != null;
        boolean video = false;
        ArrayList<MediaSession.Token> here = new ArrayList<>();
        Map<String, Watch> best = new HashMap<>();
        Map<String, Boolean> playingNow = new HashMap<>();
        if (l != null) {
            for (MediaController mc : l) {
                if (mc == null) continue;
                try {
                    MediaSession.Token tk = mc.getSessionToken();
                    Watch w = watches.get(tk);
                    if (w == null) {
                        w = new Watch(mc);
                        watches.put(tk, w);
                        mc.registerCallback(w, h);
                    }
                    here.add(tk);
                    w.state = w.mc.getPlaybackState();
                    boolean playing = w.state != null && MusicPick.playingState(w.state.getState());
                    MediaController.PlaybackInfo pi = w.mc.getPlaybackInfo();
                    AudioAttributes aa = pi == null ? null : pi.getAudioAttributes();
                    if (!MusicPick.isMusic(w.pkg, category(w.pkg), aa == null ? 0 : aa.getContentType())) {
                        if (playing) video = true;
                        continue;
                    }
                    // a session that has never played or paused anything is not a source
                    if (w.state == null || w.state.getState() == PlaybackState.STATE_NONE) continue;
                    if (!best.containsKey(w.pkg) || playing && !playingNow.get(w.pkg)) {
                        best.put(w.pkg, w);
                        playingNow.put(w.pkg, playing);
                    }
                } catch (Throwable ignored) {
                    // a session that died while it was read
                }
            }
        }
        videoPlaying = video;
        for (java.util.Iterator<Map.Entry<MediaSession.Token, Watch>> it = watches.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<MediaSession.Token, Watch> e = it.next();
            if (here.contains(e.getKey())) continue;
            try { e.getValue().mc.unregisterCallback(e.getValue()); } catch (Throwable ignored) {}
            it.remove();
        }
        for (String id : new ArrayList<>(byId.keySet())) if (!best.containsKey(id)) pick.gone(id, now);
        for (Map.Entry<String, Watch> e : best.entrySet()) {
            Watch w = e.getValue();
            Watch before = byId.get(e.getKey());
            if (w.dirty && !listeners.isEmpty() || !w.seen) readMeta(w);
            // a new session of the same app that has not said its song yet keeps the old words
            if (w.title.isEmpty() && before != null && before != w && !playingNow.get(e.getKey())) { w.title = before.title; w.artist = before.artist; w.album = before.album; }
            byId.put(e.getKey(), w);
            long since = w.state.getLastPositionUpdateTime();   // elapsedRealtime; turned into uptime
            long ago = since > 0 ? SystemClock.elapsedRealtime() - since : -1;
            pick.update(e.getKey(), MusicPick.SRC_SESSION, playingNow.get(e.getKey()), now, ago >= 0 && ago < now ? now - ago : 0);
        }
        if (air != null && now - airCheck > 10000) {
            airCheck = now;
            if (!AirControl.running(app)) airGone(now);
        }
        pick.prune(now);
        for (String id : new ArrayList<>(byId.keySet())) if (pick.get(id) == null) byId.remove(id);
        publish(now);
    }

    private void readMeta(Watch w) {
        w.seen = true;
        w.dirty = false;
        try {
            MediaMetadata m = w.mc.getMetadata();
            if (m == null) return;
            w.title = first(m, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            w.artist = first(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
            w.album = first(m, MediaMetadata.METADATA_KEY_ALBUM);
            w.durMs = Math.max(0, m.getLong(MediaMetadata.METADATA_KEY_DURATION));
            if (listeners.isEmpty()) { w.dirty = true; return; }
            Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            int stamp = stamp(b);
            if (stamp != w.stamp) {
                w.stamp = stamp;
                w.cover = stamp == 0 ? null : fit(b, 512);
                if (w.cover == null) w.stamp = 0;
            }
        } catch (Throwable ignored) {}
    }

    private static String first(MediaMetadata m, String... keys) {
        for (String k : keys) {
            CharSequence s = m.getText(k);
            if (s != null && s.length() > 0) return s.length() > 200 ? s.subSequence(0, 200).toString() : s.toString();
        }
        return "";
    }

    /** A few pixels stand for the picture, so the same cover sent again does not count as new. */
    private static int stamp(Bitmap b) {
        if (b == null || b.isRecycled() || b.getWidth() < 2 || b.getHeight() < 2) return 0;
        try {
            int s = b.getWidth() * 31 + b.getHeight();
            for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) s = s * 31 + b.getPixel((2 * x + 1) * b.getWidth() / 16, (2 * y + 1) * b.getHeight() / 16);
            return s == 0 ? 1 : s;
        } catch (Throwable t) {
            return 0;   // a hardware bitmap cannot be read here
        }
    }

    private static Bitmap fit(Bitmap b, int max) {
        int big = Math.max(b.getWidth(), b.getHeight());
        if (b.getConfig() == Bitmap.Config.HARDWARE) b = b.copy(Bitmap.Config.ARGB_8888, false);
        if (big <= max) return b;
        return Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() * max / big), Math.max(1, b.getHeight() * max / big), true);
    }

    private void publish(long now) {
        if (listeners.isEmpty()) return;
        Now n = build(now);
        String s = n == null ? "" : n.sign();
        if (s.equals(sign)) return;
        sign = s;
        shown = n;
        for (Runnable r : new ArrayList<>(listeners)) r.run();
    }

    /** The source that is shown. Music on a phone steps back while anything is cast to the TV. */
    private MusicPick.Entry picked(long now) {
        MusicPick.Entry a = pick.get(AIR);
        return pick.pick(now, CastState.NOW.on || a != null && a.present);
    }

    private Now build(long now) {
        MusicPick.Entry e = picked(now);
        if (e == null || e.kind != MusicPick.SRC_PHONE) phoneCover = null;
        if (e == null) return null;
        if (e.kind == MusicPick.SRC_PHONE) {
            if (phone == null) return null;
            if (phoneCover == null && phoneArt != null) phoneCover = decode(phoneArt);
            Now n = copy(phone);
            n.playing = e.playing;
            n.cover = phoneCover;
            n.coverStamp = phoneCover == null ? 0 : phoneStamp;
            return n;
        }
        if (e.kind == MusicPick.SRC_AIRPLAY) {
            if (air == null) return null;
            Now n = copy(air);
            n.playing = e.playing;
            return n;
        }
        Watch w = byId.get(e.id);
        if (w == null) return null;
        Now n = new Now();
        n.id = e.id;
        n.app = appName(w.pkg);
        n.icon = icon(w.pkg);
        n.title = w.title.isEmpty() ? n.app : w.title;
        n.artist = w.artist;
        n.album = w.album;
        n.cover = w.cover;
        n.coverStamp = w.stamp;
        n.durMs = w.durMs;
        n.playing = e.playing;
        PlaybackState st = w.state;
        if (st != null) {
            n.posMs = Math.max(0, st.getPosition());
            // the state's time is in elapsedRealtime; the screen counts in uptime
            long at = st.getLastPositionUpdateTime();
            n.posAt = at > 0 ? Math.max(1, now - (SystemClock.elapsedRealtime() - at)) : 0;
            n.speed = st.getPlaybackSpeed() > 0 ? st.getPlaybackSpeed() : 1f;
        }
        return n;
    }

    private static Now copy(Now a) {
        Now n = new Now();
        n.id = a.id; n.title = a.title; n.artist = a.artist; n.album = a.album; n.app = a.app; n.cover = a.cover; n.icon = a.icon;
        n.coverStamp = a.coverStamp; n.durMs = a.durMs; n.posMs = a.posMs; n.posAt = a.posAt; n.speed = a.speed; n.playing = a.playing; n.airplay = a.airplay; n.phone = a.phone;
        return n;
    }

    private String appName(String pkg) {
        String[] v = apps.get(pkg);
        if (v != null) return v[0];
        String name = pkg;
        try {
            PackageManager pm = app.getPackageManager();
            name = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Throwable ignored) {}
        apps.put(pkg, new String[]{name});
        return name;
    }

    /** The app's own icon, shown small. */
    private Bitmap icon(String pkg) {
        Bitmap b = icons.get(pkg);
        if (b != null) return b;
        try {
            Drawable d = app.getPackageManager().getApplicationIcon(pkg);
            b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, 64, 64);
            d.draw(new Canvas(b));
            icons.put(pkg, b);
        } catch (Throwable t) {
            return null;
        }
        return b;
    }

    // ------------------------------------------------------------------ what others ask

    /** What the screen shows: null when nothing plays and nothing was paused in the last 5 minutes. */
    Now now() {
        if (shown == null) shown = build(SystemClock.uptimeMillis());
        return shown;
    }

    boolean playing() {
        MusicPick.Entry e = picked(SystemClock.uptimeMillis());
        return e != null && e.playing;
    }

    boolean have() { return picked(SystemClock.uptimeMillis()) != null; }

    /** A session that is not music plays (a video). */
    boolean videoPlaying() { return videoPlaying; }

    /** The app behind the shown source, or null (AirPlay, or nothing). */
    String source() {
        MusicPick.Entry e = picked(SystemClock.uptimeMillis());
        return e == null || e.kind != MusicPick.SRC_SESSION ? null : e.id;
    }

    boolean airPlaying() {
        MusicPick.Entry e = pick.get(AIR);
        return air != null && e != null && e.present;
    }

    /** The MUSIC SOURCE row. No song names. */
    String status() {
        refresh();
        MusicPick.Entry e = picked(SystemClock.uptimeMillis());
        String off = listenerOk ? "" : "THE NOTIFICATION LISTENER IS OFF, SO ONLY AIRPLAY CAN BE HEARD";
        if (e == null) return listenerOk ? "NOTHING PLAYING" : off;
        String who = e.kind == MusicPick.SRC_AIRPLAY ? "AIRPLAY"
                : e.kind == MusicPick.SRC_PHONE ? "PHONE " + (phone == null ? "" : phone.app.toUpperCase(java.util.Locale.ROOT))
                : appName(e.id).toUpperCase(java.util.Locale.ROOT);
        return who + (e.playing ? ", PLAYING" : ", PAUSED") + (listenerOk ? "" : ". " + off);
    }

    // ------------------------------------------------------------------ the keys

    /** MusicGate.ACT_TOGGLE, PREV, NEXT, VOL_UP or VOL_DOWN. @return false when nothing could take it. */
    boolean act(int a) {
        try {
            MusicPick.Entry shownNow = picked(SystemClock.uptimeMillis());
            // 2.54: the phone's song takes every key, its volume too. Nothing on the TV changes.
            if (shownNow != null && shownNow.kind == MusicPick.SRC_PHONE) return phoneKeys != null && phoneKeys.press(a);
            if (a == MusicGate.ACT_VOL_UP || a == MusicGate.ACT_VOL_DOWN) {
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, a == MusicGate.ACT_VOL_UP ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                return true;
            }
            // only these three reach the player: a volume key that the system handles must not pause it
            if (a != MusicGate.ACT_TOGGLE && a != MusicGate.ACT_PREV && a != MusicGate.ACT_NEXT) return false;
            String id = source();
            Watch w = id == null ? null : byId.get(id);
            if (w == null) return false;
            MediaController.TransportControls t = w.mc.getTransportControls();
            if (a == MusicGate.ACT_PREV) t.skipToPrevious();
            else if (a == MusicGate.ACT_NEXT) t.skipToNext();
            else if (w.state != null && MusicPick.playingState(w.state.getState())) t.pause();
            else t.play();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static void toggleMute(Context c) {
        try {
            ((AudioManager) c.getSystemService(Context.AUDIO_SERVICE)).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
        } catch (Throwable ignored) {}
    }

    /** True while the phone is what the music screen shows. */
    boolean phoneShown() {
        MusicPick.Entry e = picked(SystemClock.uptimeMillis());
        return e != null && e.kind == MusicPick.SRC_PHONE;
    }

    // ------------------------------------------------------------------ the phone (from PhoneMusicServe, main thread)

    void phoneKeys(PhoneKeys k) { phoneKeys = k; }

    /** The phone Deck would show. art is its cover file, stamp 0 for none. */
    void phone(Now n, byte[] art, int stamp) {
        long now = SystemClock.uptimeMillis();
        phone = n;
        if (stamp != phoneStamp) phoneCover = null;
        phoneStamp = stamp;
        phoneArt = art;
        pick.update(PHONE, MusicPick.SRC_PHONE, n.playing, now, now);
        publish(now);
    }

    /** PHONE MUSIC was switched off, or no phone is left: it leaves at once. */
    void phoneOff() {
        pick.drop(PHONE);
        phone = null;
        phoneArt = null;
        phoneCover = null;
        phoneStamp = 0;
        publish(SystemClock.uptimeMillis());
    }

    private static Bitmap decode(byte[] b) {
        try {
            Bitmap m = BitmapFactory.decodeByteArray(b, 0, b.length);
            return m == null ? null : fit(m, 512);
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------ AirPlay (from CastBridge)

    private Bitmap airCover;
    /** The cover was dropped while nothing listened: ask ":cast" for it again. */
    private boolean airWanted;

    /**
     * What the ":cast" process says about AirPlay sound. image is null when the cover did not change, empty when
     * there is none.
     */
    void airplay(boolean on, String who, String title, String artist, String album, byte[] image, int stamp, long posMs, long durMs, boolean playing) {
        long now = SystemClock.uptimeMillis();
        if (!on) {
            airGone(now);
        } else {
            if (air == null) air = new Now();
            air.id = AIR;
            air.airplay = true;
            air.app = who == null || who.isEmpty() ? "AirPlay" : "AirPlay from " + who;
            air.title = title == null || title.isEmpty() ? "Playing" : title;
            air.artist = artist == null ? "" : artist;
            air.album = album == null ? "" : album;
            if (image != null) {
                airCover = image.length == 0 ? null : BitmapFactory.decodeByteArray(image, 0, image.length);
                air.coverStamp = airCover == null ? 0 : stamp;
            }
            if (stamp == 0) { airCover = null; air.coverStamp = 0; }
            air.cover = airCover;
            air.posMs = posMs;
            air.durMs = durMs;
            air.posAt = now;
            air.playing = playing;
            pick.update(AIR, MusicPick.SRC_AIRPLAY, playing, now, 0);
        }
        publish(now);
    }

    private void airGone(long now) {
        pick.gone(AIR, now);
        if (air != null) air.playing = false;
    }

    /** True once after the cover was dropped, so the caller asks ":cast" to say everything again. */
    boolean takeAirWanted() {
        boolean w = airWanted;
        airWanted = false;
        return w;
    }
}
