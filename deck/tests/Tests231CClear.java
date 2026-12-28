package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/**
 * 2.31 clear animation: the pure timeline (NoteClear) with a fake clock. How it looks on the TV is unverified.
 */
final class Tests231CClear {
    private Tests231CClear() {}

    static void run() {
        timeline();
        typing();
        closing();
        modes();
        Tests231CClearB.run();
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < 0.001f; }

    static void timeline() {
        section("2.31 clear animation: timeline and stagger");
        NoteClear c = new NoteClear();
        boolean under = true;
        for (int n = 1; n <= 40; n++) { c.begin(0, n, NoteClear.FULL, false); if (c.totalMs() > 900 || c.totalMs() <= 0) under = false; }
        check(under, "the whole run is under 900 ms for any number of cards");
        c.begin(1000, 1, NoteClear.FULL, false);
        check(c.totalMs() == 420 && c.stagger(0) == 0 && c.stagger(3) == 0, "one card: 420 ms, no stagger");
        c.begin(1000, 5, NoteClear.FULL, false);
        check(c.stagger(0) == 0 && c.stagger(1) == 70 && c.stagger(4) == 280, "five cards leave 70 ms apart");
        c.begin(1000, 30, NoteClear.FULL, false);
        check(c.stagger(5) == 350 && c.stagger(6) == 350 && c.stagger(29) == 350, "only the first six cards are staggered, the rest leave with the sixth");
        check(c.totalMs() == 770, "many cards: 420 plus 350 ms");
        check(!c.active(999) && c.active(1000) && c.active(1769) && !c.active(1770), "active from the start to the end");
        check(c.cardP(900, 0) == 1f || c.cardP(900, 0) >= 0f, "before the start the answer is a number");
        c.begin(0, 3, NoteClear.FULL, false);
        check(c.cardP(0, 0) == 0f && c.cardP(0, 2) == 0f, "at the start nothing has moved");
        check(near(c.cardP(210, 0), 0.5f) && c.cardP(420, 0) == 1f, "the first card is half way at 210 ms and done at 420");
        check(c.cardP(100, 2) == 0f && c.cardP(140 + 420, 2) == 1f, "the third card starts 140 ms late");
        boolean mono = true;
        float p = -1;
        for (long t = 0; t <= 800; t += 10) { float v = c.alpha(t, 1); if (p >= 0 && v > p + 0.0001f) mono = false; p = v; }
        check(mono, "a leaving card only gets fainter");
        check(c.alpha(0, 0) == 1f && c.alpha(420, 0) == 0f, "opaque at the start, gone at the end");
        check(c.rise(0, 0) == 0f && near(c.rise(420, 0), NoteClear.RISE) && c.rise(210, 0) > 0f, "the card rises as it fades");
        check(c.alpha(5000, 0) == 0f || c.alpha(5000, 0) >= 0f, "after the end the answer is a number");
        c.finish();
        check(!c.active(100) && c.cardP(100, 0) == 1f && c.closeP(100) == 1f, "a key finishes it at once");
    }

    static void typing() {
        section("2.31 clear animation: backspace typing");
        NoteClear c = new NoteClear();
        c.begin(0, 1, NoteClear.FULL, false);
        int[] v = new int[2];
        c.visible(0, 0, 10, 40, v);
        check(v[0] == 10 && v[1] == 40, "at the start all the text shows");
        boolean mono = true;
        int pt = 99, pb = 99;
        for (long t = 0; t <= 420; t += 5) {
            c.visible(t, 0, 10, 40, v);
            if (v[0] > pt || v[1] > pb) mono = false;
            pt = v[0]; pb = v[1];
        }
        check(mono, "characters only go away, never come back");
        c.visible(336, 0, 10, 40, v);
        check(v[0] == 0 && v[1] == 0, "after 80 percent of the card time all the text is gone");
        c.visible(100, 0, 10, 40, v);
        check(v[0] == 10 && v[1] < 40 && v[1] > 0, "the body is deleted first, the title stays until the body is empty");
        c.visible(300, 0, 10, 40, v);
        check(v[1] == 0 && v[0] < 10, "then the title is deleted");
        c.visible(100, 0, 500, 900, v);
        int shownMax = v[0] + v[1];
        check(v[0] <= 80 && v[1] <= 80, "only the first 80 characters of each are typed (" + shownMax + " of 1400)");
        c.visible(0, 0, 500, 900, v);
        check(v[0] == 80 && v[1] == 80, "a long text is cut to 80 characters at once");
        c.visible(0, 0, 0, 0, v);
        check(v[0] == 0 && v[1] == 0, "an empty card is fine");
        c.visible(50, 0, -5, -5, v);
        check(v[0] == 0 && v[1] == 0, "negative lengths are held at zero");
        check(c.typing(10, 0) && !c.typing(400, 0), "the caret shows while characters go");
        c.begin(0, 2, NoteClear.FULL, false);
        c.visible(70 + 100, 1, 10, 10, v);
        c.visible(70, 1, 10, 10, v);
        check(v[0] == 10 && v[1] == 10, "a later card starts typing later");
        c.begin(0, 1, NoteClear.FADE, false);
        c.visible(100, 0, 10, 40, v);
        check(v[0] == 10 && v[1] == 40 && !c.typing(100, 0), "FADE ONLY keeps the text and has no caret");
    }

