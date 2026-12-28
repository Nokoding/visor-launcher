package com.nokoding.visorlink;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 1.16 the videos of the page on show: what an address is, which ones are worth offering and which is the best. It only ever
 * sees addresses and the page's request headers, or what the small script reports, and treats all of it as untrusted.
 * Not thread safe, the browser guards it. Pure Java, it logs nothing.
 */
final class WebFind {
    static final int NONE = 0, HLS = 1, MP4 = 2, WEBM = 3, DASH = 4, SEGMENT = 5;

    static final int KEEP = 40, REPORT_MAX = 64 * 1024, REPORT_URL_MAX = 4000;
    /** Shorter than this is an ad or a preview. */
    static final double TINY_SECONDS = 35;
    static final long TINY_BYTES = 1_000_000;

    private static final Pattern PIECE = Pattern.compile("(^|[-_.])(seg|segment|chunk|frag|fragment|init)([-_]?[0-9]+)?([-_.]|$)");

    /** One video address and what is known about it. */
    static final class Video {
        final String url;
        int kind;
        String referer, origin, userAgent;
        boolean playing;
        int width, height;
        /** -1 unknown. */
        double seconds = -1;
        long bytes = -1;
        boolean master, live;
        /** The playlists a master names: they are not offered on their own. */
        final Set<String> children = new HashSet<String>();
        /** Set by WebProbe. */
        boolean probed, locked, dead, expired;
        /** null until looked at: the TV can fetch it by itself, or the phone has to pass it on. */
        Boolean plain;
        final int order;

        Video(String url, int kind, String referer, String origin, String userAgent, int order) {
            this.url = url;
            this.kind = kind;
            this.referer = referer;
            this.origin = origin;
            this.userAgent = userAgent;
            this.order = order;
        }
    }

    private final LinkedHashMap<String, Video> found = new LinkedHashMap<String, Video>();
    private boolean dash, locked, askedKey;
    private int order;

    void clear() {
        found.clear();
        dash = locked = askedKey = false;
    }

    /** The page asked to decrypt: it locks its video. */
    void lock() { locked = true; }

    /**
     * The page asked the phone for a protected video key. Some pages only ask to see what the phone can do, so a video
     * found in the clear still counts.
     */
    void askedForKey() { askedKey = true; }

    boolean locked() {
        if (locked || (askedKey && best().isEmpty())) return true;
        for (Video v : found.values()) if (v.locked) return true;
        return false;
    }

    /** Only a DASH manifest, which cannot be sent yet. */
    boolean onlyDash() { return dash && found.isEmpty(); }

    private static String pathOf(String url) {
        int from = url.indexOf("://") + 3, start = from;
        while (start < url.length() && "/?#".indexOf(url.charAt(start)) < 0) start++;
        int end = start;
        while (end < url.length() && url.charAt(end) != '?' && url.charAt(end) != '#') end++;
        return url.substring(start, end).toLowerCase(Locale.ROOT);
    }

