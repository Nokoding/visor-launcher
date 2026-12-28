package com.nokoding.visorlink;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Deck's HUD panel as a drawable: a big 45 degree cut on the top left and bottom right corners and a small cut on the other
 * two (the same shape as Deck's Ui.cut), a thin edge line and a soft glow made of two wider, fainter strokes (no blur, so it is
 * cheap). glow is the resting glow (0 to 1), flash is the extra glow of a press that fades out. No bitmaps.
 */
final class CutDrawable extends Drawable {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo1 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo2 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float big, small, inset, thin;
    private int fillColor, fillColor2, edgeColor;
    private float glow = 0.35f, flash;

    /** bigDp is the big cut; the small cut is a third of it. edge is the line and glow color. */
    CutDrawable(Context c, int fillColor, int edgeColor, float glow, int bigDp) {
        float d = c.getResources().getDisplayMetrics().density;
        this.big = bigDp * d;
        this.small = bigDp * d / 3f;
        this.inset = 3f * d;
        this.thin = Math.max(1f, 1.1f * d);
        this.fillColor = fillColor;
        this.fillColor2 = Ui.alpha(Ui.PANEL2, (fillColor >>> 24) / 255f);
        this.edgeColor = edgeColor;
        this.glow = glow;
        fill.setStyle(Paint.Style.FILL);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(thin);
        edge.setStrokeJoin(Paint.Join.MITER);
        halo1.setStyle(Paint.Style.STROKE);
        halo1.setStrokeWidth(thin * 4f);
        halo2.setStyle(Paint.Style.STROKE);
        halo2.setStrokeWidth(thin * 2.4f);
    }

    void setColors(int fillColor, int edgeColor) {
        this.fillColor = fillColor;
        this.fillColor2 = Ui.alpha(Ui.PANEL2, (fillColor >>> 24) / 255f);
        this.edgeColor = edgeColor;
        buildShader();
        invalidateSelf();
    }

    int edgeColor() {
        return edgeColor;
    }

    void setGlow(float g) {
        glow = g;
        invalidateSelf();
    }

    /** The press flash, 0 to 1. Animated by Anim.flash. */
    void setFlash(float f) {
        flash = f;
        invalidateSelf();
    }

    float flash() {
        return flash;
    }

    @Override
    protected void onBoundsChange(Rect b) {
        float l = b.left + inset, t = b.top + inset, r = b.right - inset, bt = b.bottom - inset;
        float maxCut = Math.min(r - l, bt - t) * 0.45f;
        float bg = Math.min(big, maxCut), sm = Math.min(small, maxCut);
        path.reset();
        if (r > l && bt > t) {
            path.moveTo(l + bg, t);
            path.lineTo(r - sm, t);
            path.lineTo(r, t + sm);
            path.lineTo(r, bt - bg);
            path.lineTo(r - bg, bt);
            path.lineTo(l + sm, bt);
            path.lineTo(l, bt - sm);
            path.lineTo(l, t + bg);
            path.close();
        }
        buildShader();
    }

    private void buildShader() {
        Rect b = getBounds();
        if (b.height() <= 0) return;
        fill.setShader(new LinearGradient(0, b.top, 0, b.bottom, fillColor, fillColor2, Shader.TileMode.CLAMP));
    }

    @Override
    public void draw(Canvas c) {
        if (path.isEmpty()) return;
        c.drawPath(path, fill);
        float g = Math.min(1f, glow + flash * 0.8f);
        if (g > 0.01f) {
            halo1.setColor(Ui.alpha(edgeColor, 0.10f * g));
            halo2.setColor(Ui.alpha(edgeColor, 0.22f * g));
            c.drawPath(path, halo1);
            c.drawPath(path, halo2);
        }
        edge.setColor(Ui.alpha(edgeColor, Math.min(1f, 0.70f + flash * 0.3f)));
        c.drawPath(path, edge);
    }

    @Override public void setAlpha(int alpha) { /* the colors carry their own alpha */ }

    @Override public void setColorFilter(ColorFilter cf) { /* not used */ }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /** The padding a view needs so its content stays inside the glow and the cut corners. */
    int pad() {
        return Math.round(inset + small);
    }
}