    static void closing() {
        section("2.31 clear animation: the cards below close up");
        NoteClear c = new NoteClear();
        c.begin(0, 3, NoteClear.FULL, false);
        check(c.closeP(0) == 0f && c.closeP(60) == 0f, "the others wait a moment and stay where they were");
        check(c.closeP(400) == 1f && c.closeP(1000) == 1f, "then they are in place");
        check(near(c.closeY(0, 300f, 100f), 300f) && near(c.closeY(400, 300f, 100f), 100f), "from the old place to the new one");
        boolean mono = true;
        float prev = 300f;
        for (long t = 0; t <= 400; t += 5) { float y = c.closeY(t, 300f, 100f); if (y > prev + 0.001f) mono = false; prev = y; }
        check(mono, "they move one way, with no jump and no overshoot");
        check(c.closeP(230) > 0f && c.closeP(230) < 1f, "it takes time, it is not a cut");
        check(c.totalMs() >= NoteClear.CLOSE_AT_FULL + NoteClear.CLOSE_MS_FULL, "the run lasts until they are in place");
        c.begin(0, 2, NoteClear.FADE, false);
        check(c.closeP(0) == 0f && c.closeP(260) == 1f && c.totalMs() == 260, "FADE ONLY closes up in 260 ms");
        check(c.stagger(1) == 0, "FADE ONLY fades the cards together");
        check(c.rise(100, 0) == 0f, "FADE ONLY does not rise");
        check(c.alpha(260, 0) == 0f && c.alpha(0, 0) == 1f, "FADE ONLY still fades");
    }

    static void modes() {
        section("2.31 clear animation: modes, Reduce effects and bad input");
        NoteClear c = new NoteClear();
        c.begin(0, 3, NoteClear.OFF, false);
        check(!c.active(10) && c.totalMs() == 0 && c.cardP(10, 0) == 1f, "OFF shows the final state at once");
        c.begin(0, 3, NoteClear.FULL, true);
        check(!c.active(10) && c.totalMs() == 0 && c.closeP(10) == 1f, "Reduce effects shows the final state at once");
        c.begin(0, 0, NoteClear.FULL, false);
        check(!c.active(10), "no cards, nothing to run");
        c.begin(0, -4, NoteClear.FULL, false);
        check(!c.active(10), "a negative count is nothing");
        c.begin(0, 3, 77, false);
        check(c.mode() == NoteClear.FULL && c.active(10), "a bad mode falls back to FULL");
        check(NoteClear.clampMode(-1) == 0 && NoteClear.clampMode(3) == 0 && NoteClear.clampMode(2) == 2 && NoteClear.clampMode(1) == 1, "mode numbers");
        check(NoteClear.NAMES.length == 3 && NoteClear.NAMES[0].equals("FULL") && NoteClear.NAMES[1].equals("FADE ONLY") && NoteClear.NAMES[2].equals("OFF") && NoteClear.DEFAULT == 0, "choices are FULL, FADE ONLY and OFF, FULL first");
        c.begin(100, 3, NoteClear.FULL, false);
        check(c.cardP(50, 0) == 1f, "before the start nothing runs");
    }
}
