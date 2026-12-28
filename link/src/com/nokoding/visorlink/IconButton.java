package com.nokoding.visorlink;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * 1.12: a cut corner button that shows a Material Symbol (or the word OK), so nothing can cut off at a large font size. With a
 * Hold listener it tells when it goes down and up (arrows and volume repeat on the TV). Without one it is a plain button, so a
 * scroll that starts on it presses nothing.
 */
final class IconButton extends View {
    interface Hold {
        void held(boolean down);
    }

    private final CutDrawable bg;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path(), drawn = new Path();
    private final Matrix m = new Matrix();
    private final String word;
    private Hold hold;
    private boolean down;

    /** icon is an MsIcon number, or -1 to show the word. name is what a screen reader says. */
    IconButton(Context c, int icon, String word, String name, int accent) {
        super(c);
        this.word = word;
        bg = new CutDrawable(c, Ui.PANEL, accent, 0.3f, 10);
        setBackground(bg);
        ink.setColor(accent);
        ink.setTextAlign(Paint.Align.CENTER);
        ink.setTypeface(Ui.COND_B);
        if (icon >= 0) read(MsIcon.PATHS[icon], path);
        setContentDescription(name);
        setClickable(true);
        setFocusable(true);
    }

    private static void read(String d, final Path p) {
        MsIcon.read(d, new MsIcon.Sink() {
            @Override public void move(float x, float y) { p.moveTo(x, y); }
            @Override public void line(float x, float y) { p.lineTo(x, y); }
            @Override public void cubic(float x1, float y1, float x2, float y2, float x, float y) { p.cubicTo(x1, y1, x2, y2, x, y); }
            @Override public void close() { p.close(); }
        });
    }

    void setHold(Hold h) { hold = h; }

    /** 1.16 another symbol in the same button. */
    void setIcon(int icon, String name) {
        path.reset();
        read(MsIcon.PATHS[icon], path);
        setContentDescription(name);
        invalidate();
    }

    /** Lets go if it is held. */
    private void letGo() {
        if (!down) return;
        down = false;
        hold.held(false);
    }

    @Override
    @android.annotation.SuppressLint("ClickableViewAccessibility")   // holding is not a click, performClick is for screen readers
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return true;
        if (hold == null) return super.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                down = true;
                setPressed(true);
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                hold.held(true);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                setPressed(false);
                letGo();
                return true;
            default:
                return true;
        }
    }

    /** A screen reader or a keyboard: down and up at once. */
    @Override
    public boolean performClick() {
        Anim.flash(getContext(), bg);
        if (hold == null) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        } else {
            hold.held(true);
            hold.held(false);
        }
        return super.performClick();
    }

    @Override
    public void setPressed(boolean pressed) {
        boolean was = isPressed();
        super.setPressed(pressed);
        if (was != pressed && isEnabled()) Anim.press(this, pressed);
    }

    @Override
    protected void onDetachedFromWindow() {
        letGo();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        float side = Math.min(getWidth(), getHeight()) * 0.52f;
        if (word != null) {
            ink.setTextSize(side * 0.75f);
            c.drawText(word, getWidth() / 2f, getHeight() / 2f - (ink.ascent() + ink.descent()) / 2f, ink);
            return;
        }
        float k = side / 960f;
        m.setScale(k, k);
        m.preTranslate(-480f, 480f);   // the box is 0 -960 960 960
        m.postTranslate(getWidth() / 2f, getHeight() / 2f);
        drawn.reset();
        path.transform(m, drawn);
        c.drawPath(drawn, ink);
    }
}
