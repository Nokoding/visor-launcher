package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * 1.5: what another app's share or open intent asks for, treated as untrusted. Only content addresses are taken: a file
 * address could point at Visor Link's own private files. Pure Java; MainActivity reads the Intent and hands it over.
 */
final class ZipShare {
    private ZipShare() {}

    static final String SEND = "android.intent.action.SEND", SEND_MULTIPLE = "android.intent.action.SEND_MULTIPLE",
            VIEW = "android.intent.action.VIEW";
    static final int MAX = 10, MAX_NAME = 80;

    /** True when this intent hands over files: a share, or opening a content address. */
    static boolean wants(String action, String data) {
        return SEND.equals(action) || SEND_MULTIPLE.equals(action) || (VIEW.equals(action) && content(data));
    }

    private static boolean content(String uri) {
        return uri != null && uri.length() <= 2000 && uri.regionMatches(true, 0, "content://", 0, 10);
    }

    /** The files to take: streams is the EXTRA_STREAM list (one or many), data the intent's address. */
    static List<String> pick(String action, String data, List<String> streams) {
        LinkedHashSet<String> out = new LinkedHashSet<String>();
        if (VIEW.equals(action)) {
            if (content(data)) out.add(data);
        } else if (SEND.equals(action) || SEND_MULTIPLE.equals(action)) {
            if (streams != null) for (String s : streams) if (content(s) && out.size() < MAX) out.add(s);
        }
        return new ArrayList<String>(out);
    }

    /** The name another app gave, safe to show: no folders, no control or direction marks, not too long. */
    static String name(String given) {
        String s = given == null ? "" : given;
        s = s.substring(Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\')) + 1);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < MAX_NAME; ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            int t = Character.getType(c);
            if (t != Character.CONTROL && t != Character.FORMAT && t != Character.SURROGATE && t != Character.LINE_SEPARATOR
                    && t != Character.PARAGRAPH_SEPARATOR) b.appendCodePoint(c);
        }
        String n = b.toString().trim();
        while (n.startsWith(".")) n = n.substring(1);
        if (n.isEmpty()) return "pack.zip";
        return n.toLowerCase(Locale.ROOT).endsWith(".zip") ? n : n + ".zip";
    }
}
