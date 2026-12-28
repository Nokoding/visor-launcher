package com.nokoding.deck;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.27 ADB LAB, the Android half. Runs inside the overlay service (PsService) and watches the Wireless debugging
 * screens for two experiments, both started from Setup, SYSTEM, ADB LAB:
 *
 * AUTO READ: while on, every 700 ms it reads the text nodes of the Settings windows only (never another app), parses
 * them with AdbDialogParse and logs exactly what it saw and what it could not read. When it has a port and a code it
 * hands them to the AdbBridge. With the stub bridge that ends in NEEDS ADB CLIENT and nothing is faked.
 *
 * OVERLAY KEYPAD: a number pad (AdbKeypadView) in an accessibility overlay window over Settings. The D-pad types the
 * code while the dialog stays open. It shows itself when the pairing dialog is recognised, and MENU shows or hides it
 * by hand (the way in if AUTO READ cannot read the dialog). The log says whether Android lists the overlay window
 * above the Settings window.
 *
 * Everything stops by itself after three minutes. The log is memory only. Nothing here was run on a TV. The pure parts
 * (parser, keypad state, state classifier, bridge checks) are unit tested, this class is not.
 */
final class AdbLabRunner {
    private AdbLabRunner() {}

    static final AdbLabLog log = new AdbLabLog();
    static final AdbKeypad keypad = new AdbKeypad();
    static final AdbDialogParse.Merge seen = new AdbDialogParse.Merge();
    static final long WATCH_MS = 3 * 60 * 1000L, POLL_MS = 700, CHECK_EVERY = 4;

    private static final Handler h = new Handler(Looper.getMainLooper());

    static boolean autoRead, keypadMode;
    static String pairResult = "NOT TRIED", keypadResult = "NOTHING TYPED YET", overlayCheck = "NOT CHECKED", lastOpened = "NOT TRIED";
    /** 2.30: the state of the last pair and connect calls (AdbPairTail.NONE, RUNNING, OK, FAILED), read by START PAIRING and the screens. */
    static volatile int pairState = AdbPairTail.NONE, connectState = AdbPairTail.NONE;
    static volatile String connectResult = "NOT TRIED", shellResult = "NOT TRIED", shellCmd = "";

    private static long until;
    private static boolean settingsSeen, sawPairing;
    private static int blankWindows, maxTexts, polls;
    private static String lastPairKey = "", shownFor = "";
    private static int origFlags = Integer.MIN_VALUE;
    private static final AdbMenuKey menuKey = new AdbMenuKey();
    /** 2.28: where the keypad sits. The user's choice (Menu, channel keys) wins over the automatic pick. */
    private static int corner = AdbKeypadLook.DEFAULT_CORNER;
    private static boolean cornerByUser;
    /** 2.28: screen rects of the texts the keypad should keep clear (the port, the code and their labels), from the last read. */
    private static final ArrayList<int[]> avoid = new ArrayList<>();
    private static WindowManager.LayoutParams padLp;
    private static WindowManager wm;
    private static AdbKeypadView view;
    private static java.lang.ref.WeakReference<Context> appRef = new java.lang.ref.WeakReference<>(null);

    private static Context app() { return appRef.get(); }

    static long now() { return SystemClock.uptimeMillis(); }

    /** 2.30: remembers the app context and plugs the real adb client in when this build has one. Safe to call often. */
    static void ensureBridge(Context c) {
        if (c == null) return;
        appRef = new java.lang.ref.WeakReference<>(c.getApplicationContext());
        AdbBridgeLoader.ensure(c);
    }

    /** 2.30: forgets the last pair and connect answers, so START PAIRING reads only what happens after it. */
    static void resetClientSteps() {
        pairState = AdbPairTail.NONE;
        connectState = AdbPairTail.NONE;
    }

    static void note(String line) { log.add(now(), line); }

    static boolean watching() { return (autoRead || keypadMode) && now() < until; }

