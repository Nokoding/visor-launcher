package com.nokoding.deck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.text.TextPaint;

/**
 * 2.41: draws the tutorial's button step: the onn remote (or the controller outline) on the left with a highlight that
 * glides between buttons, the card on the right, SKIP and DONE under it. Design pixels, 1920 by 1080. Everything is
 * drawn with a few shapes, no images. REDUCE EFFECTS snaps the highlight and drops the fades.
 */
final class TutorialMapArt {

    private static final float REMOTE_S = 0.388f, REMOTE_X = 330 - TutorialMap.REMOTE_W * REMOTE_S / 2f, REMOTE_Y = 280;
    private static final float PAD_S = 0.58f, PAD_X = 330, PAD_Y = 610;
    private static final float CARD_X = 600, CARD_R = 1824;
    private static final long FADE_MS = 200;
    private static final int LIST_ROWS = 9;

    private final Context context;
    private final boolean reduce;
    private final Paint fill = Ui.fill(), line = Ui.stroke(2);
    private final TextPaint head = TestScreen.tp(Ui.HEAD, 40), text = TestScreen.tp(Ui.COND_B, 30), mono = TestScreen.tp(Ui.MONO, 22);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private float hx, hy, hw, hh, sel = -1;
    private boolean placed, moving, wasPad;
    private int serial = -1, first;
    private long cardAt, pageAt = -10000;
    private Path[] outline;
    private int outlineLayout = -1;

    TutorialMapArt(Context c, boolean reduce) {
        this.context = c;
        this.reduce = reduce;
    }

    void pageChanged(boolean aroundTheDrawing) {
        placed = false;
        moving = false;
        serial = -1;
        if (aroundTheDrawing && !reduce) pageAt = SystemClock.uptimeMillis();
    }

    boolean animating(long now) {
        return !reduce && (moving || now - cardAt < FADE_MS || now - pageAt < FADE_MS);
    }

    /** Going into or out of the drawing fades from the background, over everything under the chips. */
    void fade(Canvas c, long now) {
        if (reduce || now - pageAt >= FADE_MS) return;
        fill.setColor(Ui.alpha(Ui.T.bg0, 1f - (now - pageAt) / (float) FADE_MS));
        c.drawRect(0, 130, 1920, 1000, fill);
    }

    void draw(Canvas c, TutorialMap m, int padType, long now, float dt) {
        Ui.Theme t = Ui.T;
        if (serial != m.serial) {
            serial = m.serial;
            cardAt = now;
            sel = -1;
        }
        if (wasPad != m.pad) { wasPad = m.pad; placed = false; }
        moving = false;
        if (m.pad) drawPad(c, t, m, padType); else drawRemote(c, t);
        drawHighlight(c, t, m, dt);
        float a = reduce ? 1f : Math.min(1f, (now - cardAt) / (float) FADE_MS);
        c.save();
        c.translate(reduce ? 0f : (1f - a) * 24f, 0f);
        drawCard(c, t, m, a, dt);
        c.restore();
        barButton(c, t, 1512, 1656, "SKIP", m.bar == 1);
        barButton(c, t, 1676, 1824, "DONE", m.bar == 2);
    }

    // ---------------------------------------------------------------- the card

