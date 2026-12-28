package com.nokoding.deck;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * 2.24 remote mode: drawing helpers shared by the home HUD, Setup panels and the control center. One hint
 * bar made of key caps (a small outlined box with the key name, then the action word), and the stronger
 * focus fill for a Setup row. Nothing here animates, so Reduce effects needs no special case. The
 * decisions (which hints, when the remote UI is live) are in RemoteUi, which is pure and tested.
 */
final class RemoteBar {
    static final String PREF_ON = "remoteUi", PREF_KEY = "remoteMenuKey", PREF_LEARN = "remoteMenuLearn", PREF_LEARN_DEV = "remoteMenuLearnDev";

    private final Paint cap = Ui.stroke(1), word = Ui.text(Ui.MONO, Ui.px(17)), key = Ui.text(Ui.MONO_B, Ui.px(15));
    private final RectF r = new RectF();
    private float scale = 1f;

    RemoteBar() { cap.setStrokeJoin(Paint.Join.ROUND); }

    /** Reads REMOTE MODE UI and REMOTE MENU KEY from the saved settings into RemoteUi. Safe to call often. */
    static void load(SharedPreferences p) {
        try {
            RemoteUi.enabled = p.getInt(PREF_ON, 0) == 0;
            RemoteUi.menuKey = RemoteCcKey.clamp(p.getInt(PREF_KEY, RemoteCcKey.DEFAULT));
            RemoteUi.learned = RemapKey.parse(p.getString(PREF_LEARN, ""));
        } catch (Throwable ignored) {}
    }

    /** Text size of the bar in design px (word text is size, key caps are a little smaller). */
    RemoteBar size(float design) {
        word.setTextSize(Ui.px(design));
        key.setTextSize(Ui.px(design * 0.88f));
        scale = design / 17f;
        return this;
    }

    private float capW(String s) { return key.measureText(s) + Ui.px(18) * scale; }

    /** Width of the first n pairs. */
    float width(String[] h, int pairs) {
        float w = 0f;
        for (int i = 0; i < pairs; i++) {
            w += capW(h[i * 2]) + Ui.px(10) * scale + word.measureText(h[i * 2 + 1]);
            if (i < pairs - 1) w += Ui.px(30) * scale;
        }
        return w;
    }

    /**
     * Draws as many pairs as fit between x and maxX (later pairs drop first, never a half pair).
     * @param base baseline y of the words
     * @param a    overall alpha, 0 to 1
     * @return the x after the last pair
     */
    float draw(Canvas c, String[] h, float x, float base, float maxX, float a) {
        Ui.Theme t = Ui.T;
        int n = h.length / 2;
        while (n > 1 && x + width(h, n) > maxX) n--;
        float capH = Ui.px(26) * scale, top = base - capH + Ui.px(6) * scale;
        cap.setStrokeWidth(Math.max(1f, Ui.px(1.6f)));
        for (int i = 0; i < n; i++) {
            String k = h[i * 2], w = h[i * 2 + 1];
            float cw = capW(k);
            r.set(x, top, x + cw, top + capH);
            cap.setColor(Ui.alpha(t.a, 0.85f * a));
            c.drawRoundRect(r, Ui.px(5), Ui.px(5), cap);
            key.setColor(Ui.alpha(t.a, a));
            c.drawText(k, x + (cw - key.measureText(k)) / 2f, base - Ui.px(3) * scale, key);
            x += cw + Ui.px(10) * scale;
            word.setColor(Ui.alpha(t.text, 0.86f * a));
            c.drawText(w, x, base, word);
            x += word.measureText(w) + Ui.px(30) * scale;
        }
        return x;
    }

    /** The fill and the left bar behind a focused Setup row in remote mode. rr is the row rectangle. */
    static void rowFocus(Canvas c, RectF rr, Paint fillP, Paint barP, Ui.Theme t) {
        fillP.setColor(Ui.alpha(t.a, RemoteUi.ROW_FILL));
        c.drawRect(rr.left, rr.top, rr.right, rr.bottom, fillP);
        barP.setColor(t.a);
        c.drawRect(rr.left, rr.top, rr.left + Ui.px(6), rr.bottom, barP);
        barP.setColor(Ui.alpha(t.a, 0.7f));
        c.drawRect(rr.right - Ui.px(3), rr.top, rr.right, rr.bottom, barP);
    }
}