    static boolean keypadShowing() { return view != null && keypad.visible; }

    /** 2.28: AUTO READ has recognised the pairing dialog since it was armed. START PAIRING waits for this. */
    static boolean pairingSeen() { return sawPairing; }

    /** The state of AUTO READ in words, for the Setup row. */
    static String stateText() {
        return AdbLabState.text(AdbLabState.classify(watching(), settingsSeen, blankWindows, maxTexts, sawPairing, seen.canPair()));
    }

    // ------------------------------------------------------------------ switching on and off

    /** Starts watching for three minutes. Returns false (and logs why) when the overlay service is not running. */
    static boolean arm(Context c, boolean auto, boolean pad) {
        appRef = new java.lang.ref.WeakReference<>(c.getApplicationContext());
        PsService s = PsService.live;
        if (s == null) {
            note("CANNOT START: THE OVERLAY SERVICE IS NOT RUNNING. THE LAB READS AND DRAWS THROUGH IT. PRESS SETUP MYSELF OR USE THE ENABLE COMMANDS.");
            autoRead = false;
            keypadMode = false;
            return false;
        }
        boolean fresh = !watching();
        autoRead = auto || (fresh ? false : autoRead);
        keypadMode = pad || (fresh ? false : keypadMode);
        until = now() + WATCH_MS;
        if (fresh) {
            settingsSeen = false;
            sawPairing = false;
            blankWindows = 0;
            maxTexts = 0;
            polls = 0;
            lastPairKey = "";
            shownFor = "";
            avoid.clear();
            cornerByUser = false;
            seen.pairPort = -1;
            seen.connectPort = -1;
            seen.code = "";
            seen.host = "";
        }
        note("WATCHING FOR 3 MINUTES. AUTO READ " + (autoRead ? "ON" : "OFF") + ", KEYPAD " + (keypadMode ? "ON" : "OFF") + ".");
        widen(s);
        h.removeCallbacks(poll);
        h.post(poll);
        return true;
    }

    /** Stops what arm started. keepLog leaves the log alone. */
    static void disarm(String why) {
        boolean was = autoRead || keypadMode;
        autoRead = false;
        keypadMode = false;
        h.removeCallbacks(poll);
        hideKeypad(null);
        menuKey.reset();
        restore();
        if (was && why != null) note("STOPPED: " + why);
    }

    /** Called by PsService when it shuts down. */
    static void stop() {
        try { disarm("THE OVERLAY SERVICE STOPPED"); } catch (Throwable ignored) {}
    }

    /** Asks Android for the window list and for text of views it marks not important, only while the lab runs. */
    private static void widen(PsService s) {
        try {
            AccessibilityServiceInfo i = s.getServiceInfo();
            if (i == null) { note("NO SERVICE INFO: CANNOT WIDEN WHAT THE SERVICE MAY READ"); return; }
            if (origFlags == Integer.MIN_VALUE) origFlags = i.flags;
            int want = origFlags | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            if (i.flags != want) { i.flags = want; s.setServiceInfo(i); note("SERVICE FLAGS WIDENED: WINDOW LIST AND NOT IMPORTANT VIEWS"); }
        } catch (Throwable t) {
            note("COULD NOT WIDEN THE SERVICE FLAGS: " + t.getClass().getSimpleName());
        }
    }

    private static void restore() {
        if (origFlags == Integer.MIN_VALUE) return;
        try {
            PsService s = PsService.live;
            if (s != null) {
                AccessibilityServiceInfo i = s.getServiceInfo();
                if (i != null && i.flags != origFlags) { i.flags = origFlags; s.setServiceInfo(i); }
            }
        } catch (Throwable ignored) {}
        origFlags = Integer.MIN_VALUE;
    }

    // ------------------------------------------------------------------ the poll

