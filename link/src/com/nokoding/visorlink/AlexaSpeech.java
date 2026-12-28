package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1.11: the two texts the Echo gets, the question and the message. Pure Java. Voice Monkey hands the text to Alexa as SSML
 * and fills {NAME} placeholders in, so the signs of both are taken out of anything a sender wrote.
 */
final class AlexaSpeech {
    private AlexaSpeech() {}

    static final int NAME_MAX = 40, ONE_MAX = 400, TEXT_MAX = 900, READ_MAX = 5;

    static final class Item {
        final String key, person, text;
        final long at;
        /** The same person can still have a sound of their own: an index in SOUNDS. */
        final int sound;
        Item(String key, String person, String text, int sound, long at) {
            this.key = key;
            this.person = person;
            this.text = text;
            this.sound = sound;
            this.at = at;
        }
    }

    static final String[] SOUND_NAMES = {"NONE", "BELL", "DOORBELL", "BEEP", "GAME SHOW", "CAT", "AIR HORN"};
    private static final String[] SOUNDS = {"",
            "musical/amzn_sfx_bell_short_chime_01", "home/amzn_sfx_doorbell_chime_01", "musical/amzn_sfx_electronic_beep_01",
            "ui/gameshow/amzn_ui_sfx_gameshow_positive_response_01", "animals/amzn_sfx_cat_meow_1x_01", "alarms/air_horns/air_horn_01"};

    static int sound(int i) { return i > 0 && i < SOUNDS.length ? i : 0; }

    /** What a sender wrote as plain words: no markup, no placeholders, links as "a link". */
    static String clean(String s, int max) {
        if (s == null) return "";
        String t = s.replaceAll("(?i)\\b(https?://|www\\.)\\S+", " a link ").replace("&", " and ");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < t.length(); ) {
            int c = t.codePointAt(i);
            i += Character.charCount(c);
            boolean drop = c == '<' || c == '>' || c == '{' || c == '}' || c == '*' || c == '_' || c == '`' || c == '|' || c == '~' || Character.isISOControl(c)
                    || Character.getType(c) == Character.FORMAT || Character.getType(c) == Character.SURROGATE || Character.getType(c) == Character.PRIVATE_USE;
            if (drop) b.append(' '); else b.appendCodePoint(c);
        }
        t = b.toString().replaceAll("\\s+", " ").trim();
        if (t.length() <= max) return t;
        int cut = t.lastIndexOf(' ', max);
        if (cut < max / 2) cut = Character.isHighSurrogate(t.charAt(max - 1)) ? max - 1 : max;
        return t.substring(0, cut) + ", and more";
    }

    /** The sender out of a notification title: "Sam (#general, My Server)" is Sam. */
    static String person(String title) {
        String t = title == null ? "" : title;
        int i = t.indexOf(" (#");
        if (i > 0) t = t.substring(0, i);
        t = clean(t, NAME_MAX);
        return t.isEmpty() ? "Someone" : t;
    }

    static String id(String person) { return person.toLowerCase(Locale.ROOT); }

    /** {question, message}. */
    static String[] compose(List<Item> items) {
        List<String> names = new ArrayList<>();
        int sound = 0;
        for (Item i : items) {
            if (!names.contains(i.person)) names.add(i.person);
            if (sound == 0) sound = sound(i.sound);
        }
        int n = items.size();
        String who;
        if (names.size() == 1) who = names.get(0) + (n == 1 ? " messaged you on Discord." : " sent you " + n + " messages on Discord.");
        else if (names.size() == 2) who = names.get(0) + " and " + names.get(1) + " messaged you on Discord.";
        else who = names.get(0) + ", " + names.get(1) + " and " + (names.size() - 2) + (names.size() == 3 ? " other person" : " other people") + " messaged you on Discord.";
        String ask = (sound == 0 ? "" : "<audio src=\"soundbank://soundlibrary/" + SOUNDS[sound] + "\"/> ")
                + who + (n == 1 ? " Do you want me to read it?" : " Do you want me to read them?");
        StringBuilder b = new StringBuilder();
        String last = "";
        int read = 0;
        for (Item i : items) {
            String line = (i.person.equals(last) ? "Then: " : i.person + " says: ") + i.text;
            if (!line.matches("(?s).*[.!?]$")) line += ".";
            if (read == READ_MAX || (b.length() > 0 && b.length() + line.length() > TEXT_MAX)) break;
            if (b.length() > 0) b.append(' ');
            b.append(line);
            last = i.person;
            read++;
        }
        if (read < n) b.append(" And ").append(n - read).append(" more on your phone.");
        return new String[]{ask, b.toString()};
    }
}
