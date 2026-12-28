package com.nokoding.visorlink;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.SystemClock;
import android.view.Display;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.security.GeneralSecurityException;
import java.util.List;

/**
 * 1.12 MOUSE AND KEYBOARD: the phone as trackpad, gyro pointer and keyboard of the TV (docs/specs/mouse-keyboard.md). It
 * connects when the screen shows and lets go of everything when it stops showing. NOT tried on a phone.
 */
final class CtlScreen extends Screen implements SensorEventListener {
    private static final String K_TRACK = "ctl_speed", K_GYRO = "ctl_gyro_speed", K_AUTO_KEYS = "ctl_auto_keyboard";
    private static final long KEYBOARD_WAIT_MS = 2000;

    private final SharedPreferences sp;
    private TextView state, help, note;
    private GlowButton retry, keyboardButton, gyroButton, padButton, arrowButton;
    private TrackpadView trackpad;
    private View arrows;
    private KeyCatcher keys;
    private LinearLayout column, controls;

    private CtlClient client;
    private boolean connected, shown, mouseWorks = true, keyboardWorks = true;
    /** Each connect has its own number: an older one finds it changed and stops. */
    private volatile int turn;
    private WifiManager.WifiLock wifi;

    private final Pointer.Rest moveRest = new Pointer.Rest(), scrollRest = new Pointer.Rest(), gyroRest = new Pointer.Rest();
    private int trackSpeed, gyroSpeed;

    /** 1.17 the keyboard that opens by itself when the TV has a text field. */
    private final AutoKeyboard auto = new AutoKeyboard();
    private boolean tvTellsFocus;
    private TextView autoNote;
    private boolean typing, seenKeyboard;
    private long typingSince;
    private ViewTreeObserver.OnGlobalLayoutListener layoutWatch;

    private boolean gyroOn;
    private int sensorType;
    private float[] lastMatrix;
    private long lastSensorNs;
    private int lastRotation = -1;

    CtlScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
        trackSpeed = Pointer.speed(sp.getInt(K_TRACK, Pointer.SPEED_DEFAULT));
        gyroSpeed = Pointer.speed(sp.getInt(K_GYRO, Pointer.SPEED_DEFAULT));
    }

    @Override
    String title() { return "MOUSE AND KEYBOARD"; }

    @Override
    protected View build() {
        column = newColumn();
        column.setKeepScreenOn(true);

        CutCard status = new CutCard(host, Ui.PINK);
        state = Ui.label(host, "", 16, Ui.TEXT);
        status.addView(state);
        help = Ui.help(host, "");
        status.addView(help, Ui.matchWrap(host, 6));
        retry = wrap(Ui.button(host, "TRY AGAIN", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { connect(); }
        }), 10);
        status.addView(retry);
        status.setLayoutParams(Ui.matchWrap(host, 0));
        column.addView(status);

        controls = new LinearLayout(host);
        controls.setOrientation(LinearLayout.VERTICAL);
        column.addView(controls, Ui.matchWrap(host, 2));

        LinearLayout pick = Ui.row(host);
        padButton = cell("TRACKPAD", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { showArrows(false); }
        });
        arrowButton = cell("ARROWS", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { showArrows(true); }
        });
        pick.addView(padButton);
        pick.addView(arrowButton);
        controls.addView(pick);

        int tall = Math.max(Ui.dp(host, 240), Math.round(host.getResources().getDisplayMetrics().heightPixels * 0.40f));
        FrameLayout stage = new FrameLayout(host);
        trackpad = new TrackpadView(host, new TrackGestures.Out() {
            @Override public void move(float dx, float dy, long dt) { moved(dx, dy, dt); }
            @Override public void scroll(float dx, float dy) { scrolled(dx, dy); }
            @Override public void button(int b, boolean down) { send(CtlMsg.button(b, down)); }
            @Override public void tick() { }
        });
        stage.addView(trackpad, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, tall));
        arrows = arrowPad(tall);
        arrows.setVisibility(View.GONE);
        stage.addView(arrows, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, tall));
        controls.addView(stage, Ui.matchWrap(host, 6));

        LinearLayout media = Ui.row(host);
        media.addView(media(MsIcon.ARROW_BACK, "Back", CtlMsg.BACK, false));
        media.addView(media(MsIcon.HOME, "Home", CtlMsg.HOME, false));
        media.addView(media(MsIcon.PLAY_PAUSE, "Play or pause", CtlMsg.PLAY, false));
        media.addView(media(MsIcon.VOLUME_DOWN, "Volume down", CtlMsg.VOLUME_DOWN, true));
        media.addView(media(MsIcon.VOLUME_UP, "Volume up", CtlMsg.VOLUME_UP, true));
        controls.addView(media, Ui.matchWrap(host, 8));

        LinearLayout big = Ui.row(host);
        keyboardButton = cell("KEYBOARD", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (typing) {
                    auto.closedByHand();
                    stopTyping();
                } else {
                    auto.openedByHand();
                    startTyping(AutoKeyboard.UNKNOWN);
                }
            }
        });
        gyroButton = cell("HOLD FOR GYRO", GlowButton.CYAN, null);
        gyroButton.setOnTouchListener(new View.OnTouchListener() {
            @android.annotation.SuppressLint("ClickableViewAccessibility")   // holding is not a click, the click listener below is for screen readers
            @Override public boolean onTouch(View v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN && v.isEnabled()) {
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    v.setPressed(true);
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    gyro(true);
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    v.setPressed(false);
                    gyro(false);
                }
                return true;
            }
        });
        // a screen reader cannot hold: a double tap switches it on and off
        gyroButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { gyro(!gyroOn); }
        });
        big.addView(keyboardButton);
        big.addView(gyroButton);
        controls.addView(big, Ui.matchWrap(host, 2));

        note = Ui.help(host, "");
        note.setVisibility(View.GONE);
        controls.addView(note, Ui.matchWrap(host, 8));

        CutCard speeds = new CutCard(host, Ui.PURPLE);
        speeds.addView(speed("TRACKPAD SPEED", K_TRACK, trackSpeed));
        speeds.addView(speed("GYRO SPEED", K_GYRO, gyroSpeed));
        controls.addView(speeds);

        auto.enabled = sp.getBoolean(K_AUTO_KEYS, true);
        CutCard by = new CutCard(host, Ui.CYAN);
        by.addView(new ToggleRow(host, "KEYBOARD OPENS BY ITSELF", "WHEN THE TV HAS A TEXT FIELD", auto.enabled, new CyberSwitch.Listener() {
            @Override public void onChanged(boolean on) {
                auto.enabled = on;
                sp.edit().putBoolean(K_AUTO_KEYS, on).apply();
                if (on) act(auto.apply(typing));
                showAutoNote();
            }
        }));
        autoNote = Ui.help(host, "");
        autoNote.setVisibility(View.GONE);
        by.addView(autoNote);
        controls.addView(by);

        keys = new KeyCatcher(host, new KeyCatcher.Out() {
            @Override public void send(List<byte[]> messages) { if (client != null && connected && typing) client.send(messages); }
            @Override public void leftOut(int n) { say("THIS TV CANNOT TAKE LETTERS THAT A US KEYBOARD DOES NOT HAVE. THEY WERE LEFT OUT."); }
        });
        // at the top: giving it the focus must not scroll the trackpad away
        column.addView(keys, 0, new LinearLayout.LayoutParams(1, 1));

        sensorType = sensor();
        if (sensorType == 0) {
            gyroButton.setVisibility(View.GONE);
            say("THIS PHONE HAS NO GYROSCOPE, SO THERE IS NO GYRO POINTER.");
        }
        layoutWatch = new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() { watchKeyboard(); }
        };
        enable(false);
        return page(column);
    }

    /** A button that grows with large text instead of cutting it. */
    private GlowButton wrap(GlowButton b, int topDp) {
        b.setMinimumHeight(Ui.dp(host, 52));
        b.setMinHeight(Ui.dp(host, 52));
        b.setLayoutParams(Ui.matchWrap(host, topDp));
        return b;
    }

    private GlowButton cell(String label, int style, View.OnClickListener l) {
        GlowButton b = Ui.cell(host, label, style, l);
        b.setMinimumHeight(Ui.dp(host, 52));
        b.setMinHeight(Ui.dp(host, 52));
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) b.getLayoutParams();
        p.height = ViewGroup.LayoutParams.MATCH_PARENT;
        return b;
    }

    private IconButton media(int icon, String name, final int usage, boolean hold) {
        IconButton b = new IconButton(host, icon, null, name, Ui.PINK);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.dp(host, 56), 1f);
        p.leftMargin = p.rightMargin = Ui.dp(host, 2);
        b.setLayoutParams(p);
        if (hold) {
            b.setHold(new IconButton.Hold() {
                @Override public void held(boolean down) { send(CtlMsg.media(usage, down)); }
            });
        } else {
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    send(CtlMsg.media(usage, true));
                    send(CtlMsg.media(usage, false));
                }
            });
        }
        return b;
    }

    /** Three rows of three: the arrows around OK, the corners empty. */
    private View arrowPad(int tall) {
        LinearLayout pad = new LinearLayout(host);
        pad.setOrientation(LinearLayout.VERTICAL);
        pad.setGravity(Gravity.CENTER);
        int[][] icons = {{-2, MsIcon.UP, -2}, {MsIcon.LEFT, -1, MsIcon.RIGHT}, {-2, MsIcon.DOWN, -2}};
        int[][] usages = {{0, CtlMsg.ARROW_UP, 0}, {CtlMsg.ARROW_LEFT, CtlMsg.ENTER, CtlMsg.ARROW_RIGHT}, {0, CtlMsg.ARROW_DOWN, 0}};
        String[][] names = {{"", "Up", ""}, {"Left", "OK", "Right"}, {"", "Down", ""}};
        int gap = Ui.dp(host, 3);
        int wide = host.getResources().getDisplayMetrics().widthPixels - Ui.dp(host, 32);   // the page padding
        int side = Math.min(Ui.dp(host, 96), Math.min(tall, wide) / 3 - 2 * gap);
        for (int r = 0; r < 3; r++) {
            LinearLayout row = Ui.row(host);
            row.setGravity(Gravity.CENTER);
            for (int c = 0; c < 3; c++) {
                final int usage = usages[r][c];
                View v;
                if (usage == 0) {
                    v = new View(host);
                } else {
                    IconButton b = new IconButton(host, icons[r][c], icons[r][c] < 0 ? "OK" : null, names[r][c], Ui.CYAN);
                    b.setHold(new IconButton.Hold() {
                        @Override public void held(boolean down) { send(CtlMsg.key(usage, down)); }
                    });
                    v = b;
                }
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(side, side);
                p.setMargins(gap, gap, gap, gap);
                row.addView(v, p);
            }
            pad.addView(row, Ui.matchWrap(host, 0));
        }
        return pad;
    }

    private View speed(String label, final String key, int now) {
        LinearLayout row = Ui.row(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(host, 6), 0, Ui.dp(host, 6));
        row.addView(Ui.label(host, label, 14, Ui.TEXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView value = Ui.label(host, String.valueOf(now), 18, Ui.CYAN);
        value.setGravity(Gravity.CENTER);
        value.setMinWidth(Ui.dp(host, 40));
        for (final int step : new int[] {-1, 1}) {
            GlowButton b = Ui.button(host, step < 0 ? "-" : "+", GlowButton.QUIET, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    int to = Pointer.speed((K_TRACK.equals(key) ? trackSpeed : gyroSpeed) + step);
                    if (K_TRACK.equals(key)) trackSpeed = to; else gyroSpeed = to;
                    sp.edit().putInt(key, to).apply();
                    Anim.swap(value, String.valueOf(to));
                }
            });
            b.setContentDescription(label + (step < 0 ? " slower" : " faster"));
            b.setPadding(0, 0, 0, 0);
            if (step > 0) row.addView(value);
            row.addView(b, new LinearLayout.LayoutParams(Ui.dp(host, 52), Ui.dp(host, 48)));
        }
        return row;
    }

    private void showArrows(boolean on) {
        Anim.visible(trackpad, !on);
        Anim.visible(arrows, on);
    }

    // ------------------------------------------------------------------ movement

    private void send(byte[] m) {
        if (client != null && connected) client.send(m);
    }

    private void moved(float dx, float dy, long dt) {
        if (client == null || !connected) return;
        double k = Pointer.gain(trackSpeed, Math.hypot(dx, dy) / dt);
        int[] n = moveRest.add(dx * k, dy * k);
        if (n[0] != 0 || n[1] != 0) client.move(n[0], n[1]);
    }

    /** The content follows the fingers: down is wheel up, right is wheel left. */
    private void scrolled(float dx, float dy) {
        if (client == null || !connected) return;
        int[] n = scrollRest.add(dy * Pointer.SCROLL_PER_DP, -dx * Pointer.SCROLL_PER_DP);
        if (n[0] != 0 || n[1] != 0) client.scroll(n[0], n[1]);
    }

    // ------------------------------------------------------------------ gyro

    private int sensor() {
        SensorManager m = (SensorManager) host.getSystemService(Context.SENSOR_SERVICE);
        if (m == null) return 0;
        if (m.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null) return Sensor.TYPE_GAME_ROTATION_VECTOR;
        return m.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null ? Sensor.TYPE_GYROSCOPE : 0;
    }

    private void gyro(boolean on) {
        if (on == gyroOn || (on && (!connected || sensorType == 0))) return;
        SensorManager m = (SensorManager) host.getSystemService(Context.SENSOR_SERVICE);
        if (m == null) return;
        gyroOn = on;
        lastMatrix = null;
        lastSensorNs = 0;
        lastRotation = -1;
        gyroRest.clear();
        if (on) m.registerListener(this, m.getDefaultSensor(sensorType), 10_000);
        else m.unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (!gyroOn || client == null || !connected) return;
        double seconds = lastSensorNs == 0 ? 0 : (e.timestamp - lastSensorNs) / 1e9;
        lastSensorNs = e.timestamp;
        // 1.17 asked with every sample, so turning the device while the button is held counts at once
        Display screen = column.getDisplay();
        int rotation = screen == null ? ScreenAxes.R0 : screen.getRotation();
        if (rotation != lastRotation) {
            // the first sample of a new way up is only remembered: the pointer must not jump
            lastRotation = rotation;
            lastMatrix = null;
            gyroRest.clear();
            seconds = 0;
        }
        double[] turned;
        if (sensorType == Sensor.TYPE_GYROSCOPE) {
            // held flat like a remote: yaw about the screen's normal, pitch about the picture's side axis
            float[] v = ScreenAxes.rates(e.values, rotation);
            turned = new double[] {v[2] * seconds, v[0] * seconds};
        } else {
            float[] device = new float[9];
            SensorManager.getRotationMatrixFromVector(device, e.values);
            float[] now = ScreenAxes.matrix(device, rotation);
            float[] was = lastMatrix;
            lastMatrix = now;
            if (was == null) return;
            turned = Pointer.turned(was, now);
        }
        double[] d = Pointer.gyro(turned[0], turned[1], seconds, gyroSpeed);
        int[] n = gyroRest.add(d[0], d[1]);
        if (n[0] != 0 || n[1] != 0) client.move(n[0], n[1]);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    // ------------------------------------------------------------------ keyboard

    /** 1.17 does what AutoKeyboard says. */
    private void act(int what) {
        if (what == AutoKeyboard.OPEN) {
            startTyping(auto.kind());
        } else if (what == AutoKeyboard.CLOSE) {
            stopTyping();
        } else if (what == AutoKeyboard.RELAYOUT && typing) {
            typingSince = SystemClock.uptimeMillis();
            keys.open(auto.kind());
        }
    }

    private void showAutoNote() {
        String words = connected && auto.enabled && !tvTellsFocus ? "THIS TV CANNOT SAY WHEN A TEXT FIELD OPENS. IT NEEDS VISOR 2.67 WITH ITS OVERLAY SERVICE ON." : "";
        Anim.swap(autoNote, words);
        Anim.visible(autoNote, !words.isEmpty());
    }

    private void startTyping(int kind) {
        if (!connected || !keyboardWorks || typing) return;
        typing = true;
        seenKeyboard = false;
        typingSince = SystemClock.uptimeMillis();
        send(CtlMsg.keyboard(true));
        Anim.swap(keyboardButton, "CLOSE KEYBOARD");
        keys.open(kind);
        // the phone may never show one: then the TV's keyboard is unplugged again
        keys.postDelayed(keyboardCheck, KEYBOARD_WAIT_MS);
    }

    private final Runnable keyboardCheck = new Runnable() {
        @Override public void run() {
            if (typing && !seenKeyboard && !realKeyboard()) {
                auto.closed();
                stopTyping();
            }
        }
    };

    private boolean realKeyboard() {
        Configuration c = host.getResources().getConfiguration();
        return c.keyboard != Configuration.KEYBOARD_NOKEYS && c.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO;
    }

    private void stopTyping() {
        if (!typing) return;
        send(CtlMsg.keyboard(false));
        typing = false;
        keys.removeCallbacks(keyboardCheck);
        keys.close();
        Anim.swap(keyboardButton, "KEYBOARD");
    }

    private boolean keyboardShowing() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsets in = column.getRootWindowInsets();
            return in != null && in.isVisible(WindowInsets.Type.ime());
        }
        View root = column.getRootView();
        Rect r = new Rect();
        root.getWindowVisibleDisplayFrame(r);
        return root.getHeight() - r.bottom > Ui.dp(host, 150);
    }

    /** The keyboard can be closed by Back, a swipe or its own button: the layout changes, and the TV is told. */
    private void watchKeyboard() {
        if (!typing) return;
        if (keyboardShowing()) seenKeyboard = true;
        else if (seenKeyboard && SystemClock.uptimeMillis() - typingSince > 300) {
            auto.closedByHand();
            stopTyping();
        }
    }

    // ------------------------------------------------------------------ the connection

    @Override
    void onResume() {
        if (shown) return;
        shown = true;
        column.getViewTreeObserver().addOnGlobalLayoutListener(layoutWatch);
        lock(true);
        connect();
    }

    @Override
    void onPause() {
        if (!shown) return;
        shown = false;
        column.getViewTreeObserver().removeOnGlobalLayoutListener(layoutWatch);
        disconnect();
        lock(false);
    }

    @SuppressWarnings("deprecation")   // the high performance mode is the one before Android 14
    private void lock(boolean on) {
        try {
            if (!on) {
                if (wifi != null && wifi.isHeld()) wifi.release();
                wifi = null;
                return;
            }
            WifiManager m = (WifiManager) host.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (m == null) return;
            wifi = m.createWifiLock(Build.VERSION.SDK_INT >= 34 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "visorlink-control");
            wifi.setReferenceCounted(false);
            wifi.acquire();
        } catch (RuntimeException e) {
            wifi = null;   // it works without, only less smoothly
        }
    }

    private void disconnect() {
        gyro(false);
        stopTyping();
        auto.reset();
        turn++;
        connected = false;
        if (client != null) client.close();
        client = null;
        enable(false);
    }

    private void enable(boolean on) {
        controls.animate().cancel();
        long d = Anim.dur(host, 200);
        float a = on ? 1f : 0.4f;
        if (d > 0) controls.animate().alpha(a).setDuration(d).start(); else controls.setAlpha(a);
        enable(controls, on);
    }

    private void enable(ViewGroup g, boolean on) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v instanceof GlowButton) {
                boolean speed = v.getParent() instanceof LinearLayout && ((View) v.getParent().getParent()) instanceof CutCard;
                if (!speed) {
                    v.setEnabled(on && !(v == keyboardButton && !keyboardWorks));
                    v.setAlpha(1f);   // the whole block dims as one
                }
            } else if (v instanceof IconButton || v instanceof TrackpadView) {
                v.setEnabled(on);
            }
            if (v instanceof ViewGroup) enable((ViewGroup) v, on);
        }
    }

    private void show(String title, String words, int color, boolean again) {
        Anim.swap(state, title);
        state.setTextColor(color);
        Anim.swap(help, words);
        Anim.visible(help, !words.isEmpty());
        Anim.visible(retry, again);
    }

    private void say(String words) {
        Anim.swap(note, words);
        Anim.visible(note, !words.isEmpty());
    }

    private void connect() {
        disconnect();
        final String token = Prefs.token(sp);
        if (token == null) {
            show("NO TV PAIRED", "PAIR WITH YOUR TV FIRST, FROM THE HOME SCREEN.", Ui.BAD, false);
            return;
        }
        final int mine = ++turn;
        show("CONNECTING", "", Ui.TEXT, false);
        final Context app = host.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override public void run() { ask(app, token, mine); }
        }, "visorlink-control-ask");
        t.setDaemon(true);
        t.start();
    }

    /** On its own thread: finds the TV, asks until it answers. */
    private void ask(Context app, final String token, final int mine) {
        final AddressCache.Addr[] at = {Sender.address(sp)};
        CtlAsk.Waiter waiter = new CtlAsk.Waiter() {
            @Override public boolean second() {
                SystemClock.sleep(1000);
                return mine == turn;
            }

            @Override public void asking() {
                host.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (mine != turn) return;
                        CtlAsk.Answer a = CtlAsk.read(202, "");
                        show(a.title, a.help, Ui.CYAN, false);
                    }
                });
            }
        };
        CtlAsk.Ask ask = new CtlAsk.Ask() {
            @Override public Http.Reply post() {
                if (mine != turn || at[0] == null) return new Http.Reply(-1, "");
                return Http.call("POST", Address.url(at[0].ip, at[0].port, CtlAsk.PATH), token, CtlAsk.BODY, Http.TIMEOUT_MS);
            }
        };
        CtlAsk.Answer a = CtlAsk.run(ask, waiter);
        if (a.what == CtlAsk.NOT_FOUND && mine == turn) {
            AddressCache.Addr found = new TvResolver(app).refresh(token, 4000);
            if (found != null) {
                Prefs.saveAddress(sp, found.ip, found.port);
                at[0] = found;
                a = CtlAsk.run(ask, waiter);
            }
        }
        final CtlAsk.Answer answer = a;
        final String ip = at[0] == null ? null : at[0].ip;
        host.runOnUiThread(new Runnable() {
            @Override public void run() {
                if (mine == turn) answered(answer, ip, token, mine);
            }
        });
    }

    private void answered(CtlAsk.Answer a, String ip, String token, final int mine) {
        if (a.what != CtlAsk.OK) {
            if (a.what == CtlAsk.UNPAIRED) Prefs.clearTokenIf(sp, token);
            show(a.title, a.help, Ui.BAD, a.what != CtlAsk.UNPAIRED);
            return;
        }
        tvTellsFocus = a.focus;
        mouseWorks = a.mouse;
        keyboardWorks = a.keyboard;
        keys.canPaste = a.text;
        try {
            client = new CtlClient(ip, a.port, token, a.session, a.salt, new CtlClient.Listener() {
                @Override public void ready() {
                    host.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (mine != turn) return;
                            connected = true;
                            enable(true);
                            show("CONNECTED", "", Ui.GOOD, false);
                            say(!mouseWorks ? "THE POINTER DOES NOT WORK ON THIS TV. USE THE ARROWS."
                                    : !keyboardWorks ? "THE KEYBOARD DOES NOT WORK ON THIS TV." : "");
                            if (!mouseWorks) showArrows(true);
                            showAutoNote();
                            act(auto.apply(typing));
                        }
                    });
                }

                @Override public void focus(final boolean on, final int kind) {
                    host.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (mine == turn) act(auto.focus(on, kind, typing));
                        }
                    });
                }

                @Override public void ended(final int reason) {
                    host.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (mine != turn) return;
                            disconnect();
                            String[] w = CtlClient.words(reason);
                            show(w[0], w[1], Ui.BAD, true);
                        }
                    });
                }
            });
            client.start();
        } catch (GeneralSecurityException e) {
            show("THIS PHONE CANNOT ENCRYPT THE CONNECTION", "TRY AGAIN.", Ui.BAD, true);
        }
    }
}
