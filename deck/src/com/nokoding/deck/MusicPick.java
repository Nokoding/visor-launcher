package com.nokoding.deck;

import java.util.ArrayList;

/**
 * 2.49 music screen: what counts as music, and which source is shown. A source is one app's media session, the
 * AirPlay audio of the ":cast" process, or (2.54) music on the phone through Visor Link.
 * Pure Java. The source numbers are their rank: music on the TV first, then AirPlay, then the phone.
 */
final class MusicPick {
    static final int SRC_SESSION = 0, SRC_AIRPLAY = 1, SRC_PHONE = 2;
    /** Paused or stopped music stays on the screen this long. */
    static final long KEEP_MS = 5 * 60000L;

    // android.content.pm.ApplicationInfo.category and android.media.AudioAttributes content types, copied
    static final int CATEGORY_AUDIO = 1, CATEGORY_VIDEO = 2;
    static final int CONTENT_MUSIC = 2, CONTENT_MOVIE = 3;

    private static final String[] MUSIC = {"com.spotify.tv.android", "com.spotify.music", "com.google.android.apps.youtube.music",
            "com.google.android.youtube.tvmusic", "com.apple.android.music", "com.amazon.music.tv", "com.amazon.mp3", "deezer.android.tv",
            "deezer.android.app", "com.aspiro.tidal", "com.soundcloud.android", "com.pandora.android", "com.pandora.android.atv",
            "tunein.player", "tunein.tv", "com.plexapp.amp", "org.videolan.vlc.music", "in.krosbits.musicolet", "com.maxmpz.audioplayer"};
    private static final String[] VIDEO = {"com.google.android.youtube", "com.google.android.youtube.tv", "com.google.android.youtube.tvkids",
            "com.google.android.youtube.tvunplugged", "com.teamsmart.videomanager.tv", "org.smarttube.stable", "org.smarttube.beta",
            "com.netflix.ninja", "com.netflix.mediaclient", "com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient",
            "com.disney.disneyplus", "com.hulu.livingroomplus", "com.hulu.plus", "com.wbd.stream", "com.hbo.hbonow", "com.apple.atve.androidtv.appletv",
            "com.peacocktv.peacockandroid", "com.cbs.ott", "com.tubitv", "tv.pluto.android", "tv.twitch.android.app", "com.crunchyroll.crunchyroid",
            "com.plexapp.android", "org.jellyfin.androidtv", "org.xbmc.kodi", "org.videolan.vlc", "com.stremio.one", "com.mxtech.videoplayer.ad",
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.tiktok.tv"};

    private static boolean in(String[] list, String pkg) {
        for (String s : list) if (s.equals(pkg)) return true;
        return false;
    }

    /** A known video app, or one Android files under video. Its sessions never count as music. */
    static boolean videoApp(String pkg, int category) {
        return pkg != null && (in(VIDEO, pkg) || category == CATEGORY_VIDEO && !in(MUSIC, pkg));
    }

    /** Is this session music? A known music app, an app in the audio category, or a playback marked as music. */
    static boolean isMusic(String pkg, int category, int contentType) {
        if (pkg == null || videoApp(pkg, category) || contentType == CONTENT_MOVIE) return false;
        return in(MUSIC, pkg) || category == CATEGORY_AUDIO || contentType == CONTENT_MUSIC;
    }

    /** android.media.session.PlaybackState values: playing, seeking, buffering, connecting and skipping all count. */
    static boolean playingState(int state) {
        return state == 3 || state == 4 || state == 5 || state == 6 || state == 8 || state == 9 || state == 10 || state == 11;
    }

    static final class Entry {
        final String id;
        final int kind;
        boolean playing, present = true;
        /** When it last went from not playing to playing, and from playing to not playing (0: never seen). */
        long startedAt, stoppedAt;
        Entry(String id, int kind) { this.id = id; this.kind = kind; }
    }

    private final ArrayList<Entry> list = new ArrayList<>();

    Entry get(String id) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(id)) return list.get(i);
        return null;
    }

    /**
     * One source as it is now.
     * @param pausedSince for a source first seen paused: when its state last changed, or 0 when not known
     */
    void update(String id, int kind, boolean playing, long now, long pausedSince) {
        Entry e = get(id);
        if (e == null) {
            e = new Entry(id, kind);
            list.add(e);
            if (playing) e.startedAt = now;
            else if (pausedSince > 0 && pausedSince <= now) e.stoppedAt = pausedSince;
        } else if (playing && !e.playing) {
            e.startedAt = now;
        } else if (!playing && e.playing) {
            e.stoppedAt = now;
        }
        e.playing = playing;
        e.present = true;
    }

    /** The session went away: the music stopped. It stays for KEEP_MS like a pause. */
    void gone(String id, long now) {
        Entry e = get(id);
        if (e == null || !e.present) return;
        if (e.playing) e.stoppedAt = now;
        e.playing = false;
        e.present = false;
    }

    private boolean recent(Entry e, long now) {
        return e.stoppedAt > 0 && now - e.stoppedAt < KEEP_MS;
    }

    /**
     * The source to show. Of the ones playing: the best rank (TV, then AirPlay, then phone), and within a rank the one
     * that started last. With none playing, the one paused last. Null: none.
     */
    Entry pick(long now) { return pick(now, false); }

    /** noPhone: a cast is on, and a cast always comes before the music of a phone. */
    Entry pick(long now, boolean noPhone) {
        Entry best = null;
        for (int i = 0; i < list.size(); i++) {
            Entry e = list.get(i);
            if (!e.playing || noPhone && e.kind == SRC_PHONE) continue;
            if (best == null || e.kind < best.kind || e.kind == best.kind && e.startedAt >= best.startedAt) best = e;
        }
        if (best != null) return best;
        for (int i = 0; i < list.size(); i++) {
            Entry e = list.get(i);
            if (noPhone && e.kind == SRC_PHONE) continue;
            if (recent(e, now) && (best == null || e.stoppedAt >= best.stoppedAt)) best = e;
        }
        return best;
    }

    /** Takes a source out at once (it was switched off, not paused). */
    void drop(String id) {
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).id.equals(id)) list.remove(i);
    }

    /** Carries a source over from another list. */
    void copy(Entry e) { list.add(e); }

    /** Forgets sources that are gone and too old to show. */
    void prune(long now) {
        for (int i = list.size() - 1; i >= 0; i--) {
            Entry e = list.get(i);
            if (!e.present && !recent(e, now)) list.remove(i);
        }
    }

    int size() { return list.size(); }
}
