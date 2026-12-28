package com.nokoding.deck;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/**
 * Everything Deck draws over an AirPlay or Miracast session: the NOW PLAYING card, the badge with the sender's
 * name, and the fade in and out. Canvas in 1920x1080 design pixels, in the theme's colours. Text is cut to
 * size only when it changes. Under Reduce effects everything appears and leaves at once.
 */
@android.annotation.SuppressLint("ViewConstructor")   // made in code only
final class AirPlayCard extends View {
    private static final long IN_MS = 300, OUT_MS = 220, BADGE_MS = 4000, BADGE_OUT_MS = 350;

    private final boolean reduce;
    private final Paint fill = Ui.fill(), edge = Ui.stroke(1), art = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final TextPaint label, big, mid, small, digits;
    private final Path shape = new Path();
    private final RectF box = new RectF();

    private int kind = AirSession.IDLE;
    private long shownAt, badgeAt, closeAt = -1;
    private boolean videoReady;
    private boolean turned;
    private long turnAt;
    private String from = "", title = "", artist = "", album = "";
    private Bitmap cover;
    private int position, length;
    private boolean paused;
    // cut text, rebuilt when the words change
    private String cutTitle = "", cutArtist = "", cutAlbum = "", cutFrom = "", now = "", total = "";
    private int clockOf = -1, lengthOf = -1;
    private MirrorSource service;

    AirPlayCard(Context c, MirrorSource service) {
        super(c);
        this.service = service;
        this.reduce = service.reduce;
        label = text(Ui.HEAD_M, 24);
        label.setLetterSpacing(Ui.LABEL_SPACING + 0.04f);
        big = text(Ui.HEAD, 44);
        mid = text(Ui.COND_B, 40);
        small = text(Ui.MONO, 28);
        digits = text(Ui.HEAD, 150);
        digits.setLetterSpacing(0.3f);
        shownAt = SystemClock.uptimeMillis();
    }

