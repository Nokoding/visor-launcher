package com.nokoding.visorlink;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.7: reads the phone's media sessions with the notification access Visor Link already has, hands what plays to
 * MusicFeed and does what the TV's keys say. Off until PHONE MUSIC is switched on. Main thread only, but for encode().
 * Song names go to the TV and nowhere else. NOT tried on a phone.
 */
final class PhoneMusic implements MusicFeed.Env {
    @android.annotation.SuppressLint("StaticFieldLeak")   // holds the application context only
    private static PhoneMusic one;

    static PhoneMusic get(Context c) {
        if (one == null) one = new PhoneMusic(c.getApplicationContext());
        return one;
    }

    private final Context app;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final MusicFeed feed;
    private final Map<MediaSession.Token, Watch> watches = new HashMap<>();
    private boolean watching;
    private Watch shown;

    private PhoneMusic(Context c) {
        app = c;
        feed = new MusicFeed(this, System.currentTimeMillis());
    }

    private final class Watch extends MediaController.Callback {
        final MediaController mc;
        final MusicSnap s = new MusicSnap();
        boolean dirty = true;
        Watch(MediaController mc) { this.mc = mc; }
        @Override public void onPlaybackStateChanged(PlaybackState p) { refresh(); }
        @Override public void onMetadataChanged(MediaMetadata m) { dirty = true; refresh(); }
        @Override public void onSessionDestroyed() { refresh(); }
        @Override public void onAudioInfoChanged(MediaController.PlaybackInfo info) { refresh(); }
    }

    private final MediaSessionManager.OnActiveSessionsChangedListener changed = l -> refresh();

