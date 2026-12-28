package com.nokoding.visorlink;

import java.io.IOException;

/**
 * 1.16 a look at a found video before it is offered (is it a main playlist, how long, locked, still there) and the choice
 * between giving the TV the plain link and passing it through the phone. Plain only when a request with no cookies, no
 * Referer, no special user agent and no proxy gets everything the player needs. Blocking: a worker thread. Pure Java.
 */
final class WebProbe {
    private WebProbe() {}

    /** What the bare test calls itself: a name no site treats specially. */
    static final String BARE_AGENT = "Visor Link";

    private static Upstream.As as(WebFind.Video v) { return new Upstream.As(v.userAgent, v.referer, v.origin); }

    /** Fills in what can be learnt, with the page's cookies and headers. */
    static void look(WebFind.Video v, Upstream up) {
        v.probed = true;
        try {
            if (v.kind == WebFind.HLS) {
                String[] got = playlist(up, v.url, as(v), v);
                if (got == null) return;
                Hls.Info i = Hls.read(got[0], got[1]);
                v.master = i.master;
                v.children.clear();
                v.children.addAll(i.children);
                v.live = i.live;
                if (i.master) {
                    v.height = Math.max(v.height, i.height);
                    // the best picture's playlist says how long it is
                    if (!i.children.isEmpty()) {
                        String[] child = playlist(up, i.children.get(0), as(v), v);
                        if (child != null) {
                            Hls.Info c = Hls.read(child[0], child[1]);
                            v.live = c.live;
                            if (!c.live && c.seconds > 0) v.seconds = c.seconds;
                        }
                    }
                } else {
                    if (i.subtitlesOnly) v.dead = true;
                    if (!i.live && i.seconds > 0) v.seconds = i.seconds;
                }
            } else {
                try (Upstream.Reply r = up.get(v.url, "bytes=0-1", as(v))) {
                    if (r.status != 200 && r.status != 206) {
                        refused(v, r.status);
                        return;
                    }
                    if (r.header("content-type").startsWith("text/")) {
                        v.dead = true;
                        return;
                    }
                    String range = r.header("content-range");
                    int slash = range.lastIndexOf('/');
                    v.bytes = r.status == 200 ? r.length : slash < 0 ? -1 : number(range.substring(slash + 1));
                }
            }
        } catch (Hls.Locked e) {
            v.locked = true;
        } catch (Hls.Bad | IOException e) {
            v.dead = true;
        }
    }

    private static void refused(WebFind.Video v, int status) {
        v.dead = true;
        v.expired = status == 401 || status == 403 || status == 404 || status == 410;
    }

    /** {text, where it came from}, or null after marking why not. */
    private static String[] playlist(Upstream up, String url, Upstream.As as, WebFind.Video v) throws IOException {
        try (Upstream.Reply r = up.get(url, null, as)) {
            if (r.status != 200) {
                refused(v, r.status);
                return null;
            }
            java.io.InputStream in = r.header("content-encoding").contains("gzip") ? new java.util.zip.GZIPInputStream(r.body) : r.body;
            return new String[] {WebRelay.text(in, Hls.TEXT_MAX), r.url};
        }
    }

    private static long number(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** True when the TV can fetch the video by itself. Asks without cookies, Referer or anything of the page's. */
    static boolean plain(WebFind.Video v, Upstream withCookies) {
        Upstream up = withCookies.withoutCookies();
        Upstream.As bare = new Upstream.As(BARE_AGENT, "", "");
        if (up.proxied(v.url) || Upstream.clean(v.url).length() > PlayLink.URL_MAX || !Upstream.clean(v.url).equals(v.url)) return false;
        try {
            if (v.kind != WebFind.HLS) return answers(up, v.url, bare);
            WebFind.Video scratch = new WebFind.Video(v.url, v.kind, "", "", "", 0);
            String[] got = playlist(up, v.url, bare, scratch);
            if (got == null) return false;
            Hls.Info i = Hls.read(got[0], got[1]);
            if (i.master) {
                // every other rendition and sound track may be guarded differently: the best and the worst are asked
                for (int n = 0; n < i.children.size(); n++) {
                    if (n > 0 && n < i.children.size() - 1) continue;
                    String[] child = playlist(up, i.children.get(n), bare, scratch);
                    if (child == null || !media(up, Hls.read(child[0], child[1]), bare)) return false;
                }
                return !i.children.isEmpty();
            }
            return media(up, i, bare);
        } catch (Hls.Locked | Hls.Bad | IOException e) {
            return false;
        }
    }

    private static boolean media(Upstream up, Hls.Info i, Upstream.As bare) throws IOException {
        return !i.segment.isEmpty() && !up.proxied(i.segment) && answers(up, i.segment, bare) && (i.key.isEmpty() || answers(up, i.key, bare));
    }

    private static boolean answers(Upstream up, String url, Upstream.As as) throws IOException {
        try (Upstream.Reply r = up.get(url, "bytes=0-1", as)) {
            return (r.status == 200 || r.status == 206) && !r.header("content-type").startsWith("text/html");
        }
    }
}
