package com.nokoding.deck;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.text.TextPaint;

/**
 * 2.37: draws the control center's meters and its volume and brightness boxes. Paints, shapes and text buffers are made
 * once, so a frame allocates nothing. Geometry of the dial comes from KnobMath.
 */
final class CcArt {
    private static final int HEADER_N = 4;
    private static final String[] NAMES = {"CPU", "RAM", "DISK", "TEMP"};

    private static final class Txt {
        final char[] c = new char[32];
        int n;
    }

    private final Paint line = Ui.stroke(1), on = Ui.stroke(1), off = Ui.stroke(1), bad = Ui.stroke(1), fill = Ui.fill();
    private final Paint barOn = Ui.fill(), barOff = Ui.fill(), plate = Ui.fill(), plateLine = Ui.stroke(1);
    private final Paint num = Ui.text(Ui.MONO_B, 15), tiny = Ui.text(Ui.MONO, 11), big = Ui.text(Ui.MONO_B, 40), mid = Ui.text(Ui.MONO, 17);
    private final RectF arc = new RectF();
    private final Path box = new Path();

    // meters: the last readings and where they are gliding to
    private final CcMeters.Snapshot data = new CcMeters.Snapshot();
    private final KnobMath.Ease[] level = new KnobMath.Ease[HEADER_N], in = new KnobMath.Ease[HEADER_N];
    private final Txt[] head = new Txt[HEADER_N];
    private final Txt cpuBig = new Txt(), cpuSub = new Txt(), ramBig = new Txt(), ramSub = new Txt();
    private int cores = 1;

    CcArt() {
        for (int i = 0; i < HEADER_N; i++) {
            level[i] = new KnobMath.Ease();
            in[i] = new KnobMath.Ease();
            head[i] = new Txt();
        }
        themeChanged();
    }

    void themeChanged() {
        Ui.Theme t = Ui.T;
        line.setColor(t.text);
        line.setStrokeWidth(Math.max(1f, Ui.px(1.6f)));
        on.setColor(t.a);
        off.setColor(Ui.alpha(t.dim, 0.25f));
        bad.setColor(Ui.DANGER);
        barOn.setColor(t.a);
        barOff.setColor(Ui.alpha(t.dim, 0.25f));
        plate.setColor(Ui.alpha(t.bg0, 0.8f));
        plateLine.setColor(Ui.alpha(t.a, 0.5f));
        plateLine.setStrokeWidth(Math.max(1f, Ui.px(1.2f)));
        num.setTextSize(Ui.px(15));
        tiny.setTextSize(Ui.px(11));
        big.setTextSize(Ui.px(40));
        mid.setTextSize(Ui.px(17));
    }

    // ---------------------------------------------------------------- readings

    /** Takes the newest reading. Meters that can't be read stay out, new ones fade in. */
    void take(CcMeters m, long now, boolean effects) {
        m.copyTo(data);
        cores = m.cores();
        boolean instant = !effects;
        float[] v = {data.cpu, data.ram, data.sto, data.temp == MeterMath.NO_TEMP ? -1f : KnobMath.clamp(data.temp / 100f)};
        for (int i = 0; i < HEADER_N; i++) {
            boolean has = v[i] >= 0;
            if (has) level[i].set(v[i], now, MeterPlan.ANIM_MS, instant);
            if (has || in[i].isSet()) MeterPlan.show(in[i], has, now, instant);
        }
        Txt t = head[0];
        if (data.cpu >= 0) t.n = percent(t.c, 0, data.cpu);
        t = head[1];
        if (data.ram >= 0) t.n = percent(t.c, 0, data.ram);
        t = head[2];
        if (data.sto >= 0) t.n = percent(t.c, 0, data.sto);
        t = head[3];
        if (data.temp != MeterMath.NO_TEMP) t.n = Fmt.put(t.c, Fmt.num(t.c, 0, data.temp), 'C');
        if (data.cpu >= 0) {
            cpuBig.n = percent(cpuBig.c, 0, data.cpu);
            int tenths = Math.round(data.cpu * cores * 10);
            int o = Fmt.num(cpuSub.c, 0, tenths / 10);
            o = Fmt.put(cpuSub.c, o, '.');
            o = Fmt.num(cpuSub.c, o, tenths % 10);
            o = Fmt.str(cpuSub.c, o, " OF ");
            o = Fmt.num(cpuSub.c, o, cores);
            cpuSub.n = Fmt.str(cpuSub.c, o, " CORES");
        }
        if (data.ram >= 0) {
            ramBig.n = percent(ramBig.c, 0, data.ram);
            int o = Fmt.size(ramSub.c, 0, data.ramUsed);
            o = Fmt.str(ramSub.c, o, " / ");
            ramSub.n = Fmt.size(ramSub.c, o, data.ramTotal);
        }
    }

    private static int percent(char[] c, int o, float f) { return Fmt.put(c, Fmt.num(c, o, Math.round(f * 100)), '%'); }

