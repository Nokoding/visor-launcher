package com.nokoding.visorlink;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Colors, fonts and small view helpers shared by every screen. The palette is Deck's own default theme (SYNTHWAVE in Deck's
 * Ui.THEMES) plus the cyan Deck uses for highlights (its GLACIER accent): near black, pink and purple accents, thin glowing edges
 * (CutDrawable), condensed caps labels. Dark only. Plain framework drawing, no libraries, no bitmaps.
 */
final class Ui {
    /** Deck SYNTHWAVE: background, second background, panel, accent a, accent b, text, dim text. */
    static final int BG = 0xFF07040D;
    static final int BG1 = 0xFF170A2C;
    static final int PANEL = 0xFF120A21;
    static final int PANEL2 = 0xFF0D0718;
    static final int PINK = 0xFFFF2E97;
    static final int PURPLE = 0xFFA855F7;
    /** Deck's cyan highlight (the GLACIER accent, also used in its transitions). */
    static final int CYAN = 0xFF22E4FF;
    static final int TEXT = 0xFFF4EEFF;
    static final int DIM = 0xFFA99DC6;
    /** Good news. Deck has no green in its default theme, so this is the cyan family, a little greener. */
    static final int GOOD = 0xFF3DFFB0;
    /** Deck's DANGER, reserved for failures. */
    static final int BAD = 0xFFFF3B3B;
    static final int HINT = 0xFF5B4D75;

    /** Deck's fallback fonts: condensed sans for labels, monospace for readouts. */
    static final Typeface COND_B = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    static final Typeface COND = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
    static final Typeface MONO = Typeface.MONOSPACE;
    static final Typeface MONO_B = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);

    private Ui() {}

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static float dpf(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    static int alpha(int color, float a) {
        int al = Math.max(0, Math.min(255, Math.round(((color >>> 24) & 255) * a)));
        return (color & 0x00FFFFFF) | (al << 24);
    }

    /** Body and readout text (monospace). */
    static TextView text(Context c, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(bold ? MONO_B : MONO);
        return t;
    }

    /** A condensed caps label with letter spacing, like Deck's tile and chip labels. */
    static TextView label(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(COND_B);
        t.setLetterSpacing(0.12f);
        t.setIncludeFontPadding(false);
        return t;
    }

    /** A section caption inside a screen. */
    static TextView section(Context c, String s) {
        TextView t = label(c, s, 13, PURPLE);
        t.setPadding(0, dp(c, 20), 0, dp(c, 6));
        return t;
    }

    /** A screen title. */
    static TextView title(Context c, String s) {
        TextView t = label(c, s, 26, PINK);
        t.setLetterSpacing(0.08f);
        return t;
    }

    /** Wraps a long line of help text. */
    static TextView help(Context c, String s) {
        TextView t = text(c, s, 12, DIM, false);
        t.setLineSpacing(0, 1.1f);
        return t;
    }

    static GlowButton button(Context c, String label, View.OnClickListener l) {
        return GlowButton.make(c, label, GlowButton.PRIMARY, l);
    }

    static GlowButton button(Context c, String label, int style, View.OnClickListener l) {
        return GlowButton.make(c, label, style, l);
    }

    /** A cut corner text field. */
    static EditText field(Context c, String hint, int inputType) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(HINT);
        e.setTextColor(TEXT);
        e.setTextSize(17);
        e.setTypeface(MONO);
        e.setInputType(inputType);
        e.setSingleLine(true);
        e.setBackground(new CutDrawable(c, PANEL, PURPLE, 0.25f, 8));
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        e.setHighlightColor(alpha(PINK, 0.35f));
        return e;
    }

    /** A vertical column with the standard screen padding. */
    static LinearLayout column(Context c) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(c, 16);
        col.setPadding(pad, dp(c, 10), pad, dp(c, 28));
        return col;
    }

    static LinearLayout.LayoutParams lp(Context c, int w, int h, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = dp(c, topDp);
        return p;
    }

    static LinearLayout.LayoutParams matchWrap(Context c, int topDp) {
        return lp(c, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, topDp);
    }

    /** A horizontal row of equal weight cells. */
    static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    /** A button used as a cell of a row. */
    static GlowButton cell(Context c, String label, int style, View.OnClickListener l) {
        GlowButton b = GlowButton.make(c, label, style, l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(c, 46), 1f);
        p.leftMargin = dp(c, 3);
        p.rightMargin = dp(c, 3);
        p.topMargin = dp(c, 8);
        b.setLayoutParams(p);
        b.setTextSize(13);
        return b;
    }

    /** One line of text that cuts with an ellipsis. */
    static TextView oneLine(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** Legacy helper used by older screens: a plain cut box as a background. */
    static CutDrawable box(Context c, int fill, int stroke, int strokeDp) {
        return new CutDrawable(c, fill, stroke, 0.3f, 8);
    }

    /** Hides the Button type from callers that only need to set text. */
    static Button asButton(GlowButton b) {
        return b;
    }
}
