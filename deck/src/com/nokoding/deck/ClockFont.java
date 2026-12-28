package com.nokoding.deck;

/**
 * 2.23.1: the fonts the NOTE SCENE clock can use. Pure Java. Each one is a condensed heavy OFL font in assets/fonts,
 * cut down to the digits and the colon (Saira ExtraCondensed has a reserved font name, so it is shipped whole and
 * unmodified). Licences are in docs/licenses and the README.
 */
final class ClockFont {
    private ClockFont() {}

    static final String[] NAMES = {"BARLOW CONDENSED", "OSWALD", "BIG SHOULDERS", "SAIRA EXTRA CONDENSED"};
    static final String[] FILES = {"fonts/clock-barlow.ttf", "fonts/clock-oswald.ttf", "fonts/clock-bigshoulders.ttf", "fonts/clock-saira.ttf"};
    static final int DEFAULT = 0;
    static final String PREF = "noteClockFont";

    static int clamp(int id) { return id >= 0 && id < NAMES.length ? id : DEFAULT; }

    static int next(int id, int step) {
        int n = NAMES.length;
        return ((clamp(id) + step) % n + n) % n;
    }
}
