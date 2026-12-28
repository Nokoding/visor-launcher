package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.25 self update, the pure part: read the GitHub releases JSON, pick the newest release that Deck may install, find
 * its APK, read the SHA-256 from the release notes, and compare versions. Pure Java (org.json only), so it runs in
 * the JVM tests. Bad input never throws: parse() gives an empty list and every other method has a plain answer.
 *
 * What counts as a candidate: a release that is not a draft, is not a prerelease unless BETAS is on, and has an asset
 * called PREFIX + version + ".apk" (for example visor-launcher-v2.67.apk). A release also holds Visor Link
 * (visor-link-v*.apk and .ipa), which have different names, so they are never picked. The newest candidate is the one with the
 * highest version, not the one listed first.
 * Docs: docs/updates.md.
 */
final class UpdateModel {
    private UpdateModel() {}

    static final String REPO = "Nokoding/visor-launcher";
    /** Asset name starts. Older test releases used the second one. */
    static final String[] PREFIX = {"visor-launcher-v", "deck-v"};
    static final long MAX_APK_BYTES = 20L * 1024 * 1024;
    static final int MAX_RELEASES = 40, MAX_ASSETS = 40, MAX_NOTES = 60_000, MAX_URL = 600, MAX_NAME = 120;
    static final int CHECK_OFF = 0, CHECK_DAILY = 1, CHECK_WEEKLY = 2, CHECK_HOURLY = 3;
    /** The choices in the order the row shows them. The saved number is the mode above, so older choices keep their meaning. */
    static final String[] CHECK_NAMES = {"OFF", "HOURLY", "DAILY", "WEEKLY"};
    private static final int[] CHECK_ORDER = {CHECK_OFF, CHECK_HOURLY, CHECK_DAILY, CHECK_WEEKLY};
    /** HOURLY looks at the clock this often, since Deck home may stay open (or closed) for hours. */
    static final long HOURLY_POLL_MS = 5 * 60_000L;

    /** Which choice of the row a saved mode is. Anything unknown is DAILY. */
    static int checkIndex(int mode) {
        for (int i = 0; i < CHECK_ORDER.length; i++) if (CHECK_ORDER[i] == mode) return i;
        return checkIndex(CHECK_DAILY);
    }

    static int checkMode(int index) { return index < 0 || index >= CHECK_ORDER.length ? CHECK_DAILY : CHECK_ORDER[index]; }

    static final long HOUR_MS = 3_600_000L, DAY_MS = 24 * HOUR_MS, RETRY_MS = HOUR_MS;

    static final class Asset {
        String name = "", apiUrl = "", downloadUrl = "";
        long size;
    }

    static final class Release {
        String tag = "", title = "", notes = "";
        boolean draft, prerelease;
        final ArrayList<Asset> assets = new ArrayList<>();
    }

    /** The chosen release with its APK. versionCode is 0 when the notes do not say. */
    static final class Pick {
        Release release;
        Asset asset;
        String version = "", sha256 = "";
        long versionCode;
    }

    // ------------------------------------------------------------------ parse

