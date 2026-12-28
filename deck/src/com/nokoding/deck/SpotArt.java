package com.nokoding.deck;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/**
 * 2.55 SPOTIFY: draws the tile, closed, open and with the device list. Sizes are design pixels (1920 wide) times u.
 * Paints and shapes are made once; strings are rebuilt only when what they show changes.
 *
 * The open tile is dark Spotify green, the live things bright green, the words white. The name SPOTIFY is plain text until
 * Spotify's own white logo file is put at deck/assets/spotify/logo-white.png (see brand()). Deck never draws the logo.
 */
final class SpotArt {
    static final int GREEN = 0xFF1ED760, DARK_TOP = 0xFF10412A, DARK_BOTTOM = 0xFF082416, TEXT = 0xFFFFFFFF, DIM = 0xFFB7D5C3;
    /** 2.56: greyed controls. Still 4.5 to 1 on the dark green. */
    static final int GREY = 0xFF93A79B;
    static final float OPEN_H = 260f;
    /** 2.57: the icon boxes, design pixels. */
    private static final float SPEAKER = 34, TRANSPORT = 40;
    private static final long FADE_MS = 180, GRAB_MS = 150;

    /** Where the words and controls of the open tile start and end, from the row's sides. */
    static final float TEXT_X = 264, TEXT_END = 22;
    private final KnobMath.Ease grabE = new KnobMath.Ease();
    private String volText = "";
    private int volShown = Integer.MIN_VALUE;

    private final float u;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dark = new Paint(Paint.ANTI_ALIAS_FLAG), pic = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint title, artist, small, bold, line, button;
    private final Path plate = new Path(), shape = new Path();
    private final RectF r = new RectF(), cv = new RectF(), sq = new RectF();
    private final Matrix fit = new Matrix();
    private final Bitmap logo;
    private BitmapShader shader;
    private Object shaderOf;
    private boolean darkMade;

    private final Text mLine = new Text(), mTitle = new Text(), mArtist = new Text(), mDevice = new Text(), mMessage = new Text(), mRow = new Text();
    private String timeA = "", timeB = "";
    private long secA = -1, secB = -1;
    private String panelKey = "";
    private java.util.List<String> panelHead, panelUnder, panelThen;
    private long listAt, songAt;
    private boolean wasList, scrolls;
    private String songNow = "";

    /** A line that scrolls when it is too long for its place, so no name is ever cut. */
    private static final class Text {
        final Marquee m = new Marquee();
        String s = "";
        float w, view;

        void set(String text, Paint p, float viewW, float gap, float speed, long now) {
            if (text.equals(s) && viewW == view) return;
            s = text;
            view = viewW;
            w = p.measureText(text);
            m.set(w, viewW, gap, speed, Marquee.DEFAULT_PAUSE_MS);
            m.restart(now);
        }
    }

    SpotArt(float u, Typeface cond, Typeface mono, Typeface monoBold, Bitmap logo) {
        this.u = u;
        this.logo = logo;
        edge.setStyle(Paint.Style.STROKE);
        title = text(cond, 36);
        artist = text(cond, 27);
        small = text(mono, 18);
        bold = text(monoBold, 19);
        line = text(cond, 29);
        button = text(monoBold, 20);
    }