    private void drawCard(Canvas c, Ui.Theme t, TutorialMap m, float a, float dt) {
        if (m.mode == TutorialMap.DONE_CARD) {
            head.setColor(Ui.alpha(t.a, a));
            c.drawText(TutorialMap.FINAL_1, CARD_X, 500, head);
            c.drawText(TutorialMap.FINAL_2, CARD_X, 556, head);
            mono.setColor(Ui.alpha(t.dim, a));
            c.drawText("PRESS OK TO GO ON.", CARD_X, 630, mono);
            return;
        }
        if (m.mode == TutorialMap.DRAW) {
            TutorialMap.Btn b = m.current();
            head.setColor(Ui.alpha(t.text, a));
            c.drawText(b.name, CARD_X, 340, head);
            mono.setColor(Ui.alpha(t.dim, a));
            c.drawText(m.pad ? "OK OR A PICKS IT. OR PRESS A BUTTON ON THE PAD." : "OK PICKS IT. OR PRESS THE BUTTON ON YOUR REMOTE.", CARD_X, 392, mono);
            if (!m.pad) c.drawText(b.about, CARD_X, 440, mono);
            if (!m.note.isEmpty()) { mono.setColor(Ui.alpha(t.a, a)); c.drawText(m.note, CARD_X, 488, mono); }
            return;
        }
        head.setColor(Ui.alpha(t.text, a));
        String title = m.mode == TutorialMap.WAIT ? m.current().name : m.title();
        fit(head, title, 40, CARD_R - CARD_X);
        c.drawText(title, CARD_X, 326, head);
        head.setTextSize(40);
        mono.setColor(Ui.alpha(t.dim, a));
        if (m.mode == TutorialMap.WAIT) {
            c.drawText("PRESS THAT BUTTON ON YOUR REMOTE NOW.", CARD_X, 366, mono);
            c.drawText("IF NOTHING HAPPENS THE BOX KEEPS IT AND NO APP CAN MAP IT.", CARD_X, 398, mono);
            rows(c, t, m, a, dt, 440, 0, m.rows.size());
            return;
        }
        String under = m.mode == TutorialMap.APPS ? "PICK THE APP TO LAUNCH." : (m.pad ? "NOW: " + m.comboText() : m.about());
        fit(mono, under, 22, CARD_R - CARD_X);
        c.drawText(under, CARD_X, 362, mono);
        mono.setTextSize(22);
        if (!m.locked.isEmpty()) {
            mono.setColor(Ui.alpha(t.a, a));
            c.drawText(m.locked, CARD_X, 410, mono);
            rows(c, t, m, a, dt, 450, 0, m.rows.size());
        } else if (m.mode == TutorialMap.CARD) {
            if (m.pad) {
                c.drawText(m.about(), CARD_X, 396, mono);
                mono.setColor(Ui.alpha(t.dim, a));
                c.drawText("RECOMMENDED", CARD_X, 452, mono);
                rows(c, t, m, a, dt, 468, 0, m.rows.size());
            } else {
                mono.setColor(Ui.alpha(t.a, a));
                c.drawText("RECOMMENDED FOR " + (m.isLong ? "LONG PRESS" : "SHORT PRESS"), CARD_X, 500, mono);
                rows(c, t, m, a, dt, 378, 0, m.rows.size());
            }
        } else {
            if (m.row < first) first = m.row;
            if (m.row >= first + LIST_ROWS) first = m.row - LIST_ROWS + 1;
            first = Math.max(0, Math.min(first, m.rows.size() - LIST_ROWS));
            rows(c, t, m, a, dt, 384, first, Math.min(m.rows.size(), first + LIST_ROWS));
            mono.setColor(Ui.alpha(t.dim, a));
            if (first > 0) c.drawText("MORE ABOVE", CARD_R - 130, 362, mono);
            if (first + LIST_ROWS < m.rows.size()) c.drawText("MORE BELOW", CARD_R - 130, 830, mono);
        }
        if (!m.note.isEmpty()) {
            mono.setColor(Ui.alpha(t.a, a));
            fit(mono, m.note, 22, 1490 - CARD_X);
            c.drawText(m.note, CARD_X, 874, mono);
            mono.setTextSize(22);
        }
    }

    /** The rows from..to. On the remote's card the two press rows come first, then a gap for the RECOMMENDED line. */
    private void rows(Canvas c, Ui.Theme t, TutorialMap m, float a, float dt, float top, int from, int to) {
        boolean presses = m.mode == TutorialMap.CARD && !m.pad && m.locked.isEmpty();
        for (int i = from; i < to; i++) {
            TutorialMap.Row row = m.rows.get(i);
            float y = top + (i - from) * 48 + (presses && i >= 2 ? 36 : 0);
            boolean on = m.bar == 0 && m.row == i;
            boolean editing = presses && (row.kind == TutorialMap.R_SHORT ? !m.isLong : row.kind == TutorialMap.R_LONG && m.isLong);
            Ui.cut(path, CARD_X, y, CARD_R, y + 44, 12, 4);
            fill.setColor(Ui.alpha(on ? t.a : t.panel, (on ? 0.30f : 0.92f) * a));
            c.drawPath(path, fill);
            line.setColor(Ui.alpha(on ? t.a : (editing ? t.a : t.dim), (on || editing ? 1f : 0.45f) * a));
            line.setStrokeWidth(on ? 3 : 2);
            c.drawPath(path, line);
            text.setColor(Ui.alpha(t.text, a));
            c.drawText(row.text, CARD_X + 24, y + 33, text);
            if (!row.tag.isEmpty()) {
                boolean press = row.kind == TutorialMap.R_SHORT || row.kind == TutorialMap.R_LONG;
                mono.setColor(Ui.alpha(press || "NOW".equals(row.tag) ? t.a : t.dim, a));
                float room = CARD_R - CARD_X - 320;
                fit(mono, row.tag, 22, room);
                c.drawText(row.tag, CARD_R - 24 - mono.measureText(row.tag), y + 30, mono);
                mono.setTextSize(22);
            }
        }
    }

