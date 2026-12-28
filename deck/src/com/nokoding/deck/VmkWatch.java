package com.nokoding.deck;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 2.67 mouse and keyboard, the Android side of VmkFocus: the overlay service tells it about focus and window events while
 * one session runs. It asks a focused view whether it is a text field, its input type and its hint, never what it holds.
 * Nothing is kept or logged. Private build only. Not run on a TV.
 */
final class VmkWatch implements PsService.TextTap, VmkFocus.Out {
    private final VmkLink link;
    private final VmkFocus focus = new VmkFocus(this);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService out = Executors.newSingleThreadExecutor();
    private final Runnable due = () -> focus.due(SystemClock.elapsedRealtime());
    private PsService service;
    private AccessibilityNodeInfo field;
    private String ime = "";
    private boolean done;

    VmkWatch(VmkLink link) { this.link = link; }

    /** Main thread. */
    void start() {
        PsService s = PsService.live;
        if (done || s == null) return;
        service = s;
        String id = Settings.Secure.getString(s.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        ime = id == null ? "" : id.split("/")[0];
        s.watchText(this);
        // a field may have the focus already
        try {
            AccessibilityNodeInfo n = s.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (n != null && n.isEditable() && n.getPackageName() != null) found(n.getPackageName().toString(), n);
        } catch (RuntimeException ignored) {
            // the next focus event tells
        }
    }

    /** Main thread. */
    void stop() {
        done = true;
        if (service != null) service.unwatchText(this);
        main.removeCallbacks(due);
        out.shutdown();
        field = null;
    }

    /** The phone opened or closed its keyboard. Main thread. */
    void keyboard() { focus.keyboard(SystemClock.elapsedRealtime()); }

    private void found(String pkg, AccessibilityNodeInfo n) {
        field = n;
        focus.fieldFocused(pkg, VmkFocus.kind(n.getInputType(), n.isPassword(), n.getHintText()));
    }

    @Override public void event(AccessibilityEvent e) {
        CharSequence p = e.getPackageName();
        if (done || p == null) return;
        String pkg = p.toString();
        // the TV's own keyboard takes the focus of its keys, the field stays where it is
        if (pkg.equals(ime) || pkg.equals("com.android.systemui")) return;
        if (e.getEventType() == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
            if (VmkFocus.field(e.getClassName())) {
                AccessibilityNodeInfo n = e.getSource();
                if (n != null && n.isEditable()) {
                    found(pkg, n);
                    return;
                }
            }
            focus.otherFocused(SystemClock.elapsedRealtime());
        } else if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            // Deck's small overlay windows come and go over everything
            if (pkg.equals(service.getPackageName()) && (e.getClassName() == null || !e.getClassName().toString().endsWith("Activity"))) return;
            focus.window(SystemClock.elapsedRealtime());
        }
    }

    @Override public void focus(boolean on, int kind) {
        final byte[] message = {VmkInput.FOCUS, (byte) (on ? 1 : 0), (byte) kind};
        if (!out.isShutdown()) out.execute(() -> link.push(message));
    }

    @Override public void later(long ms) {
        main.removeCallbacks(due);
        main.postDelayed(due, ms);
    }

    @Override public boolean still() {
        try {
            return field != null && field.refresh() && field.isFocused() && field.isVisibleToUser();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
