package com.nokoding.deck;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * 2.49 music screen: all of its drawing, in 1920 by 1080 design pixels (the caller scales the canvas). The numbers are
 * in MusicLook. It uses only android.graphics, so it can be rendered on a desktop with a stand in for those classes.
 * Paints are made once. A frame allocates nothing: the words are cut and the pictures made when a song arrives.
 */
final class MusicPainter {
    /** One song, ready to draw. */
    static final class Scene {
        Bitmap art, blur, icon;
        String title = "", artist = "", album = "", app = "", titleCut = "", artistCut = "", albumCut = "";
        float titleW, coverLuma;
        boolean scrolls, airplay;
        int accentA, accentB;
        LinearGradient barShade, lineShade;

        /** Frees what this scene made. The cover it was given belongs to the hub. */
        void release() {
            if (blur != null) blur.recycle();
            if (art != null) art.recycle();
            blur = art = null;
        }
    }

    private final Paint fill = Ui.fill(), edge = Ui.stroke(2), pic = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint title, artist, album, small, times, clock, state, hint, bars = Ui.fill(), line = Ui.fill();
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final Path shape = new Path();
    private final LinearGradient foot;
    /** A scrolling title fades at the ends of its room: at the right only while it waits, at both while it moves. */
    private final LinearGradient fadeRight, fadeBoth;

    MusicPainter() {
        title = Ui.text(Ui.COND_B, MusicLook.TITLE);
        artist = Ui.text(Ui.COND_B, MusicLook.ARTIST);
        album = Ui.text(Ui.COND, MusicLook.ALBUM);
        small = Ui.text(Ui.COND_B, MusicLook.BADGE);
        times = Ui.text(Ui.MONO, MusicLook.TIME);
        clock = Ui.text(Ui.MONO, MusicLook.CLOCK);
        state = Ui.text(Ui.HEAD_M, MusicLook.STATE);
        state.setLetterSpacing(Ui.LABEL_SPACING + 0.1f);
        hint = Ui.text(Ui.HEAD_M, MusicLook.HINT);
        hint.setLetterSpacing(Ui.LABEL_SPACING);
        foot = new LinearGradient(0, 620, 0, 1080, 0x00000000, (Math.round(MusicLook.BG_FOOT * 255) << 24), Shader.TileMode.CLAMP);
        float l = MusicLook.TEXT_X, r = MusicLook.TEXT_R, k = MusicLook.SCROLL_FADE / (r - l);
        fadeRight = new LinearGradient(l, 0, r, 0, new int[]{0xFFFFFFFF, 0xFFFFFFFF, 0x00FFFFFF}, new float[]{0, 1 - k, 1}, Shader.TileMode.CLAMP);
        fadeBoth = new LinearGradient(l, 0, r, 0, new int[]{0x00FFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0x00FFFFFF}, new float[]{0, k, 1 - k, 1}, Shader.TileMode.CLAMP);
    }

    // ------------------------------------------------------------------ making a scene (once per song)

