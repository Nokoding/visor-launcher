package com.nokoding.deck;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.View;

/**
 * 2.46: the AirPlay code on screen, in two looks. FULL is the calm screen on Deck's home: the four digits large
 * in the middle. CARD is a big note card in the flyout look for anywhere else: the digits where a flyout names its
 * action, over the same veil, with the Down arrow only because DISMISS is all there is. Display only: the keys are
 * handled by whoever shows it (CodeBoard). Reduce effects shows the digits at once and only fades.
 */
@SuppressLint("ViewConstructor")
final class CodeView extends View {
    /** The card's size in design units (a toast is 620 by 150), and the room its arrow needs below it. */
    static final float CARD_W = 620f, CARD_H = 270f, ARROW_ROOM = 62f;
    private static final long ENTER_MS = 260, LEAVE_MS = CodeDigits.LEAVE_MS, ARM_MS = 160;

    private final boolean full;
    private boolean bottom, reduce;
    private String digits = "", who = "";
    private long enterAt, leaveAt, armAt;
    private boolean armed;
    private Runnable gone;

    private final CodeArt art = new CodeArt();
    private final Paint fill = Ui.fill(), edge = Ui.stroke(2), arrow = Ui.fill();
    private final Paint title = Ui.text(Ui.HEAD_M, 30), name = Ui.text(Ui.COND_B, 34), small = Ui.text(Ui.MONO, 22);
    private final Path shape = new Path(), mark = new Path();
    private final Camera cam = new Camera();
    private final Matrix tilt = new Matrix();
    private final float[] pt = new float[2], mid = new float[2];

    private final Runnable done = () -> {
        Runnable r = gone;
        gone = null;
        if (r != null) r.run();
    };

    CodeView(Context c, boolean full) {
        super(c);
        this.full = full;
        setWillNotDraw(false);
        title.setTextAlign(Paint.Align.CENTER);
        name.setTextAlign(Paint.Align.CENTER);
        small.setTextAlign(Paint.Align.CENTER);
    }

    /** A new code draws itself; the same one again changes nothing. */
    void present(String code, String sender, boolean bottomCorner, boolean reduceEffects) {
        bottom = bottomCorner;
        reduce = reduceEffects;
        String s = sender == null ? "" : sender;
        if (leaveAt == 0 && code.equals(digits) && s.equals(who)) {
            invalidate();
            return;
        }
        digits = code;
        who = s;
        enterAt = SystemClock.uptimeMillis();
        leaveAt = 0;
        armed = false;
        armAt = 0;
        gone = null;
        removeCallbacks(done);
        invalidate();
    }

    /** The strokes run backwards, the look fades, then 'then' runs. */
    void leave(Runnable then) {
        if (leaveAt != 0) {
            gone = then;
            return;
        }
        leaveAt = SystemClock.uptimeMillis();
        gone = then;
        removeCallbacks(done);
        postDelayed(done, LEAVE_MS + 20);   // by time, so it ends even when nothing draws
        invalidate();
    }

    boolean leavingNow() {
        return leaveAt != 0;
    }

    /** The preview: the card tilts and its arrow lights, as a flyout does. */
    void armed(boolean on) {
        if (armed == on) return;
        armed = on;
        armAt = SystemClock.uptimeMillis();
        invalidate();
    }

    /** Any key finishes what is running. */
    void finishAnimation() {
        if (leaveAt != 0) return;
        enterAt = SystemClock.uptimeMillis() - CodeDigits.STILL_MS - ENTER_MS;
        invalidate();
    }

    private static float ease(float t) {
        float s = 1 - CodeDigits.clamp01(t);
        return 1 - s * s * s;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (digits.length() != 4) return;
        long now = SystemClock.uptimeMillis(), since = now - enterAt, out = leaveAt == 0 ? 0 : now - leaveAt;
        float in = ease(since / (float) (reduce ? 150 : ENTER_MS));
        float a = in * (leaveAt == 0 ? 1 : 1 - CodeDigits.clamp01(out / (float) LEAVE_MS));
        if (full) drawFull(c, since, out, a); else drawCard(c, now, since, out, in, a);
        boolean moving = leaveAt != 0 ? out < LEAVE_MS : since < (reduce ? 160 : CodeDigits.STILL_MS) || now - armAt < ARM_MS;
        if (moving) postInvalidateOnAnimation();
    }

    private void digits(Canvas c, float left, float top, float boxW, float gap, long since, long out, float a) {
        float scale = boxW / CodeDigits.W, pulse = CodeDigits.pulse(since, reduce);
        for (int i = 0; i < 4; i++) {
            float p = CodeDigits.progress(i, since, reduce);
            if (leaveAt != 0) p = CodeDigits.leaving(p, out, reduce);
            art.digit(c, digits.charAt(i) - '0', left + i * (boxW + gap), top, scale, p, pulse, a, Ui.T.a);
        }
    }