    /** True while a meter still glides. */
    boolean moving(long now) {
        for (int i = 0; i < HEADER_N; i++) if (level[i].running(now) || in[i].running(now)) return true;
        return false;
    }

    // ---------------------------------------------------------------- the four header meters

    /** The meters between left and right, centred on cy. alpha follows the panel's title. */
    void header(Canvas c, float left, float right, float cy, long now, float alpha) {
        int n = 0;
        for (int i = 0; i < HEADER_N; i++) if (in[i].value(now) > 0.01f) n++;
        if (n == 0 || right - left < Ui.px(60) * n) return;
        float w = Math.min(Ui.px(84), (right - left) / n);
        float x = (left + right - w * n) / 2f + (w - Ui.px(70)) / 2f;
        for (int i = 0; i < HEADER_N; i++) {
            float a = in[i].value(now) * alpha;
            if (in[i].value(now) <= 0.01f) continue;
            float cx = x + Ui.px(15), r = Ui.px(15);
            float f = level[i].value(now);
            arc.set(cx - r, cy - r, cx + r, cy + r);
            on.setStrokeWidth(Ui.px(3));
            off.setStrokeWidth(Ui.px(3));
            bad.setStrokeWidth(Ui.px(3));
            off.setColor(Ui.alpha(Ui.T.dim, 0.25f * a));
            Paint p = f > 0.9f ? bad : on;
            p.setAlpha(Math.round(255 * a));
            int lit = Math.round(f * 10);
            for (int k = 0; k < 10; k++) c.drawArc(arc, 135 + k * 27f, 21f, false, k < lit ? p : off);
            p.setAlpha(255);
            icon(c, i, cx, cy, a);
            num.setColor(Ui.alpha(Ui.T.text, a));
            c.drawText(head[i].c, 0, head[i].n, x + Ui.px(34), cy + Ui.px(1), num);
            tiny.setColor(Ui.alpha(Ui.T.dim, a));
            // without /proc/stat only Deck's own share is known, and it must not pass for the whole box
            c.drawText(i == 0 && !data.wholeCpu ? "VISOR" : NAMES[i], x + Ui.px(34), cy + Ui.px(13), tiny);
            x += w;
        }
    }

    private void icon(Canvas c, int kind, float cx, float cy, float a) {
        line.setAlpha(Math.round(255 * a));
        float u = Ui.px(1);
        switch (kind) {
            case 0:   // processor: a chip with pins
                c.drawRect(cx - 5 * u, cy - 5 * u, cx + 5 * u, cy + 5 * u, line);
                for (int k = -1; k <= 1; k++) {
                    c.drawLine(cx + k * 3 * u, cy - 8 * u, cx + k * 3 * u, cy - 5 * u, line);
                    c.drawLine(cx + k * 3 * u, cy + 5 * u, cx + k * 3 * u, cy + 8 * u, line);
                }
                break;
            case 1:   // memory: a stick with teeth
                c.drawRect(cx - 8 * u, cy - 5 * u, cx + 8 * u, cy + 2 * u, line);
                for (int k = -2; k <= 2; k++) c.drawLine(cx + k * 3 * u, cy + 2 * u, cx + k * 3 * u, cy + 6 * u, line);
                break;
            case 2:   // storage: a drive
                c.drawRect(cx - 7 * u, cy - 6 * u, cx + 7 * u, cy + 6 * u, line);
                c.drawLine(cx - 7 * u, cy + u, cx + 7 * u, cy + u, line);
                c.drawCircle(cx + 3.5f * u, cy + 3.5f * u, 0.8f * u, line);
                break;
            default:  // temperature: a thermometer
                c.drawLine(cx, cy - 8 * u, cx, cy + 2 * u, line);
                c.drawCircle(cx, cy + 5 * u, 3 * u, line);
                c.drawLine(cx + 2 * u, cy - 6 * u, cx + 5 * u, cy - 6 * u, line);
                c.drawLine(cx + 2 * u, cy - 3 * u, cx + 5 * u, cy - 3 * u, line);
        }
        line.setAlpha(255);
    }

    // ---------------------------------------------------------------- the two APPS meters

    /** CPU and RAM side by side in r. A value that can't be read shows NOT AVAILABLE. */
    void detail(Canvas c, RectF r, long now, float alpha) {
        float gap = Ui.px(12), w = (r.width() - gap) / 2f;
        panel(c, r.left, r.top, w, r.height(), data.cpu >= 0 && !data.wholeCpu ? "VISOR CPU" : "CPU", 0, cpuBig, cpuSub, now, alpha);
        panel(c, r.left + w + gap, r.top, w, r.height(), "RAM", 1, ramBig, ramSub, now, alpha);
    }