    private static void fit(TextPaint p, String s, float size, float room) {
        p.setTextSize(size);
        float w = p.measureText(s);
        if (w > room && w > 0f) p.setTextSize(size * room / w);
    }

    private void barButton(Canvas c, Ui.Theme t, float l, float right, String label, boolean on) {
        Ui.cut(path, l, 844, right, 892, 12, 4);
        fill.setColor(on ? Ui.alpha(t.a, 0.85f) : Ui.alpha(t.panel, 0.95f));
        c.drawPath(path, fill);
        line.setColor(on ? t.text : Ui.alpha(t.dim, 0.7f));
        line.setStrokeWidth(on ? 3 : 2);
        c.drawPath(path, line);
        text.setColor(on ? t.bg0 : t.text);
        c.drawText(label, (l + right - text.measureText(label)) / 2f, 879, text);
    }

    // ---------------------------------------------------------------- the highlight

    private void drawHighlight(Canvas c, Ui.Theme t, TutorialMap m, float dt) {
        TutorialMap.Btn b = m.current();
        float s = m.pad ? PAD_S : REMOTE_S;
        float x = (m.pad ? PAD_X : REMOTE_X) + b.x * s, y = (m.pad ? PAD_Y : REMOTE_Y) + b.y * s;
        float w = b.w * s + 12, h = b.h * s + 12;
        if (!placed || reduce) { hx = x; hy = y; hw = w; hh = h; placed = true; }
        else {
            float k = 1f - (float) Math.exp(-dt * 18f);
            hx += (x - hx) * k;
            hy += (y - hy) * k;
            hw += (w - hw) * k;
            hh += (h - hh) * k;
            if (Math.abs(x - hx) + Math.abs(y - hy) + Math.abs(w - hw) + Math.abs(h - hh) > 0.6f) moving = true;
        }
        float round = Math.min(hw, hh) / 2f;
        r.set(hx - hw / 2f, hy - hh / 2f, hx + hw / 2f, hy + hh / 2f);
        fill.setColor(Ui.alpha(t.a, 0.28f));
        c.drawRoundRect(r, round, round, fill);
        line.setColor(Ui.alpha(t.a, 0.35f));
        line.setStrokeWidth(10);
        c.drawRoundRect(r, round, round, line);
        line.setColor(t.a);
        line.setStrokeWidth(3);
        c.drawRoundRect(r, round, round, line);
    }

    // ---------------------------------------------------------------- the remote

    private void circle(Canvas c, float x, float y, float rad) {
        c.drawCircle(x, y, rad, fill);
        c.drawCircle(x, y, rad, line);
    }

    private void pill(Canvas c, float l, float top, float right, float bottom, float round) {
        r.set(l, top, right, bottom);
        c.drawRoundRect(r, round, round, fill);
        c.drawRoundRect(r, round, round, line);
    }

