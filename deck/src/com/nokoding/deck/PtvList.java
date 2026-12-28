package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 2.63 PLAY ON TV: which apps count as players, in which order, and what each one is told. Pure Java. */
final class PtvList {
    private PtvList() {}

    static final String VLC = "org.videolan.vlc", MX_PRO = "com.mxtech.videoplayer.pro", MX = "com.mxtech.videoplayer.ad", NOVA = "org.courville.nova";
    /** 2.67: the order in the chooser. MX Player was fastest on the user's box and Nova worked, VLC comes after them. */
    static final String[] KNOWN = {MX_PRO, MX, NOVA, VLC};
    private static final String[] NAMES = {"MX PLAYER PRO", "MX PLAYER", "NOVA", "VLC"};
    static final String VLC_PLAYER = "org.videolan.vlc.gui.video.VideoPlayerActivity";
    /** Stand ins of the system that only say there is no app, and the chooser. */
    private static final String[] NEVER = {"android", "com.android.tv.frameworkpackagestubs", "com.google.android.tv.frameworkpackagestubs",
            "com.android.internal.app"};

    static final class App {
        final String pkg, cls, name;

        App(String pkg, String cls, String name) {
            this.pkg = pkg;
            this.cls = cls;
            this.name = name;
        }
    }

    /** One activity that answered ACTION_VIEW. */
    static final class Found {
        final String pkg, cls, label;
        final boolean usable;

        Found(String pkg, String cls, String label, boolean usable) {
            this.pkg = pkg;
            this.cls = cls;
            this.label = label;
            this.usable = usable;
        }
    }

    /** One app each, browsers and Deck left out, the known players first under their own names, the rest by name. */
    static List<App> order(List<Found> answering, Set<String> browsers, String self) {
        Set<String> used = new HashSet<>(java.util.Arrays.asList(NEVER));
        used.add(self);
        App[] known = new App[KNOWN.length];
        List<App> rest = new ArrayList<>();
        for (Found f : answering) {
            int k = java.util.Arrays.asList(KNOWN).indexOf(f.pkg);
            if (!f.usable || (k < 0 && browsers.contains(f.pkg)) || !used.add(f.pkg)) continue;
            if (k >= 0) known[k] = new App(f.pkg, f.cls, NAMES[k]);
            else rest.add(new App(f.pkg, f.cls, label(f.label, f.pkg)));
        }
        Collections.sort(rest, (a, b) -> a.name.compareToIgnoreCase(b.name));
        List<App> out = new ArrayList<>();
        for (App a : known) if (a != null) out.add(a);
        out.addAll(rest);
        return out;
    }

    static App find(List<App> list, String pkg) {
        for (App a : list) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    /**
     * 2.67: the apps for a site link. The known packages first, in the order given, under the names given, then whatever
     * else answered. Video players are left out: they cannot read a web page.
     */
    static List<App> site(List<Found> answering, Set<String> browsers, String self, String[] packages, String[] names) {
        Set<String> used = new HashSet<>(java.util.Arrays.asList(NEVER));
        used.add(self);
        used.addAll(java.util.Arrays.asList(KNOWN));
        List<App> out = new ArrayList<>();
        for (int i = 0; i < packages.length; i++) {
            for (Found f : answering) {
                if (f.usable && f.pkg.equals(packages[i]) && used.add(f.pkg)) out.add(new App(f.pkg, f.cls, names[i]));
            }
        }
        List<App> rest = new ArrayList<>();
        for (Found f : answering) {
            if (f.usable && !browsers.contains(f.pkg) && used.add(f.pkg)) rest.add(new App(f.pkg, f.cls, label(f.label, f.pkg)));
        }
        Collections.sort(rest, (a, b) -> a.name.compareToIgnoreCase(b.name));
        out.addAll(rest);
        return out;
    }

    static String label(String s, String pkg) {
        // another app's own words: one short line, no control or direction marks
        String l = s == null ? "" : s.replaceAll("[\\p{Cc}\\p{Cf}]", " ").trim();
        if (l.length() > 40) l = l.substring(0, 40).trim();
        return l.isEmpty() ? pkg : l;
    }

    /**
     * The extras of the ACTION_VIEW intent. The value's class is the type that is put.
     * VLC, wiki.videolan.org/Android_Player_Intents: "title" String, "position" int or long, in ms. No headers.
     * MX Player, mx.j2inter.com/api: "title", "position" int ms, "headers" String[] (not sent: the wire has none),
     * "secure_uri" boolean keeps the address out of its properties box.
     * Nova, github.com/nova-video-player/aos-Video (read at 6db5e58): PlayerActivity reads "title" and a "headers" Bundle,
     * ExternalResumeIntent reads "position" or "startfrom" as int or long.
     * Any other player gets the same names, which is a guess, plus Android's own EXTRA_TITLE.
     */
    static Map<String, Object> extras(String pkg, String title, int pos) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (!title.isEmpty()) {
            m.put("title", title);
            m.put("android.intent.extra.TITLE", title);
        }
        // VLC's own sample puts a long, MX wants an int
        if (pos > 0) m.put("position", VLC.equals(pkg) ? (Object) (long) pos : (Object) pos);
        if (MX.equals(pkg) || MX_PRO.equals(pkg)) m.put("secure_uri", Boolean.TRUE);
        return m;
    }
}
