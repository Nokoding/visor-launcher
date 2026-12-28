package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.40: which APK copies stay in Deck's update folder. Deck keeps a copy of the version that is installed and exactly one
 * older one (the version installed before it). Everything else goes. Names are deck-VERSION-cCODE.apk. Pure Java.
 */
final class KeepApks {
    private KeepApks() {}

    static String name(String version, long code) {
        StringBuilder v = new StringBuilder();
        if (version != null) for (int i = 0; i < version.length() && v.length() < 16; i++) {
            char c = version.charAt(i);
            if ((c >= '0' && c <= '9') || c == '.') v.append(c);
        }
        return "deck-" + (v.length() == 0 ? "0" : v.toString()) + "-c" + code + ".apk";
    }

    /** The version code in a kept name, or -1 for a name that is not one of ours. */
    static long code(String file) {
        if (file == null || !file.matches("deck-[0-9.]+-c[0-9]{1,9}\\.apk")) return -1;
        return Long.parseLong(file.substring(file.lastIndexOf("-c") + 2, file.length() - 4));
    }

    static String version(String file) {
        return code(file) < 0 ? "" : file.substring(5, file.lastIndexOf("-c"));
    }

    /** The newest kept file that is older than the installed code, or an empty string. */
    static String previous(String[] files, long installed) {
        String best = "";
        long bc = -1;
        if (files != null) for (String f : files) {
            long c = code(f);
            if (c >= 0 && c < installed && c > bc) { bc = c; best = f; }
        }
        return best;
    }

    /** Files to delete: everything but the installed copy and the one previous version. */
    static List<String> delete(String[] files, long installed) {
        ArrayList<String> out = new ArrayList<>();
        String prev = previous(files, installed);
        if (files != null) for (String f : files) if (code(f) != installed && !f.equals(prev)) out.add(f);
        return out;
    }
}
