package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.34 and 2.37: the flyout arrow geometry (FlyoutArrowPlan), the screen fit and the colours. */
final class Tests234A {
    private Tests234A() {}

    static void run() {
        numbers();
        mapping();
        fit();
        colours();
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < 0.001f; }

    private static void numbers() {
        section("2.37 arrow numbers");
        check(FlyoutArrowPlan.BAR_HALF == 48f && near(FlyoutArrowPlan.BAR_H, 3.75f) && near(FlyoutArrowPlan.BAR_Y, -14f), "the bar is 96 long and 3.75 thick");
        float[] c = FlyoutArrowPlan.CHEVRON;
        check(c.length == 12, "the chevron has six points");
        check(c[0] == -48f && c[1] == -19f && c[2] == 0f && c[3] == -53.5f && c[4] == 48f && c[5] == -19f, "the outer edge: two ends and the tip");
        check(c[1] == c[5] && c[7] == c[11] && c[1] == c[7], "the open ends are cut flat, parallel to the bar");
        check(near(c[4] - c[0], 2f * FlyoutArrowPlan.BAR_HALF), "the chevron is as wide as the bar");
        check(c[1] - c[3] > 1.4f * 23f && c[4] - c[0] > 1.5f * 56f, "about 1.5 times the old size and wider");
        check(FlyoutArrowPlan.BAR_Y - c[1] > 4f, "there is a gap between bar and chevron");
        check(near(FlyoutArrowPlan.REST_IN, 3f) && near(FlyoutArrowPlan.DRIFT, 6f) && near(FlyoutArrowPlan.REACH, 56.5f), "rest 3 inward, drift 6, reach 56.5");
        check(near(FlyoutArrowPlan.unit(150f), 1f) && near(FlyoutArrowPlan.unit(300f), 2f), "the unit is card height over 150");
        check(near(FlyoutArrowPlan.offset(0f, false), -3f) && near(FlyoutArrowPlan.offset(1f, false), 3f) && near(FlyoutArrowPlan.offset(0.5f, false), 0f), "the offset runs from -3 to +3");
        check(near(FlyoutArrowPlan.offset(0f, true), 3f), "reduce effects: final place, no drift");
    }

    private static void mapping() {
        section("2.34 arrow to screen");
        float[] o = new float[2];
        FlyoutArrowPlan.edgeMid(FlyoutArrowPlan.UP, 100, 200, 600, 150, o);
        check(o[0] == 400f && o[1] == 200f, "UP edge middle");
        FlyoutArrowPlan.edgeMid(FlyoutArrowPlan.DOWN, 100, 200, 600, 150, o);
        check(o[0] == 400f && o[1] == 350f, "DOWN edge middle");
        FlyoutArrowPlan.edgeMid(FlyoutArrowPlan.LEFT, 100, 200, 600, 150, o);
        check(o[0] == 100f && o[1] == 275f, "LEFT edge middle");
        FlyoutArrowPlan.edgeMid(FlyoutArrowPlan.RIGHT, 100, 200, 600, 150, o);
        check(o[0] == 700f && o[1] == 275f, "RIGHT edge middle");
        FlyoutArrowPlan.toScreen(FlyoutArrowPlan.UP, 0f, -47.5f, 0f, 1f, 1f, 400f, 200f, o);
        check(near(o[0], 400f) && near(o[1], 152.5f), "UP: the tip is above the card");
        FlyoutArrowPlan.toScreen(FlyoutArrowPlan.DOWN, 0f, -47.5f, 0f, 1f, 1f, 400f, 350f, o);
        check(near(o[0], 400f) && near(o[1], 397.5f), "DOWN: the tip is below the card");
        FlyoutArrowPlan.toScreen(FlyoutArrowPlan.LEFT, 0f, -47.5f, 0f, 1f, 1f, 100f, 275f, o);
        check(near(o[0], 52.5f) && near(o[1], 275f), "LEFT: the tip is left of the card");
        FlyoutArrowPlan.toScreen(FlyoutArrowPlan.RIGHT, 0f, -47.5f, 0f, 1f, 1f, 700f, 275f, o);
        check(near(o[0], 747.5f) && near(o[1], 275f), "RIGHT: the tip is right of the card");
        FlyoutArrowPlan.toScreen(FlyoutArrowPlan.UP, 28f, -21f, 0f, 1f, 1f, 400f, 200f, o);
        check(near(o[0], 428f) && near(o[1], 179f), "UP: x runs along the top edge");
        FlyoutArrowPlan.toScreen(FlyoutArrowPlan.RIGHT, 28f, -21f, 0f, 1f, 1f, 700f, 275f, o);
        check(near(o[0], 721f) && near(o[1], 303f), "RIGHT: x runs along the side edge");
        FlyoutArrowPlan.toScreen(FlyoutArrowPlan.UP, 28f, -21f, 0f, 0.5f, 2f, 400f, 200f, o);
        check(near(o[0], 428f) && near(o[1], 179f), "scale 0.5 and unit 2 cancel out");
        FlyoutArrowPlan.toScreen(FlyoutArrowPlan.UP, 0f, -10f, 4f, 1f, 1f, 400f, 200f, o);
        check(near(o[1], 186f), "an extra offset of 4 moves it 4 outward");
        FlyoutArrowPlan.toScreen(FlyoutArrowPlan.LEFT, 0f, -10f, 4f, 1f, 1f, 100f, 275f, o);
        check(near(o[0], 86f), "LEFT: the extra offset moves it left");
        boolean outside = true;
        for (int d = 1; d <= 4; d++) {
            FlyoutArrowPlan.edgeMid(d, 1260, 40, 620, 150, o);
            float ex = o[0], ey = o[1];
            float[] t = new float[2], out = new float[2];
            FlyoutArrowPlan.outward(d, out);
            for (int i = 0; i < FlyoutArrowPlan.CHEVRON.length; i += 2) {
                FlyoutArrowPlan.toScreen(d, FlyoutArrowPlan.CHEVRON[i], FlyoutArrowPlan.CHEVRON[i + 1], FlyoutArrowPlan.offset(0f, false), 1f, 1f, ex, ey, t);
                float dist = (t[0] - ex) * out[0] + (t[1] - ey) * out[1];
                outside &= dist > 0f;
            }
        }
        check(outside, "every chevron point is outside the card edge, even at rest");
    }

