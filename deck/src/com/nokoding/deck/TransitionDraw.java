package com.nokoding.deck;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/**
 * 2.28: draws one frame of a transition over the scene, on a Canvas only. No bitmap, no screenshot, nothing of any
 * other app: the effect only decides which pixels of the scene's own drawing show, so when it ends the system under
 * the overlay window shows through. Paints, paths and the three schedules are reused from frame to frame.
 *
 * The scene is drawn by a callback, once for most styles and once per slice for GLITCH. Wake and sleep fill the
 * surround with black first. Leaving leaves it clear.
 */
final class TransitionDraw {
    interface Content { void draw(Canvas c); }

    private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG), glyphP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path clip = new Path();
    private final float[] r4 = new float[4];
    private final char[] one = new char[1];
    private final TransitionTiles tiles = new TransitionTiles();
    private final TransitionGlitch glitch = new TransitionGlitch();
    private final TransitionRain rain = new TransitionRain();
    private long builtSeed;
    private int builtW = -1, builtH = -1;

    TransitionDraw() {
        fillP.setStyle(Paint.Style.FILL);
        glyphP.setTypeface(Ui.MONO_B);
        glyphP.setTextAlign(Paint.Align.CENTER);
    }

    private void ensure(int w, int h, long seed) {
        if (builtW == w && builtH == h && builtSeed == seed) return;
        builtW = w; builtH = h; builtSeed = seed;
        tiles.build(w, h, seed);
        glitch.build(h, seed);
        rain.build(w, h, seed);
    }

    /**
     * @param p         progress 0 to 1 from TransitionRun
     * @param layerFade FADE leaving fades the scene with a layer here. The scene window does it with the view's alpha instead.
     */
    void draw(Canvas c, int w, int h, long now, TransitionRun run, float p, boolean layerFade, Content content) {
        if (run.hold()) { c.drawColor(0xFF000000); return; }
        ensure(w, h, run.seed);
        boolean in = run.in();
        if (run.surroundBlack()) c.drawColor(0xFF000000);
        switch (run.style) {
            case TransitionStyle.CRT: crt(c, w, h, in, p, content); break;
            case TransitionStyle.TILES: tiles(c, in, p, content); break;
            case TransitionStyle.GLITCH: glitch(c, w, h, in, p, content); break;
            case TransitionStyle.MATRIX: matrix(c, w, h, in, p, run.elapsed(now), content); break;
            default: fade(c, w, h, run, in, p, layerFade, content); break;
        }
    }

    private void fade(Canvas c, int w, int h, TransitionRun run, boolean in, float p, boolean layerFade, Content content) {
        float e = TransitionMath.ease(p);
        if (run.surroundBlack()) {
            content.draw(c);
            float cover = in ? 1f - e : e;
            if (cover > 0f) c.drawColor(Math.min(255, Math.round(cover * 255f)) << 24);
        } else if (layerFade) {
            int sc = c.saveLayerAlpha(0, 0, w, h, Math.round((1f - e) * 255f));
            content.draw(c);
            c.restoreToCount(sc);
        } else {
            content.draw(c);
        }
    }

    private void crt(Canvas c, int w, int h, boolean in, float p, Content content) {
        float glow = in ? TransitionMath.crtIn(p, w, h, r4) : TransitionMath.crtOut(p, w, h, r4);
        float l = r4[0], t = r4[1], r = r4[2], b = r4[3];
        if (r - l < 0.5f || b - t < 0.5f) return;
        c.save();
        c.clipRect(l, t, r, b);
        content.draw(c);
        c.restore();
        if (glow > 0.01f) {
            fillP.setColor(Ui.alpha(0xFFFFFFFF, Math.min(0.9f, glow * 0.75f)));
            c.drawRect(l, t, r, b, fillP);
        }
    }

    private void tiles(Canvas c, boolean in, float p, Content content) {
        clip.reset();
        int n = 0;
        for (int i = 0; i < tiles.count; i++) {
            if (tiles.rect(i, p, in, r4)) { clip.addRect(r4[0], r4[1], r4[2], r4[3], Path.Direction.CW); n++; }
        }
        if (n == 0) return;
        c.save();
        c.clipPath(clip);
        content.draw(c);
        c.restore();
        // a tile that is turning gets a tint of the accent colour, so the grid reads as squares and not as a wipe
        for (int i = 0; i < tiles.count; i++) {
            float s = tiles.scale(i, p, in);
            if (s <= 0.002f || s >= 0.999f) continue;
            if (!tiles.rect(i, p, in, r4)) continue;
            fillP.setColor(Ui.alpha(Ui.T.a, (1f - s) * 0.55f));
            c.drawRect(r4[0], r4[1], r4[2], r4[3], fillP);
        }
    }

    private void glitch(Canvas c, int w, int h, boolean in, float p, Content content) {
        float split = glitch.split(p, in, w);
        for (int i = 0; i < TransitionGlitch.SLICES; i++) {
            if (!glitch.on(i, p, in)) continue;
            float off = glitch.offset(i, p, in, w);
            float t = glitch.top[i], b = glitch.top[i + 1];
            c.save();
            c.clipRect(0, t, w, b);
            if (off != 0f) c.translate(off, 0);
            content.draw(c);
            c.restore();
            if (off != 0f && split > 0.5f) {
                // the colour fringes at the two ends of a slice that jumped
                fillP.setColor(Ui.alpha(0xFFFF2EC8, 0.40f));
                c.drawRect(off, t, off + split, b, fillP);
                fillP.setColor(Ui.alpha(0xFF22E4FF, 0.40f));
                c.drawRect(w + off - split, t, w + off, b, fillP);
            }
        }
        int fs = glitch.flashSlice(p, in);
        if (fs >= 0) {
            fillP.setColor(Ui.alpha(0xFFFF2EC8, 0.20f));
            c.drawRect(0, glitch.top[fs], w, glitch.top[fs + 1], fillP);
            int o = (fs + 1) % TransitionGlitch.SLICES;
            fillP.setColor(Ui.alpha(0xFF22E4FF, 0.14f));
            c.drawRect(0, glitch.top[o], w, glitch.top[o + 1], fillP);
        }
    }

    private void matrix(Canvas c, int w, int h, boolean in, float p, long elapsedMs, Content content) {
        clip.reset();
        int n = 0;
        for (int i = 0; i < rain.cols; i++) {
            if (rain.colRect(i, p, in, w, h, r4)) { clip.addRect(r4[0], r4[1], r4[2], r4[3], Path.Direction.CW); n++; }
        }
        if (n > 0) {
            c.save();
            c.clipPath(clip);
            content.draw(c);
            c.restore();
        }
        int tick = (int) (elapsedMs / 70L);
        float cell = rain.cell;
        glyphP.setTextSize(cell * 0.9f);
        int head = Ui.mix(0xFFFFFFFF, Ui.T.a, 0.35f);
        for (int i = 0; i < rain.cols; i++) {
            if (!rain.moving(i, p)) continue;
            float e = rain.edge(i, p, h);
            float x = i * cell + cell / 2f;
            for (int k = 0; k < TransitionRain.TRAIL; k++) {
                float y = e - k * cell;
                if (y < 0f || y - cell > h) continue;
                float a = (float) Math.pow(1f - k / (float) TransitionRain.TRAIL, 1.4);
                glyphP.setColor(k == 0 ? head : Ui.alpha((i + k) % 5 == 0 ? Ui.T.b : Ui.T.a, a * 0.9f));
                one[0] = TransitionRain.GLYPHS[rain.glyph(i, k, tick)];
                c.drawText(one, 0, 1, x, y, glyphP);
            }
        }
    }
}
