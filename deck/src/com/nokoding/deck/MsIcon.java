package com.nokoding.deck;

/**
 * 2.57: the icons, Google's Material Symbols (Rounded, filled, weight 400), Apache License 2.0, from the package
 * @material-symbols/svg-400 0.51.0. The path data is unchanged (docs/licenses/Apache-2.0-MaterialSymbols.txt). Their box
 * is "0 -960 960 960". Also the small SVG path reader for them. Pure Java.
 */
final class MsIcon {
    private MsIcon() {}

    static final int VOLUME_UP = 0, VOLUME_DOWN = 1, VOLUME_MUTE = 2, VOLUME_OFF = 3, PLAY = 4, PAUSE = 5, PREVIOUS = 6, NEXT = 7, MIC = 8, NOTE = 9,
            TV = 10, COMPUTER = 11, SMARTPHONE = 12, SPEAKER = 13;

    static final String[] PATHS = {
        // volume_up-fill
        "M780-481q0-94-52.5-169T590-759q-12-5-17-16t0-22q5-12 17.5-16.5t25.5.5q101 41 162.5 131T840-481q0 111-61.5 201T616-149q-13 5-25.5.5T573-165q-5-11 0-22t17-16q85-34 137.5-109T780-481ZM280-360H150q-13 0-21.5-8.5T120-390v-180q0-13 8.5-21.5T150-600h130l149-149q14-14 32.5-6.5T480-728v496q0 20-18.5 27.5T429-211L280-360Zm380-120q0 52-26 94t-73 64q-8 4-14.5-1t-6.5-13v-289q0-8 6.5-13t14.5-1q47 22 73 65t26 94Z",
        // volume_down-fill
        "M360-360H230q-13 0-21.5-8.5T200-390v-180q0-13 8.5-21.5T230-600h130l149-149q14-14 32.5-6.5T560-728v496q0 20-18.5 27.5T509-211L360-360Zm380-120q0 52-26 94t-73 64q-8 4-14.5-1t-6.5-13v-289q0-8 6.5-13t14.5-1q47 22 73 65t26 94Z",
        // volume_mute-fill
        "M440-360H310q-13 0-21.5-8.5T280-390v-180q0-13 8.5-21.5T310-600h130l149-149q14-14 32.5-6.5T640-728v496q0 20-18.5 27.5T589-211L440-360Z",
        // volume_off-fill
        "M681-188q-17 12-35.5 22T607-148q-12 5-24.5 0T565-165q-5-11 .5-22t17.5-16q15-5 28.5-12t26.5-17L473-397v165q0 20-18.5 27.5T422-211L273-360H143q-13 0-21.5-8.5T113-390v-180q0-13 8.5-21.5T143-600h126L70-799q-9-9-8.5-21.5T71-842q9-9 21.5-9t21.5 9l721 721q9 9 9 21.5T835-78q-9 9-22 9t-22-9L681-188Zm92-293q0-93-52.5-168.5T583-759q-12-5-17-16t0-22q5-12 17.5-16.5t25.5.5q101 41 162.5 130.5T833-481q0 38-7.5 75T802-334q-8 17-19.5 20.5T760-315q-11-5-16.5-14.5t.5-20.5q15-30 22-63t7-68ZM576-628q38 23 57.5 63.5T653-480v15q0 7-2 15-2 10-11 13t-17-5l-61-61q-5-5-7-10t-2-11v-91q0-9 7.5-13.5t15.5.5Zm-196-57q-5-5-5-11t5-11l42-42q14-14 32.5-6.5T473-728v100q0 10-9.5 13.5T447-618l-67-67Z",
        // play_arrow-fill
        "M320-258v-450q0-14 9-22t21-8q4 0 8 1t8 3l354 226q7 5 10.5 11t3.5 14q0 8-3.5 14T720-458L366-232q-4 2-8 3t-8 1q-12 0-21-8t-9-22Z",
        // pause-fill
        "M615-200q-24.75 0-42.37-17.63Q555-235.25 555-260v-440q0-24.75 17.63-42.38Q590.25-760 615-760h55q24.75 0 42.38 17.62Q730-724.75 730-700v440q0 24.75-17.62 42.37Q694.75-200 670-200h-55Zm-325 0q-24.75 0-42.37-17.63Q230-235.25 230-260v-440q0-24.75 17.63-42.38Q265.25-760 290-760h55q24.75 0 42.38 17.62Q405-724.75 405-700v440q0 24.75-17.62 42.37Q369.75-200 345-200h-55Z",
        // skip_previous-fill
        "M220-270v-420q0-13 8.5-21.5T250-720q13 0 21.5 8.5T280-690v420q0 13-8.5 21.5T250-240q-13 0-21.5-8.5T220-270Zm473-3L430-455q-7-5-10-11.5t-3-13.5q0-7 3-13.5t10-11.5l263-182q4-3 8-4.5t9-1.5q12 0 21 8t9 22v366q0 14-9 22t-21 8q-5 0-9-1.5t-8-4.5Z",
        // skip_next-fill
        "M680-270v-420q0-13 8.5-21.5T710-720q13 0 21.5 8.5T740-690v420q0 13-8.5 21.5T710-240q-13 0-21.5-8.5T680-270Zm-460-27v-366q0-14 9-22t21-8q5 0 9 1.5t8 4.5l263 182q7 5 10 11.5t3 13.5q0 7-3 13.5T530-455L267-273q-4 3-8 4.5t-9 1.5q-12 0-21-8t-9-22Z",
        // mic-fill
        "M408-453.92q-29-30.91-29-75.08v-251q0-41.67 29.44-70.83Q437.88-880 479.94-880t71.56 29.17Q581-821.67 581-780v251q0 44.17-29 75.08Q523-423 480-423t-72-30.92ZM450-150v-106q-96-11-166.5-77.5T202-498q-2-12.85 6.59-21.93 8.6-9.07 21.5-9.07 12.91 0 21.41 9t10.5 22q12 81 74.71 132.5Q399.42-314 479.65-314q81.35 0 143.85-51.5T698-498q2-13 10.68-22 8.67-9 21.5-9 12.82 0 21.32 9.07 8.5 9.08 6.5 21.93-11 97-81 164t-167 78v106q0 12.75-8.68 21.37-8.67 8.63-21.5 8.63-12.82 0-21.32-8.63-8.5-8.62-8.5-21.37Z",
        // music_note-fill
        "M286.5-163.5Q243-207 243-270t43.5-106.5Q330-420 393-420q28 0 50.5 8t39.5 22v-420q0-13 8.5-21.5T513-840h174q13 0 21.5 8.5T717-810v75q0 13-8.5 21.5T687-705H543v435q0 63-43.5 106.5T393-120q-63 0-106.5-43.5Z",
        // tv-fill
        "M140-200q-24 0-42-18t-18-42v-520q0-24 18-42t42-18h680q24 0 42 18t18 42v520q0 24-18 42t-42 18H630v50q0 13-8.5 21.5T600-120H360q-13 0-21.5-8.5T330-150v-50H140Z",
        // computer-fill
        "M70-120q-13 0-21.5-8.5T40-150q0-13 8.5-21.5T70-180h820q13 0 21.5 8.5T920-150q0 13-8.5 21.5T890-120H70Zm70-120q-24 0-42-18t-18-42v-480q0-24 18-42t42-18h680q24 0 42 18t18 42v480q0 24-18 42t-42 18H140Z",
        // mobile-fill
        "M260-40q-25 0-42.5-17.5T200-100v-760q0-24 18-42t42-18h438q25 0 42.5 17.5T758-860v150q18 3 30 17t12 32v74q0 19-12 33t-30 17v437q0 25-17.5 42.5T698-40H260Zm240-689q9-9 9-21t-9-21q-9-9-21-9t-21 9q-9 9-9 21t9 21q9 9 21 9t21-9Z",
        // speaker-fill
        "M700-80H260q-25 0-42.5-17.5T200-140v-680q0-25 17.5-42.5T260-880h440q25 0 42.5 17.5T760-820v680q0 25-17.5 42.5T700-80ZM535-626q22-22 22-54t-22-54q-22-22-54-22t-54 22q-22 22-22 54t22 54q22 22 54 22t54-22Zm61.5 382.5Q644-291 644-360t-47.5-116.5Q549-524 480-524t-116.5 47.5Q316-429 316-360t47.5 116.5Q411-196 480-196t116.5-47.5Zm-190-43Q376-317 376-360t30.5-73.5Q437-464 480-464t73.5 30.5Q584-403 584-360t-30.5 73.5Q523-256 480-256t-73.5-30.5Z"
    };

