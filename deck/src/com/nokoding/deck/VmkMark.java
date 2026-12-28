package com.nokoding.deck;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 2.62: the small mark "(phone) IS IN CONTROL" for the first seconds. With the overlay service it sits on top of any app and
 * takes no input. Without it, a plain Android toast.
 */
final class VmkMark {
    private static final long HOLD_MS = 4_000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView view;
    private WindowManager window;

    void show(Context app, String name) {
        say(app, TvAdbText.name(name) + " IS IN CONTROL");
    }

    /** 2.63: the same mark with other words (PLAY ON TV). */
    void say(Context app, String words) {
        main.post(() -> {
            remove();
            final PsService service = PsService.live;
            if (service == null) {
                Toast.makeText(app, words, Toast.LENGTH_LONG).show();
                return;
            }
            try {
                DisplayMetrics m = service.getResources().getDisplayMetrics();
                int h = m.heightPixels;
                TextView t = new TextView(service);
                t.setText(words);
                t.setTextSize(TypedValue.COMPLEX_UNIT_PX, h * 0.026f);
                t.setTextColor(Ui.T.a);
                GradientDrawable box = new GradientDrawable();
                box.setColor(Ui.T.bg0);
                box.setStroke(Math.max(1, h / 540), Ui.T.a);
                box.setCornerRadius(h * 0.008f);
                t.setBackground(box);
                t.setPadding(h / 50, h / 90, h / 50, h / 90);
                WindowManager.LayoutParams p = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
                p.gravity = Gravity.TOP | Gravity.END;
                p.x = p.y = h / 36;
                window = (WindowManager) service.getSystemService(Context.WINDOW_SERVICE);
                window.addView(t, p);
                view = t;
                if (!reduce(app)) {
                    t.setAlpha(0f);
                    t.animate().alpha(1f).setDuration(220);
                }
                main.postDelayed(() -> { if (view == t) hide(); }, HOLD_MS);
            } catch (RuntimeException e) {
                view = null;
                Toast.makeText(app, words, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static boolean reduce(Context c) { return c.getSharedPreferences("deck", Context.MODE_PRIVATE).getBoolean("reduce", false); }

    void hide() {
        main.post(() -> {
            final TextView t = view;
            if (t == null) return;
            if (reduce(t.getContext())) remove();
            else t.animate().alpha(0f).setDuration(220).withEndAction(() -> { if (view == t) remove(); });
        });
    }

    private void remove() {
        if (view != null) try { window.removeView(view); } catch (RuntimeException ignored) {}
        view = null;
    }
}