    /** Starts or stops watching, as the switch and the pairing say. listener is whether notification access is bound. */
    void update(boolean listener) {
        SharedPreferences sp = Prefs.of(app);
        boolean on = Prefs.phoneMusic(sp);
        boolean want = listener && on && Prefs.token(sp) != null;
        MediaSessionManager m = (MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (want && !watching && m != null) {
            try {
                m.addOnActiveSessionsChangedListener(changed, new ComponentName(app, LinkService.class), h);
                watching = true;
            } catch (RuntimeException notAllowed) {
                return;
            }
            refresh();
        } else if (!want && watching) {
            watching = false;
            if (m != null) m.removeOnActiveSessionsChangedListener(changed);
            for (Watch w : watches.values()) forget(w);
            watches.clear();
            shown = null;
            // switched off: the TV drops the song. Access or pairing gone: there is nobody to tell
            if (!on) feed.off(); else feed.stop();
        }
    }

    private static void forget(Watch w) {
        try { w.mc.unregisterCallback(w); } catch (RuntimeException ignored) {}
    }

    private void refresh() {
        if (!watching) return;
        List<MediaController> list;
        try {
            MediaSessionManager m = (MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE);
            list = m.getActiveSessions(new ComponentName(app, LinkService.class));
        } catch (RuntimeException e) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        List<MediaSession.Token> here = new ArrayList<>();
        List<MusicSnap> snaps = new ArrayList<>();
        List<Watch> owners = new ArrayList<>();
        for (MediaController mc : list) {
            try {
                MediaSession.Token t = mc.getSessionToken();
                Watch w = watches.get(t);
                if (w == null) {
                    w = new Watch(mc);
                    watches.put(t, w);
                    mc.registerCallback(w, h);
                }
                here.add(t);
                if (read(w, now)) {
                    snaps.add(w.s);
                    owners.add(w);
                }
            } catch (RuntimeException ignored) {
                // a session that died while it was read
            }
        }
        for (java.util.Iterator<Map.Entry<MediaSession.Token, Watch>> it = watches.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<MediaSession.Token, Watch> e = it.next();
            if (here.contains(e.getKey())) continue;
            forget(e.getValue());
            it.remove();
        }
        MusicSnap best = MusicSnap.choose(snaps, now);
        shown = best == null ? null : owners.get(snaps.indexOf(best));
        feed.offer(best == null ? null : best.copy());
    }

    /** Brings one session's snapshot up to date. False when it is not music. */
    private boolean read(Watch w, long now) {
        String pkg = String.valueOf(w.mc.getPackageName());
        MediaController.PlaybackInfo pi = w.mc.getPlaybackInfo();
        AudioAttributes aa = pi == null ? null : pi.getAudioAttributes();
        if (pkg.equals(app.getPackageName()) || !MusicApps.counts(pkg, aa == null ? 0 : aa.getContentType())) return false;
        PlaybackState p = w.mc.getPlaybackState();
        if (p == null || p.getState() == PlaybackState.STATE_NONE) return false;
        boolean playing = playing(p.getState());
        MusicSnap s = w.s;
        long at = p.getLastPositionUpdateTime();
        if (playing && !s.playing) s.startedAt = now;
        // first seen paused: when the player last moved says since when. Unknown stays unknown, and is not reported
        if (!playing && s.playing) s.pausedAt = now;
        else if (!playing && s.pausedAt == 0 && at > 0 && at <= now) s.pausedAt = at;
        s.playing = playing;
        s.posMs = Math.max(0, p.getPosition());
        s.posAt = at > 0 ? at : now;
        s.speed = p.getPlaybackSpeed() > 0 ? p.getPlaybackSpeed() : 1f;
        if (w.dirty) readMeta(w);
        return !s.title.isEmpty();
    }

    private static boolean playing(int state) {
        return state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_FAST_FORWARDING || state == PlaybackState.STATE_REWINDING
                || state == PlaybackState.STATE_BUFFERING || state == PlaybackState.STATE_CONNECTING
                || state == PlaybackState.STATE_SKIPPING_TO_PREVIOUS || state == PlaybackState.STATE_SKIPPING_TO_NEXT
                || state == PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM;
    }

    private void readMeta(Watch w) {
        w.dirty = false;
        MediaMetadata m = w.mc.getMetadata();
        MusicSnap s = w.s;
        if (m == null) return;
        s.title = first(m, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        s.artist = first(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        s.album = first(m, MediaMetadata.METADATA_KEY_ALBUM);
        s.durMs = Math.max(0, m.getLong(MediaMetadata.METADATA_KEY_DURATION));
        Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        s.artStamp = stamp(b);
        s.art = s.artStamp == 0 ? null : b;
    }

    private static String first(MediaMetadata m, String... keys) {
        for (String k : keys) {
            CharSequence v = m.getText(k);
            if (v != null && v.length() > 0) return MusicPlan.cap(v.toString(), MusicPlan.TEXT_MAX);
        }
        return "";
    }

    /** A few pixels stand for the picture, so the same cover sent again does not count as new. */
    private static int stamp(Bitmap b) {
        if (b == null || b.isRecycled() || b.getWidth() < 2 || b.getHeight() < 2) return 0;
        try {
            if (b.getConfig() == Bitmap.Config.HARDWARE) return b.getWidth() * 31 + b.getHeight() + b.getGenerationId() * 31 * 31;
            int s = b.getWidth() * 31 + b.getHeight();
            for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) s = s * 31 + b.getPixel((2 * x + 1) * b.getWidth() / 16, (2 * y + 1) * b.getHeight() / 16);
            return s == 0 ? 1 : s;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ what the feed asks (its own threads)

    @Override public long now() { return SystemClock.elapsedRealtime(); }

    @Override public AddressCache.Addr tv() {
        SharedPreferences sp = Prefs.of(app);
        return sp.getBoolean(Prefs.K_WIFI_ONLY, true) && !onWifi() ? null : Sender.address(sp);
    }

    private boolean onWifi() {
        ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network net = cm == null ? null : cm.getActiveNetwork();
        NetworkCapabilities nc = net == null ? null : cm.getNetworkCapabilities(net);
        return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    @Override public String token() { return Prefs.token(Prefs.of(app)); }

    @Override public void unpaired(String token) { Prefs.clearTokenIf(Prefs.of(app), token); }

    @Override public void lost() { Sender.networkChanged(app); }

    @Override public byte[] encode(Object art) {
        try {
            Bitmap b = (Bitmap) art;
            if (b.getConfig() == Bitmap.Config.HARDWARE) b = b.copy(Bitmap.Config.ARGB_8888, false);
            int[] size = ImagePlan.fitEdge(b.getWidth(), b.getHeight(), 640);
            if (size[0] != b.getWidth() || size[1] != b.getHeight()) b = Bitmap.createScaledBitmap(b, size[0], size[1], true);
            ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
            for (int quality = 85; quality >= 45; quality -= 20) {
                out.reset();
                b.compress(Bitmap.CompressFormat.JPEG, quality, out);
                if (out.size() <= MusicFeed.COVER_MAX) return out.toByteArray();
            }
            return null;
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    @Override public void key(String a, long v) {
        h.post(() -> {
            try { press(a, v); } catch (RuntimeException ignored) {}
        });
    }

    private void press(String a, long v) {
        Watch w = shown;
        if (!watching || w == null) return;
        MediaController.TransportControls t = w.mc.getTransportControls();
        if (a.equals("toggle")) {
            if (w.s.playing) t.pause(); else t.play();
        } else if (a.equals("next")) {
            t.skipToNext();
        } else if (a.equals("prev")) {
            t.skipToPrevious();
        } else if (a.equals("seek")) {
            long to = w.s.position(SystemClock.elapsedRealtime()) + v;
            t.seekTo(Math.max(0, w.s.durMs > 0 ? Math.min(w.s.durMs, to) : to));
        } else if (a.equals("volume")) {
            MediaController.PlaybackInfo pi = w.mc.getPlaybackInfo();
            boolean remote = pi != null && pi.getPlaybackType() == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE;
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            int dir = v > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
            for (long i = 0; i < Math.abs(v); i++) {
                if (remote) w.mc.adjustVolume(dir, 0);
                else am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0);
            }
        }
    }

    @Override public void log(String words) { LinkLog.add(app, words); }
}
