package com.nokoding.deck;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** 2.57: draws an MsIcon. Each Path is built once. Main thread only. */
final class MsIconDraw {
    private MsIconDraw() {}

    private static final Path[] PATHS = new Path[MsIcon.PATHS.length];

    /** The icon's square box, centred on cx, cy, in the paint's color. */
    static void draw(Canvas c, int icon, float cx, float cy, float box, Paint p) {
        float s = box / 960f;
        c.save();
        c.translate(cx, cy);
        c.scale(s, s);
        c.translate(-480f + MsIcon.shift(icon), 480f);
        c.drawPath(path(icon), p);
        c.restore();
    }

    private static Path path(int icon) {
        Path made = PATHS[icon];
        if (made != null) return made;
        final Path path = new Path();
        MsIcon.read(MsIcon.PATHS[icon], new MsIcon.Sink() {
            @Override public void move(float x, float y) { path.moveTo(x, y); }
            @Override public void line(float x, float y) { path.lineTo(x, y); }
            @Override public void cubic(float x1, float y1, float x2, float y2, float x, float y) { path.cubicTo(x1, y1, x2, y2, x, y); }
            @Override public void close() { path.close(); }
        });
        PATHS[icon] = path;
        return path;
    }
}