    /**
     * @param cover null for a drawn pattern in the theme's accent
     */
    Scene scene(Bitmap cover, Bitmap icon, String t, String ar, String al, String app, boolean airplay, int style) {
        Scene s = new Scene();
        s.icon = icon;
        s.airplay = airplay;
        int side = (int) MusicLook.COVER;
        s.art = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(s.art);
        if (cover != null) {
            int w = cover.getWidth(), h = cover.getHeight(), k = Math.min(w, h);
            src.set((w - k) / 2, (h - k) / 2, (w - k) / 2 + k, (h - k) / 2 + k);
            dst.set(0, 0, side, side);
            c.drawColor(0xFF000000);
            c.drawBitmap(cover, src, dst, pic);
        } else {
            pattern(c, side, Ui.T.a, Ui.T.b, Ui.T.bg1);
        }
        int n = MusicLook.BLUR_W;
        Bitmap tiny = Bitmap.createScaledBitmap(s.art, n, n, true);
        int[] px = new int[n * n];
        tiny.getPixels(px, 0, n, 0, 0, n, n);
        if (tiny != s.art) tiny.recycle();
        int[] two = new int[2];
        if (cover != null) MusicLook.accents(px, Ui.T.a, Ui.T.b, two);
        else { two[0] = MusicLook.readable(Ui.T.a); two[1] = MusicLook.readable(Ui.T.b); }
        s.accentA = two[0];
        s.accentB = two[1];
        MusicBlur.blur(px, n, n, MusicLook.BLUR_RADIUS, MusicLook.BLUR_PASSES);
        s.coverLuma = MusicLook.shownLuma(px);
        s.blur = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        s.blur.setPixels(px, 0, n, 0, 0, n, n);
        s.barShade = new LinearGradient(MusicLook.BARS_L, 0, MusicLook.BARS_R, 0, s.accentA, s.accentB, Shader.TileMode.CLAMP);
        s.lineShade = new LinearGradient(MusicLook.TEXT_X, 0, MusicLook.TEXT_R, 0, s.accentA, s.accentB, Shader.TileMode.CLAMP);
        words(s, t, ar, al, app);
        return s;
    }

    private void words(Scene s, String t, String ar, String al, String app) {
        s.title = oneLine(t);
        s.artist = oneLine(ar);
        s.album = oneLine(al);
        s.app = oneLine(app);
        float room = MusicLook.TEXT_R - MusicLook.TEXT_X;
        s.titleW = title.measureText(s.title);
        s.scrolls = s.titleW > room;
        s.titleCut = s.scrolls ? cut(s.title, title, room) : s.title;
        s.artistCut = cut(s.artist, artist, room);
        s.albumCut = cut(s.album, album, room);
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replace('\n', ' ').replace('\r', ' ').trim();
    }

