package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.nio.file.Files;

/** 2.28 stage 3: the flyout is drawn inside the card. */
final class Tests228C {
    private Tests228C() {}

    static void run() {
        section("2.28 flyout inside the card: layout");
        float[][] cards = {{1260, 40, 620, 150}, {978, 465, 870, 150}, {1260, 960, 620, 150}, {10, 10, 413, 100}, {0, 0, 1240, 300}};
        boolean inside = true, apart = true, travelOk = true, labelsFit = true;
        float[] lay = new float[10];
        for (float[] cd : cards) {
            NoteFlyout.layout(cd[0], cd[1], cd[2], cd[3], lay);
            float s = cd[3] / 150f;
            for (float pillW = 90 * s; pillW <= 190 * s; pillW += 20 * s) {
                float[][] r = new float[4][];
                for (int d = NoteFlyout.UP; d <= NoteFlyout.RIGHT; d++) {
                    float l = NoteFlyout.hintLeft(d, pillW, lay), t = NoteFlyout.hintTop(d, lay);
                    r[d - 1] = new float[]{l, t, l + pillW, t + lay[4]};
                    if (l < cd[0] || t < cd[1] || l + pillW > cd[0] + cd[2] || t + lay[4] > cd[1] + cd[3]) inside = false;
                    float tr = NoteFlyout.travel(d, pillW, lay, cd[0], cd[1], cd[2], cd[3]);
                    if (tr <= 0f) travelOk = false;
                    // the start position (off) is fully outside the card on its own side
                    if (d == NoteFlyout.UP && t - tr + lay[4] > cd[1] + 0.01f) travelOk = false;
                    if (d == NoteFlyout.DOWN && t + tr < cd[1] + cd[3] - 0.01f) travelOk = false;
                    if (d == NoteFlyout.LEFT && l - tr + pillW > cd[0] + 0.01f) travelOk = false;
                    if (d == NoteFlyout.RIGHT && l + tr < cd[0] + cd[2] - 0.01f) travelOk = false;
                }
                float gl = lay[0] - lay[2] / 2f, gr = lay[0] + lay[2] / 2f, gt = lay[1] - lay[3] / 2f, gb = lay[1] + lay[3] / 2f;
                if (gl < cd[0] || gr > cd[0] + cd[2] || gt < cd[1] || gb > cd[1] + cd[3]) inside = false;
                // no overlap between the four hints and the glyph
                float[][] all = {r[0], r[1], r[2], r[3], {gl, gt, gr, gb}};
                for (int i = 0; i < all.length; i++) for (int j = i + 1; j < all.length; j++) {
                    float[] a = all[i], b = all[j];
                    if (a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]) apart = false;
                }
            }
        }
        check(inside, "the glyph and all four hints stay inside the card, for toasts, scene cards, tiny and huge ones");
        check(apart, "no hint touches another or the glyph");
        check(travelOk, "every hint starts fully outside its own edge and slides in from it");
        NoteFlyout.layout(0, 0, 620, 150, lay);
        check(lay[0] == 310 && lay[1] == 75 && lay[9] == 1f && lay[5] < lay[1] && lay[6] > lay[1] && lay[7] < lay[0] && lay[8] > lay[0], "the glyph is in the middle, UP above it, DOWN below it, LEFT and RIGHT at its sides");
        check(Math.abs(NoteFlyout.hintTop(NoteFlyout.LEFT, lay) + lay[4] / 2f - lay[1]) < 0.01f && NoteFlyout.hintLeft(NoteFlyout.UP, 100, lay) == 260, "LEFT and RIGHT hints sit at the middle height, UP is centred");
        float bigGlyph = 0;
        for (float[] cd : cards) { NoteFlyout.layout(cd[0], cd[1], cd[2], cd[3], lay); bigGlyph = Math.max(bigGlyph, lay[2] / cd[2]); }
        check(bigGlyph < 0.35f, "the glyph is a small part of the card");

        section("2.28 flyout inside the card: text and source guards");
        check(new NoteFlyout().shortStatus(NoteFlyout.NONE).equals("OK OPENS") && new NoteFlyout().shortStatus(NoteFlyout.UP).equals("AGAIN: OPEN APP") && new NoteFlyout().shortStatus(NoteFlyout.RIGHT).equals("AGAIN: APP MENU") && NoteFlyout.BACK_HINT.equals("BACK CANCELS"), "the short lines inside the card");
        check(new NoteFlyout().shortStatus(NoteFlyout.LEFT).length() <= 16 && NoteFlyout.BACK_HINT.length() <= 12, "short enough for the corners of a 620 px card");
        String dir = System.getProperty("deck.src");
        try {
            String v = new String(Files.readAllBytes(new File(dir, "NoteView.java").toPath()), "UTF-8");
            String f = new String(Files.readAllBytes(new File(dir, "NoteFlyout.java").toPath()), "UTF-8");
            check(!v.contains("NoteFlyout.panel(") && !f.contains("static void panel(") && !v.contains("flyPanel"), "the floating panel beside the card is gone");
            check(v.contains("NoteFlyout.layout(") && v.contains("c.clipPath(s.shape)"), "the flyout is laid out in the card and clipped to its shape");
            check(!v.contains("WindowManager") && !v.contains("PopupWindow"), "no extra window");
            check(v.contains("s.id.equals(flyId)"), "a closing flyout is not drawn once its card is gone");
        } catch (Exception e) {
            check(false, "source guard: " + e);
        }
    }
}
