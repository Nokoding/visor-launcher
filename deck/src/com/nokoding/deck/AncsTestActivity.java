package com.nokoding.deck;

import android.Manifest;
import android.annotation.TargetApi;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * 2.61 IPHONE ALERTS TEST, and since 2.64 the setup of IPHONE AND IPAD ALERTS. One step at a time (AncsSteps): one
 * sentence, a small drawing of what to tap on the iPhone or iPad, and at most one big button. The TV sees by itself when a
 * step is done and moves on with a check mark. It starts by showing this TV to the iPhone or iPad, the way that works, and
 * ends with a real alert on the screen. What an alert says is only drawn here, never saved or logged. The background link
 * stands still while this screen is open. Private build only. Docs: docs/iphone-alerts.md.
 */
@TargetApi(31)
public final class AncsTestActivity extends Activity implements AncsLink.Host {
    static final String EXTRA_REDUCE = "reduce", EXTRA_FEATURE = "feature", PREF = "ancsTest";
    /** A device paired here that has not shown an alert yet, and whether the saved one ever has. */
    private static final String PENDING = "iosPending", VERIFIED = "iosVerified";
    private static final String[] NEEDED = {Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE};
    private static final int ROWS = 4;
    private static final long NOTHING_YET_MS = 40_000;

    private final Handler h = new Handler(Looper.getMainLooper());
    private AncsLink link;
    private boolean askedPermission, reported, list, startOver, skipOld, again, away, forgetting, turnedOn, nothingYet, waitingForAlert;
    /** -1 nothing, 0 the big button, 1 the small one, or a device in the list. */
    private int sel = -1, downKey, shown = -1;
    private String arrow = ">";
    private TextView sentence, extra, foot, alertApp, alertText, button, small;
    private final TextView[] rows = new TextView[ROWS];
    private LinearLayout alertCard, step;
    private AncsArt art;
    private AncsArt.Check check;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        AncsKeep.hold(this, true);   // only one of the two uses Bluetooth at a time
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        float hp = getResources().getDisplayMetrics().heightPixels;
        int w = getResources().getDisplayMetrics().widthPixels;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Ui.T.bg0);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(w / 10, (int) (hp * 0.05f), w / 10, (int) (hp * 0.035f));
        TextView title = text(hp * 0.034f, Ui.T.dim, 1);
        title.setTypeface(Ui.HEAD);
        say(title, feature() ? "IPHONE AND IPAD ALERTS" : "IPHONE ALERTS TEST");
        col.addView(title, wrap(0));
        check = new AncsArt.Check(this);
        col.addView(check, new LinearLayout.LayoutParams((int) (hp * 0.6f), (int) (hp * 0.034f)));
        step = new LinearLayout(this);
        step.setOrientation(LinearLayout.VERTICAL);
        step.setGravity(Gravity.CENTER_HORIZONTAL);
        sentence = text(hp * 0.040f, Ui.T.text, 3);
        step.addView(sentence, wrap((int) (hp * 0.015f)));
        art = new AncsArt(this);
        step.addView(art, sized(-1, (int) (hp * 0.33f), (int) (hp * 0.025f)));
        for (int i = 0; i < ROWS; i++) {
            rows[i] = plate(hp * 0.032f, hp);
            step.addView(rows[i], sized((int) (w * 0.5f), -2, (int) (hp * 0.006f)));
        }
        alertCard = new LinearLayout(this);
        alertCard.setOrientation(LinearLayout.VERTICAL);
        alertCard.setBackgroundColor(Ui.T.panel);
        int pad = (int) (hp * 0.015f);
        alertCard.setPadding(pad, pad, pad, pad);
        alertApp = text(hp * 0.024f, Ui.T.b, 1);
        alertText = text(hp * 0.030f, Ui.T.text, 2);
        alertCard.addView(alertApp, wrap(0));
        alertCard.addView(alertText, wrap(0));
        alertCard.setVisibility(View.GONE);
        step.addView(alertCard, sized((int) (w * 0.6f), -2, (int) (hp * 0.02f)));
        col.addView(step, new LinearLayout.LayoutParams(-1, 0, 1));
        button = plate(hp * 0.038f, hp);
        col.addView(button, sized((int) (w * 0.36f), -2, 0));
        small = plate(hp * 0.026f, hp);
        col.addView(small, sized(-2, -2, (int) (hp * 0.01f)));
        extra = text(hp * 0.022f, Ui.T.dim, 1);
        col.addView(extra, wrap((int) (hp * 0.012f)));
        foot = text(hp * 0.022f, Ui.T.dim, 1);
        col.addView(foot, wrap((int) (hp * 0.006f)));
        setContentView(col);
        if (!reduce()) {
            col.setAlpha(0);
            col.animate().alpha(1).setDuration(250).start();
        }
        // the arrow of a menu path, if the font or one behind it can draw it
        Paint probe = sentence.getPaint();
        if (probe.hasGlyph("\u2192")) arrow = "\u2192";
        link = new AncsLink(this, this);
        link.listen();
        changed();
    }

    private boolean reduce() { return getIntent() != null && getIntent().getBooleanExtra(EXTRA_REDUCE, false); }

    private boolean feature() { return getIntent() != null && getIntent().getBooleanExtra(EXTRA_FEATURE, false); }

    private SharedPreferences prefs() { return getSharedPreferences("deck", Context.MODE_PRIVATE); }

    private TextView text(float px, int color, int lines) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        t.setTextColor(color);
        t.setTypeface(Ui.COND_B);
        t.setMaxLines(lines);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        return t;
    }

    private TextView plate(float px, float hp) {
        TextView t = text(px, Ui.T.dim, 1);
        t.setPadding((int) (hp * 0.03f), (int) (hp * 0.009f), (int) (hp * 0.03f), (int) (hp * 0.009f));
        return t;
    }

    private static LinearLayout.LayoutParams sized(int w, int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = top;
        p.gravity = Gravity.CENTER_HORIZONTAL;
        return p;
    }

    private static LinearLayout.LayoutParams wrap(int top) { return sized(-2, -2, top); }

    private boolean granted() {
        for (String p : NEEDED) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    private boolean ready() { return granted() && link.on(); }

    private List<String> saved() { return AncsPlan.parse(prefs().getString(IosDoor.PREF_DEVICE, "")); }

    private List<String> mine() {
        List<String> out = saved();
        out.addAll(AncsPlan.parse(prefs().getString(PENDING, "")));
        return out;
    }

    /** Set up before and seen working, so there is nothing to do but switch it on. The test always runs again. */
    private boolean known() { return feature() && !again && prefs().getBoolean(VERIFIED, false) && link.bonded(saved()); }

    /** The first open step: the TV shows itself at once, the list searches only when it was asked for. */
    private void start() {
        if (!ready() || link.busy() || known()) return;
        if (list) link.search();
        else if (!link.showing) {
            link.show();
            link.resume(mine());
        }
    }

    /** The system's pairing window and permission question lie over this screen, so only a real end stops it. */
    @Override
    protected void onResume() {
        super.onResume();
        away = false;
        // back from the TV's settings with the old pairing gone: start fresh
        if (forgetting && granted() && link.busy() && !link.bonded(AncsPlan.parse(link.address()))) {
            startOver = false;
            restart(false);
        }
        forgetting = false;
        if (granted()) start();
        else if (!askedPermission) {
            askedPermission = true;
            requestPermissions(NEEDED, 1);
        }
        changed();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        start();
        changed();
    }

    /** HOME, or another app on top. Pairing is left alone, and so is a visit to the TV's settings. */
    @Override
    protected void onStop() {
        super.onStop();
        boolean asks = away || !granted() || (link.busy() && link.test.step() == AncsTest.PAIR);
        if (!asks && !isChangingConfigurations()) finish();
    }

    @Override
    public void finish() {
        report();   // here, so Setup reads the new result when it comes back
        super.finish();
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        link.close();
        AncsKeep.hold(this, false);
        super.onDestroy();
    }

    private void report() {
        if (reported || !link.busy()) return;
        reported = true;
        String s = link.test.summary();
        prefs().edit().putString(PREF, s).apply();
        LinkLog.get(this).add(LinkLogFmt.K_NOTE, "IPHONE ALERTS TEST: " + s);
    }

    // ---- the screen

    private AncsSteps.State state() {
        AncsSteps.State s = new AncsSteps.State();
        s.granted = granted();
        s.btOn = s.granted && link.on();
        s.busy = link.busy();
        s.oldPairing = s.btOn && !skipOld && link.oldPairing(mine());
        s.startOver = startOver;
        s.list = list;
        s.known = s.btOn && known();
        s.step = link.test.step();
        s.trouble = link.test.trouble();
        s.alerts = link.test.alerts();
        s.classic = link.test.classicLink();
        return s;
    }

    /** Keeps what was achieved, so that coming back lands on the first open step. */
    private void remember(AncsSteps.State s) {
        if (!s.busy || s.classic || s.step < AncsTest.SERVICE) return;
        String address = link.address();
        if (address.isEmpty()) return;
        SharedPreferences p = prefs();
        if (s.step < AncsTest.ALERT) {
            if (!address.equals(p.getString(PENDING, ""))) p.edit().putString(PENDING, address).apply();
            return;
        }
        SharedPreferences.Editor e = p.edit();
        boolean write = false;
        if (!address.equals(p.getString(IosDoor.PREF_DEVICE, ""))) {
            e.putString(IosDoor.PREF_DEVICE, address).putBoolean(VERIFIED, false).remove(PENDING);
            write = true;
        }
        if (s.alerts > 0 && (write || !p.getBoolean(VERIFIED, false))) {
            e.putBoolean(VERIFIED, true);
            write = true;
        }
        if (write) e.apply();
        // the setup ends with a real alert, and then the feature is on. The test only offers it
        if (s.alerts > 0 && feature() && !turnedOn) turnOn();
    }

    private boolean alertsOn() { return prefs().getBoolean(IosDoor.PREF_ON, false); }

    @Override
    public void changed() {
        if (link == null) return;
        if (link.busy() && link.test.trouble() == AncsTest.BT_OFF && link.on()) {
            restart(false);
            return;
        }
        AncsSteps.State s = state();
        remember(s);
        int screen = AncsSteps.screen(s);
        String tv = link.tvName();
        boolean moved = screen != shown;
        // Bluetooth came on again: show the TV afresh
        if (moved && shown == AncsSteps.BT_ON && screen != AncsSteps.ALLOW_DECK) h.post(() -> restart(false));
        if (moved) {
            String done = shown < 0 ? null : AncsSteps.check(shown, screen);
            tick(done == null ? "" : done);
            sel = AncsSteps.button(screen, s.trouble, link.showProblem, alertsOn()).isEmpty() ? -1 : 0;
            if (screen == AncsSteps.LIST) sel = 0;
            if (!reduce() && shown >= 0) {
                step.animate().cancel();
                step.setAlpha(0);
                step.animate().alpha(1).setDuration(200).start();
            }
            shown = screen;
        }
        watchForNothing(screen == AncsSteps.ALERT);
        say(sentence, nothingYet ? "NOTHING YET, SO CHECK THAT SHARE SYSTEM NOTIFICATIONS IS ON, THEN SEND ANOTHER MESSAGE."
                : AncsSteps.sentence(screen, s.trouble, link.showProblem, tv, arrow));
        int drawing = drawing(screen, s.trouble);
        art.show(drawing, tv);
        art.setVisibility(drawing == AncsArt.NONE ? View.GONE : View.VISIBLE);
        alertCard.setVisibility(screen == AncsSteps.DONE ? View.VISIBLE : View.GONE);
        String big = screen == AncsSteps.LIST ? "" : AncsSteps.button(screen, s.trouble, link.showProblem, alertsOn());
        String other = AncsSteps.small(screen, s.trouble);
        int count = screen == AncsSteps.LIST ? link.found.size() : 0;
        if (screen == AncsSteps.LIST) sel = Math.max(0, Math.min(sel, count));
        else if (big.isEmpty() && sel == 0) sel = -1;
        else if (!big.isEmpty() && sel < 0) sel = 0;
        int from = Math.max(0, Math.min(sel - (ROWS - 1), count - ROWS));
        for (int i = 0; i < ROWS; i++) {
            String name = "";
            boolean on = false;
            if (screen == AncsSteps.LIST && from + i < count) {
                AncsLink.Found f = link.found.get(from + i);
                name = f.name + (f.paired ? "   PAIRED BEFORE" : "");
                on = from + i == sel;
            } else if (screen == AncsSteps.LIST && i == 0) name = "LOOKING...";
            press(rows[i], name, on, Ui.T.text);
        }
        press(button, big, sel == 0 && !big.isEmpty(), Ui.T.text);
        press(small, other, screen == AncsSteps.LIST ? sel == count : sel == 1, Ui.T.dim);
        say(extra, link.test.alerts() > 0 ? link.test.summary() : link.test.linkKind().isEmpty() ? "" : "LINK: " + link.test.linkKind());
        say(foot, "BACK " + (list || startOver ? "RETURNS" : "CLOSES"));
    }

    private static int drawing(int screen, int trouble) {
        switch (screen) {
            case AncsSteps.FORGET: return AncsArt.FORGET;
            case AncsSteps.TAP_TV: return AncsArt.LIST;
            case AncsSteps.PAIR: return trouble == AncsTest.PAIR_NO ? AncsArt.NONE : AncsArt.PAIR;
            case AncsSteps.SWITCH: return AncsArt.SWITCH;
            case AncsSteps.ALLOW: return trouble == AncsTest.ALLOW_NO ? AncsArt.SWITCH : AncsArt.ALLOW;
            case AncsSteps.ALERT: return AncsArt.MESSAGE;
            default: return AncsArt.NONE;
        }
    }

    private void tick(String what) {
        check.animate().cancel();
        check.done(what);
        if (what.isEmpty() || reduce()) {
            check.setAlpha(1);
            check.setScaleX(1);
            check.setScaleY(1);
            return;
        }
        check.setAlpha(0);
        check.setScaleX(0.85f);
        check.setScaleY(0.85f);
        check.animate().alpha(1).scaleX(1).scaleY(1).setDuration(250).start();
    }

    /** A first alert that does not come gets a word about the switch. */
    private void watchForNothing(boolean waiting) {
        if (waiting == waitingForAlert) return;
        waitingForAlert = waiting;
        nothingYet = false;
        h.removeCallbacksAndMessages(null);
        if (waiting) h.postDelayed(() -> { nothingYet = true; changed(); }, NOTHING_YET_MS);
    }

    private static void say(TextView v, String s) { v.setText(s); }

    private static void press(TextView v, String s, boolean on, int color) {
        say(v, s);
        v.setTextColor(on ? Ui.T.bg0 : color);
        v.setBackgroundColor(on ? Ui.T.a : s.isEmpty() ? 0 : Ui.T.panel);
        v.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    @Override
    public void alert(AncsLink.Alert a) {
        say(alertApp, a.app.toUpperCase(java.util.Locale.ROOT));
        say(alertText, a.title.isEmpty() ? a.text : a.text.isEmpty() ? a.title : a.title + ": " + a.text);
    }

    // ---- keys

    private static boolean ok(int k) { return k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_BUTTON_A; }

    private static boolean back(int k) { return k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B; }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean upDown = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN;
        if (!ok(k) && !back(k) && !upDown) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) downKey = k;
            if (upDown) move(k == KeyEvent.KEYCODE_DPAD_DOWN);
            return true;
        }
        if (e.getAction() != KeyEvent.ACTION_UP || k != downKey) return true;   // the press that opened the screen does not count
        downKey = 0;
        if (back(k)) {
            if (startOver) { startOver = false; changed(); }
            else if (list && !link.busy()) restart(false);
            else finish();
        } else if (ok(k)) ok();
        return true;
    }

    private void move(boolean down) {
        boolean hasSmall = !AncsSteps.small(shown, link.test.trouble()).isEmpty(), hasBig = !AncsSteps.button(shown, link.test.trouble(), link.showProblem, alertsOn()).isEmpty();
        if (shown == AncsSteps.LIST) sel = Math.max(0, Math.min(sel + (down ? 1 : -1), link.found.size()));
        else if (down && hasSmall) sel = 1;
        else if (!down) sel = hasBig ? 0 : -1;
        changed();
    }

    private void ok() {
        if (shown == AncsSteps.LIST) {
            if (sel >= 0 && sel < link.found.size()) link.begin(link.found.get(sel).device);
            else restart(false);
        } else if (sel == 1) other();
        else if (sel == 0) press();
        changed();
    }

    /** The big button. */
    private void press() {
        switch (shown) {
            case AncsSteps.ALLOW_DECK: requestPermissions(NEEDED, 1); break;
            case AncsSteps.BT_ON: open(BluetoothAdapter.ACTION_REQUEST_ENABLE); break;
            case AncsSteps.FORGET:
                forgetting = true;
                open(Settings.ACTION_BLUETOOTH_SETTINGS);
                break;
            case AncsSteps.TAP_TV: restart(false); break;
            case AncsSteps.PAIR:
            case AncsSteps.LINK:
                // a failed pairing starts with the TV showing itself again, a failed link just tries again
                if (link.test.trouble() == AncsTest.PAIR_NO) restart(false);
                else if (link.test.stuck()) link.again();
                break;
            case AncsSteps.DONE:
            case AncsSteps.KNOWN:
                if (!alertsOn()) turnOn();
                else finish();
                break;
            default:
        }
    }

    /** The small button. */
    private void other() {
        switch (shown) {
            case AncsSteps.FORGET:
                skipOld = true;
                startOver = false;
                if (link.busy()) restart(false);
                break;
            case AncsSteps.TAP_TV: restart(true); break;
            case AncsSteps.PAIR:
            case AncsSteps.LINK:
            case AncsSteps.SWITCH: startOver = true; break;
            case AncsSteps.KNOWN: again = true; start(); break;
            default:
        }
    }

    /** The exact settings page of this TV, or the settings when the box has no such page. */
    private void open(String action) {
        away = true;
        try {
            startActivityForResult(new Intent(action), 1);   // Android's Bluetooth question wants to know who asks
        } catch (RuntimeException e) {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (RuntimeException none) { away = false; }
        }
    }

    private void turnOn() {
        turnedOn = true;
        prefs().edit().putBoolean(IosDoor.PREF_ON, true).apply();
        LinkKeep.get(this).request("iphone alerts switched on");   // the link starts when this screen has closed
    }

    private void restart(boolean toList) {
        link.close();
        list = toList;
        link = new AncsLink(this, this);
        link.listen();
        start();
        changed();
    }
}
