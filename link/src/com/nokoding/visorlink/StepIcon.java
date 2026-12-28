package com.nokoding.visorlink;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** 1.14: one Material Symbol, drawn, not a button. Its colour and shape can change. */
final class StepIcon extends View {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path(), drawn = new Path();
    private final Matrix m = new Matrix();

    StepIcon(Context c, int icon, int colour) {
        super(c);
        set(icon, colour);
    }

    void set(int icon, int colour) {
        path.reset();
        MsIcon.read(MsIcon.PATHS[icon], new MsIcon.Sink() {
            @Override public void move(float x, float y) { path.moveTo(x, y); }
            @Override public void line(float x, float y) { path.lineTo(x, y); }
            @Override public void cubic(float x1, float y1, float x2, float y2, float x, float y) { path.cubicTo(x1, y1, x2, y2, x, y); }
            @Override public void close() { path.close(); }
        });
        ink.setColor(colour);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = Math.min(getWidth(), getHeight()) / 960f;
        m.setTranslate(0, 960);
        m.postScale(s, s);
        m.postTranslate((getWidth() - 960 * s) / 2, (getHeight() - 960 * s) / 2);
        path.transform(m, drawn);
        c.drawPath(drawn, ink);
    }
}
