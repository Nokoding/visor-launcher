package com.nokoding.visorlink;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 1.16 a small list of well known ad and tracker domains, written by hand for Visor Link from general knowledge. No filter
 * list was copied, so no list license comes with it. A host is blocked when it is one of these or under one. The page itself
 * is never blocked. Much cruder than a real ad blocker. Pure Java.
 */
final class AdBlock {
    private AdBlock() {}

    private static final String[] LIST = {
        // Google
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com", "googletagmanager.com",
        "googletagservices.com", "adservice.google.com", "analytics.google.com", "app-measurement.com", "2mdn.net",
        // ad exchanges and networks
        "adnxs.com", "adsrvr.org", "amazon-adsystem.com", "criteo.com", "criteo.net", "taboola.com", "outbrain.com", "pubmatic.com",
        "rubiconproject.com", "openx.net", "casalemedia.com", "sharethrough.com", "3lift.com", "lijit.com", "sovrn.com",
        "smartadserver.com", "adform.net", "yieldmo.com", "media.net", "advertising.com", "adcolony.com", "applovin.com",
        "inmobi.com", "mopub.com", "teads.tv", "spotxchange.com", "spotx.tv", "springserve.com", "contextweb.com", "gumgum.com",
        "indexww.com", "bidswitch.net", "adsafeprotected.com", "doubleverify.com", "moatads.com", "serving-sys.com", "zedo.com",
        "revcontent.com", "mgid.com", "33across.com", "onetag-sys.com", "seedtag.com", "adkernel.com", "bidvertiser.com",
        // pop ups and the networks video sites tend to use
        "popads.net", "popcash.net", "popmyads.com", "propellerads.com", "propellerclick.com", "onclickads.net", "onclasrv.com",
        "adsterra.com", "adsterratools.com", "exoclick.com", "exosrv.com", "exdynsrv.com", "juicyads.com", "trafficjunky.net",
        "trafficstars.com", "hilltopads.net", "clickadu.com", "clickaine.com", "monetag.com", "galaksion.com", "ad-maven.com",
        "admaven.com", "richads.com", "evadav.com", "pushground.com", "plugrush.com", "tsyndicate.com", "magsrv.com",
        // trackers
        "scorecardresearch.com", "quantserve.com", "quantcount.com", "hotjar.com", "mixpanel.com", "chartbeat.com", "chartbeat.net",
        "segment.io", "amplitude.com", "fullstory.com", "mouseflow.com", "crazyegg.com", "clarity.ms", "bat.bing.com",
        "ads-twitter.com", "analytics.twitter.com", "analytics.tiktok.com", "ads.linkedin.com", "an.facebook.com",
        "pixel.facebook.com", "mc.yandex.ru", "an.yandex.ru", "statcounter.com", "histats.com", "bluekai.com", "demdex.net",
        "everesttech.net", "krxd.net", "agkn.com", "rlcdn.com", "tapad.com", "crwdcntrl.net", "exelator.com", "mathtag.com",
    };

    private static final Set<String> HOSTS = new HashSet<String>(Arrays.asList(LIST));

    static boolean listed(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        while (!HOSTS.contains(h)) {
            int dot = h.indexOf('.');
            if (dot < 0) return false;
            h = h.substring(dot + 1);
        }
        return true;
    }

    /** The last two names: enough to tell the site someone went to from the rest. */
    static String site(String host) {
        if (host == null) return "";
        String h = host.toLowerCase(Locale.ROOT);
        int last = h.lastIndexOf('.'), before = last <= 0 ? -1 : h.lastIndexOf('.', last - 1);
        return before < 0 ? h : h.substring(before + 1);
    }

    /** True when this request gets an empty answer. off: sites where the user turned the block off. */
    static boolean blocks(boolean on, Set<String> off, String requestHost, String pageHost, boolean mainFrame) {
        if (!on || mainFrame || requestHost == null) return false;
        if (pageHost != null && (off.contains(site(pageHost)) || site(pageHost).equals(site(requestHost)))) return false;
        return listed(requestHost);
    }
}
