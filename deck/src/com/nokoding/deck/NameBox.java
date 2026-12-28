package com.nokoding.deck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;

/**
 * 2.46: TYPE A NAME. A plain EditText in a Deck panel, so the TV's own keyboard, the Google TV phone app and a
 * Bluetooth keyboard all type into it. Done saves, Back cancels. It fades in and out, at once with Reduce effects.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class NameBox extends FrameLayout {
    interface Done {
        /** @param typed what was entered, or null when the user backed out. */
        void name(String typed);
    }

    private static final long FADE_MS = 160;
    private final EditText edit;
    private final boolean reduce;
    private final Done done;
    private boolean closed;
    private final Path panel = new Path();
    private final Paint veil = Ui.fill(), fill = Ui.fill(), edge = Ui.stroke(2), line = Ui.stroke(1);
    private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG), hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float pl = Ui.px(460), pt = Ui.px(180), pr = Ui.px(1460), pb = Ui.px(480);

    private final String title, help;   // title is cut to fit once, not on every draw

    NameBox(Context c, String current, boolean reduceEffects, Done onDone) {
        this(c, "TYPE A NAME", "DONE ON THE KEYBOARD SAVES. BACK CANCELS.", current, AirConfig.TYPED_MAX, false, reduceEffects, onDone);
    }

    /** 2.47: a password box. The text is hidden, never saved with the screen and not learned by the keyboard. */
    static NameBox password(Context c, String title, boolean reduceEffects, Done onDone) {
        return new NameBox(c, title, "DONE ON THE KEYBOARD CONNECTS. THIS CAN CUT ADB AND THE PHONE LINK. BACK CANCELS.", "", 64, true, reduceEffects, onDone);
    }

    private NameBox(Context c, String title, String help, String current, int max, boolean secret, boolean reduceEffects, Done onDone) {
        super(c);
        this.help = help;
        reduce = reduceEffects;
        done = onDone;
        setWillNotDraw(false);
        setClickable(true);   // the screen behind gets no clicks
        Ui.Theme t = Ui.T;
        veil.setColor(Ui.alpha(t.bg0, 0.66f));
        fill.setShader(new LinearGradient(0, pt, 0, pb, Ui.alpha(Ui.mix(t.panel, 0xFFFFFFFF, 0.05f), 0.98f), Ui.alpha(t.bg0, 0.98f), Shader.TileMode.CLAMP));
        edge.setColor(Ui.alpha(t.a, 0.8f));
        edge.setStrokeWidth(Math.max(1f, Ui.px(2)));
        line.setColor(t.a);
        line.setStrokeWidth(Math.max(1.5f, Ui.px(3)));
        head.setTypeface(Ui.HEAD);
        head.setTextSize(Ui.px(30));
        head.setColor(t.text);
        head.setLetterSpacing(Ui.HEAD_SPACING);
        hint.setTypeface(Ui.MONO);
        hint.setTextSize(Ui.px(19));
        hint.setColor(t.dim);
        Ui.cut(panel, pl, pt, pr, pb, Ui.px(30), Ui.px(10));
        this.title = android.text.TextUtils.ellipsize(title, new android.text.TextPaint(head), pr - pl - Ui.px(100), android.text.TextUtils.TruncateAt.END).toString();

        edit = new EditText(c);
        edit.setSingleLine(true);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_TEXT_FLAG_CAP_WORDS) | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN
                | (secret ? EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING : 0));
        if (secret) {
            edit.setSaveEnabled(false);
            edit.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        }
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        edit.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(40));
        edit.setTypeface(Ui.COND_B);
        edit.setTextColor(t.text);
        edit.setHighlightColor(Ui.alpha(t.a, 0.35f));
        edit.setBackgroundColor(Ui.alpha(t.bg0, 0.9f));
        edit.setPadding(Math.round(Ui.px(20)), 0, Math.round(Ui.px(20)), 0);
        edit.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        edit.setText(current);
        edit.selectAll();
        edit.setOnClickListener(v -> keyboard(true));
        edit.setOnEditorActionListener((v, action, ev) -> {
            if (action != EditorInfo.IME_ACTION_DONE && (ev == null || ev.getAction() != KeyEvent.ACTION_DOWN)) return ev != null;
            close(edit.getText().toString());
            return true;
        });
        LayoutParams lp = new LayoutParams(Math.round(Ui.px(900)), Math.round(Ui.px(80)), Gravity.TOP | Gravity.LEFT);
        lp.leftMargin = Math.round(Ui.px(510));
        lp.topMargin = Math.round(Ui.px(290));
        addView(edit, lp);

        if (!reduce) {
            setAlpha(0f);
            animate().alpha(1f).setDuration(FADE_MS);
        }
        post(() -> {
            edit.requestFocus();
            keyboard(true);
        });
    }

    private void keyboard(boolean show) {
        InputMethodManager m = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (m == null) return;
        if (show) m.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT);
        else m.hideSoftInputFromWindow(edit.getWindowToken(), 0);
    }

    /** Back closes without saving. Everything else is for the text field. */
    static boolean cancels(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_BUTTON_B;
    }

    /** Saves (or, with null, drops) and takes itself off the screen. */
    void close(String typed) {
        if (closed) return;
        closed = true;
        keyboard(false);
        done.name(typed);
        Runnable off = () -> {
            android.view.ViewParent p = getParent();
            if (p instanceof android.view.ViewGroup) ((android.view.ViewGroup) p).removeView(this);
        };
        if (reduce) off.run();
        else animate().alpha(0f).setDuration(FADE_MS).withEndAction(off);
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawRect(0, 0, getWidth(), getHeight(), veil);
        c.drawPath(panel, fill);
        c.drawPath(panel, edge);
        c.drawText(title, pl + Ui.px(50), pt + Ui.px(66), head);
        c.drawLine(pl + Ui.px(50), pt + Ui.px(194), pr - Ui.px(50), pt + Ui.px(194), line);
        c.drawText(help, pl + Ui.px(50), pb - Ui.px(40), hint);
    }
}
