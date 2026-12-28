package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.65: takes private things out of the text of a TV report: Bluetooth and network addresses, device names, tokens,
 * codes, passwords and the words of notes. Pure Java. It cuts too much rather than too little.
 */
final class TvStepScrub {
    private TvStepScrub() {}

    private static final Pattern MAC = Pattern.compile("(?i)\\b(?:[0-9a-f]{2}|xx)(?:[:_-](?:[0-9a-f]{2}|xx)){5}\\b");
    private static final Pattern IP4 = Pattern.compile("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b");
    private static final Pattern IP6 = Pattern.compile("(?i)\\b(?:[0-9a-f]{1,4}:){3,7}[0-9a-f]{1,4}\\b|\\b(?:[0-9a-f]{1,4}:){1,6}:(?:[0-9a-f]{1,4})?(?:%\\w+)?");
    /** What follows a device address on its line is its name, after a bracket such as [ LE ]. */
    private static final Pattern AFTER_ADDRESS = Pattern.compile("(\\[ADDRESS\\](?:\\s*\\[[^\\]]*\\])?)[^\\n]*");
    private static final Pattern NAMED = Pattern.compile("(?i)\\b((?:device ?|remote ?|alias ?|bt ?|friendly ?|user ?)?(?:name|alias)|ssid)(\\s*[:=]\\s*)([^\\n,;}]+)");
    private static final Pattern SECRET = Pattern.compile("(?i)\\b(token|password|passwd|psk|secret|passkey|pin|code|key|title|text|sender|message|body)(\"?\\s*[:=]\\s*)([^\\n]+)");
    private static final Pattern LONG = Pattern.compile("(?<![A-Za-z0-9+/=_-])(?=[A-Za-z0-9+/=_-]*\\d)(?=[A-Za-z0-9+/=_-]*[A-Za-z])[A-Za-z0-9+/=_-]{16,}");
    private static final Pattern SIX = Pattern.compile("(?i)((?:pair|passkey|code|pin)[^\\n]{0,40}?)\\b\\d{6}\\b");

    /** names: device and phone names Deck knows. Names found in the text itself are taken out everywhere too. */
    static String clean(String text, Collection<String> names) {
        if (text == null) return "";
        List<String> all = new ArrayList<>();
        if (names != null) all.addAll(names);
        Matcher m = NAMED.matcher(text);
        while (m.find()) all.add(m.group(3).trim().replace("\"", ""));
        String s = text;
        all.sort((a, b) -> Integer.compare(b == null ? 0 : b.length(), a == null ? 0 : a.length()));
        for (String n : all) {
            if (n == null || n.trim().length() < 3 || "null".equalsIgnoreCase(n.trim())) continue;
            s = Pattern.compile(Pattern.quote(n.trim()), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(s).replaceAll("[NAME]");
        }
        s = MAC.matcher(s).replaceAll("[ADDRESS]");
        s = AFTER_ADDRESS.matcher(s).replaceAll("$1");
        s = IP4.matcher(s).replaceAll("[IP]");
        s = IP6.matcher(s).replaceAll("[IP]");
        s = NAMED.matcher(s).replaceAll("$1$2[NAME]");
        s = SECRET.matcher(s).replaceAll("$1$2[HIDDEN]");
        s = SIX.matcher(s).replaceAll("$1[HIDDEN]");
        return LONG.matcher(s).replaceAll("[HIDDEN]");
    }
}
