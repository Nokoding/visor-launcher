package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 2.58: the app stores of this TV for one package name, as the rows of a list. Pure Java; StoreFinder reads the TV.
 * Every store registers for the market link, so those come first (the Play Store on top, then by name, each opened at
 * the app's page), then installed stores that may not register it (opened at their front page), then Downloader.
 */
final class StoreList {
    private StoreList() {}

    static final String VENDING = "com.android.vending", DOWNLOADER = "com.esaba.downloader";
    /** Stores known to carry apps that do not always answer the link. F-Droid is left out: Spotify is not there. */
    static final String[] KNOWN = {"com.aurora.store", "com.uptodown", "com.uptodown.installer", "cm.aptoidetv.pt", "cm.aptoide.pt",
            "com.amazon.venezia", "com.apkpure.aegon", "com.apkmirror.helper.prod"};
    private static final String FDROID = "org.fdroid.fdroid";

    static final class Store {
        /** cls is the activity that answered the market link, "" to open the app's front page. */
        final String pkg, cls, label;
        /** The app's own icon, set by StoreFinder. */
        Object icon;

        Store(String pkg, String cls, String label) {
            this.pkg = pkg;
            this.cls = cls;
            this.label = label;
        }
    }

    /** One activity that answered the market link. */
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

    /**
     * @param answering what answered the link
     * @param installed the KNOWN stores and Downloader that are installed and on, package to label
     * @param browsers  packages that open ordinary web pages
     * @param skip      Deck itself and the app being looked for
     */
    static List<Store> order(List<Found> answering, Map<String, String> installed, Set<String> browsers, Set<String> skip) {
        Set<String> used = new HashSet<>(skip);
        used.add(FDROID);
        used.add(DOWNLOADER);
        used.add("android");
        List<Store> out = new ArrayList<>(), rest = new ArrayList<>(), front = new ArrayList<>();
        Set<String> known = new HashSet<>(java.util.Arrays.asList(KNOWN));
        for (Found f : answering) {
            if (!f.usable || (browsers.contains(f.pkg) && !known.contains(f.pkg) && !VENDING.equals(f.pkg)) || !used.add(f.pkg)) continue;
            (VENDING.equals(f.pkg) ? out : rest).add(new Store(f.pkg, f.cls, label(f.label, f.pkg)));
        }
        for (String k : KNOWN) if (installed.containsKey(k) && used.add(k)) front.add(new Store(k, "", label(installed.get(k), k)));
        java.util.Comparator<Store> byName = (a, b) -> a.label.compareToIgnoreCase(b.label);
        Collections.sort(rest, byName);
        Collections.sort(front, byName);
        out.addAll(rest);
        out.addAll(front);
        if (installed.containsKey(DOWNLOADER)) out.add(new Store(DOWNLOADER, "", label(installed.get(DOWNLOADER), DOWNLOADER)));
        return out;
    }

    private static String label(String s, String pkg) {
        // another app's own words: one short line, no control or direction marks
        String l = s == null ? "" : s.replaceAll("[\\p{Cc}\\p{Cf}]", " ").trim();
        if (l.length() > 60) l = l.substring(0, 60).trim();
        return l.isEmpty() ? pkg : l;
    }
}