    private static void fit() {
        section("2.37 screen fit: one size for all four");
        check(FlyoutArrowPlan.fit(100f, 1f) == 1f, "plenty of room: full size");
        check(FlyoutArrowPlan.fit(0f, 1f) == FlyoutArrowPlan.MIN_FIT && FlyoutArrowPlan.fit(-10f, 1f) == FlyoutArrowPlan.MIN_FIT, "never hidden, never below the minimum");
        check(FlyoutArrowPlan.fit(FlyoutArrowPlan.need(1f), 1f) == 1f && near(FlyoutArrowPlan.fit(160f, 4f), FlyoutArrowPlan.fit(40f, 1f)), "the fit follows the unit");
        float w = 1920f, h = 1080f, cw = 620f, ch = 150f, x = 1260f, y = 40f;
        float[] n = new float[2];
        FlyoutArrowPlan.nudge(x, y, cw, ch, w, h, n);
        check(n[0] < 0f && n[1] > 0f, "a top right card moves left and down");
        check(FlyoutArrowPlan.commonFit(x, y, cw, ch, w, h) < 1f, "before the nudge it would not fit");
        check(near(FlyoutArrowPlan.commonFit(x + n[0], y + n[1], cw, ch, w, h), 1f), "after the nudge all four are full size");
        FlyoutArrowPlan.nudge(600f, 400f, cw, ch, w, h, n);
        check(n[0] == 0f && n[1] == 0f, "a card with room stays put");
        FlyoutArrowPlan.nudge(1260f, 890f, cw, ch, w, h, n);
        check(n[0] < 0f && n[1] < 0f, "a bottom right card moves left and up");
        FlyoutArrowPlan.nudge(0f, 0f, 1900f, 1060f, w, h, n);
        check(near(n[0], 10f) && near(n[1], 10f), "a card too big for both sides is centred");
        float k = FlyoutArrowPlan.commonFit(10f, 10f, 1900f, 1060f, w, h);
        check(k >= FlyoutArrowPlan.MIN_FIT && k < 1f, "and then all four shrink together");
    }

    private static void colours() {
        section("2.34 colours");
        check(FlyoutArrowPlan.lightColor(0) == 0xFFC9C6E8, "no accent: the lavender stand in colour");
        int a = 0xFFFF2D95;
        int light = FlyoutArrowPlan.lightColor(a);
        check(((light >> 8) & 255) > ((a >> 8) & 255), "the arrow colour is lighter than the accent");
        check((light >>> 24) == 255, "the colour stays opaque");
        check(FlyoutArrowPlan.mix(0xFF000000, 0xFFFFFFFF, 0.5f) == 0xFF808080, "the mix is a plain blend");
    }
}
