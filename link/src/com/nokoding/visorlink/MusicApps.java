package com.nokoding.visorlink;

/**
 * 1.7 phone music: which app's media session counts as music. The two lists are Deck's (MusicPick), with a few more
 * phone apps. A session counts when its app is a known music app or its playback says it is music. Video apps never
 * count, and neither do browsers and chat or social apps: they call any sound music, and their titles are private.
 * Pure Java.
 */
final class MusicApps {
    private MusicApps() {}

    /** android.media.AudioAttributes content types, copied. */
    static final int CONTENT_MUSIC = 2, CONTENT_MOVIE = 3;

    private static final String[] MUSIC = {"com.spotify.tv.android", "com.spotify.music", "com.google.android.apps.youtube.music",
            "com.google.android.youtube.tvmusic", "com.apple.android.music", "com.amazon.music.tv", "com.amazon.mp3", "deezer.android.tv",
            "deezer.android.app", "com.aspiro.tidal", "com.soundcloud.android", "com.pandora.android", "com.pandora.android.atv",
            "tunein.player", "tunein.tv", "com.plexapp.amp", "org.videolan.vlc.music", "in.krosbits.musicolet", "com.maxmpz.audioplayer",
            // phones
            "com.sec.android.app.music", "com.miui.player", "com.bandcamp.android", "com.audiomack", "com.anghami", "com.gaana",
            "com.jio.media.jiobeats", "org.foobar2000.foobar2000", "com.foobar2000.foobar2000"};

    private static final String[] NEVER = {
            // video, as on the TV
            "com.google.android.youtube", "com.google.android.youtube.tv", "com.google.android.youtube.tvkids",
            "com.google.android.youtube.tvunplugged", "com.teamsmart.videomanager.tv", "org.smarttube.stable", "org.smarttube.beta",
            "com.netflix.ninja", "com.netflix.mediaclient", "com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient",
            "com.disney.disneyplus", "com.hulu.livingroomplus", "com.hulu.plus", "com.wbd.stream", "com.hbo.hbonow", "com.apple.atve.androidtv.appletv",
            "com.peacocktv.peacockandroid", "com.cbs.ott", "com.tubitv", "tv.pluto.android", "tv.twitch.android.app", "com.crunchyroll.crunchyroid",
            "com.plexapp.android", "org.jellyfin.androidtv", "org.xbmc.kodi", "org.videolan.vlc", "com.stremio.one", "com.mxtech.videoplayer.ad",
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.tiktok.tv",
            // browsers
            "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "org.mozilla.firefox", "org.mozilla.focus", "com.brave.browser",
            "com.microsoft.emmx", "com.opera.browser", "com.opera.gx", "com.sec.android.app.sbrowser", "com.vivaldi.browser",
            "com.duckduckgo.mobile.android", "com.kiwibrowser.browser",
            // chat and social
            "com.discord", "com.whatsapp", "org.telegram.messenger", "org.thoughtcrime.securesms", "com.facebook.orca", "com.facebook.katana",
            "com.instagram.android", "com.snapchat.android", "com.twitter.android", "com.reddit.frontpage", "com.google.android.apps.messaging"};

    private static boolean in(String[] list, String pkg) {
        for (String s : list) if (s.equals(pkg)) return true;
        return false;
    }

    static boolean counts(String pkg, int contentType) {
        if (pkg == null || in(NEVER, pkg) || contentType == CONTENT_MOVIE) return false;
        return in(MUSIC, pkg) || contentType == CONTENT_MUSIC;
    }
}