    private static final Runnable poll = new Runnable() {
        @Override public void run() {
            try {
                if (!(autoRead || keypadMode)) return;
                if (now() >= until) { disarm("THREE MINUTES ARE UP"); return; }
                pollOnce();
            } catch (Throwable t) {
                note("POLL ERROR: " + t.getClass().getSimpleName());
            }
            if (autoRead || keypadMode) h.postDelayed(this, POLL_MS);
        }
    };

    private static void pollOnce() {
        PsService s = PsService.live;
        if (s == null) { disarm("THE OVERLAY SERVICE IS GONE"); return; }
        polls++;
        if (keypad.visible && keypad.expired(now())) hideKeypad("IDLE FOR 3 MINUTES");
        List<AccessibilityWindowInfo> ws = null;
        try { ws = s.getWindows(); } catch (Throwable ignored) {}
        ArrayList<AccessibilityNodeInfo> roots = new ArrayList<>();
        int overlays = -1, overlayLayer = -1, settingsLayer = -1;
        if (ws != null && !ws.isEmpty()) {
            for (AccessibilityWindowInfo w : ws) {
                if (w == null) continue;
                int type = w.getType();
                if (type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) {
                    overlays = Math.max(0, overlays) + 1;
                    overlayLayer = Math.max(overlayLayer, w.getLayer());
                    continue;
                }
                if (type != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null) { blankWindows++; note("AN APP WINDOW GAVE NO TEXT TREE (LAYER " + w.getLayer() + ")"); continue; }
                roots.add(r);
                if (r.getPackageName() != null && AdbIntents.isSettingsPackage(r.getPackageName().toString())) settingsLayer = Math.max(settingsLayer, w.getLayer());
            }
        } else {
            AccessibilityNodeInfo r = null;
            try { r = s.getRootInActiveWindow(); } catch (Throwable ignored) {}
            if (r != null) roots.add(r);
            else { blankWindows++; note("NO WINDOW LIST AND NO ACTIVE WINDOW TREE"); }
        }
        for (AccessibilityNodeInfo r : roots) readWindow(r);
        if (keypad.visible && polls % CHECK_EVERY == 0) checkOverlay(overlays, overlayLayer, settingsLayer);
        if (autoRead && seen.canPair()) {
            String key = seen.pairPort + ":" + seen.code;
            if (!key.equals(lastPairKey)) {
                lastPairKey = key;
                toast("Visor read the pairing port and code");
                runPair(seen.host, seen.pairPort, seen.code);
            }
        }
    }

    private static void readWindow(AccessibilityNodeInfo root) {
        CharSequence pc = root.getPackageName();
        String pkg = pc == null ? "" : pc.toString();
        Context ac = app();
        if (ac != null && pkg.equals(ac.getPackageName())) return;
        if (!AdbIntents.isSettingsPackage(pkg)) { note("SKIPPED WINDOW OF " + pkg + " (ONLY SETTINGS IS READ)"); return; }
        settingsSeen = true;
        ArrayList<String> texts = new ArrayList<>();
        ArrayList<int[]> rects = new ArrayList<>();
        collect(root, texts, rects);
        maxTexts = Math.max(maxTexts, texts.size());
        if (!rects.isEmpty()) { avoid.clear(); avoid.addAll(rects); if (view != null && !cornerByUser) placeKeypad(false); }
        if (texts.isEmpty()) { note("SETTINGS WINDOW " + pkg + ": TREE FOUND, NO TEXT IN IT"); return; }
        StringBuilder b = new StringBuilder("SAW " + texts.size() + " TEXTS IN " + pkg + ": ");
        for (int i = 0; i < texts.size() && i < 12; i++) {
            String t = texts.get(i).replace('\n', ' ');
            if (i > 0) b.append(" | ");
            b.append(t.length() > 28 ? t.substring(0, 28) + "..." : t);
        }
        note(b.toString());
        AdbDialogParse.Result r = AdbDialogParse.parse(texts);
        if (r.kind != AdbDialogParse.KIND_NONE) note("READ " + r.line());
        for (String n : r.notes) note("NOTE: " + n);
        if (r.kind == AdbDialogParse.KIND_PAIRING) {
            sawPairing = true;
            maybeShowKeypad(r);
        }
        seen.add(r);
    }

