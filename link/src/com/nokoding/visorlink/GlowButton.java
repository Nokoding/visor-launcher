package com.nokoding.visorlink;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

/**
 * A cut corner button with a thin glowing edge. It scales down a little while pressed and flashes its glow when tapped.
 * Styles: PRIMARY (pink), CYAN (the highlight), QUIET (purple, for the less important), DANGER (red). Extends Button so
 * callers can keep using setText, setEnabled and so on.
 */
final class GlowButton extends Button {
    static final int PRIMARY = 0, CYAN = 1, QUIET = 2, DANGER = 3;

    private final CutDrawable bg;
    private final int accent;

    private GlowButton(Context c, int style) {
        super(c);
        accent = style == CYAN ? Ui.CYAN : style == QUIET ? Ui.PURPLE : style == DANGER ? Ui.BAD : Ui.PINK;
        int fill = style == PRIMARY ? Ui.alpha(Ui.PINK, 0.16f) : style == CYAN ? Ui.alpha(Ui.CYAN, 0.12f) : style == DANGER ? Ui.alpha(Ui.BAD, 0.12f) : Ui.PANEL;
        bg = new CutDrawable(c, mix(fill), accent, style == QUIET ? 0.2f : 0.45f, 10);
        setBackground(bg);
        setStateListAnimator(null);
        setAllCaps(false);
        setMinHeight(0);
        setMinimumHeight(0);
        setMinWidth(0);
        setMinimumWidth(0);
        setTypeface(Ui.COND_B);
        setLetterSpacing(0.14f);
        setTextSize(16);
        setTextColor(style == QUIET ? Ui.TEXT : accent);
        setGravity(android.view.Gravity.CENTER);
        int p = bg.pad();
        setPadding(p + Ui.dp(c, 8), p, p + Ui.dp(c, 8), p);
        setIncludeFontPadding(false);
    }

    /** The fill drawn over the panel: a tint keeps a little of the page behind it. */
    private static int mix(int tint) {
        int a = (tint >>> 24) & 255;
        if (a == 255) return tint;
        // blend the tint over the panel color so the gradient inside CutDrawable stays opaque
        int base = Ui.PANEL;
        float t = a / 255f;
        int r = Math.round(((base >> 16) & 255) * (1 - t) + ((tint >> 16) & 255) * t);
        int g = Math.round(((base >> 8) & 255) * (1 - t) + ((tint >> 8) & 255) * t);
        int b = Math.round((base & 255) * (1 - t) + (tint & 255) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    static GlowButton make(Context c, String label, int style, View.OnClickListener l) {
        GlowButton b = new GlowButton(c, style);
        b.setText(label);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 52));
        lp.topMargin = Ui.dp(c, 10);
        b.setLayoutParams(lp);
        return b;
    }

    @Override
    public void setPressed(boolean pressed) {
        boolean was = isPressed();
        super.setPressed(pressed);
        if (was != pressed && isEnabled()) Anim.press(this, pressed);
    }

    @Override
    public boolean performClick() {
        Anim.flash(getContext(), bg);
        return super.performClick();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.45f);
    }

    int accent() {
        return accent;
    }
}