    private void panel(Canvas c, float x, float y, float w, float h, String name, int i, Txt value, Txt sub, long now, float alpha) {
        Ui.cut(box, x, y, x + w, y + h, Ui.px(14), Ui.px(4));
        plate.setAlpha(Math.round(204 * alpha));
        c.drawPath(box, plate);
        plateLine.setAlpha(Math.round(128 * alpha));
        c.drawPath(box, plateLine);
        float l = x + Ui.px(20), rr = x + w - Ui.px(20);
        mid.setColor(Ui.alpha(Ui.T.a, alpha));
        c.drawText(name, l, y + Ui.px(34), mid);
        float have = in[i].value(now) * alpha;
        float f = have > 0 ? level[i].value(now) : 0f;
        if (have > 0.01f) {
            big.setColor(Ui.alpha(Ui.T.text, have));
            float vw = big.measureText(value.c, 0, value.n);
            c.drawText(value.c, 0, value.n, rr - vw, y + Ui.px(52), big);
            mid.setColor(Ui.alpha(Ui.T.dim, have));
            c.drawText(sub.c, 0, sub.n, l, y + Ui.px(86), mid);
        } else {
            mid.setColor(Ui.alpha(Ui.T.dim, alpha));
            c.drawText(data.ramTotal == 0 ? "READING" : "NOT AVAILABLE", l, y + Ui.px(86), mid);
        }
        int segs = 20, lit = Math.round(f * segs);
        float seg = (w - Ui.px(40)) / segs, by = y + h - Ui.px(36);
        barOn.setColor(Ui.alpha(f > 0.9f ? Ui.DANGER : Ui.T.a, alpha));
        barOff.setColor(Ui.alpha(Ui.T.dim, 0.25f * alpha));
        for (int q = 0; q < segs; q++) c.drawRect(l + q * seg, by, l + (q + 1) * seg - Ui.px(3), by + Ui.px(14), q < lit ? barOn : barOff);
    }

    // ---------------------------------------------------------------- volume and brightness

    /** The dial in r: the track, the lit part and the pointer. f is 0..1, and below 0 means the value is not known. */
    void knob(Canvas c, RectF r, float f, boolean ccwUp, float alpha) {
        float cx = r.centerX(), cy = r.top + r.height() * 0.52f, rad = r.height() * 0.29f;
        arc.set(cx - rad, cy - rad, cx + rad, cy + rad);
        float w = Ui.px(10);
        on.setStrokeWidth(w);
        off.setStrokeWidth(w);
        off.setColor(Ui.alpha(Ui.T.dim, 0.25f * alpha));
        c.drawArc(arc, KnobMath.arcStart(ccwUp), KnobMath.arcSweep(1f, ccwUp), false, off);
        if (f >= 0) {
            on.setColor(Ui.alpha(Ui.T.a, alpha));
            c.drawArc(arc, KnobMath.arcStart(ccwUp), KnobMath.arcSweep(f, ccwUp), false, on);
        }
        // the knob itself, with its pointer
        float inner = rad - Ui.px(16);
        fill.setColor(Ui.alpha(Ui.T.panel, alpha));
        c.drawCircle(cx, cy, inner, fill);
        plateLine.setAlpha(Math.round(128 * alpha));
        c.drawCircle(cx, cy, inner, plateLine);
        if (f >= 0) {
            double a = Math.toRadians(KnobMath.angle(f, ccwUp));
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            line.setStrokeWidth(Ui.px(5));
            line.setAlpha(Math.round(255 * alpha));
            c.drawLine(cx + cos * inner * 0.3f, cy + sin * inner * 0.3f, cx + cos * (inner - Ui.px(6)), cy + sin * (inner - Ui.px(6)), line);
            line.setStrokeWidth(Math.max(1f, Ui.px(1.6f)));
            line.setAlpha(255);
        }
        on.setColor(Ui.T.a);
    }

    /** A horizontal (vertical false) or upright bar in the middle of r. */
    void bar(Canvas c, RectF r, float f, boolean vertical, boolean rtl, float alpha) {
        int segs = vertical ? 12 : 16, lit = f <= 0 ? 0 : Math.max(1, Math.round(f * segs));
        barOn.setColor(Ui.alpha(Ui.T.a, alpha));
        barOff.setColor(Ui.alpha(Ui.T.dim, 0.25f * alpha));
        if (vertical) {
            float h = r.height() * 0.58f, top = r.top + r.height() * 0.21f, seg = h / segs, l = r.centerX() - Ui.px(26);
            for (int q = 0; q < segs; q++) {
                float b = top + h - q * seg;
                c.drawRect(l, b - seg + Ui.px(3), l + Ui.px(52), b, q < lit ? barOn : barOff);
            }
        } else {
            float w = r.width() - Ui.px(36), seg = w / segs, y = r.top + r.height() * 0.52f - Ui.px(14);
            for (int q = 0; q < segs; q++) {
                float x = r.left + Ui.px(18) + (rtl ? segs - 1 - q : q) * seg;
                c.drawRect(x, y, x + seg - Ui.px(3), y + Ui.px(28), q < lit ? barOn : barOff);
            }
        }
    }
}
