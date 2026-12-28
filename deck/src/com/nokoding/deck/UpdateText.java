package com.nokoding.deck;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

/**
 * 2.25 self update: every sentence the updater shows, in one pure class so the tests can read them. All text is in the
 * HUD's capitals, short and plain. No message here is ever built from a token, an address or an exception message.
 */
final class UpdateText {
    private UpdateText() {}

    static final String ADB_INSTALL_ALLOW = "adb shell appops set com.nokoding.deck REQUEST_INSTALL_PACKAGES allow";
    static final String ADB_INSTALL_DEFAULT = "adb shell appops set com.nokoding.deck REQUEST_INSTALL_PACKAGES default";

    // The PackageInstaller status codes, copied so this class stays free of Android types.
    static final int ST_PENDING = -1, ST_SUCCESS = 0, ST_FAILURE = 1, ST_BLOCKED = 2, ST_ABORTED = 3, ST_INVALID = 4,
            ST_CONFLICT = 5, ST_STORAGE = 6, ST_INCOMPATIBLE = 7, ST_TIMEOUT = 8;

    // The phases the service reports.
    static final int IDLE = 0, CHECKING = 1, DOWNLOADING = 2, READY = 3, INSTALLING = 4;

    static boolean busy(int phase) { return phase == CHECKING || phase == DOWNLOADING || phase == INSTALLING; }

    // ------------------------------------------------------------------ network

    /** A sentence for an HTTP answer that was not 200. */
    static String httpError(int code, boolean rateLimited) {
        if (rateLimited) return "GITHUB SAYS TOO MANY REQUESTS (THE LIMIT IS 60 AN HOUR). TRY AGAIN LATER.";
        if (code == 401 || code == 403) return "GITHUB REFUSED THE REQUEST.";
        if (code == 404) return "REPO OR RELEASE NOT FOUND.";
        if (code >= 500 && code < 600) return "GITHUB HAS A PROBLEM RIGHT NOW (ERROR " + code + "). TRY AGAIN LATER.";
        return "GITHUB ANSWERED WITH ERROR " + code + ".";
    }

    /** A sentence for a network exception. Never uses the exception's own message. */
    static String netError(Throwable t) {
        if (t instanceof SocketTimeoutException) return "GITHUB DID NOT ANSWER IN 8 SECONDS.";
        if (t instanceof UnknownHostException) return "NO INTERNET, OR THE NAME GITHUB.COM DID NOT RESOLVE.";
        if (t instanceof javax.net.ssl.SSLException) return "THE SECURE CONNECTION TO GITHUB FAILED. CHECK THE TV'S DATE AND TIME.";
        if (t instanceof IOException) return "THE CONNECTION TO GITHUB BROKE.";
        return "THE UPDATE CHECK FAILED.";
    }

    // ------------------------------------------------------------------ install

    /**
     * A sentence for a PackageInstaller status. androidMsg is the text Android sends along (it names the reason for a
     * failure, for example INSTALL_FAILED_UPDATE_INCOMPATIBLE), or null.
     */
    static String installStatus(int status, String androidMsg) {
        String m = androidMsg == null ? "" : androidMsg.toUpperCase(java.util.Locale.ROOT);
        switch (status) {
            case ST_SUCCESS: return "INSTALLED.";
            case ST_PENDING: return "ANDROID WANTS YOU TO CONFIRM THE INSTALL.";
            case ST_BLOCKED: return "ANDROID BLOCKED THE INSTALL. ALLOW IT WITH: " + ADB_INSTALL_ALLOW;
            case ST_ABORTED: return "THE INSTALL WAS CANCELLED.";
            case ST_STORAGE: return "NOT ENOUGH SPACE ON THE BOX FOR THE UPDATE.";
            case ST_TIMEOUT: return "ANDROID TOOK TOO LONG. TRY INSTALL NOW AGAIN.";
            case ST_INCOMPATIBLE: return "THE UPDATE IS NOT SIGNED WITH THE SAME KEY AS THIS VISOR, SO ANDROID REFUSED IT.";
            default: break;
        }
        if (m.contains("UPDATE_INCOMPATIBLE") || m.contains("SIGNATURE") || m.contains("CERTIFICATE")) return "THE UPDATE IS NOT SIGNED WITH THE SAME KEY AS THIS VISOR, SO ANDROID REFUSED IT.";
        if (m.contains("VERSION_DOWNGRADE")) return "THE UPDATE IS NOT NEWER THAN THIS VISOR, SO ANDROID REFUSED IT.";
        if (m.contains("INSUFFICIENT_STORAGE")) return "NOT ENOUGH SPACE ON THE BOX FOR THE UPDATE.";
        if (status == ST_INVALID) return "ANDROID SAYS THE FILE IS NOT A VALID APK.";
        if (status == ST_CONFLICT) return "ANDROID SAYS THE UPDATE CONFLICTS WITH THE INSTALLED APP.";
        return "ANDROID COULD NOT INSTALL THE UPDATE (CODE " + status + ").";
    }