    /** contentType "" when not known. */
    static int classify(String url, String contentType) {
        if (url == null || url.length() > Upstream.URL_MAX
                || !(url.regionMatches(true, 0, "http://", 0, 7) || url.regionMatches(true, 0, "https://", 0, 8))) return NONE;
        String path = pathOf(url), name = path.substring(path.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        String end = dot < 0 ? "" : name.substring(dot + 1), stem = dot < 0 ? name : name.substring(0, dot);
        if (end.matches("ts|m4s|m4f|m4a|aac|ac3|ec3|vtt|key|cmfv|cmfa|srt")) return SEGMENT;
        String t = PlayFile.mime(contentType);
        if (t.equals("application/x-mpegurl") || t.equals("application/vnd.apple.mpegurl") || t.equals("audio/mpegurl")
                || t.equals("audio/x-mpegurl") || end.equals("m3u8")) return HLS;
        if (t.equals("application/dash+xml") || end.equals("mpd")) return DASH;
        if (t.equals("video/mp2t") || t.equals("video/iso.segment")) return SEGMENT;
        int kind = t.equals("video/webm") || end.equals("webm") ? WEBM
                : t.startsWith("video/") || t.equals("application/x-matroska") || end.matches("mp4|m4v|mov|mkv") ? MP4 : NONE;
        if (kind != NONE) {
            String low = url.toLowerCase(Locale.ROOT);
            if (PIECE.matcher(stem).find() || low.contains("bytestart=") || low.contains("&range=") || low.contains("?range=")) return SEGMENT;
            return kind;
        }
        // playlists without an ending: the word is somewhere in the address
        if (!end.matches("js|css|png|jpg|jpeg|gif|svg|webp|woff|woff2|json|html|php|ico")
                || end.equals("php") || end.equals("json")) {
            String low = url.toLowerCase(Locale.ROOT);
            if (low.contains("m3u8")) return HLS;
        }
        return NONE;
    }

    /** What the browser saw. Returns the video when it is one worth keeping and it is new, else null. */
    Video add(String url, String contentType, String referer, String origin, String userAgent) {
        int kind = classify(url, contentType);
        if (kind == DASH) dash = true;
        if (kind != HLS && kind != MP4 && kind != WEBM) return null;
        Video v = found.get(url);
        if (v != null) {
            if (v.referer.isEmpty() && referer != null) v.referer = referer;
            if (v.origin.isEmpty() && origin != null) v.origin = origin;
            return null;
        }
        if (found.size() >= KEEP) return null;
        v = new Video(url, kind, referer == null ? "" : referer, origin == null ? "" : origin, userAgent == null ? "" : userAgent, order++);
        found.put(url, v);
        return v;
    }

    List<Video> all() { return new ArrayList<Video>(found.values()); }

    Video get(String url) { return found.get(url); }

    /** The ones to offer, the best first: the main playlist, then playlists, then the file that plays or is biggest. */
    List<Video> best() {
        Set<String> children = new HashSet<String>();
        for (Video v : found.values()) if (v.master && !v.dead) children.addAll(v.children);
        List<Video> out = new ArrayList<Video>();
        for (Video v : found.values()) {
            if (v.dead || v.locked || children.contains(v.url)) continue;
            if (!v.live && !v.playing && v.seconds >= 0 && v.seconds < TINY_SECONDS) continue;
            if (v.kind != HLS && v.bytes >= 0 && v.bytes < TINY_BYTES) continue;
            out.add(v);
        }
        Collections.sort(out, new Comparator<Video>() {
            @Override public int compare(Video a, Video b) {
                int c = rank(a) - rank(b);
                if (c != 0) return c;
                c = Boolean.compare(b.playing, a.playing);
                if (c != 0) return c;
                c = Double.compare(b.seconds, a.seconds);
                if (c != 0) return c;
                c = Long.compare(b.bytes, a.bytes);
                return c != 0 ? c : a.order - b.order;
            }
        });
        return out;
    }

    private static int rank(Video v) { return v.kind == HLS ? v.master ? 0 : 1 : 2; }

    /** The line that tells two videos apart. */
    static String label(Video v) {
        StringBuilder b = new StringBuilder(v.kind == HLS ? "STREAM" : v.kind == WEBM ? "WEBM FILE" : "VIDEO FILE");
        if (v.live) b.append(", LIVE");
        else if (v.seconds >= 60) b.append(", ").append(Math.round(v.seconds / 60)).append(" MIN");
        else if (v.seconds >= 0) b.append(", ").append(Math.round(v.seconds)).append(" SEC");
        if (v.height > 0) b.append(", ").append(v.height).append('P');
        if (v.bytes >= TINY_BYTES) b.append(", ").append(Math.round(v.bytes / 1_048_576.0)).append(" MB");
        if (v.playing) b.append(", PLAYING NOW");
        return b.toString();
    }

    /** What a browser would put in Referer for a video on page, when the request itself was not seen. */
    static String refererFor(String page, String url) {
        if (page == null || !(page.startsWith("http://") || page.startsWith("https://"))) return "";
        if (page.startsWith("https://") && url.startsWith("http://")) return "";
        String mine = originOf(page);
        int hash = page.indexOf('#');
        return mine.equals(originOf(url)) ? hash < 0 ? page : page.substring(0, hash) : mine + "/";
    }

    static String originOf(String url) {
        int from = url.indexOf("://") + 3, end = from;
        while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) end++;
        return url.substring(0, end);
    }

