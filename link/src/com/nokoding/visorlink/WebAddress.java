package com.nokoding.visorlink;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** 1.16 the browser's one box, its recent sites and favorites, and which pages go straight to a TV app. Pure Java. */
final class WebAddress {
    private WebAddress() {}

    static final String SEARCH = "https://duckduckgo.com/?q=";
    static final int RECENT_MAX = 9, FAVORITES_MAX = 18;

    private static final Pattern HOST = Pattern.compile("(?i)([a-z0-9\\u00a1-\\uffff]([a-z0-9\\u00a1-\\uffff-]*[a-z0-9\\u00a1-\\uffff])?\\.)+[a-z\\u00a1-\\uffff][a-z0-9\\u00a1-\\uffff-]+(:[0-9]{1,5})?");

    static boolean web(String url) {
        return url != null && (url.regionMatches(true, 0, "http://", 0, 7) || url.regionMatches(true, 0, "https://", 0, 8));
    }

    /** What the box means: an address (https unless it says http), else a search. Null for an empty box. */
    static String go(String typed) {
        String t = typed == null ? "" : typed.trim();
        if (t.isEmpty()) return null;
        if (web(t) && t.indexOf(' ') < 0) return t;
        if (t.indexOf(' ') < 0) {
            int end = 0;
            while (end < t.length() && "/?#".indexOf(t.charAt(end)) < 0) end++;
            if (HOST.matcher(t.substring(0, end)).matches()) return "https://" + t;
        }
        try {
            return SEARCH + URLEncoder.encode(t, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The name on a tile: the host without www. */
    static String name(String url) {
        String h = web(url) ? PlayLink.host(url) : null;
        if (h == null) return "";
        return h.startsWith("www.") ? h.substring(4) : h;
    }

    /** True for a page of a video on a site whose TV app opens the link: it is sent as it is. */
    static boolean tvApp(String url) {
        if (!web(url) || PlayLink.kind(url) != PlayLink.SITE) return false;
        String host = name(url), rest = url.substring(WebFind.originOf(url).length());
        String low = rest.toLowerCase(Locale.ROOT);
        if (host.equals("youtu.be")) return rest.length() > 1;
        if (host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com")) {
            return low.startsWith("/watch?") || low.startsWith("/shorts/") || low.startsWith("/live/") || low.startsWith("/embed/");
        }
        // Twitch: a channel, a video or a clip, not the front page and its lists
        return rest.length() > 1 && !low.startsWith("/directory") && !low.startsWith("/search") && !low.startsWith("/?");
    }

    static List<String> load(String json) {
        List<String> out = new ArrayList<String>();
        try {
            JSONArray a = new JSONArray(json == null ? "[]" : json);
            for (int i = 0; i < a.length() && out.size() < FAVORITES_MAX; i++) {
                String u = a.optString(i);
                if (web(u) && u.length() <= PlayLink.URL_MAX) out.add(u);
            }
        } catch (JSONException ignored) {
            // start empty
        }
        return out;
    }

    static String save(List<String> list) {
        return new JSONArray(list).toString();
    }

    /** Recent sites keep the site only, never the page: newest first. */
    static void visited(List<String> recent, String url) {
        if (name(url).isEmpty()) return;
        String site = WebFind.originOf(url) + "/";
        for (int i = recent.size() - 1; i >= 0; i--) if (name(recent.get(i)).equals(name(site))) recent.remove(i);
        recent.add(0, site);
        while (recent.size() > RECENT_MAX) recent.remove(recent.size() - 1);
    }

    /** Adds the page, or takes it out when it is in. True when it is in now. */
    static boolean favorite(List<String> favorites, String url) {
        if (favorites.remove(url)) return false;
        if (!web(url) || url.length() > PlayLink.URL_MAX || favorites.size() >= FAVORITES_MAX) return false;
        favorites.add(url);
        return true;
    }
}