    private void drawCard(Canvas c, long now, long since, long out, float in, float a) {
        Ui.Theme t = Ui.T;
        float w = Ui.px(CARD_W), h = Ui.px(CARD_H), m = Ui.px(NoteScene.TOAST_MARGIN);
        float x = getWidth() - m - w, y = bottom ? getHeight() - m - Ui.px(ARROW_ROOM) - h : m;
        if (!reduce) x += Ui.px(120) * ((1 - in) + (leaveAt == 0 ? 0 : CodeDigits.clamp01(out / (float) LEAVE_MS)));
        float k = armAt == 0 ? 0 : ease((now - armAt) / (float) ARM_MS);
        float lean = armed ? k : (armAt == 0 ? 0 : 1 - k);

        c.save();
        if (!reduce && lean > 0) {
            cam.save();
            cam.setLocation(0f, 0f, -18f);
            cam.rotateX(-14f * lean);
            cam.getMatrix(tilt);
            cam.restore();
            tilt.preTranslate(-(x + w / 2), -(y + h / 2));
            tilt.postTranslate(x + w / 2, y + h / 2);
            c.concat(tilt);
        }
        Ui.cut(shape, x, y, x + w, y + h, Ui.px(22), Ui.px(8));
        fill.setColor(Ui.alpha(t.panel, 0.96f * a));
        c.drawPath(shape, fill);
        fill.setColor(Ui.alpha(t.bg0, 0.66f * a));   // the flyout's veil
        c.drawPath(shape, fill);
        edge.setColor(Ui.alpha(t.a, 0.85f * a));
        edge.setStrokeWidth(Math.max(1f, Ui.px(2)));
        c.drawPath(shape, edge);
        title.setTextSize(Ui.px(24));
        title.setColor(Ui.alpha(t.a, a));
        c.drawText("AIRPLAY", x + w / 2, y + Ui.px(42), title);
        if (!who.isEmpty()) {
            name.setTextSize(Ui.px(26));
            name.setColor(Ui.alpha(t.text, 0.88f * a));
            c.drawText(fit(who, name, w - Ui.px(60)), x + w / 2, y + Ui.px(74), name);
        }
        float boxW = Ui.px(78), gap = Ui.px(36), boxH = boxW * CodeDigits.H / CodeDigits.W;
        digits(c, x + (w - 4 * boxW - 3 * gap) / 2, y + Ui.px(92), boxW, gap, since, out, a);
        if (armed) {
            small.setTextSize(Ui.px(22));
            small.setColor(Ui.alpha(t.text, a * k));
            c.drawText("DISMISS", x + w / 2, y + Ui.px(92) + boxH + Ui.px(36), small);
        }
        downArrow(c, x, y, w, h, in, armed, a);
        c.restore();
    }

    /** The flyout's own Down arrow (FlyoutArrowPlan), at the size a toast has it. */
    private void downArrow(Canvas c, float x, float y, float w, float h, float in, boolean lit, float a) {
        float unit = Ui.u;
        float alpha = FlyoutArrowTiming.alpha(in, lit) * a;
        if (alpha <= 0.004f) return;
        int dir = FlyoutArrowPlan.DOWN;
        FlyoutArrowPlan.edgeMid(dir, x, y, w, h, mid);
        float off = FlyoutArrowPlan.offset(in, reduce);
        arrow.setColor(Ui.alpha(FlyoutArrowPlan.lightColor(Ui.T.a), alpha));
        float half = FlyoutArrowPlan.BAR_HALF, top = FlyoutArrowPlan.BAR_Y, low = top + FlyoutArrowPlan.BAR_H;
        mark.rewind();
        corner(dir, -half, top, off, unit, true);
        corner(dir, half, top, off, unit, false);
        corner(dir, half, low, off, unit, false);
        corner(dir, -half, low, off, unit, false);
        mark.close();
        float[] ch = FlyoutArrowPlan.CHEVRON;
        for (int i = 0; i < ch.length; i += 2) corner(dir, ch[i], ch[i + 1], off, unit, i == 0);
        mark.close();
        c.drawPath(mark, arrow);
    }

    private void corner(int dir, float lx, float ly, float off, float unit, boolean first) {
        FlyoutArrowPlan.toScreen(dir, lx, ly, off, 1f, unit, mid[0], mid[1], pt);
        if (first) mark.moveTo(pt[0], pt[1]); else mark.lineTo(pt[0], pt[1]);
    }

    private void drawFull(Canvas c, long since, long out, float a) {
        Ui.Theme t = Ui.T;
        float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2;
        fill.setColor(Ui.alpha(t.bg0, 0.97f * a));
        c.drawRect(0, 0, w, h, fill);
        float boxW = Ui.px(168), gap = Ui.px(84), boxH = boxW * CodeDigits.H / CodeDigits.W;
        float total = 4 * boxW + 3 * gap, top = cy - boxH / 2;
        // a quiet frame: two cut corners and a thin line, nothing that competes with the digits
        Ui.cut(shape, cx - total / 2 - Ui.px(90), top - Ui.px(70), cx + total / 2 + Ui.px(90), top + boxH + Ui.px(70), Ui.px(44), Ui.px(14));
        edge.setColor(Ui.alpha(t.a, 0.35f * a));
        edge.setStrokeWidth(Math.max(1f, Ui.px(2)));
        c.drawPath(shape, edge);
        title.setTextSize(Ui.px(40));
        title.setColor(Ui.alpha(t.a, a));
        c.drawText("AIRPLAY", cx, top - Ui.px(176), title);
        if (!who.isEmpty()) {
            name.setTextSize(Ui.px(34));
            name.setColor(Ui.alpha(t.text, 0.88f * a));
            c.drawText(fit(who, name, total), cx, top - Ui.px(116), name);
        }
        digits(c, cx - total / 2, top, boxW, gap, since, out, a);
        name.setTextSize(Ui.px(34));
        name.setColor(Ui.alpha(t.text, 0.92f * a));
        c.drawText("Type this code on your device", cx, top + boxH + Ui.px(150), name);
        small.setTextSize(Ui.px(20));
        small.setColor(Ui.alpha(t.dim, a));
        c.drawText("BACK TO DISMISS", cx, h - Ui.px(60), small);
    }

    private static String fit(String s, Paint p, float width) {
        if (p.measureText(s) <= width) return s;
        int n = p.breakText(s, true, width - p.measureText("..."), null);
        return s.substring(0, Math.max(0, n)) + "...";
    }
}