    /** The whole remote in its own units (TutorialMap.REMOTE), scaled once. */
    private void drawRemote(Canvas c, Ui.Theme t) {
        c.save();
        c.translate(REMOTE_X, REMOTE_Y);
        c.scale(REMOTE_S, REMOTE_S);
        fill.setColor(Ui.alpha(t.panel, 0.95f));
        line.setColor(Ui.alpha(t.a, 0.7f));
        line.setStrokeWidth(5);
        pill(c, 0, 0, TutorialMap.REMOTE_W, TutorialMap.REMOTE_H, 100);
        fill.setColor(Ui.alpha(t.bg0, 0.9f));
        line.setColor(Ui.alpha(t.dim, 0.9f));
        line.setStrokeWidth(4);
        circle(c, 103, 100, 46);
        circle(c, 422, 100, 46);
        circle(c, 262, 257, 62);
        circle(c, 115, 297, 60);
        circle(c, 408, 297, 60);
        circle(c, 262, 548, 207);
        circle(c, 262, 548, 84);
        circle(c, 115, 800, 60);
        circle(c, 262, 838, 62);
        circle(c, 408, 800, 60);
        pill(c, 54, 935, 178, 1210, 62);
        circle(c, 262, 1072, 46);
        pill(c, 346, 935, 470, 1210, 62);
        pill(c, 56, 1262, 244, 1352, 45);
        pill(c, 278, 1262, 466, 1352, 45);
        pill(c, 56, 1375, 244, 1465, 45);
        pill(c, 278, 1375, 466, 1465, 45);

        line.setColor(t.text);
        line.setStrokeWidth(7);
        // power
        r.set(81, 80, 125, 124);
        c.drawArc(r, -60, 300, false, line);
        c.drawLine(103, 70, 103, 100, line);
        // input: a box with an arrow into it
        r.set(404, 80, 444, 120);
        c.drawRect(r, line);
        c.drawLine(390, 100, 428, 100, line);
        c.drawLine(416, 88, 428, 100, line);
        c.drawLine(416, 112, 428, 100, line);
        // the voice button
        r.set(247, 219, 277, 271);
        c.drawRoundRect(r, 15, 15, line);
        r.set(232, 232, 292, 286);
        c.drawArc(r, 0, 180, false, line);
        c.drawLine(262, 286, 262, 302, line);
        // account
        c.drawCircle(115, 280, 14, line);
        r.set(88, 302, 142, 350);
        c.drawArc(r, 180, 180, false, line);
        // settings
        c.drawCircle(408, 297, 17, line);
        for (int i = 0; i < 8; i++) {
            double g = i * Math.PI / 4;
            float cos = (float) Math.cos(g), sin = (float) Math.sin(g);
            c.drawLine(408 + 20 * cos, 297 + 20 * sin, 408 + 31 * cos, 297 + 31 * sin, line);
        }
        // D-pad arrows
        chevron(c, 262, 405, 0, -1);
        chevron(c, 262, 691, 0, 1);
        chevron(c, 119, 548, -1, 0);
        chevron(c, 405, 548, 1, 0);
        // back, home, live TV
        c.drawLine(90, 800, 142, 800, line);
        c.drawLine(90, 800, 110, 780, line);
        c.drawLine(90, 800, 110, 820, line);
        path.reset();
        path.moveTo(232, 840);
        path.lineTo(262, 812);
        path.lineTo(292, 840);
        path.moveTo(241, 836);
        path.lineTo(241, 866);
        path.lineTo(283, 866);
        path.lineTo(283, 836);
        c.drawPath(path, line);
        r.set(384, 790, 432, 826);
        c.drawRect(r, line);
        c.drawLine(394, 772, 408, 790, line);
        c.drawLine(422, 772, 408, 790, line);
        // volume and channel
        c.drawLine(94, 1003, 138, 1003, line);
        c.drawLine(116, 981, 116, 1025, line);
        c.drawLine(94, 1143, 138, 1143, line);
        chevron(c, 408, 1003, 0, -1);
        chevron(c, 408, 1143, 0, 1);
        // mute
        path.reset();
        path.moveTo(236, 1060);
        path.lineTo(248, 1060);
        path.lineTo(264, 1046);
        path.lineTo(264, 1098);
        path.lineTo(248, 1084);
        path.lineTo(236, 1084);
        path.close();
        c.drawPath(path, line);
        c.drawLine(274, 1062, 294, 1082, line);
        c.drawLine(294, 1062, 274, 1082, line);
        // the app buttons carry plain words, not logos
        text.setColor(t.text);
        text.setTextSize(36);
        word(c, "YOUTUBE", 150, 1320);
        word(c, "NETFLIX", 372, 1320);
        word(c, "DISNEY", 150, 1433);
        word(c, "PARAMOUNT", 372, 1433);
        text.setColor(t.dim);
        text.setTextSize(64);
        word(c, "onn", 262, 1562);
        text.setTextSize(30);
        c.restore();
    }

