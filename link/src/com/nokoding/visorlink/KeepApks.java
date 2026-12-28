package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 1.3: which copies of the app's own APK to keep: the installed one and exactly one older one. Pure Java, like Deck's. */
final class KeepApks {
    private static final Pattern NAME = Pattern.compile("visor-link-([0-9.]{1,20})-c([0-9]{1,9})\\.apk");

    private KeepApks() {}

    static String name(String version, long code) {
        return "visor-link-" + version + "-c" + code + ".apk";
    }

    private static long code(String file) {
        Matcher m = file == null ? null : NAME.matcher(file);
        return m != null && m.matches() ? Long.parseLong(m.group(2)) : -1;
    }

    static String version(String file) {
        Matcher m = file == null ? null : NAME.matcher(file);
        return m != null && m.matches() ? m.group(1) : "";
    }

    /** The newest copy older than the installed one, or "". */
    static String previous(String[] files, long installed) {
        String best = "";
        if (files != null) for (String f : files) {
            long c = code(f);
            if (c > 0 && c < installed && c > code(best)) best = f;
        }
        return best;
    }

    /** The APK copies to delete. Files with other names are left alone. */
    static List<String> delete(String[] files, long installed) {
        ArrayList<String> out = new ArrayList<String>();
        String prev = previous(files, installed);
        if (files != null) for (String f : files) {
            long c = code(f);
            if (c > 0 && c != installed && !f.equals(prev)) out.add(f);
        }
        return out;
    }
}