    static String cut(String s, Paint p, float width) {
        if (p.measureText(s) <= width) return s;
        String dots = "\u2026";
        int lo = 0, hi = s.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (p.measureText(s.substring(0, mid) + dots) <= width) lo = mid;
            else hi = mid - 1;
        }
        if (lo > 0 && Character.isHighSurrogate(s.charAt(lo - 1))) lo--;
        return s.substring(0, lo).trim() + dots;
    }

    /** No cover: rings and slanted lines in the theme's accents. */
    private void pattern(Canvas c, int side, int a, int b, int base) {
        c.drawColor(Ui.mix(base, 0xFF000000, 0.15f));
        float mid = side / 2f;
        edge.setStrokeWidth(2);
        for (int i = -side; i < side; i += 28) {
            edge.setColor(Ui.alpha(b, 0.16f));
            c.drawLine(i, side, i + side, 0, edge);
        }
        fill.setColor(Ui.alpha(a, 0.28f));
        c.drawCircle(mid, mid, side * 0.33f, fill);
        fill.setColor(Ui.mix(base, 0xFF000000, 0.35f));
        c.drawCircle(mid, mid, side * 0.29f, fill);
        for (int i = 0; i < 4; i++) {
            float r = side * (0.10f + 0.085f * i);
            edge.setStrokeWidth(i == 2 ? 8 : 3);
            edge.setColor(Ui.alpha(i % 2 == 0 ? a : b, 0.95f - i * 0.16f));
            dst.set(mid - r, mid - r, mid + r, mid + r);
            c.drawArc(dst, -50 + i * 77, 250 - i * 25, false, edge);
        }
        fill.setColor(a);
        shape.reset();
        shape.moveTo(mid - 14, mid - 22);
        shape.lineTo(mid + 24, mid);
        shape.lineTo(mid - 14, mid + 22);
        shape.close();
        c.drawPath(shape, fill);
    }

    // ------------------------------------------------------------------ the background layer (drawn once, moved as a layer)

    /**
     * The blurred cover, darkened, over all of a w by h area (in the canvas's own units). The area is the background layer,
     * which is BG_ZOOM times the screen, so it can drift without showing an edge.
     */
    void background(Canvas c, Scene s, float w, float h, int dimPct) {
        if (s == null || s.blur == null) return;
        int n = s.blur.getWidth();
        int band = Math.max(1, Math.round(n * Math.min(1f, h / w)));
        src.set(0, (n - band) / 2, n, (n - band) / 2 + band);
        dst.set(0, 0, w, h);
        c.drawBitmap(s.blur, src, dst, pic);
        fill.setShader(null);
        fill.setColor(Math.round(MusicLook.shade(dimPct, s.coverLuma) * 255) << 24);
        c.drawRect(dst, fill);
        fill.setColor(0xFF000000);
        fill.setShader(foot);
        c.save();
        c.scale(w / 1920f, h / 1080f);
        c.drawRect(0, 620, 1920, 1080, fill);
        c.restore();
        fill.setShader(null);
    }

    // ------------------------------------------------------------------ the song layer (drawn when it changes, and while a title scrolls)

    void card(Canvas c, Scene s, int style, float scroll) {
        if (s == null || s.art == null) return;
        boolean glass = style == MusicLook.GLASS;
        if (glass) frost(c, s);
        float x = MusicLook.COVER_X, y = MusicLook.COVER_Y, k = MusicLook.COVER;
        dst.set(x, y, x + k, y + k);
        if (glass) {
            c.save();
            shape.reset();
            shape.addRoundRect(dst, MusicLook.COVER_ROUND, MusicLook.COVER_ROUND, Path.Direction.CW);
            c.clipPath(shape);
            c.drawBitmap(s.art, null, dst, pic);
            c.restore();
        } else {
            c.drawBitmap(s.art, null, dst, pic);
            edge.setStrokeWidth(2);
            edge.setColor(0x33FFFFFF);
            c.drawRect(dst, edge);
            brackets(c, s);
        }
        float tx = MusicLook.TEXT_X;
        title.setColor(0xFFFFFFFF);
        if (s.scrolls && scroll >= 0) {
            c.save();
            title.setShader(scroll > 0 ? fadeBoth : fadeRight);
            c.clipRect(tx, MusicLook.TITLE_Y - MusicLook.TITLE * 1.1f, MusicLook.TEXT_R, MusicLook.TITLE_Y + MusicLook.TITLE * 0.4f);
            float loop = s.titleW + MusicLook.SCROLL_GAP;
            c.drawText(s.title, tx - scroll, MusicLook.TITLE_Y, title);
            if (scroll > 0) c.drawText(s.title, tx - scroll + loop, MusicLook.TITLE_Y, title);
            c.restore();
            title.setShader(null);
        } else {
            c.drawText(s.titleCut, tx, MusicLook.TITLE_Y, title);
        }
        artist.setColor(s.accentA);
        c.drawText(s.artistCut, tx, MusicLook.ARTIST_Y, artist);
        album.setColor(0xB8FFFFFF);
        c.drawText(s.albumCut, tx, MusicLook.ALBUM_Y, album);
        // the app's own icon and name, small
        float by = glass ? MusicLook.GLASS_BADGE_Y : MusicLook.BADGE_Y;
        float bx = x;
        if (s.icon != null) {
            dst.set(bx, by - MusicLook.BADGE_ICON * 0.78f, bx + MusicLook.BADGE_ICON, by - MusicLook.BADGE_ICON * 0.78f + MusicLook.BADGE_ICON);
            c.drawBitmap(s.icon, null, dst, pic);
            bx += MusicLook.BADGE_ICON + 16;
        }
        small.setColor(0xB0FFFFFF);
        c.drawText(s.app, bx, by, small);
    }

    /** GLASS: the card shows the blurred cover again, lighter, with a tint and a thin light edge. */
    private void frost(Canvas c, Scene s) {
        dst.set(MusicLook.CARD_L, MusicLook.CARD_T, MusicLook.CARD_R, MusicLook.CARD_B);
        c.save();
        shape.reset();
        shape.addRoundRect(dst, MusicLook.CARD_ROUND, MusicLook.CARD_ROUND, Path.Direction.CW);
        c.clipPath(shape);
        if (s.blur != null) {
            int n = s.blur.getWidth(), band = Math.round(n * 9 / 16f);
            src.set(0, (n - band) / 2, n, (n - band) / 2 + band);
            float zw = 1920 * MusicLook.BG_ZOOM, zh = 1080 * MusicLook.BG_ZOOM;
            dst.set((1920 - zw) / 2, (1080 - zh) / 2, (1920 + zw) / 2, (1080 + zh) / 2);
            c.drawBitmap(s.blur, src, dst, pic);
            float shade = Math.max(MusicLook.BG_MIN_SHADE, MusicLook.shade(75, s.coverLuma) - MusicLook.CARD_SHADE_LESS);
            c.drawColor(Math.round(shade * 255) << 24);
            c.drawColor(Math.round(MusicLook.CARD_TINT * 255) << 24 | 0xFFFFFF);
        }
        c.restore();
        dst.set(MusicLook.CARD_L, MusicLook.CARD_T, MusicLook.CARD_R, MusicLook.CARD_B);
        edge.setStrokeWidth(2);
        edge.setColor(Math.round(MusicLook.CARD_EDGE * 255) << 24 | 0xFFFFFF);
        c.drawRoundRect(dst, MusicLook.CARD_ROUND, MusicLook.CARD_ROUND, edge);
    }

    private void brackets(Canvas c, Scene s) {
        float l = MusicLook.COVER_X - MusicLook.BRACKET_GAP, t = MusicLook.COVER_Y - MusicLook.BRACKET_GAP;
        float r = MusicLook.COVER_X + MusicLook.COVER + MusicLook.BRACKET_GAP, b = MusicLook.COVER_Y + MusicLook.COVER + MusicLook.BRACKET_GAP;
        float k = MusicLook.BRACKET_LEN, w = MusicLook.BRACKET_W;
        fill.setShader(null);
        fill.setColor(s.accentA);
        c.drawRect(l, t, l + k, t + w, fill);
        c.drawRect(l, t, l + w, t + k, fill);
        c.drawRect(l, b - w, l + k, b, fill);
        c.drawRect(l, b - k, l + w, b, fill);
        fill.setColor(s.accentB);
        c.drawRect(r - k, t, r, t + w, fill);
        c.drawRect(r - w, t, r, t + k, fill);
        c.drawRect(r - k, b - w, r, b, fill);
        c.drawRect(r - w, b - k, r, b, fill);
    }

    // ------------------------------------------------------------------ the live layer (bars, progress, state, clock, hint, glitch)

    /**
     * @param playMix 0 paused, 1 playing, and between while it changes
     * @param bar     heights 0 to 1, or null for no bars
     * @param glitch  below 0: none, else 0 to 1 through one glitch
     */
    void live(Canvas c, Scene s, int style, float playMix, String at, String total, float done, float[] bar, int count,
              String hintText, float hintAlpha, float glitch, int glitchSeed) {
        if (s == null) return;
        boolean glass = style == MusicLook.GLASS;
        if (!glass && glitch >= 0 && s.art != null) glitch(c, s, glitch, glitchSeed);
        float tx = MusicLook.TEXT_X;
        // playing or paused, one fading into the other
        stateLine(c, s, tx, true, playMix);
        stateLine(c, s, tx, false, 1f - playMix);
        // progress
        float ly = glass ? MusicLook.GLASS_LINE_Y : MusicLook.LINE_Y, ty = glass ? MusicLook.GLASS_TIME_Y : MusicLook.TIME_Y;
        float right = MusicLook.TEXT_R;
        fill.setColor(0x38FFFFFF);
        c.drawRect(tx, ly, right, ly + MusicLook.LINE_H, fill);
        if (done >= 0) {
            line.setShader(s.lineShade);
            float end = tx + (right - tx) * Math.min(1f, done);
            c.drawRect(tx, ly, end, ly + MusicLook.LINE_H, line);
            fill.setColor(0xFFFFFFFF);
            c.drawRect(end - 3, ly - 6, end + 3, ly + MusicLook.LINE_H + 6, fill);
        }
        times.setColor(0xC0FFFFFF);
        c.drawText(at, tx, ty, times);
        c.drawText(total, right - times.measureText(total), ty, times);
        if (bar != null && count > 0) {
            float base = glass ? MusicLook.GLASS_BARS_BASE : MusicLook.BARS_BASE, high = glass ? MusicLook.GLASS_BARS_H : MusicLook.BARS_H;
            float step = (MusicLook.BARS_R - MusicLook.BARS_L) / count, w = step * MusicLook.BAR_FILL;
            bars.setShader(s.barShade);
            bars.setAlpha(glass ? 190 : 235);
            for (int i = 0; i < count; i++) {
                float x = MusicLook.BARS_L + i * step + (step - w) / 2, h = Math.max(3, bar[i] * high);
                c.drawRect(x, base - h, x + w, base, bars);
            }
        }
        if (hintAlpha > 0 && hintText != null) {
            hint.setColor(0xFFFFFFFF);
            hint.setAlpha(Math.round(Math.min(1f, hintAlpha) * 200));
            c.drawText(hintText, 960 - hint.measureText(hintText) / 2, glass ? MusicLook.GLASS_HINT_Y : MusicLook.HINT_Y, hint);
        }
    }

    private void stateLine(Canvas c, Scene s, float tx, boolean playing, float a) {
        if (a <= 0.01f) return;
        float sy = MusicLook.STATE_Y;
        int color = Ui.alpha(s.accentA, Math.min(1f, a));
        fill.setShader(null);
        fill.setColor(color);
        MsIconDraw.draw(c, playing ? MsIcon.PLAY : MsIcon.PAUSE, tx + 12, sy - 11, 40, fill);
        state.setColor(color);
        c.drawText(playing ? "NOW PLAYING" : "PAUSED", tx + 42, sy, state);
    }

    /** The small clock in the corner. */
    void clock(Canvas c, int style, String now) {
        clock.setColor(0xD8FFFFFF);
        c.drawText(now, MusicLook.TEXT_R - clock.measureText(now), style == MusicLook.GLASS ? MusicLook.GLASS_CLOCK_Y : MusicLook.CLOCK_Y, clock);
    }

    private void glitch(Canvas c, Scene s, float p, int seed) {
        float k = MusicLook.COVER, x = MusicLook.COVER_X, y = MusicLook.COVER_Y;
        int r = (seed * 1103515245 + 12345) >>> 8;
        float h = MusicLook.GLITCH_SLICE * (0.6f + (r % 80) / 100f);
        float top = y + (r % 1000) / 1000f * (k - h);
        float shift = MusicLook.GLITCH_SHIFT * ((r & 1) == 0 ? 1 : -1) * (p < 0.6f ? 1f : (1f - p) / 0.4f);
        c.save();
        c.clipRect(x + Math.min(0, shift), top, x + k + Math.max(0, shift), top + h);
        dst.set(x + shift, y, x + shift + k, y + k);
        c.drawBitmap(s.art, null, dst, pic);
        c.restore();
        fill.setShader(null);
        fill.setColor(s.accentB & 0x00FFFFFF | 0xB0000000);
        c.drawRect(x + shift, top, x + shift + k, top + 2, fill);
        fill.setColor(s.accentA & 0x00FFFFFF | 0xB0000000);
        c.drawRect(x - shift, top + h - 2, x - shift + k, top + h, fill);
    }
}