    private void word(Canvas c, String s, float x, float y) { c.drawText(s, x - text.measureText(s) / 2f, y, text); }

    private void chevron(Canvas c, float x, float y, int dx, int dy) {
        float ax = x + dx * 11, ay = y + dy * 11;
        c.drawLine(ax, ay, x - dx * 9 + dy * 20, y - dy * 9 + dx * 20, line);
        c.drawLine(ax, ay, x - dx * 9 - dy * 20, y - dy * 9 - dx * 20, line);
    }

    // ---------------------------------------------------------------- the pad

    private void drawPad(Canvas c, Ui.Theme t, TutorialMap m, int padType) {
        int layout = PadTest.layout(padType) == PadTest.XBOX ? PadTest.XBOX : PadTest.PLAYSTATION;
        loadOutline(layout);
        c.save();
        c.translate(PAD_X, PAD_Y);
        c.scale(PAD_S, PAD_S);
        if (outline != null) {
            fill.setColor(Ui.alpha(t.panel, 0.95f));
            c.drawPath(outline[0], fill);
            for (int i = 0; i < outline.length; i++) {
                line.setColor(Ui.alpha(i == 0 ? t.a : t.dim, i == 0 ? 0.7f : 0.6f));
                line.setStrokeWidth(2f / PAD_S);
                c.drawPath(outline[i], line);
            }
        }
        c.restore();
        text.setTextSize(18);
        for (TutorialMap.Btn b : m.set()) {
            float x = PAD_X + b.x * PAD_S, y = PAD_Y + b.y * PAD_S, w = b.w * PAD_S, h = b.h * PAD_S;
            r.set(x - w / 2f, y - h / 2f, x + w / 2f, y + h / 2f);
            fill.setColor(Ui.alpha(t.bg0, 0.9f));
            line.setColor(Ui.alpha(t.text, 0.7f));
            line.setStrokeWidth(2);
            c.drawRoundRect(r, Math.min(w, h) / 2f, Math.min(w, h) / 2f, fill);
            c.drawRoundRect(r, Math.min(w, h) / 2f, Math.min(w, h) / 2f, line);
            text.setColor(t.text);
            fit(text, b.name, 18, Math.max(w, 52) - 4);
            word(c, b.name, x, y + 6);
        }
        text.setTextSize(30);
    }

    /** The controller, from the same hand written curves as the flat gamepad test (PadOutline). */
    private void loadOutline(int layout) {
        if (outlineLayout == layout) return;
        outlineLayout = layout;
        float[] s = PadOutline.start(layout), g = PadOutline.segments(layout);
        int n = g.length / 6;
        Path body = new Path();
        body.moveTo(s[0], s[1]);
        for (int i = 0; i < n; i++) body.cubicTo(g[i * 6], g[i * 6 + 1], g[i * 6 + 2], g[i * 6 + 3], g[i * 6 + 4], g[i * 6 + 5]);
        for (int i = n - 1; i >= 0; i--) {
            float x0 = i == 0 ? s[0] : g[(i - 1) * 6 + 4], y0 = i == 0 ? s[1] : g[(i - 1) * 6 + 5];
            body.cubicTo(-g[i * 6 + 2], g[i * 6 + 3], -g[i * 6], g[i * 6 + 1], -x0, y0);
        }
        body.close();
        Path extras = new Path();
        float[] rings = PadOutline.rings(layout);
        for (int i = 0; i + 2 < rings.length; i += 3) extras.addCircle(rings[i], rings[i + 1], rings[i + 2], Path.Direction.CW);
        addRects(extras, PadOutline.shoulders());
        addRects(extras, PadOutline.rects(layout));
        float[] ln = PadOutline.lines(layout);
        for (int i = 0; i + 3 < ln.length; i += 4) { extras.moveTo(ln[i], ln[i + 1]); extras.lineTo(ln[i + 2], ln[i + 3]); }
        outline = new Path[]{body, extras};
    }

    private static void addRects(Path p, float[] a) {
        for (int i = 0; i + 4 < a.length; i += 5) {
            p.addRoundRect(new RectF(a[i] - a[i + 2] / 2f, a[i + 1] - a[i + 3] / 2f, a[i] + a[i + 2] / 2f, a[i + 1] + a[i + 3] / 2f), a[i + 4], a[i + 4], Path.Direction.CW);
        }
    }
}