    /** Where the reader puts a path. Quadratic curves arrive as cubic ones. */
    interface Sink {
        void move(float x, float y);
        void line(float x, float y);
        void cubic(float x1, float y1, float x2, float y2, float x, float y);
        void close();
    }

    /** The speaker of a volume level: unknown (-1) and 0 are off, up to 33 is low. */
    static int forVolume(int volume) {
        return volume <= 0 ? VOLUME_OFF : volume <= 33 ? VOLUME_DOWN : VOLUME_UP;
    }

    /** 2.58: the icon of a Spotify device type. Anything unknown is a speaker. The phone is Material's "mobile", once "smartphone". */
    static int forDevice(String type) {
        return "TV".equalsIgnoreCase(type) ? TV : "Computer".equalsIgnoreCase(type) ? COMPUTER : "Smartphone".equalsIgnoreCase(type) ? SMARTPHONE : SPEAKER;
    }

    /** Units to move an icon sideways so that the speaker body stays put between levels. Some are drawn further right. */
    static float shift(int icon) {
        return icon == VOLUME_DOWN ? -80f : icon == VOLUME_MUTE ? -160f : 0f;
    }

    /** Reads M L H V Q T C and Z, absolute and relative. Anything else is an error. */
    static void read(String d, Sink out) {
        int[] i = {0};
        char cmd = 0;
        float x = 0, y = 0, sx = 0, sy = 0, qx = 0, qy = 0;
        boolean quad = false;
        while (true) {
            skip(d, i);
            if (i[0] >= d.length()) return;
            char c = d.charAt(i[0]);
            if (Character.isLetter(c)) {
                cmd = c;
                i[0]++;
            } else if (cmd == 0 || cmd == 'z' || cmd == 'Z') {
                throw new IllegalArgumentException("a number without a command");
            }
            boolean rel = Character.isLowerCase(cmd);
            float ox = rel ? x : 0, oy = rel ? y : 0;
            boolean wasQuad = quad;
            quad = false;
            switch (Character.toUpperCase(cmd)) {
                case 'M':
                    x = ox + num(d, i);
                    y = oy + num(d, i);
                    sx = x;
                    sy = y;
                    out.move(x, y);
                    cmd = rel ? 'l' : 'L';   // more pairs are lines
                    break;
                case 'L':
                    x = ox + num(d, i);
                    y = oy + num(d, i);
                    out.line(x, y);
                    break;
                case 'H':
                    x = ox + num(d, i);
                    out.line(x, y);
                    break;
                case 'V':
                    y = oy + num(d, i);
                    out.line(x, y);
                    break;
                case 'C': {
                    float x1 = ox + num(d, i), y1 = oy + num(d, i), x2 = ox + num(d, i), y2 = oy + num(d, i);
                    x = ox + num(d, i);
                    y = oy + num(d, i);
                    out.cubic(x1, y1, x2, y2, x, y);
                    break;
                }
                case 'Q':
                case 'T': {
                    if (Character.toUpperCase(cmd) == 'Q') {
                        qx = ox + num(d, i);
                        qy = oy + num(d, i);
                    } else {
                        qx = wasQuad ? 2 * x - qx : x;
                        qy = wasQuad ? 2 * y - qy : y;
                    }
                    float ex = ox + num(d, i), ey = oy + num(d, i);
                    out.cubic(x + (qx - x) * 2 / 3f, y + (qy - y) * 2 / 3f, ex + (qx - ex) * 2 / 3f, ey + (qy - ey) * 2 / 3f, ex, ey);
                    x = ex;
                    y = ey;
                    quad = true;
                    break;
                }
                case 'Z':
                    out.close();
                    x = sx;
                    y = sy;
                    break;
                default:
                    throw new IllegalArgumentException("command " + cmd);
            }
        }
    }

    private static void skip(String d, int[] i) {
        while (i[0] < d.length() && (d.charAt(i[0]) == ' ' || d.charAt(i[0]) == ',')) i[0]++;
    }

    /** One number. A sign or a second dot starts the next one: "0-13 8.5-21.5", ".5.5". */
    private static float num(String d, int[] i) {
        skip(d, i);
        int from = i[0], at = from;
        if (at < d.length() && (d.charAt(at) == '-' || d.charAt(at) == '+')) at++;
        boolean dot = false;
        while (at < d.length()) {
            char c = d.charAt(at);
            if (c >= '0' && c <= '9') at++;
            else if (c == '.' && !dot) {
                dot = true;
                at++;
            } else break;
        }
        i[0] = at;
        return Float.parseFloat(d.substring(from, at));
    }
}
