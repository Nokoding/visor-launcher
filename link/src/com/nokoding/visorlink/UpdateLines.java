package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1.9: every line about updates, decided from what is installed, what was found, what is happening and when the last check
 * ran. INSTALLED and AVAILABLE are never mixed: a new version's number only appears beside words that say it is not the
 * one running. Pure Java.
 */
final class UpdateLines {
    static final int IDLE = 0, CHECKING = 1, DOWNLOADING = 2, CONFIRM = 3, INSTALLING = 4;
    static final int MAX_NOTES = 30, SHORT_NOTES = 5, MAX_LINE = 200;

    final String installed;
    /** The newer version the last good check found, "" when none. */
    final String newer;
    final int state, pct, behind;
    final long lastOk, lastTry, now;

    UpdateLines(String installed, String newer, int behind, int state, int pct, long lastOk, long lastTry, long now) {
        this.installed = installed;
        this.newer = newer == null ? "" : newer;
        this.behind = behind;
        this.state = state;
        this.pct = Math.max(0, Math.min(100, pct));
        this.lastOk = lastOk;
        this.lastTry = lastTry;
        this.now = now;
    }

    boolean waiting() { return !newer.isEmpty(); }

    private boolean failedCheck() { return state != CHECKING && lastTry > 0 && lastTry > lastOk; }

    /** Only after a check that worked and found nothing newer. */
    boolean upToDate() { return !waiting() && state != CHECKING && lastOk > 0 && !failedCheck(); }

    /** The home screen's UPDATES card. */
    String home() {
        if (waiting()) return "YOU HAVE " + installed + "\n" + newer + " IS READY TO INSTALL";
        if (upToDate()) return "VERSION " + installed + ". UP TO DATE";
        return "VERSION " + installed + "\n" + checked();
    }

    String checked() {
        if (state == CHECKING) return "CHECKING...";
        if (failedCheck()) return lastOk > 0 ? "LAST CHECK FAILED. LAST GOOD ONE " + ago(lastOk, now) : "LAST CHECK FAILED";
        return lastOk > 0 ? "LAST CHECKED " + ago(lastOk, now) : "NOT CHECKED YET";
    }

    /** The heading of the second card. */
    String heading() {
        if (waiting()) return "VISOR LINK " + newer;
        return upToDate() ? "VISOR LINK IS UP TO DATE" : "NEW VERSIONS";
    }

    String behindLine() { return waiting() && behind > 1 ? "YOU ARE " + behind + " VERSIONS BEHIND" : ""; }

    /** What the big button says it will do, "" when there is no button. */
    String button() {
        if (!waiting()) return "";
        switch (state) {
            case DOWNLOADING: return "DOWNLOADING " + pct + "%";
            case CONFIRM: return "INSTALL";
            case INSTALLING: return "INSTALLING";
            default: return "DOWNLOAD AND INSTALL";
        }
    }

    boolean buttonWorks() { return state == IDLE || state == CONFIRM; }

    static String notice(String installed, String newer) { return "Visor Link " + newer + " is ready. You have " + installed + "."; }

    static String ago(long then, long now) {
        long min = Math.max(0, now - then) / 60_000L;
        if (min < 1) return "JUST NOW";
        if (min < 60) return min + " MIN AGO";
        if (min < 48 * 60) return (min / 60) + " H AGO";
        return (min / 1440) + " DAYS AGO";
    }

    /** "287 KB  //  24 DEC 2026". Either half may be missing. */
    static String sizeAndDate(long bytes, String published) {
        String size = bytes <= 0 ? "" : bytes < 1_000_000 ? Math.max(1, bytes / 1000) + " KB" : String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0);
        String date = "";
        if (published != null && published.matches("\\d{4}-(0[1-9]|1[0-2])-\\d{2}(T.*)?")) {
            String[] months = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"};
            date = Integer.parseInt(published.substring(8, 10)) + " " + months[Integer.parseInt(published.substring(5, 7)) - 1] + " " + published.substring(0, 4);
        }
        return size.isEmpty() ? date : date.isEmpty() ? size : size + "  //  " + date;
    }

    /** What is new, as short plain lines: from "New" on when the notes say it, without the lines meant for installing. */
    static List<String> notes(String body) {
        List<String> all = new ArrayList<>(), fromNew = new ArrayList<>();
        boolean isNew = false;
        for (String raw : (body == null ? "" : body).split("\n")) {
            String s = raw.replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1").replaceAll("[`*]|^\\s*#+", "").trim();
            String low = s.toLowerCase(Locale.ROOT);
            if (low.startsWith("sha-256") || low.startsWith("sha256") || low.startsWith("upgrade")) break;
            if (s.isEmpty() || s.matches("[0-9a-fA-F]{64}(\\s.*)?")) continue;
            if (s.length() > MAX_LINE) s = s.substring(0, MAX_LINE - 3) + "...";
            isNew |= low.startsWith("new");
            if (all.size() < MAX_NOTES) all.add(s);
            if (isNew && fromNew.size() < MAX_NOTES) fromNew.add(s);
        }
        return fromNew.isEmpty() ? all : fromNew;
    }
}
