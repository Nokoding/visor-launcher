package com.nokoding.visorlink;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * 1.12: the trackpad. A cut corner panel with a faint grid and a glow under the finger. TrackGestures says what the fingers
 * mean, this view feeds it (also the in between positions Android kept, for smooth movement).
 */
final class TrackpadView extends FrameLayout {
    private final Paint grid = new Paint(), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TrackGestures gestures;
    private final float dp;
    private float fingerX = -1, fingerY = -1;

    TrackpadView(Context c, final TrackGestures.Out out) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        setBackground(new CutDrawable(c, Ui.PANEL, Ui.CYAN, 0.45f, 18));
        setWillNotDraw(false);
        grid.setColor(Ui.alpha(Ui.PURPLE, 0.16f));
        grid.setStrokeWidth(Math.max(1f, dp * 0.8f));
        TextView hint = Ui.text(c, "TAP TO CLICK. TWO FINGERS SCROLL. TWO FINGER TAP IS RIGHT CLICK. DOUBLE TAP AND HOLD DRAGS.", 12, Ui.HINT, true);
        hint.setGravity(Gravity.CENTER);
        LayoutParams p = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        p.setMargins(Ui.dp(c, 18), 0, Ui.dp(c, 18), Ui.dp(c, 14));
        addView(hint, p);
        setContentDescription("Trackpad");
        setClickable(true);
        gestures = new TrackGestures(new TrackGestures.Out() {
            @Override public void move(float x, float y, long dt) { out.move(x, y, dt); }
            @Override public void scroll(float x, float y) { out.scroll(x, y); }
            @Override public void button(int b, boolean down) { out.button(b, down); }
            @Override public void tick() {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                out.tick();
            }
        });
    }

    /** A screen reader's double tap is a click. */
    @Override
    public boolean performClick() {
        gestures.down(android.os.SystemClock.uptimeMillis(), 0, 0);
        gestures.up(android.os.SystemClock.uptimeMillis());
        return super.performClick();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) { return true; }

    @Override
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return true;
        int action = e.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);   // the page must not scroll under the finger
                gestures.down(e.getEventTime(), e.getX() / dp, e.getY() / dp);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                middle(e, -1, -1);
                gestures.fingers(e.getEventTime(), e.getPointerCount(), mx, my);
                break;
            case MotionEvent.ACTION_POINTER_UP:
                middle(e, -1, e.getActionIndex());
                gestures.fingers(e.getEventTime(), e.getPointerCount() - 1, mx, my);
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getHistorySize(); i++) {
                    middle(e, i, -1);
                    gestures.motion(e.getHistoricalEventTime(i), mx, my);
                }
                middle(e, -1, -1);
                gestures.motion(e.getEventTime(), mx, my);
                break;
            case MotionEvent.ACTION_UP:
                gestures.up(e.getEventTime());
                break;
            case MotionEvent.ACTION_CANCEL:
                gestures.cancel();
                break;
            default:
                break;
        }
        boolean off = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
        fingerX = off ? -1 : e.getX();
        fingerY = off ? -1 : e.getY();
        invalidate();
        return true;
    }

    private float mx, my;

    /** The middle of the fingers in dp, at a kept position (or now with -1), without the finger that just left. */
    private void middle(MotionEvent e, int history, int skip) {
        float x = 0, y = 0;
        int n = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (i == skip) continue;
            x += history < 0 ? e.getX(i) : e.getHistoricalX(i, history);
            y += history < 0 ? e.getY(i) : e.getHistoricalY(i, history);
            n++;
        }
        mx = x / Math.max(1, n) / dp;
        my = y / Math.max(1, n) / dp;
    }

    @Override
    protected void onDetachedFromWindow() {
        gestures.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        float step = 32 * dp, edge = 8 * dp;
        for (float x = step; x < getWidth() - edge; x += step) c.drawLine(x, edge, x, getHeight() - edge, grid);
        for (float y = step; y < getHeight() - edge; y += step) c.drawLine(edge, y, getWidth() - edge, y, grid);
        if (fingerX < 0) return;
        glow.setColor(Ui.alpha(Ui.CYAN, 0.12f));
        c.drawCircle(fingerX, fingerY, 34 * dp, glow);
        glow.setColor(Ui.alpha(Ui.CYAN, 0.28f));
        c.drawCircle(fingerX, fingerY, 16 * dp, glow);
    }
}