    /**
     * The script, run in the page's top frame now and then, and its value read back. There is no JavaScript interface: a
     * page has no way to call into the app. It notes playlist addresses the page's own requests answered with, media
     * elements, and whether the page asks to decrypt.
     */
    static final String SCRIPT = "(function(){"
            + "var w=window;"
            + "if(!w.__vl){var s=w.__vl={f:[],x:false};"
            + "var note=function(u,t){try{t=String(t||'').toLowerCase();if(u&&(t.indexOf('mpegurl')>=0||t.indexOf('dash+xml')>=0)&&s.f.length<20)"
            + "s.f.push({u:String(u).slice(0,4000),t:t.slice(0,60)});}catch(e){}};"
            + "if(w.fetch){var f=w.fetch;w.fetch=function(){return f.apply(this,arguments).then(function(r){try{note(r.url,r.headers.get('content-type'))}catch(e){}return r;});};}"
            + "var o=XMLHttpRequest.prototype.send;XMLHttpRequest.prototype.send=function(){var x=this;x.addEventListener('load',function(){"
            + "try{note(x.responseURL,x.getResponseHeader('content-type'))}catch(e){}});return o.apply(this,arguments);};"
            + "document.addEventListener('encrypted',function(){s.x=true;},true);"
            + "var p=w.HTMLMediaElement&&HTMLMediaElement.prototype,k=p&&p.setMediaKeys;"
            + "if(k)p.setMediaKeys=function(m){if(m)s.x=true;return k.apply(this,arguments);};"
            + "}"
            + "var m=[];var v=document.querySelectorAll('video');"
            + "for(var i=0;i<v.length&&i<8;i++){var e=v[i],c=e.querySelector('source'),u=e.currentSrc||e.src||(c&&c.src)||'';"
            + "if(e.mediaKeys)w.__vl.x=true;"
            + "m.push({u:String(u).slice(0,4000),t:c&&c.type?String(c.type).slice(0,60):'',d:isFinite(e.duration)?e.duration:-1,"
            + "w:e.videoWidth|0,h:e.videoHeight|0,p:!e.paused&&!e.ended});}"
            + "return {m:m,f:w.__vl.f.slice(0,20),x:!!w.__vl.x};})()";

    static final String PAUSE = "(function(){var v=document.querySelectorAll('video,audio');for(var i=0;i<v.length;i++)v[i].pause();})()";

    /** Takes what SCRIPT returned on page. Returns the new videos. */
    List<Video> report(String json, String page, String userAgent) {
        List<Video> fresh = new ArrayList<Video>();
        if (json == null || json.length() > REPORT_MAX || page == null) return fresh;
        try {
            JSONObject o = new JSONObject(json);
            if (o.optBoolean("x")) locked = true;
            JSONArray f = o.optJSONArray("f");
            for (int i = 0; f != null && i < f.length() && i < 20; i++) {
                JSONObject e = f.getJSONObject(i);
                String u = e.optString("u");
                if (u.length() > REPORT_URL_MAX) continue;
                Video v = add(u, e.optString("t"), refererFor(page, u), "", userAgent);
                if (v != null) fresh.add(v);
            }
            JSONArray m = o.optJSONArray("m");
            for (Video v : found.values()) v.playing = false;
            for (int i = 0; m != null && i < m.length() && i < 8; i++) {
                JSONObject e = m.getJSONObject(i);
                String u = e.optString("u");
                if (u.length() > REPORT_URL_MAX) continue; // blob: addresses fall out in classify
                Video v = add(u, e.optString("t"), refererFor(page, u), "", userAgent);
                if (v != null) fresh.add(v);
                else v = found.get(u);
                if (v == null) continue;
                double d = e.optDouble("d", -1);
                if (d > 0) v.seconds = d;
                v.width = Math.max(v.width, Math.min(10_000, e.optInt("w")));
                v.height = Math.max(v.height, Math.min(10_000, e.optInt("h")));
                v.playing |= e.optBoolean("p");
            }
        } catch (org.json.JSONException ignored) {
            // the page changed the script's answer: nothing is taken
        }
        return fresh;
    }
}
