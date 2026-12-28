package com.nokoding.visorlink;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.3 self update, the pure part: read the GitHub releases JSON of the public repo, pick the newest release with a
 * visor-link-vX.Y.apk asset, and find the SHA-256 of that file. One release holds several files (the TV app, this app, the
 * iPhone app), so the file's own name decides both the version and the checksum, never the tag. The checksum is a line as
 * sha256sum prints it, "64 hex digits, spaces, file name", in the release notes or in the SHA256SUMS.txt asset. Drafts are
 * skipped. Bad input never throws.
 */
final class ReleasePick {
    static final String REPO = "Nokoding/visor-launcher";
    static final String PREFIX = "visor-link-v";
    static final String SUMS = "SHA256SUMS.txt";
    static final long MAX_APK_BYTES = 20L * 1024 * 1024;
    static final int PER_PAGE = 100, MAX_PAGES = 3, MAX_JSON = 4_000_000, MAX_SUMS = 100_000;
    static final long HOUR_MS = 3_600_000L, DAY_MS = 24 * HOUR_MS;

    private ReleasePick() {}

    static final class Pick {
        String version = "", sha256 = "", url = "", sumsUrl = "", notes = "", published = "";
        long size;
    }

    static String pageUrl(int page) {
        return "https://api.github.com/repos/" + REPO + "/releases?per_page=" + PER_PAGE + "&page=" + page;
    }

    /** The number of releases in one answer, -1 when it is not a list. */
    static int count(String json) {
        try {
            return new JSONArray(json).length();
        } catch (Exception e) {
            return -1;
        }
    }

    /** The version in an asset name ("visor-link-v1.3.apk" gives "1.3"), or "". */
    static String versionOfAsset(String name) {
        if (name == null || !name.startsWith(PREFIX) || !name.endsWith(".apk")) return "";
        String mid = name.substring(PREFIX.length(), name.length() - 4);
        return mid.matches("[0-9]{1,6}(\\.[0-9]{1,6}){0,3}") ? mid : "";
    }

    /** Numbers compare part by part, a missing part is 0. */
    static int compareVersions(String a, String b) {
        String[] x = a == null ? new String[0] : a.split("\\."), y = b == null ? new String[0] : b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = num(x, i), q = num(y, i);
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private static int num(String[] a, int i) {
        if (i >= a.length || !a[i].matches("[0-9]{1,9}")) return 0;
        return Integer.parseInt(a[i]);
    }

    /** The APK's name for a version, the line the checksum is looked up by. */
    static String assetName(String version) { return PREFIX + version + ".apk"; }

    /**
     * The SHA-256 of one file, lowercase, from lines like "0123...cdef  visor-link-v1.17.apk" (a "*" before the name is
     * fine). "" when no line names the file, or two lines give it different checksums.
     */
    static String sha256(String text, String file) {
        String found = "";
        if (text == null || file == null || file.isEmpty()) return found;
        Matcher m = Pattern.compile("(?m)^[ \\t]*([0-9a-fA-F]{64})[ \\t]+\\*?" + Pattern.quote(file) + "[ \\t\\r]*$").matcher(text);
        while (m.find()) {
            String v = m.group(1).toLowerCase(java.util.Locale.ROOT);
            if (found.isEmpty()) found = v;
            else if (!found.equals(v)) return "";
        }
        return found;
    }

    /** The highest visor-link version in one page of releases, or best when nothing there beats it. */
    static Pick newest(String json, Pick best) {
        if (json == null) return best;
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject r = a.optJSONObject(i);
                if (r == null || Boolean.TRUE.equals(r.opt("draft"))) continue;
                JSONArray assets = r.optJSONArray("assets");
                if (assets == null) continue;
                String notes = r.opt("body") instanceof String ? (String) r.opt("body") : "";
                for (int k = 0; k < assets.length(); k++) {
                    JSONObject as = assets.optJSONObject(k);
                    if (as == null) continue;
                    String v = versionOfAsset(as.optString("name", ""));
                    String url = as.optString("url", "");
                    if (v.isEmpty() || !url.startsWith("https://")) continue;
                    if (best != null && compareVersions(v, best.version) <= 0) continue;
                    Pick p = new Pick();
                    p.version = v;
                    p.url = url;
                    p.size = as.optLong("size", 0);
                    p.sha256 = sha256(notes, assetName(v));
                    p.sumsUrl = assetUrl(assets, SUMS);
                    p.notes = notes.length() > 6000 ? notes.substring(0, 6000) : notes;
                    p.published = r.optString("published_at", "");
                    best = p;
                }
            }
        } catch (Exception e) {
            return best;
        }
        return best;
    }

    private static String assetUrl(JSONArray assets, String name) {
        for (int k = 0; k < assets.length(); k++) {
            JSONObject as = assets.optJSONObject(k);
            if (as != null && name.equals(as.optString("name", "")) && as.optString("url", "").startsWith("https://")) return as.optString("url", "");
        }
        return "";
    }

    /** Adds every released version in this page that is newer than installedName. Their count says how far behind. */
    static void newerThan(String json, String installedName, java.util.Set<String> into) {
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject r = a.optJSONObject(i);
                JSONArray assets = r == null || Boolean.TRUE.equals(r.opt("draft")) ? null : r.optJSONArray("assets");
                for (int k = 0; assets != null && k < assets.length(); k++) {
                    JSONObject as = assets.optJSONObject(k);
                    String v = as == null ? "" : versionOfAsset(as.optString("name", ""));
                    if (!v.isEmpty() && compareVersions(v, installedName) > 0) into.add(v);
                }
            }
        } catch (Exception e) {
            // the newest is still named, only the count is short
        }
    }

    /** The version in the file name decides. Android still checks the version code of the downloaded file. */
    static boolean isNewer(Pick p, String installedName) {
        return p != null && compareVersions(p.version, installedName) > 0;
    }

    /** Android runs an hourly job a little early or late, so an hour is counted from this. */
    static final long HOURLY_MS = 40 * 60_000L;

    /** One automatic check a day, or about one an hour. A failed one is tried again after about an hour. */
    static boolean due(boolean auto, boolean hourly, long lastOk, long lastTry, long now) {
        if (!auto) return false;
        if (lastTry > 0 && lastTry <= now && now - lastTry < (hourly ? HOURLY_MS : HOUR_MS)) return false;
        return lastOk <= 0 || lastOk > now || now - lastOk >= (hourly ? HOURLY_MS : DAY_MS);
    }
}