    private static TextPaint text(android.graphics.Typeface tf, float size) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(tf);
        p.setTextSize(Ui.px(size));
        return p;
    }

    /** Takes over the service's current state. Main thread. */
    void refresh() {
        int k = service.session.screen();
        if (k == AirSession.IDLE) return; // keep showing what was there while the grace time runs
        if (k != kind) {
            kind = k;
            shownAt = badgeAt = SystemClock.uptimeMillis();
        }
        videoReady = service.videoW > 0;
        if (service.turning != turned) {
            turned = service.turning;
            turnAt = SystemClock.uptimeMillis();
        }
        String f = service.sender.isEmpty() ? "" : "FROM " + service.sender;
        if (!f.equals(from)) {
            from = f;
            cutFrom = cut(from, small, 700);
            badgeAt = SystemClock.uptimeMillis();
        }
        AirMeta m = service.meta;
        if (!m.title.equals(title) || !m.artist.equals(artist) || !m.album.equals(album) || cutTitle.isEmpty()) {
            title = m.title;
            artist = m.artist;
            album = m.album;
            cutTitle = cut(title.isEmpty() ? "PLAYING" : title, big, 560);
            cutArtist = cut(artist, mid, 560);
            cutAlbum = cut(album, small, 560);
        }
        cover = service.cover;
        length = service.trackLength;
        paused = service.trackPaused;
        invalidate();
    }

    private String cut(String s, TextPaint p, float width) {
        return TextUtils.ellipsize(s, p, Ui.px(width), TextUtils.TruncateAt.END).toString();
    }

    /** Any key finishes a running animation. */
    void finishAnimation() {
        shownAt = SystemClock.uptimeMillis() - IN_MS;
        invalidate();
    }

    /** Fades out, then runs done. */
    void leave(Runnable done) {
        if (reduce) {
            done.run();
            return;
        }
        closeAt = SystemClock.uptimeMillis();
        invalidate();
        postDelayed(done, OUT_MS);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (kind == AirSession.IDLE) return;
        long t = SystemClock.uptimeMillis();
        float in = reduce ? 1f : Math.min(1f, (t - shownAt) / (float) IN_MS);
        float out = closeAt < 0 ? 0f : Math.min(1f, (t - closeAt) / (float) OUT_MS);
        float shown = (1f - (1f - in) * (1f - in)) * (1f - out);
        boolean moving = !reduce && (in < 1f || closeAt >= 0);
        float w = getWidth(), h = getHeight();

        if (kind == AirSession.AUDIO) {
            scrim(c, w, h, 0.62f * shown);
            drawAudio(c, w, h, shown);
            if (!paused && closeAt < 0) postInvalidateDelayed(1000);
        } else {
            // the picture is behind this view: black lifts off it on the way in and falls over it on the way out
            float black = videoReady ? Math.max(1f - in, out) : out;
            // 2.46: the sender was turned. Black until a frame of the new shape is out, so none is shown stretched.
            if (turnAt > 0) {
                long since = t - turnAt;
                float curtain = reduce ? (turned ? 1f : 0f)
                        : turned ? Math.min(1f, since / 90f) : 1f - Math.max(0f, Math.min(1f, (since - 80) / 160f));
                black = Math.max(black, curtain);
                moving |= !reduce && since < 260;
            }
            if (black > 0f) scrim(c, w, h, black);
            if (kind == AirSession.VIDEO && !videoReady) {
                label.setColor(Ui.alpha(Ui.T.text, shown));
                center(c, "LOADING VIDEO", w / 2, h / 2, label);
            }
            moving |= drawBadge(c, t, 1f - out);
        }
        if (moving) postInvalidateOnAnimation();
    }

    private void scrim(Canvas c, float w, float h, float a) {
        fill.setColor(Ui.alpha(Ui.T.bg0, a));
        c.drawRect(0, 0, w, h, fill);
    }

    private void panel(Canvas c, float a) {
        Ui.cut(shape, box.left, box.top, box.right, box.bottom, Ui.px(48), Ui.px(14));
        fill.setColor(Ui.alpha(Ui.T.panel, 0.96f * a));
        c.drawPath(shape, fill);
        edge.setStrokeWidth(Ui.px(2));
        edge.setColor(Ui.alpha(Ui.T.a, a));
        c.drawPath(shape, edge);
    }

    private void drawAudio(Canvas c, float w, float h, float a) {
        float rise = Ui.px(40) * (1f - a);
        float l = w / 2 - Ui.px(520), top = h / 2 - Ui.px(220) + rise;
        box.set(l, top, l + Ui.px(1040), top + Ui.px(440));
        panel(c, a);
        float cx = l + Ui.px(50), cy = top + Ui.px(50), side = Ui.px(340);
        box.set(cx, cy, cx + side, cy + side);
        if (cover != null) {
            art.setAlpha((int) (255 * a));
            c.drawBitmap(cover, null, box, art);
        } else {
            fill.setColor(Ui.alpha(Ui.T.bg1, a));
            c.drawRect(box, fill);
            digits.setColor(Ui.alpha(Ui.T.b, a));
            center(c, "\u266a", box.centerX(), box.centerY(), digits);
        }
        edge.setColor(Ui.alpha(Ui.T.b, a));
        c.drawRect(box, edge);
        float x = cx + side + Ui.px(40);
        label.setColor(Ui.alpha(Ui.T.a, a));
        c.drawText(paused ? "PAUSED" : "NOW PLAYING", x, top + Ui.px(80), label);
        big.setColor(Ui.alpha(Ui.T.text, a));
        c.drawText(cutTitle, x, top + Ui.px(150), big);
        mid.setColor(Ui.alpha(Ui.T.text, a));
        c.drawText(cutArtist, x, top + Ui.px(208), mid);
        small.setColor(Ui.alpha(Ui.T.dim, a));
        c.drawText(cutAlbum, x, top + Ui.px(252), small);
        float right = l + Ui.px(990), bar = top + Ui.px(302);
        if (length > 0) {
            position = service.position();
            if (position != clockOf || length != lengthOf) {
                clockOf = position;
                lengthOf = length;
                now = AirMeta.clock(position);
                total = AirMeta.clock(length);
            }
            fill.setColor(Ui.alpha(Ui.T.dim, 0.35f * a));
            c.drawRect(x, bar, right, bar + Ui.px(8), fill);
            fill.setColor(Ui.alpha(Ui.T.a, a));
            c.drawRect(x, bar, x + (right - x) * Math.min(1f, position / (float) length), bar + Ui.px(8), fill);
            c.drawText(now, x, bar + Ui.px(44), small);
            c.drawText(total, right - small.measureText(total), bar + Ui.px(44), small);
        }
        c.drawText(cutFrom, x, top + Ui.px(392), small);
    }

    /** The sender's name in a corner for a few seconds. True while it still has to be redrawn. */
    private boolean drawBadge(Canvas c, long t, float keep) {
        if (cutFrom.isEmpty()) return false;
        long age = t - badgeAt;
        if (age >= BADGE_MS + BADGE_OUT_MS) return false;
        float a = keep;
        if (age > BADGE_MS) a *= reduce ? 0f : 1f - (age - BADGE_MS) / (float) BADGE_OUT_MS;
        else postInvalidateDelayed(BADGE_MS - age + 1);
        float wide = Math.max(small.measureText(cutFrom), label.measureText("AIRPLAY")) + Ui.px(56);
        box.set(Ui.px(48), Ui.px(40), Ui.px(48) + wide, Ui.px(140));
        panel(c, a);
        label.setColor(Ui.alpha(Ui.T.a, a));
        c.drawText("AIRPLAY", box.left + Ui.px(28), box.top + Ui.px(40), label);
        small.setColor(Ui.alpha(Ui.T.text, a));
        c.drawText(cutFrom, box.left + Ui.px(28), box.top + Ui.px(80), small);
        return !reduce && age > BADGE_MS;
    }

    private static void center(Canvas c, String s, float x, float y, Paint p) {
        c.drawText(s, x - p.measureText(s) / 2, y - (p.ascent() + p.descent()) / 2, p);
    }
}