    private static String str(JSONObject o, String key, int max) {
        Object v = o.opt(key);
        if (!(v instanceof String)) return "";
        String s = (String) v;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static boolean bool(JSONObject o, String key) { return Boolean.TRUE.equals(o.opt(key)); }

    private static String url(JSONObject o, String key) {
        String s = str(o, key, MAX_URL + 1);
        return s.length() <= MAX_URL && s.startsWith("https://") ? s : "";
    }

    /** The releases in a /releases answer (an array) or a /releases/latest answer (one object). Never throws, never null. */
    static List<Release> parse(String json) {
        ArrayList<Release> out = new ArrayList<>();
        if (json == null) return out;
        try {
            String t = json.trim();
            if (t.length() > 0 && t.charAt(0) == (char) 0xFEFF) t = t.substring(1).trim();
            if (t.isEmpty()) return out;
            if (t.charAt(0) == '[') {
                JSONArray a = new JSONArray(t);
                for (int i = 0; i < a.length() && out.size() < MAX_RELEASES; i++) {
                    Object o = a.opt(i);
                    if (o instanceof JSONObject) out.add(release((JSONObject) o));
                }
            } else if (t.charAt(0) == '{') {
                out.add(release(new JSONObject(t)));
            }
        } catch (Throwable ignored) {
            out.clear();
        }
        return out;
    }

    private static Release release(JSONObject o) {
        Release r = new Release();
        r.tag = str(o, "tag_name", MAX_NAME);
        r.title = str(o, "name", MAX_NAME);
        r.notes = str(o, "body", MAX_NOTES);
        r.draft = bool(o, "draft");
        r.prerelease = bool(o, "prerelease");
        Object as = o.opt("assets");
        if (as instanceof JSONArray) {
            JSONArray a = (JSONArray) as;
            for (int i = 0; i < a.length() && r.assets.size() < MAX_ASSETS; i++) {
                Object x = a.opt(i);
                if (!(x instanceof JSONObject)) continue;
                JSONObject ao = (JSONObject) x;
                String state = str(ao, "state", 30);
                if (!state.isEmpty() && !"uploaded".equals(state)) continue;
                Asset s = new Asset();
                s.name = str(ao, "name", MAX_NAME);
                s.apiUrl = url(ao, "url");
                s.downloadUrl = url(ao, "browser_download_url");
                Object sz = ao.opt("size");
                s.size = sz instanceof Number ? ((Number) sz).longValue() : 0;
                if (!s.name.isEmpty()) r.assets.add(s);
            }
        }
        return r;
    }

    // ------------------------------------------------------------------ names and versions

    /** The prefixes to try: a saved comma list when it is sane, else the default. */
    static String[] prefixes(String saved) {
        if (saved != null && !saved.trim().isEmpty() && saved.length() <= 200) {
            ArrayList<String> l = new ArrayList<>();
            for (String p : saved.split(",")) {
                String q = p.trim();
                if (q.length() >= 2 && q.length() <= 60 && q.matches("[A-Za-z0-9._-]+")) l.add(q);
            }
            if (!l.isEmpty()) return l.toArray(new String[0]);
        }
        return PREFIX;
    }

    /** True for "owner/name" with plain characters only, so it is safe inside the API address. */
    static boolean validRepo(String r) {
        if (r == null || r.length() > 201 || !r.matches("[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}")) return false;
        for (String part : r.split("/")) if (part.equals(".") || part.equals("..")) return false;
        return true;
    }

    /** The list address of a repo's releases. */
    static String releasesUrl(String repo) { return "https://api.github.com/repos/" + repo + "/releases?per_page=30"; }

    /**
     * The version in an APK asset name, or "" when the name is not an APK of this kind. "deck-v2.25.apk" with the prefix
     * "deck-v" gives "2.25". The rest after the prefix must be digits and dots with an optional "-word" ending.
     */
    static String versionOfAsset(String name, String[] prefixes) {
        if (name == null || prefixes == null || !name.endsWith(".apk")) return "";
        for (String p : prefixes) {
            if (!name.startsWith(p)) continue;
            String mid = name.substring(p.length(), name.length() - 4);
            if (mid.matches("[0-9]{1,6}(\\.[0-9]{1,6}){0,3}(-[A-Za-z0-9]{1,12})?")) return mid;
        }
        return "";
    }

    private static final Pattern VERSION = Pattern.compile("^[vV]?([0-9]{1,6}(?:\\.[0-9]{1,6}){0,3})(?:[-_ ]?([A-Za-z][A-Za-z0-9]{0,12}))?");

    /**
     * Compares two version names like "2.25" and "2.23.1" and "2.20-beta". Numbers compare part by part (a missing part is 0).
     * With the same numbers, a name with a word after it ("-beta") is lower than the plain one. Text that is not a version
     * counts as 0. Returns below 0, 0 or above 0.
     */
    static int compareVersions(String a, String b) {
        int[] x = nums(a), y = nums(b);
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int p = i < x.length ? x[i] : 0, q = i < y.length ? y[i] : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        String qa = qual(a), qb = qual(b);
        if (qa.isEmpty() && qb.isEmpty()) return 0;
        if (qa.isEmpty()) return 1;
        if (qb.isEmpty()) return -1;
        int c = qa.compareTo(qb);
        return c < 0 ? -1 : (c > 0 ? 1 : 0);
    }

    private static int[] nums(String s) {
        Matcher m = VERSION.matcher(s == null ? "" : s.trim());
        if (!m.find()) return new int[0];
        String[] p = m.group(1).split("\\.");
        int[] out = new int[p.length];
        for (int i = 0; i < p.length; i++) out[i] = Integer.parseInt(p[i]);
        return out;
    }

    private static String qual(String s) {
        Matcher m = VERSION.matcher(s == null ? "" : s.trim());
        if (!m.find() || m.group(2) == null) return "";
        return m.group(2).toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ the notes

    private static final Pattern SHA_LINE = Pattern.compile("(?im)^[ \\t>*-]*sha-?256[ \\t]*[:=]?[ \\t]*`?([0-9a-fA-F]{64})`?[ \\t]*$");
    private static final Pattern HASH_NAME = Pattern.compile("(?im)^[ \\t]*([0-9a-fA-F]{64})[ \\t]+\\*?([^ \\t\\r\\n]+)[ \\t]*$");
    private static final Pattern CODE_TEXT = Pattern.compile("(?i)version code[ \\t]+([0-9]{1,9})(?![0-9])");

    /**
     * The SHA-256 of the APK from the release notes, lowercase, or "" when the notes do not give one for this file. A release
     * holds several apps, so the line that counts is the sha256sum one with this file's name: "64 hex characters  file-name".
     * Older releases had one APK and a line "SHA-256: 64 hex characters". That form counts only when oneApk is true, and
     * several different lines of it are ambiguous.
     */
    static String sha256(String notes, String assetName, boolean oneApk) {
        if (notes == null || notes.isEmpty()) return "";
        if (assetName != null && !assetName.isEmpty()) {
            Matcher h = HASH_NAME.matcher(notes);
            while (h.find()) if (h.group(2).equals(assetName)) return h.group(1).toLowerCase(Locale.ROOT);
        }
        if (!oneApk) return "";
        Matcher m = SHA_LINE.matcher(notes);
        String found = "";
        while (m.find()) {
            String v = m.group(1).toLowerCase(Locale.ROOT);
            if (found.isEmpty()) found = v;
            else if (!found.equals(v)) return "";
        }
        return found;
    }

    /** The release's SHA256SUMS.txt address, or "". It is read only when the notes give no line for the APK. */
    static String sumsUrl(Release r) {
        if (r != null) for (Asset a : r.assets) if ("SHA256SUMS.txt".equals(a.name)) return a.downloadUrl.isEmpty() ? a.apiUrl : a.downloadUrl;
        return "";
    }

    /** The "version code N" some release notes carry, or 0. */
    static long versionCode(String notes) {
        if (notes == null) return 0;
        Matcher m = CODE_TEXT.matcher(notes);
        if (!m.find()) return 0;
        try { return Long.parseLong(m.group(1)); } catch (NumberFormatException e) { return 0; }
    }

    // ------------------------------------------------------------------ picking

    /**
     * The newest release Deck may install, or null. A candidate is not a draft, is a prerelease only when betas is on, and
     * has an asset named like prefix + version + ".apk". The highest version wins, whatever the order of the list.
     */
    static Pick newest(List<Release> releases, boolean betas, String[] prefixes) {
        Pick best = null;
        if (releases == null) return null;
        for (Release r : releases) {
            if (r == null || r.draft || (r.prerelease && !betas)) continue;
            for (Asset a : r.assets) {
                String v = versionOfAsset(a.name, prefixes);
                if (v.isEmpty() || (a.apiUrl.isEmpty() && a.downloadUrl.isEmpty())) continue;
                if (best != null && compareVersions(v, best.version) <= 0) continue;
                Pick p = new Pick();
                p.release = r;
                p.asset = a;
                p.version = v;
                p.sha256 = sha256(r.notes, a.name, apkCount(r) == 1);
                p.versionCode = versionCode(r.notes);
                best = p;
            }
        }
        return best;
    }

    private static int apkCount(Release r) {
        int n = 0;
        for (Asset a : r.assets) if (a.name.endsWith(".apk")) n++;
        return n;
    }

    /** True when the list holds an APK that only a prerelease offers, so BETAS off hid it. */
    static boolean onlyBetasHidden(List<Release> releases, String[] prefixes) {
        if (releases == null) return false;
        for (Release r : releases) {
            if (r == null || r.draft || !r.prerelease) continue;
            for (Asset a : r.assets) if (!versionOfAsset(a.name, prefixes).isEmpty()) return true;
        }
        return false;
    }

    /**
     * Is the pick newer than what is installed? The version code from the notes decides when both codes are known, because that
     * is what Android checks. Otherwise the version names decide.
     */
    static boolean isNewer(Pick p, String installedName, long installedCode) {
        if (p == null) return false;
        if (p.versionCode > 0 && installedCode > 0) return p.versionCode > installedCode;
        return compareVersions(p.version, installedName) > 0;
    }

    // ------------------------------------------------------------------ when to check

    /**
     * Is an automatic check due? mode is one of the CHECK_ numbers. lastOk is when a check last worked, lastTry
     * when one last started (a failed one waits an hour before the next try). A clock that jumped back counts as due.
     */
    static boolean due(int mode, long lastOk, long lastTry, long now) {
        if (mode != CHECK_HOURLY && mode != CHECK_DAILY && mode != CHECK_WEEKLY) return false;
        if (lastTry > 0 && lastTry <= now && now - lastTry < RETRY_MS) return false;
        if (lastOk <= 0 || lastOk > now) return true;
        return now - lastOk >= (mode == CHECK_HOURLY ? HOUR_MS : mode == CHECK_DAILY ? DAY_MS : 7 * DAY_MS);
    }
}