    /** Every text and content description under a node, in tree order. Bounded, so a deep tree cannot hang the service. */
    private static void collect(AccessibilityNodeInfo root, List<String> out, List<int[]> rects) {
        ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
        ArrayList<Integer> depth = new ArrayList<>();
        stack.add(root);
        depth.add(0);
        int seenNodes = 0;
        // a stack pops last first, so children are pushed in reverse to read in tree order
        while (!stack.isEmpty() && seenNodes < 700) {
            AccessibilityNodeInfo n = stack.remove(stack.size() - 1);
            int d = depth.remove(depth.size() - 1);
            seenNodes++;
            CharSequence t = n.getText();
            if (t == null || t.length() == 0) t = n.getContentDescription();
            if (t != null && t.length() > 0) {
                out.add(t.toString());
                // 2.28: where the port and the code are on screen, so the keypad can sit away from them
                if (AdbKeypadLook.wanted(t.toString())) {
                    android.graphics.Rect b = new android.graphics.Rect();
                    n.getBoundsInScreen(b);
                    if (!b.isEmpty()) rects.add(new int[]{b.left, b.top, b.right, b.bottom});
                }
            }
            if (d >= 30) continue;
            for (int i = n.getChildCount() - 1; i >= 0; i--) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) { stack.add(c); depth.add(d + 1); }
            }
        }
    }

    // ------------------------------------------------------------------ the keypad

    private static void maybeShowKeypad(AdbDialogParse.Result r) {
        if (!keypadMode || keypad.visible) return;
        String key = r.pairPort + ":" + r.code;
        if (key.equals(shownFor)) return;
        shownFor = key;
        showKeypad("THE PAIRING DIALOG WAS RECOGNISED", r.pairPort > 0 ? String.valueOf(r.pairPort) : null, r.code.isEmpty() ? null : r.code);
    }

    static void showKeypad(String why, String presetPort, String presetCode) {
        PsService s = PsService.live;
        if (s == null) { note("KEYPAD: THE OVERLAY SERVICE IS NOT RUNNING"); return; }
        try {
            if (view != null) hideKeypad(null);
            s.initMetrics();
            Ui.loadFonts(s.getAssets());
            SharedPreferences p = s.getSharedPreferences("deck", Context.MODE_PRIVATE);
            HomeActivity.themeFromPrefs(p);
            wm = (WindowManager) s.getSystemService(Context.WINDOW_SERVICE);
            keypad.show(now(), presetPort, presetCode);
            AdbKeypadView v = new AdbKeypadView(s, keypad);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(AdbKeypadView.widthPx(), AdbKeypadView.heightPx(),
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            padLp = lp;
            applyCorner(lp, s, !cornerByUser);
            lp.setTitle("Visor ADB lab keypad");
            wm.addView(v, lp);
            view = v;
            note("KEYPAD SHOWN IN THE " + AdbKeypadLook.name(corner) + " CORNER (" + why + "). PRESET PORT " + (presetPort == null ? "NONE" : presetPort) + ", CODE " + (presetCode == null ? "NONE" : "READ") + ".");
            h.postDelayed(() -> { try { checkShown(); } catch (Throwable ignored) {} }, 800);
        } catch (Throwable t) {
            keypad.hide();
            view = null;
            note("KEYPAD COULD NOT BE ADDED: " + t.getClass().getSimpleName() + ". THE OVERLAY WINDOW IS REFUSED HERE.");
            overlayCheck = "NO: ANDROID REFUSED THE WINDOW";
        }
    }

    /** The first check after the window was added: does the view think it is on screen. */
    private static void checkShown() {
        AdbKeypadView v = view;
        if (v == null) return;
        note("KEYPAD VIEW: SHOWN " + v.isShown() + ", ATTACHED " + v.isAttachedToWindow() + ", WINDOW VISIBILITY " + v.getWindowVisibility() + ", SIZE " + v.getWidth() + "X" + v.getHeight());
        overlayCheck = v.isShown() ? "VIEW SAYS SHOWN. WINDOW ORDER NOT CHECKED YET" : "NO: THE VIEW IS NOT SHOWN";
    }

    /** Is an accessibility overlay window listed above the Settings window. The window list gives no package for a window, so this says "an" overlay. */
    private static void checkOverlay(int overlays, int overlayLayer, int settingsLayer) {
        if (overlays < 0) {
            overlayCheck = "NO: ANDROID LISTS NO ACCESSIBILITY OVERLAY WINDOW (OR NO WINDOW LIST)";
        } else if (settingsLayer < 0) {
            overlayCheck = "OVERLAY LISTED (LAYER " + overlayLayer + "). NO SETTINGS WINDOW TO COMPARE";
        } else {
            overlayCheck = overlayLayer > settingsLayer ? "YES: OVERLAY LISTED ABOVE SETTINGS (LAYER " + overlayLayer + " OVER " + settingsLayer + ")"
                    : "NO: OVERLAY LISTED BELOW SETTINGS (LAYER " + overlayLayer + " UNDER " + settingsLayer + ")";
        }
        note("OVERLAY CHECK: " + overlayCheck);
    }

    /** Screen size in real pixels. */
    private static int[] screen(Context c) {
        android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    /** Sets the window position for the current corner. With auto true the corner is first picked away from the port and code texts. */
    private static void applyCorner(WindowManager.LayoutParams lp, Context c, boolean auto) {
        int[] sc = screen(c);
        int w = AdbKeypadView.widthPx(), h = AdbKeypadView.heightPx(), m = Math.round(Ui.px(AdbKeypadLook.MARGIN));
        if (auto) corner = AdbKeypadLook.best(sc[0], sc[1], w, h, m, avoid, corner);
        int[] xy = AdbKeypadLook.place(corner, sc[0], sc[1], w, h, m);
        lp.x = xy[0];
        lp.y = xy[1];
    }

    /** Moves the shown keypad to the current or the best corner. */
    private static void placeKeypad(boolean userMove) {
        AdbKeypadView v = view;
        PsService s = PsService.live;
        if (v == null || wm == null || padLp == null || s == null) return;
        int before = corner;
        try {
            applyCorner(padLp, s, !userMove);
            if (corner != before || userMove) {
                wm.updateViewLayout(v, padLp);
                note("KEYPAD MOVED TO THE " + AdbKeypadLook.name(corner) + " CORNER" + (userMove ? " (BY YOU)" : " (AWAY FROM THE PORT AND CODE)"));
            }
        } catch (Throwable t) {
            note("KEYPAD COULD NOT BE MOVED: " + t.getClass().getSimpleName());
        }
    }

    /** The user moves the keypad to the next or the previous corner. The choice then stays for this session of the lab. */
    private static void moveKeypad(boolean forward) {
        if (view == null) return;
        corner = forward ? AdbKeypadLook.next(corner) : AdbKeypadLook.previous(corner);
        cornerByUser = true;
        placeKeypad(true);
    }

    /** The corner now, for the screen. */
    static String cornerName() { return AdbKeypadLook.name(corner); }

    static void hideKeypad(String why) {
        AdbKeypadView v = view;
        view = null;
        keypad.hide();
        if (v != null && wm != null) {
            try { wm.removeViewImmediate(v); } catch (Throwable ignored) {}
            if (why != null) note("KEYPAD CLOSED (" + why + ")");
        }
    }

    /** The key filter calls this for every key. True means the keypad took it. */
    static boolean key(KeyEvent e) {
        if (keypad.idle() && !keypadMode && !menuKey.holding()) return false;
        try {
            int code = e.getKeyCode();
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            if (e.getAction() != KeyEvent.ACTION_DOWN && e.getAction() != KeyEvent.ACTION_UP) return false;
            int a = keypad.onKey(code, down, e.getRepeatCount(), now());
            if (a == AdbKeypad.PASS) {
                if (code != KeyEvent.KEYCODE_MENU) return false;
                return menuKey(down, e.getRepeatCount());
            }
            if (a == AdbKeypad.CANCEL) h.post(() -> hideKeypad("BACK"));
            else if (a == AdbKeypad.SUBMIT) h.post(AdbLabRunner::submit);
            else if (a == AdbKeypad.CORNER_NEXT) h.post(() -> moveKeypad(true));
            else if (a == AdbKeypad.CORNER_PREV) h.post(() -> moveKeypad(false));
            else {
                AdbKeypadView v = view;
                if (v != null) h.post(v::invalidate);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 2.28 Menu: hidden pad, shows it. Shown pad: a short press moves it to the next corner, a long press hides it.
     * Only while the lab watches or the pad is up, so Menu is Menu everywhere else. The up of a taken down is taken too.
     */
    private static boolean menuKey(boolean down, int repeat) {
        if (down) {
            if (repeat == 0 && !watching() && !keypadShowing()) return false;
            int act = menuKey.down(repeat, keypadShowing());
            if (!menuKey.holding()) return false;
            if (act == AdbMenuKey.SHOW) h.post(AdbLabRunner::toggleKeypad);
            else if (act == AdbMenuKey.HIDE) h.post(() -> hideKeypad("MENU HELD"));
            return true;
        }
        boolean taken = menuKey.holding();
        int act = menuKey.up();
        if (act == AdbMenuKey.CYCLE) h.post(() -> moveKeypad(true));
        return taken;
    }

    private static void toggleKeypad() {
        if (view != null) return;
        String p = seen.pairPort > 0 ? String.valueOf(seen.pairPort) : null;
        showKeypad("MENU WAS PRESSED", p, seen.code.isEmpty() ? null : seen.code);
    }

    private static void submit() {
        String port = keypad.port.toString(), code = keypad.code.toString();
        keypadResult = "TYPED PORT " + port + ", CODE " + code;
        note("KEYPAD DONE: TYPED PORT " + port + ", CODE OF " + code.length() + " DIGITS");
        hideKeypad(null);
        seen.pairPort = Integer.parseInt(port);
        seen.code = code;
        lastPairKey = port + ":" + code;
        runPair(seen.host, seen.pairPort, code);
    }

    // ------------------------------------------------------------------ the bridge

    /** Where to pair: the address the dialog showed, else the TV's own address, else loopback (unverified). */
    static String hostFor(String fromDialog) {
        if (AdbDialogParse.validHost(fromDialog)) return fromDialog;
        Context ac = app();
        String own = ac == null ? "" : NoteNet.address(ac);
        if (AdbDialogParse.validHost(own)) return own;
        return "127.0.0.1";
    }

    /** Pairs with the last read or typed values, off the main thread. With the stub bridge the answer is NEEDS ADB CLIENT. */
    static void runPair(final String hostIn, final int port, final String code) {
        ensureBridge(app());
        final String host = hostFor(hostIn);
        note("PAIR " + host + ":" + port + " WITH A CODE OF " + code.length() + " DIGITS THROUGH " + AdbBridges.get().name());
        pairState = AdbPairTail.RUNNING;
        pairResult = "PAIRING...";
        Thread t = new Thread(() -> {
            final AdbResult r = AdbBridges.pair(host, port, code);
            h.post(() -> {
                pairResult = r.line();
                pairState = r.isOk() ? AdbPairTail.OK : AdbPairTail.FAILED;
                note("PAIR: " + pairResult);
                toast("Pair: " + pairResult);
                if (r.isOk() && seen.canConnect() && connectState != AdbPairTail.RUNNING) runConnect();
            });
        }, "deck-adblab-pair");
        t.setDaemon(true);
        t.start();
    }

    /** The connect port to use: the one read off the Wireless debugging page, else the one saved from the last connect, else -1. */
    static int connectPortNow() {
        if (AdbDialogParse.validPort(seen.connectPort)) return seen.connectPort;
        String saved = AdbBridges.get().savedConnection();
        int c = saved.lastIndexOf(':');
        if (c > 0) {
            try {
                int p = Integer.parseInt(saved.substring(c + 1));
                if (AdbDialogParse.validPort(p)) return p;
            } catch (NumberFormatException ignored) { /* no saved port */ }
        }
        return -1;
    }

    static void runConnect() {
        ensureBridge(app());
        final String host = hostFor(seen.host);
        final int port = connectPortNow();
        if (!AdbDialogParse.validPort(port)) {
            connectResult = "NO CONNECT PORT YET";
            note("CONNECT: NO CONNECT PORT READ YET. OPEN THE WIRELESS DEBUGGING PAGE WITH AUTO READ ON.");
            return;
        }
        connectState = AdbPairTail.RUNNING;
        connectResult = "CONNECTING...";
        Thread t = new Thread(() -> {
            final AdbResult r = AdbBridges.connect(host, port);
            h.post(() -> {
                connectResult = r.line();
                connectState = r.isOk() ? AdbPairTail.OK : AdbPairTail.FAILED;
                note("CONNECT " + host + ":" + port + ": " + connectResult);
                toast("Connect: " + r.line());
            });
        }, "deck-adblab-connect");
        t.setDaemon(true);
        t.start();
    }

    static void runShell(final String cmd) {
        ensureBridge(app());
        shellCmd = cmd;
        shellResult = "RUNNING...";
        Thread t = new Thread(() -> {
            final AdbResult r = AdbBridges.shell(cmd);
            h.post(() -> { shellResult = r.line(); note("SHELL " + cmd + ": " + r.line()); toast("Shell: " + clip(r.line(), 80)); });
        }, "deck-adblab-shell");
        t.setDaemon(true);
        t.start();
    }

    private static String clip(String s, int n) { return s.length() > n ? s.substring(0, n) + "..." : s; }

    /** The own address of the TV, for the screens. */
    static String ownAddress() {
        Context ac = app();
        return ac == null ? "" : NoteNet.address(ac);
    }

    // ------------------------------------------------------------------ opening the page

    /** Tries the intents in order, logs each, and returns the label of the first that started, or null. */
    static String openWirelessDebugging(Context c) {
        android.content.pm.PackageManager pm = c.getPackageManager();
        for (AdbIntents.Candidate cand : AdbIntents.wirelessDebugging()) {
            Intent i = new Intent(cand.action);
            if (cand.hasComponent()) i.setClassName(cand.pkg, cand.cls);
            for (int k = 0; k + 1 < cand.extras.length; k += 2) i.putExtra(cand.extras[k], cand.extras[k + 1]);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                if (i.resolveActivity(pm) == null) { note("OPEN " + cand.id + ": NO APP ANSWERS IT"); continue; }
                c.startActivity(i);
                note("OPEN " + cand.id + ": STARTED. " + AdbIntents.describe(cand));
                lastOpened = cand.label;
                return cand.label;
            } catch (Throwable t) {
                note("OPEN " + cand.id + ": " + t.getClass().getSimpleName());
            }
        }
        lastOpened = "NOTHING OPENED";
        note("OPEN: NO INTENT WORKED. " + AdbIntents.PATH);
        return null;
    }

    private static void toast(String s) {
        try { Context ac = app(); if (ac != null) Toast.makeText(ac, s, Toast.LENGTH_LONG).show(); } catch (Throwable ignored) {}
    }
}