    static final String NEED_INSTALL_APPOP = "ANDROID DOES NOT LET VISOR INSTALL APPS YET. ALLOW IT ONCE WITH: " + ADB_INSTALL_ALLOW;
    static final String NO_SHA = "THE RELEASE NOTES HAVE NO SHA-256 LINE FOR THIS FILE, SO VISOR WILL NOT INSTALL IT.";
    static final String SHA_BAD = "THE DOWNLOAD DID NOT MATCH THE SHA-256 IN THE RELEASE NOTES. IT WAS DELETED.";
    static final String TOO_BIG = "THE UPDATE FILE IS TOO BIG (THE LIMIT IS 20 MB).";
    static final String NO_SPACE = "NOT ENOUGH FREE SPACE FOR THE DOWNLOAD.";
    static final String NOT_DECK = "THE DOWNLOADED FILE IS NOT AN APK OF THIS APP, SO IT WAS DELETED.";
    static final String WRONG_KEY = "THE DOWNLOAD IS NOT SIGNED WITH THE SAME KEY AS THIS VISOR. IT WAS DELETED.";
    static final String NOT_NEWER = "THE DOWNLOAD IS NOT NEWER THAN THIS VISOR. IT WAS DELETED.";
    static final String NOT_IN_BUILD = "THIS BUILD HAS NO INTERNET PERMISSION, SO THE UPDATER IS OFF.";
    static final String UP_TO_DATE = "UP TO DATE.";
    static final String NO_APK = "NO RELEASE WITH A VISOR APK WAS FOUND.";
    static final String ONLY_BETAS = "ONLY TEST BUILDS WERE FOUND. TURN BETAS ON TO SEE THEM.";
    static final String BAD_ANSWER = "GITHUB SENT AN ANSWER VISOR COULD NOT READ.";
    static final String NO_ANSWER = "ANDROID DID NOT ANSWER THE INSTALL. TRY INSTALL NOW AGAIN.";

    // ------------------------------------------------------------------ the Setup rows

    /** The one line on the SYSTEM tab next to the UPDATES row. */
    static String summary(boolean available, int phase, String latest, boolean failed) {
        if (!available) return "NOT IN THIS BUILD";
        switch (phase) {
            case CHECKING: return "CHECKING";
            case DOWNLOADING: return "DOWNLOADING";
            case INSTALLING: return "INSTALLING";
            case READY: return (latest == null || latest.isEmpty() ? "AN UPDATE" : latest) + " READY";
            default: break;
        }
        return failed ? "NEEDS A LOOK" : "OK";
    }

    /** The status row text: the versions, what is happening, and when the last check worked. */
    static String status(boolean available, int phase, int pct, String installed, String latest, String msg, long lastOk, long now) {
        return status(available, phase, pct, installed, latest, msg, lastOk, 0, now, 0, "");
    }

    /** 2.57: INSTALLED first, then the new version with its size and what is new, then what is happening. */
    static String status(boolean available, int phase, int pct, String installed, String latest, String msg, long lastOk, long lastTry, long now,
                         long size, String notes) {
        if (!available) return NOT_IN_BUILD;
        StringBuilder b = new StringBuilder();
        String have = installed == null || installed.isEmpty() ? "?" : installed;
        b.append("INSTALLED: VISOR ").append(have).append(".  ");
        boolean newer = latest != null && !latest.isEmpty() && UpdateModel.compareVersions(latest, have) > 0;
        boolean failedCheck = phase != CHECKING && lastTry > lastOk;
        if (newer) {
            b.append("NEW: VISOR ").append(latest);
            if (size > 0) b.append(", ").append(String.format(java.util.Locale.ROOT, "%.1f MB", size / 1_000_000.0));
            b.append(". ");
            if (notes != null && !notes.isEmpty()) b.append(notes).append("  ");
        } else if (phase == IDLE && lastOk > 0 && !failedCheck) {
            b.append("VISOR IS UP TO DATE. ");
            if (UP_TO_DATE.equals(msg)) msg = "";
        } else if (phase == IDLE && lastOk <= 0 && !failedCheck) {
            b.append("NOT CHECKED YET. ");
        }
        switch (phase) {
            case CHECKING: b.append("CHECKING GITHUB."); break;
            case DOWNLOADING: b.append("DOWNLOADING ").append(Math.max(0, Math.min(100, pct))).append("%."); break;
            case READY: b.append("READY TO INSTALL."); if (msg != null && !msg.isEmpty()) b.append(' ').append(msg); break;
            case INSTALLING: b.append(msg == null || msg.isEmpty() ? "INSTALLING." : msg); break;
            default: b.append(msg == null || msg.isEmpty() ? "" : msg); break;
        }
        if (failedCheck) b.append("  LAST CHECK FAILED.");
        if (lastOk > 0 && phase != CHECKING) b.append(failedCheck ? "  LAST GOOD CHECK " : "  LAST CHECK ").append(PairBook.ago(lastOk, now)).append('.');
        return b.toString().trim();
    }

    /** What is new as one short line: up to four lines of the release notes, from "New" on, without the install lines. */
    static String news(String body) {
        StringBuilder all = new StringBuilder(), fromNew = new StringBuilder();
        int a = 0, n = 0;
        boolean isNew = false;
        for (String raw : (body == null ? "" : body).split("\n")) {
            String s = raw.replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1").replaceAll("[`*]|^\\s*[#-]+", "").trim();
            String low = s.toLowerCase(java.util.Locale.ROOT);
            if (low.startsWith("sha-256") || low.startsWith("sha256") || low.startsWith("checksum") || low.startsWith("upgrade") || low.matches("[0-9a-f]{64}.*")) break;
            if (s.isEmpty()) continue;
            if (s.length() > 90) s = s.substring(0, 87) + "...";
            isNew |= low.startsWith("new");
            if (a < 4) { all.append(a++ > 0 ? " " : "").append(s); }
            if (isNew && n < 4) { fromNew.append(n++ > 0 ? " " : "").append(s); }
        }
        return (n > 0 ? fromNew : all).toString().toUpperCase(java.util.Locale.ROOT);
    }
}