    private Paint text(Typeface t, float size) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(t);
        p.setTextSize(size * u);
        return p;
    }

    private static int a(int color, float alpha) {
        int x = Math.round(((color >>> 24) & 255) * Math.max(0f, Math.min(1f, alpha)));
        return (color & 0x00FFFFFF) | (x << 24);
    }

    private static float mix(float from, float to, float e) { return from + (to - from) * e; }

    private void cut(Path p, float l, float t, float rr, float b) {
        float big = 14 * u, sm = 4 * u;
        p.rewind();
        p.moveTo(l + big, t);
        p.lineTo(rr - sm, t);
        p.lineTo(rr, t + sm);
        p.lineTo(rr, b - big);
        p.lineTo(rr - big, b);
        p.lineTo(l + sm, b);
        p.lineTo(l, b - sm);
        p.lineTo(l, t + big);
        p.close();
    }

    /** True when something on the tile is scrolling or fading, so it wants another frame soon. */
    boolean moving() { return scrolls; }

    /**
     * @param row     the closed tile
     * @param e       how far open, 0 to 1
     * @param openH   the open height in pixels
     * @param focused the highlight is on the tile
     * @param nav     where it is inside the tile
     */
    void draw(Canvas c, RectF row, float e, float openH, SpotFace f, boolean focused, SpotNav nav, boolean remote,
              int glass, int glassEdge, long now, boolean effects, float alpha) {
        scrolls = false;
        float l = row.left, t = row.top, w = row.width();
        float h = mix(row.height(), Math.max(row.height(), openH), e);
        cut(plate, l, t, l + w, t + h);
        fill.setColor(a(glass, alpha));
        c.drawPath(plate, fill);
        if (e > 0f) {
            if (!darkMade) {
                darkMade = true;
                dark.setShader(new LinearGradient(0, 0, 0, openH, DARK_TOP, DARK_BOTTOM, Shader.TileMode.CLAMP));
            }
            dark.setAlpha(Math.round(255 * Math.min(1f, e * 1.6f) * alpha));
            c.save();
            c.translate(0, t);
            shape.rewind();
            cut(shape, l, 0, l + w, h);
            c.drawPath(shape, dark);
            c.restore();
        }
        // a thin green edge when closed, the bright one for the highlight
        boolean onTile = focused && (nav == null || !nav.inside());
        edge.setStrokeWidth(Math.max(1f, (focused ? (remote ? 4.5f : 3f) : 1.5f) * u));
        edge.setColor(a(GREEN, alpha * (focused ? (onTile ? 1f : 0.55f) : 0.55f)));
        c.drawPath(plate, edge);

        String song = f.title + "\n" + f.artist;
        if (!song.equals(songNow)) {
            songAt = songNow.isEmpty() || !effects ? 0 : now;
            songNow = song;
        }
        float in = 1f;
        if (now - songAt < FADE_MS * 2 && effects) {
            in = Math.max(0f, Math.min(1f, (now - songAt) / (float) (FADE_MS * 2)));
            scrolls = true;
        }

        // the cover grows from the small square to the large one
        float size = mix(60 * u, 220 * u, e);
        float cx = l + mix(10 * u, 20 * u, e), cy = t + mix((row.height() - 60 * u) / 2f, 20 * u, e);
        sq.set(cx, cy, cx + size, cy + size);
        if (nav == null || !nav.list || e <= 0.35f) cover(c, f, mix(4 * u, 8 * u, e), e, alpha * (0.3f + 0.7f * in));

        c.save();
        c.clipPath(plate);
        float closed = Math.max(0f, 1f - e * 2.5f) * alpha;
        if (closed > 0.01f) closedLine(c, row, f, focused, now, closed * in);
        float open = Math.max(0f, (e - 0.35f) / 0.65f) * alpha;
        if (open > 0.01f) {
            boolean list = nav != null && nav.list;
            if (list != wasList) {
                wasList = list;
                listAt = effects ? now : 0;
            }
            float change = 1f;
            if (effects && now - listAt < FADE_MS) {
                change = Math.max(0f, (now - listAt) / (float) FADE_MS);
                scrolls = true;
            }
            if (list) listPage(c, row, f, nav, now, open * change);
            else song(c, row, f, focused, nav, now, open * change, in, effects);
        }
        c.restore();
    }

    private void cover(Canvas c, SpotFace f, float radius, float e, float alpha) {
        Object o = f.cover;
        if (o instanceof Bitmap) {
            Bitmap b = (Bitmap) o;
            if (o != shaderOf) {
                shaderOf = o;
                shader = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            }
            // whole: fitted inside the square with its own shape, nothing cropped, nothing on top
            float k = Math.min(sq.width() / b.getWidth(), sq.height() / b.getHeight());
            float bw = b.getWidth() * k, bh = b.getHeight() * k;
            cv.set(sq.centerX() - bw / 2f, sq.centerY() - bh / 2f, sq.centerX() + bw / 2f, sq.centerY() + bh / 2f);
            fit.reset();
            fit.setScale(k, k);
            fit.postTranslate(cv.left, cv.top);
            shader.setLocalMatrix(fit);
            pic.setShader(shader);
            pic.setAlpha(Math.round(255 * alpha));
            c.drawRoundRect(cv, radius, radius, pic);
            return;
        }
        shader = null;
        shaderOf = null;
        pic.setShader(null);
        fill.setColor(a(0x22FFFFFF, alpha));
        c.drawRoundRect(sq, radius, radius, fill);
        // a plain note, for no picture
        float s = sq.width(), mx = sq.centerX(), my = sq.centerY() - (e > 0.6f && !f.noCover.isEmpty() ? s * 0.08f : 0f);
        fill.setColor(a(DIM, alpha * 0.8f));
        MsIconDraw.draw(c, MsIcon.NOTE, mx, my, s * 0.56f, fill);
        if (e > 0.6f && !f.noCover.isEmpty()) {
            small.setColor(a(DIM, alpha));
            c.drawText(f.noCover, mx - small.measureText(f.noCover) / 2f, sq.bottom - 24 * u, small);
        }
    }

    /** Spotify's name. Put their white logo file at assets/spotify/logo-white.png and it is drawn here instead. */
    private float brand(Canvas c, float x, float baseline, float alpha) {
        if (logo != null) {
            float w = Math.max(70f, 100f * u), h = w * logo.getHeight() / logo.getWidth();
            cv.set(x, baseline - h * 0.8f, x + w, baseline + h * 0.2f);
            pic.setShader(null);
            pic.setAlpha(Math.round(255 * alpha));
            c.drawBitmap(logo, null, cv, pic);
            return w;
        }
        bold.setColor(a(TEXT, alpha));
        c.drawText("SPOTIFY", x, baseline, bold);
        return bold.measureText("SPOTIFY");
    }

    private float brandWidth() { return logo != null ? Math.max(70f, 100f * u) : bold.measureText("SPOTIFY"); }

    private void scroll(Canvas c, Text m, Paint p, float x, float baseline, long now) {
        if (m.s.isEmpty()) return;
        if (!m.m.scrolls()) {
            c.drawText(m.s, x, baseline, p);
            return;
        }
        scrolls = true;
        float off = m.m.offset(now);
        c.save();
        c.clipRect(x, baseline - p.getTextSize() * 1.1f, x + m.view, baseline + p.getTextSize() * 0.4f);
        c.drawText(m.s, x - off, baseline, p);
        if (m.m.showsSecond(now)) c.drawText(m.s, x - off + m.m.cycle(), baseline, p);
        c.restore();
    }

    private void closedLine(Canvas c, RectF row, SpotFace f, boolean focused, long now, float alpha) {
        float right = row.right - 18 * u, mid = row.centerY();
        float gw = 22 * u;
        if (f.controls && f.hasTimes) {
            fill.setColor(a(f.playing ? GREEN : DIM, alpha));
            MsIconDraw.draw(c, f.playing ? MsIcon.PAUSE : MsIcon.PLAY, right - gw / 2f, mid, TRANSPORT * u, fill);
        }
        float bw = brandWidth(), bx = right - gw - 20 * u - bw;
        brand(c, bx, mid + 7 * u, alpha * 0.85f);
        float x = row.left + 86 * u;
        line.setColor(a(TEXT, alpha * (focused ? 1f : 0.88f)));
        mLine.set(f.line, line, bx - 20 * u - x, 60 * u, Marquee.DEFAULT_SPEED * u, now);
        scroll(c, mLine, line, x, mid - (line.ascent() + line.descent()) / 2f, now);
    }

    private void song(Canvas c, RectF row, SpotFace f, boolean focused, SpotNav nav, long now, float alpha, float in, boolean effects) {
        float t = row.top, x0 = row.left + TEXT_X * u, x1 = row.right - TEXT_END * u;
        float bw = brand(c, x0, t + 40 * u, alpha);
        small.setColor(a(DIM, alpha));
        mDevice.set(f.device, small, x1 - x0 - bw - 24 * u, 50 * u, Marquee.DEFAULT_SPEED * u, now);
        scroll(c, mDevice, small, x0 + bw + 24 * u, t + 40 * u, now);

        title.setColor(a(TEXT, alpha * in));
        mTitle.set(f.title, title, x1 - x0, 70 * u, Marquee.DEFAULT_SPEED * u, now);
        scroll(c, mTitle, title, x0, t + 86 * u, now);
        artist.setColor(a(DIM, alpha * in));
        mArtist.set(f.artist, artist, x1 - x0, 70 * u, Marquee.DEFAULT_SPEED * u, now);
        scroll(c, mArtist, artist, x0, t + 122 * u, now);

        float ly = t + 144 * u;
        float mx0 = x0, mx1 = x1;
        if (f.hasTimes) {
            fill.setColor(a(0x40FFFFFF, alpha));
            r.set(x0, ly, x1, ly + 7 * u);
            c.drawRoundRect(r, 3.5f * u, 3.5f * u, fill);
            float at = x0 + (x1 - x0) * Math.max(0f, Math.min(1f, f.posMs / (float) f.durMs));
            fill.setColor(a(GREEN, alpha));
            r.set(x0, ly, at, ly + 7 * u);
            c.drawRoundRect(r, 3.5f * u, 3.5f * u, fill);
            c.drawCircle(at, ly + 3.5f * u, 7 * u, fill);
            if (f.posMs / 1000 != secA) { secA = f.posMs / 1000; timeA = SpotFace.time(f.posMs); }
            if (f.durMs / 1000 != secB) { secB = f.durMs / 1000; timeB = SpotFace.time(f.durMs); }
            small.setColor(a(DIM, alpha));
            c.drawText(timeA, x0, t + 174 * u, small);
            float wb = small.measureText(timeB);
            c.drawText(timeB, x1 - wb, t + 174 * u, small);
            mx0 = x0 + small.measureText(timeA) + 18 * u;
            mx1 = x1 - wb - 18 * u;
        }
        // why the control under the highlight is grey, else any trouble, else how to use a held volume
        String say = focused && nav != null && !nav.list ? f.why(nav.at) : "";
        if (say.isEmpty()) say = f.message;
        if (say.isEmpty() && nav != null && nav.grab.holding()) say = "LEFT AND RIGHT CHANGE IT. OK OR BACK LETS GO";
        small.setColor(a(TEXT, alpha));
        mMessage.set(say, small, mx1 - mx0, 50 * u, Marquee.DEFAULT_SPEED * u, now);
        scroll(c, mMessage, small, mx0, t + 174 * u, now);

        if (!f.controls) return;
        float by = t + 190 * u, bb = t + 240 * u, w = (x1 - x0) / u;
        boolean held = nav != null && nav.grab.holding();
        grabE.set(held ? 1f : 0f, now, GRAB_MS, !effects);
        if (grabE.running(now)) scrolls = true;
        for (int at : SpotNav.ORDER) {
            r.set(x0 + SpotNav.left(at, w) * u, by, x0 + SpotNav.right(at, w) * u, bb);
            boolean on = focused && nav != null && !nav.list && nav.at == at;
            boolean live = at == SpotNav.SWITCH || f.why(at).isEmpty();
            boolean green = at == SpotNav.PLAY && live;
            fill.setColor(a(green ? GREEN : on ? 0x331ED760 : live ? 0x1FFFFFFF : 0x10FFFFFF, alpha));
            c.drawRoundRect(r, 8 * u, 8 * u, fill);
            if (at == SpotNav.VOLUME) volume(c, f, live, grabE.value(now), alpha);
            if (on) ring(c, alpha);
            int ink = a(green ? 0xFF04140A : live ? TEXT : GREY, alpha);
            if (at == SpotNav.SWITCH) {
                button.setColor(ink);
                String sw = "SWITCH DEVICE";
                c.drawText(sw, r.centerX() - button.measureText(sw) / 2f, r.centerY() - (button.ascent() + button.descent()) / 2f, button);
            } else if (at != SpotNav.VOLUME) {
                fill.setColor(ink);
                int icon = at == SpotNav.PREV ? MsIcon.PREVIOUS : at == SpotNav.NEXT ? MsIcon.NEXT : f.playing ? MsIcon.PAUSE : MsIcon.PLAY;
                MsIconDraw.draw(c, icon, r.centerX(), r.centerY(), TRANSPORT * u, fill);
            }
        }
    }

    /** The volume of the playing device in r: the speaker of its level, a slim bar, the number. grabbed fades the held look in and out. */
    private void volume(Canvas c, SpotFace f, boolean live, float grabbed, float alpha) {
        float y = r.centerY();
        int ink = a(live ? TEXT : GREY, alpha);
        if (grabbed > 0f) {
            fill.setColor(a(0x441ED760, alpha * grabbed));
            c.drawRoundRect(r, 8 * u, 8 * u, fill);
            edge.setStrokeWidth(Math.max(2f, 3f * u));
            edge.setColor(a(GREEN, alpha * grabbed));
            c.drawRoundRect(r, 8 * u, 8 * u, edge);
        }
        fill.setColor(ink);
        MsIconDraw.draw(c, MsIcon.forVolume(f.volume), r.left + 27 * u, y, SPEAKER * u, fill);
        if (f.volume != volShown) {
            volShown = f.volume;
            volText = f.volume < 0 ? "--" : String.valueOf(f.volume);
        }
        button.setColor(ink);
        float tx = r.right - 12 * u - button.measureText(volText);
        c.drawText(volText, tx, y - (button.ascent() + button.descent()) / 2f, button);
        float b0 = r.left + 48 * u, b1 = r.right - 12 * u - button.measureText("100") - 10 * u;
        cv.set(b0, y - 3 * u, b1, y + 3 * u);
        fill.setColor(a(0x40FFFFFF, alpha));
        c.drawRoundRect(cv, 3 * u, 3 * u, fill);
        if (f.volume >= 0) {
            float to = b0 + (b1 - b0) * f.volume / 100f;
            fill.setColor(a(live ? GREEN : GREY, alpha));
            cv.right = to;
            c.drawRoundRect(cv, 3 * u, 3 * u, fill);
            if (grabbed > 0f) c.drawCircle(to, y, (3 + 5 * grabbed) * u, fill);
        }
    }

    /** The highlight's edge around the button in r. */
    private void ring(Canvas c, float alpha) {
        float g = 5 * u;
        edge.setStrokeWidth(Math.max(2f, 3.5f * u));
        edge.setColor(a(GREEN, alpha));
        cv.set(r.left - g, r.top - g, r.right + g, r.bottom + g);
        c.drawRoundRect(cv, 12 * u, 12 * u, edge);
    }

    private void listPage(Canvas c, RectF row, SpotFace f, SpotNav nav, long now, float alpha) {
        float t = row.top, x0 = row.left + 22 * u, x1 = row.right - 22 * u;
        float bw = brand(c, x0, t + 40 * u, alpha);
        small.setColor(a(DIM, alpha));
        String over = f.tvState != SpotTv.INSTALL ? "SWITCH DEVICE" : f.tvNotice.isEmpty() ? SpotTv.W_INSTALL : f.tvNotice;
        mDevice.set(over, small, x1 - x0 - bw - 24 * u - 140 * u, 50 * u, Marquee.DEFAULT_SPEED * u, now);
        scroll(c, mDevice, small, x0 + bw + 24 * u, t + 40 * u, now);
        boolean install = f.tvState == SpotTv.INSTALL;
        if (f.tvState != SpotTv.IDLE && !install) {
            panel(c, f, x0, x1, t, alpha);
            return;
        }
        int n = f.rows();
        if (n > SpotNav.ROWS) {
            String more = (nav.top + 1) + " TO " + Math.min(n, nav.top + SpotNav.ROWS) + " OF " + n;
            small.setColor(a(DIM, alpha));
            c.drawText(more, x1 - small.measureText(more), t + 40 * u, small);
        }
        for (int i = nav.top; i < n && i < nav.top + SpotNav.ROWS; i++) {
            float y = t + (56 + (i - nav.top) * 48) * u;
            r.set(x0, y, x1, y + 43 * u);
            boolean on = i == nav.row;
            if (install) {
                StoreList.Store s = f.stores.get(i);
                Bitmap own = s.icon instanceof Bitmap ? (Bitmap) s.icon : null;
                row(c, x0, x1, SpotTv.GET.equals(s.pkg) ? MsIcon.TV : -1, own, s.label, SpotTv.tag(s), false, false, on, now, alpha);
            } else if (i == 0) {
                boolean active = f.mine != null && f.mine.active;
                row(c, x0, x1, MsIcon.TV, null, SpotTv.W_ROW, f.tvTag, active, f.mine != null && f.mine.restricted, on, now, alpha);
            } else {
                SpotModel.Device d = f.others.get(i - 1);
                String tag = d.active ? "PLAYING HERE" : d.restricted ? "CANNOT BE CONTROLLED" : d.type.toUpperCase(java.util.Locale.ROOT);
                row(c, x0, x1, MsIcon.forDevice(d.type), null, d.name, tag, d.active, d.restricted, on, now, alpha);
            }
        }
        // under a short list: what it still says
        String note = install ? f.tvThen : n == 1 ? f.listNote : "";
        if (!note.isEmpty() && n < SpotNav.ROWS) {
            small.setColor(a(TEXT, alpha));
            mMessage.set(note, small, x1 - x0, 50 * u, Marquee.DEFAULT_SPEED * u, now);
            scroll(c, mMessage, small, x0, t + (56 + n * 48 + 26) * u, now);
        }
    }

    /** One row of the list in r, with a device icon (icon under 0 for none) or an app's own. */
    private void row(Canvas c, float x0, float x1, int icon, Bitmap own, String name, String tag, boolean active, boolean restricted,
                     boolean on, long now, float alpha) {
        fill.setColor(a(on ? 0x331ED760 : 0x14FFFFFF, alpha));
        c.drawRoundRect(r, 8 * u, 8 * u, fill);
        if (on) {
            edge.setStrokeWidth(Math.max(2f, 3f * u));
            edge.setColor(a(GREEN, alpha));
            c.drawRoundRect(r, 8 * u, 8 * u, edge);
        }
        if (icon >= 0) {
            fill.setColor(a(active ? GREEN : restricted ? GREY : TEXT, alpha));
            MsIconDraw.draw(c, icon, x0 + 26 * u, r.centerY(), 28 * u, fill);
        }
        if (own != null) {
            cv.set(x0 + 11 * u, r.centerY() - 16 * u, x0 + 43 * u, r.centerY() + 16 * u);
            pic.setShader(null);
            pic.setAlpha(Math.round(255 * alpha));
            c.drawBitmap(own, null, cv, pic);
        }
        float tw = small.measureText(tag);
        small.setColor(a(active ? GREEN : DIM, alpha));
        c.drawText(tag, x1 - 16 * u - tw, r.centerY() - (small.ascent() + small.descent()) / 2f, small);
        float nx = x0 + (icon >= 0 || own != null ? 54 : 18) * u, nw = x1 - 16 * u - tw - 24 * u - nx;
        line.setColor(a(active ? GREEN : restricted ? DIM : TEXT, alpha));
        float base = r.centerY() - (line.ascent() + line.descent()) / 2f;
        if (on) {
            mRow.set(name, line, nw, 60 * u, Marquee.DEFAULT_SPEED * u, now);
            scroll(c, mRow, line, nx, base, now);
        } else {
            // a long name is read by moving the highlight to it, where it scrolls
            c.save();
            c.clipRect(nx, r.top, nx + nw, r.bottom);
            c.drawText(name, nx, base, line);
            c.restore();
        }
    }

    /** 2.58: what PLAY ON THIS TV says, every word of it, wrapped. */
    private void panel(Canvas c, SpotFace f, float x0, float x1, float t, float alpha) {
        String key = f.tvHead + "\n" + f.tvUnder + "\n" + f.tvThen + "\n" + (x1 - x0);
        if (!key.equals(panelKey)) {
            panelKey = key;
            panelHead = wrap(f.tvHead, line, x1 - x0);
            panelUnder = wrap(f.tvUnder, bold, x1 - x0);
            panelThen = wrap(f.tvThen, small, x1 - x0);
        }
        float y = t + 92 * u;
        line.setColor(a(TEXT, alpha));
        for (String s : panelHead) { c.drawText(s, x0, y, line); y += 36 * u; }
        y += 6 * u;
        bold.setColor(a(GREEN, alpha));
        for (String s : panelUnder) { c.drawText(s, x0, y, bold); y += 28 * u; }
        y += 4 * u;
        small.setColor(a(DIM, alpha));
        for (String s : panelThen) { c.drawText(s, x0, y, small); y += 26 * u; }
    }

    private static java.util.List<String> wrap(String s, Paint p, float w) {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        StringBuilder b = new StringBuilder();
        for (String word : s.split(" ")) {
            if (word.isEmpty()) continue;
            if (b.length() > 0 && p.measureText(b + " " + word) > w) {
                out.add(b.toString());
                b.setLength(0);
            }
            if (b.length() > 0) b.append(' ');
            b.append(word);
        }
        if (b.length() > 0) out.add(b.toString());
        return out;
    }
}
