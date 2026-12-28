package com.nokoding.visorlink;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A cut corner card: a vertical column on a CutDrawable with a thin glowing edge. With an open listener it is a navigation card:
 * a tap scales it down a little, flashes its glow and opens a detail screen, and a chevron sits at its right edge.
 */
final class CutCard extends LinearLayout {
    private final CutDrawable bg;
    private final Paint chev = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path chevPath = new Path();
    private boolean nav;

    CutCard(Context c, int edge) {
        super(c);
        setOrientation(VERTICAL);
        bg = new CutDrawable(c, Ui.PANEL, edge, 0.3f, 14);
        setBackground(bg);
        int p = bg.pad();
        setPadding(p + Ui.dp(c, 12), p + Ui.dp(c, 8), p + Ui.dp(c, 12), p + Ui.dp(c, 10));
        chev.setStyle(Paint.Style.STROKE);
        chev.setStrokeWidth(Ui.dpf(c, 2f));
        chev.setStrokeCap(Paint.Cap.SQUARE);
        chev.setColor(edge);
        setLayoutParams(Ui.matchWrap(c, 12));
        setWillNotDraw(false);
    }

    CutDrawable background() {
        return bg;
    }

    /** A card with a title, a subtitle that can change, and an open action. Returns the card. The subtitle view is returned by sub(). */
    static CutCard nav(Context c, String title, String subtitle, final Runnable open) {
        CutCard card = new CutCard(c, Ui.PURPLE);
        card.nav = true;
        TextView t = Ui.label(c, title, 15, Ui.TEXT);
        t.setTag("title");
        TextView s = Ui.text(c, subtitle, 12, Ui.DIM, false);
        s.setTag("sub");
        s.setPadding(0, Ui.dp(c, 4), Ui.dp(c, 22), 0);
        card.addView(t);
        card.addView(s);
        card.setClickable(true);
        card.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { open.run(); }
        });
        card.setMinimumHeight(Ui.dp(c, 64));
        card.setGravity(Gravity.CENTER_VERTICAL);
        return card;
    }

    /** 1.15: a menu row: an icon, a title and the live state under it. */
    static CutCard row(Context c, int icon, String title, String state, Runnable open) {
        CutCard card = nav(c, title, state, open);
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(VERTICAL);
        while (card.getChildCount() > 0) {
            View v = card.getChildAt(0);
            card.removeViewAt(0);
            words.addView(v);
        }
        card.setOrientation(HORIZONTAL);
        StepIcon mark = new StepIcon(c, icon, Ui.CYAN);
        card.addView(mark, new LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24)));
        LayoutParams p = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        p.leftMargin = Ui.dp(c, 12);
        card.addView(words, p);
        return card;
    }

    /** The subtitle text view of a nav card. */
    /** 1.9: a small filled word after the title of a nav card, or none. */
    void badge(String title, String word) {
        TextView t = (TextView) findViewWithTag("title");
        if (word.isEmpty()) {
            t.setText(title);
            return;
        }
        android.text.SpannableString s = new android.text.SpannableString(title + "  \u00a0" + word + "\u00a0");
        int from = title.length() + 2;
        s.setSpan(new android.text.style.BackgroundColorSpan(Ui.PINK), from, s.length(), 0);
        s.setSpan(new android.text.style.ForegroundColorSpan(Ui.BG), from, s.length(), 0);
        s.setSpan(new android.text.style.RelativeSizeSpan(0.75f), from, s.length(), 0);
        t.setText(s);
    }

    TextView sub() {
        return (TextView) findViewWithTag("sub");
    }

    @Override
    public void setPressed(boolean pressed) {
        boolean was = isPressed();
        super.setPressed(pressed);
        if (nav && was != pressed) Anim.press(this, pressed);
    }

    @Override
    public boolean performClick() {
        if (nav) Anim.flash(getContext(), bg);
        return super.performClick();
    }

    @Override
    protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        if (!nav) return;
        float d = Ui.dpf(getContext(), 1);
        float cx = getWidth() - bg.pad() - 14 * d, cy = getHeight() / 2f, h = 6 * d;
        chevPath.reset();
        chevPath.moveTo(cx - h * 0.6f, cy - h);
        chevPath.lineTo(cx + h * 0.4f, cy);
        chevPath.lineTo(cx - h * 0.6f, cy + h);
        c.drawPath(chevPath, chev);
    }

}
