package com.nokoding.deck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.AudioManager;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The PS button menu, as a control center (2.8). Before 2.8 it was one list: recent apps, volume, Setup.
 * Now it is a strip of sections (QUICK, APPS, DISPLAY, CONTROLLER, SOUND, SYSTEM) and under it a page of
 * tiles: buttons, toggles that light up, volume and brightness boxes (2.37), meters and status lines. Which tiles show, and in which
 * order, comes from the pure CcModel and CcPrefs (Setup, PS MENU can hide and move them). The grid, the
 * focus movement and the scrolling come from the pure CcLayout.
 *
 * 2.37: the menu opens with the focus on the section strip. The header has four small meters and APPS has two large
 * ones (CcMeters reads them off the UI thread while the menu is up).
 * 2.39: a volume or brightness box takes the arrows only after OK grabbed it, and OK or Back lets go (KnobMath.Grab).
 *
 * The APPS section is the task manager: the apps used recently, with how long ago, the one in front marked,
 * and OK on a row opens that app's actions (KILL BACKGROUND, FORCE STOP, OPEN, APP INFO, GAME PROFILE).
 * Bulk and stopping actions ask a second press first.
 *
 * It only talks to its Host and the AudioManager, so the same view runs inside Deck and in the PS overlay
 * service's window (PsService). Works with a D-pad remote, a gamepad and a pointer. L1 and R1 (or left and
 * right on the strip) change the section.
 *
 * Animation as in 2.3 and 2.4: the title and the tiles type in with the shared TextReveal, the panel grows
 * out of the right edge (FlyoutAnim), mirror for right to left, GLASS style. Text is measured into TypeDraw
 * pieces when it changes, so animation frames do not allocate. Reduce effects: no type in, a short fade.
 */
final class QuickMenu extends View implements TextReveal.Callback {

    interface Host {
        /** Cached icon or null (the host loads it and calls invalidate()). */
        IconCache.Icon quickIcon(String appKey);
        void quickSetup();
        void quickClose();
        /** 2.35: who hears the result of work that runs off the UI thread. */
        void ccListen(Listener l);
        /** 2.35: true when this press needs a second one first (switching a radio off over adb). */
        boolean ccConfirm(String tileId);
        /** The control center's tile settings (never null). */
        CcPrefs ccPrefs();
        /** Recent apps for the APPS section, newest first, already marked (see TaskList.build). */
        List<TaskList.Entry> ccTasks();
        /** A toggle tile's state. */
        boolean ccOn(String tileId);
        /** Status text of a header or button tile (shown at its right), or null. */
        String ccText(String tileId);
        /** False greys the tile out (nothing to switch, feature off). */
        boolean ccEnabled(String tileId);
        /** True when the overlay service runs, so global actions (home, back, screenshot...) can work. */
        boolean ccService();
        /** 2.37: false leaves a tile off the page (DECK HOME when Deck is the home app). */
        boolean ccShows(String tileId);
        /** 2.37: KnobMath.BAR, VERTICAL or KNOB for the volume or brightness box. */
        int ccStyle(String tileId);
        /** 2.37: true when the dial turns counterclockwise as the value goes up. */
        boolean ccKnobCcw();
        /** Runs a tile. Returns a short result for the top right label, or null. */
        String ccAct(String tileId);
        /** The action ids (AA_*) that apply to this app, in order. */
        int[] ccAppActions(TaskList.Entry e);
        /** Runs an app action. Returns a short result for the top right label, or null. */
        String ccAppAct(int action, TaskList.Entry e);
        /** Closes the background apps off the UI thread. Returns a short result now, the real one goes to the Listener. */
        String ccCloseAll();
        /** 2.46: the live cast, or null when no sender is connected. */
        CastState ccCast();
        /** 2.46: an OVERSCAN slider of the cast section, in percent. */
        int ccRange(String tileId);
        /** 2.46: sets it, saves it and changes the picture at once. */
        void ccRange(String tileId, int value);
        /** 2.23: the notes for the NOTIFICATIONS section, newest first. */
        List<NoteModel.Note> ccNotes();
        /** Deletes one note. Returns a short result. */
        String ccNoteDelete(NoteModel.Note n);
        /** Deletes every note. Returns a short result. */
        String ccNoteClear();
        /** 2.47: the Wi Fi list: starts a scan. False when it cannot be shown here and Android's page was opened. */
        boolean ccWifiList();
        /** The networks of the last scan, or null while the first one runs. */
        List<WifiPlan.Net> ccWifiNets();
        /** Acts on a row of the list. Returns a short result, or null. */
        String ccWifiPick(WifiPlan.Net n);
        /** 2.47: two or more Bluetooth devices: a BtPlan kind for each, else null. */
        int[] ccBtIcons();
        /** OK held on the Bluetooth tile. */
        void ccBtHold();
        /** True while the menu is up, so the host listens for devices coming and going. */
        void ccWatch(boolean on);
    }

    interface Listener {
        /** A late result on the main thread. False when the menu is gone, so the host shows it another way. */
        boolean late(String text);
        /** 2.47: something a tile shows was read in the background. */
        default void changed() {}
    }

    // item kinds
    static final int K_BUTTON = 0, K_TOGGLE = 1, K_SLIDER = 2, K_HEADER = 3, K_APP = 4, K_EMPTY = 5, K_NOTE = 6, K_METERS = 7, K_RANGE = 8, K_EXTRA = 9;
    private static final String EXTRA_ID = "x.tile";
    // app action ids
    static final int AA_KILL = 0, AA_FORCE = 1, AA_OPEN = 2, AA_INFO = 3, AA_PROFILE = 4, AA_ADB = 5, AA_PROTECT = 6;
    static final String[] AA_NAME = {"KILL BACKGROUND", "FORCE STOP", "OPEN", "APP INFO", "GAME PROFILE", "SHOW ADB COMMAND", "PROTECT FROM CLOSE ALL"};
    static final String[] AA_HELP = {
            "Force stops the app with ADB connected, or else only asks Android to drop its background processes.",
            "Experimental: opens the app's App Info page and presses Force stop for you. Needs the overlay service.",
            "Opens the app.",
            "Opens Android's App Info page for the app.",
            "Opens the game profile for this app, to lower the picture size while it runs.",
            "Shows the adb line that force stops this app from your phone.",
            "Keeps the app out of CLOSE ALL BACKGROUND, or puts it back in."};
    static final int VIS_ROWS = 7;
    /** 2.37: how many row units a box and the APPS meters take, and how long a value glides. 2.39: the grab ring too. */
    private static final int BOX_UNITS = 3, METER_UNITS = 2;
    private static final long GLIDE_MS = 180;
    /** hit() results at or below this are section tabs: tab index = -(r + TAB_HIT). */
    static final int TAB_HIT = 100;

    private static final long ARM_MS = 4000;

    private static final class Item {
        final int kind;
        WifiPlan.Net net;
        /** 2.47: BtPlan kinds drawn on the Bluetooth tile when two or more devices are connected. */
        int[] icons;
        String id = "";
        int span = 1;
        boolean focusable = true, enabled = true, on;
        String help = "";
        TaskList.Entry app;
        NoteModel.Note note;
        int action = -1;
        final TypeDraw.Piece a = new TypeDraw.Piece(), b = new TypeDraw.Piece();
        int kGen = -1;
        boolean kBanner;
        String kText = "";
        String title = "";
        /** 2.31: where this note row was before others left, for closing up. NaN when it did not move. */
        float fromTop = Float.NaN;
        Item(int kind) { this.kind = kind; }
    }

    private final Host host;
    /** 2.55: the self opening last row of SYSTEM (Spotify), null in a build without it. */
    private PageTile extra;
    private final Path tall = new Path();
    private final RectF extraRow = new RectF();

    // 2.31 CLEAR ANIMATION in the notes list: the rows that were deleted are drawn again while they fade, rise and are typed
    // away, and the rows below close up. The timeline is NoteClear (pure, tested).
    private final NoteClear nclear = new NoteClear();
    private static final int MAX_GHOST = 16;
    private final Item[] gItems = new Item[MAX_GHOST];
    private final float[] gR = new float[MAX_GHOST * 4];
    private int gCount;
    private String[] prevNoteIds = new String[0];
    private float[] prevNoteTops = new float[0];
    private final int[] gVis = new int[2];
    private final AudioManager audio;
    private final ArrayList<Item> items = new ArrayList<>();
    private int[] rowOf = new int[0], colOf = new int[0];
    private int[] spans = new int[0];
    private boolean[] focusable = new boolean[0];
    private int rows, top;
    /** 2.37: where each row starts, in row units. */
    private int[] rowStart = new int[1];
    /** 2.37: the host sets this before an arrow when the key or stick is repeating, so scrolling past a box leaves it alone. */
    boolean held;
    private final KnobMath.Grab grab = new KnobMath.Grab();
    private final KnobMath.Ease volE = new KnobMath.Ease(), brightE = new KnobMath.Ease();
    /** 2.39: how far each box is into its grabbed look, 0 to 1. One each, so a release plays out on the box that was let go. */
    private final KnobMath.Ease volGrabE = new KnobMath.Ease(), brightGrabE = new KnobMath.Ease();
    private final Path ring = new Path();
    private final Paint ringGlow = Ui.stroke(1), ringEdge = Ui.stroke(1), ringFill = Ui.fill();
    private String volShort = "", brightShort = "";
    private int volStyle = KnobMath.KNOB, brightStyle = KnobMath.KNOB;
    private boolean knobCcw, brightKnown;
    private final CcArt art = new CcArt();
    private final CcMeters meters = new CcMeters();
    /** Runs on the UI thread after each reading. */
    private final Runnable sampled = new Runnable() {
        @Override public void run() {
            if (closing || !meters.running()) return;
            art.take(meters, android.os.SystemClock.uptimeMillis(), effects);
            readVolume();
            syncDials();
            invalidate();
        }
    };
    private final Runnable onSample = new Runnable() { @Override public void run() { post(sampled); } };
    /** Index of the focused item, or CcLayout.STRIP for the section strip. */
    int focus;
    private int section;
    private final int[] mem = new int[CcModel.COUNT + 1];
    private int[] tabs = new int[0];
    /** 2.46: how far the cast tab is in, 0 to 1, and whether it is one of the tabs or only fading out. */
    private final KnobMath.Ease castE = new KnobMath.Ease(), dimE = new KnobMath.Ease();
    private boolean castTab, castMira, fresh = true;
    private TaskList.Entry subApp;
    private int[] subActs = new int[0];
    private String armedKey;
    private long armedUntil;
    private List<TaskList.Entry> taskCache = new ArrayList<>();
    boolean effects = true, gamepad;
    int style;
    private int vol, volMax;
    private boolean muted, fixed;
    String volError;
    // 2.3 animation
    private TextReveal reveal;
    private final TextReveal.Params textP = new TextReveal.Params();
    private Panel.Fx fx;
    private boolean rtl, glassy;
    private float slashW;
    private int gen;
    private int[] lens = new int[16];
    private final TypeDraw.Piece titleP = new TypeDraw.Piece(), tagP = new TypeDraw.Piece(), helpP = new TypeDraw.Piece();
    private final Paint cursorP = Ui.fill();
    private float la = 1f;
    // 2.4 flyout open and close
    final FlyoutAnim fa = new FlyoutAnim();
    boolean closing;
    private final Path grown = new Path();
    private float scrimA = 0.55f;

    private final Path shape = new Path(), plate = new Path();
    private final Paint scrim = Ui.fill(), fill = Ui.fill(), edge = Ui.stroke(1), rule = Ui.stroke(1);
    private final Paint hi = Ui.fill(), hiEdge = Ui.stroke(1), bar = Ui.fill(), barOff = Ui.fill(), glass = Ui.fill(), glassEdge = Ui.stroke(1);
    private final Paint lit = Ui.fill(), litEdge = Ui.stroke(1);
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final TextPaint head, label, small, value, tabP;
    private final RectF tmp = new RectF(), tmp2 = new RectF();
    private float px, py, pw, ph;
    static final float ROW = 84, HEAD = 100, STRIP = 58, FOOT = 92, PAD = 24, GAP = 12;

    QuickMenu(Context c, Host host) {
        super(c);
        this.host = host;
        AudioManager a = null;
        try { a = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE); } catch (Throwable ignored) {}
        audio = a;
        head = tp(Ui.HEAD, 26);
        head.setLetterSpacing(Ui.HEAD_SPACING);
        label = tp(Ui.COND_B, 28);
        label.setLetterSpacing(Ui.LABEL_SPACING * 0.5f);
        small = tp(Ui.MONO, 17);
        value = tp(Ui.MONO_B, 21);
        tabP = tp(Ui.HEAD, 15);
        setWillNotDraw(false);
        extra = PageTile.create(c);
        if (extra != null) extra.attach(this);
        rebuild();
        themeChanged();
        host.ccListen(new Listener() {
            @Override public boolean late(String text) { return QuickMenu.this.late(text); }
            @Override public void changed() { heard(); }
        });
    }

    private static TextPaint tp(android.graphics.Typeface tf, float size) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(tf);
        p.setTextSize(Ui.px(size));
        return p;
    }

    @Override public boolean hasOverlappingRendering() { return false; }

    /** 2.4: the overlay window's touch listener reports clicks here (accessibility contract). */
    @Override public boolean performClick() { return super.performClick(); }

    // ---------------------------------------------------------------- building a page

    /** Re-read the tabs, the page, the volume and every state. Call when opening and after Setup changed the tiles. */
    void rebuild() {
        CcPrefs cp = host.ccPrefs();
        ArrayList<Integer> t = new ArrayList<>();
        for (int s = 0; s < CcModel.COUNT; s++) if (!cp.visible(s).isEmpty()) t.add(s);
        if (t.isEmpty()) t.add(CcModel.QUICK);
        // 2.46: a session adds its section, and a menu that opens during one opens on it
        CastState cast = host.ccCast();
        castTab = cast != null;
        if (castTab) {
            t.add(CcModel.CAST);
            castMira = cast.mira;
            if (fresh) section = CcModel.CAST;
        }
        castE.clear();
        castE.set(castTab ? 1f : 0f, android.os.SystemClock.uptimeMillis(), 0, true);
        fresh = false;
        tabs = new int[t.size()];
        for (int i = 0; i < tabs.length; i++) tabs[i] = t.get(i);
        boolean ok = false;
        for (int s : tabs) if (s == section) ok = true;
        if (!ok) section = tabs[0];
        subApp = null;
        volStyle = host.ccStyle(CcPrefs.VOLUME_ID);
        brightStyle = host.ccStyle(CcPrefs.BRIGHT_ID);
        knobCcw = host.ccKnobCcw();
        readVolume();
        buildPage();
        setFocus(CcLayout.STRIP);   // 2.37: the menu opens on the section strip
        top = 0;
        layoutPanel();
        invalidate();
    }

    private Item header(String id, String text, String help) {
        Item it = new Item(K_HEADER);
        it.id = id;
        it.span = 2;
        it.focusable = false;
        it.help = help;
        it.title = text;
        return it;
    }

    private Item fromTile(CcModel.Tile t) {
        int k;
        switch (t.kind) {
            case CcModel.TOGGLE: k = K_TOGGLE; break;
            case CcModel.SLIDER: k = K_SLIDER; break;
            case CcModel.HEADER: k = CcPrefs.METERS_ID.equals(t.id) ? K_METERS : K_HEADER; break;
            default: k = K_BUTTON; break;
        }
        Item it = new Item(k);
        it.id = t.id;
        it.span = t.span;
        it.help = t.help;
        it.focusable = k != K_HEADER && k != K_METERS;
        it.enabled = tileEnabled(t);
        if (k == K_TOGGLE) it.on = tileOn(t.id);
        return it;
    }

    private boolean tileEnabled(CcModel.Tile t) {
        try {
            if (t.needsService && !host.ccService()) return false;
            return host.ccEnabled(t.id);
        } catch (Throwable x) {
            return false;
        }
    }

    private boolean tileOn(String id) {
        try { return host.ccOn(id); } catch (Throwable x) { return false; }
    }

    private String tileText(String id) {
        try { return host.ccText(id); } catch (Throwable x) { return null; }
    }

    /** 2.46: the session started, changed or ended while the menu is up. */
    void castChanged() {
        if (closing) return;
        CastState cast = host.ccCast();
        long now = android.os.SystemClock.uptimeMillis();
        if (cast != null) {
            castMira = cast.mira;
            if (!castTab) {
                castTab = true;
                int[] more = java.util.Arrays.copyOf(tabs, tabs.length + 1);
                more[tabs.length] = CcModel.CAST;
                tabs = more;
                castE.set(1f, now, GLIDE_MS, !effects);
            }
            gen++;
            updateHelp();
        } else if (castTab) {
            castTab = false;
            tabs = java.util.Arrays.copyOf(tabs, tabs.length - 1);
            castE.set(0f, now, GLIDE_MS, !effects);
            if (section == CcModel.CAST) {
                // to QUICK, on the strip, with the page typing in like any other change of section
                disarm();
                section = tabs[0];
                buildPage();
                focus = CcLayout.STRIP;
                top = 0;
                updateHelp();
                if (reveal != null) startReveal();
            }
        }
        invalidate();
    }

    private void buildPage() {
        items.clear();
        // 2.39: a rebuilt page never starts grabbed, even when the new focus has the same index
        grab.reset();
        volGrabE.clear();
        brightGrabE.clear();
        if (wifiPage) {
            addWifi();
        } else if (subApp != null) {
            Item h = header("sub.head", subApp.label.toUpperCase(Locale.ROOT), "The app you picked. B or BACK returns to the list.");
            h.span = 2;
            items.add(h);
            for (int a : subActs) {
                Item it = new Item(K_BUTTON);
                it.id = "app." + a;
                it.action = a;
                it.span = 2;
                it.help = a >= 0 && a < AA_HELP.length ? AA_HELP[a] : "";
                it.kText = a == AA_PROTECT && subApp.protectedApp ? "ON" : "";
                items.add(it);
            }
        } else if (section == CcModel.CAST) {
            for (CcModel.Tile t : CcModel.castTiles()) {
                Item it = new Item(t.kind == CcModel.HEADER ? K_HEADER : t.kind == CcModel.SLIDER ? K_RANGE : K_BUTTON);
                it.id = t.id;
                it.span = 2;
                it.help = t.help;
                it.focusable = t.kind != CcModel.HEADER;
                items.add(it);
            }
        } else {
            for (CcModel.Tile t : host.ccPrefs().visible(section)) {
                // 2.35: no controller or no level, no readout
                if (t.id.equals("q.battery") && tileText(t.id) == null) continue;
                if (!host.ccShows(t.id)) continue;
                Item it = fromTile(t);
                items.add(it);
                if (t.id.equals("a.header")) addApps();
                if (t.id.equals("n.header")) addNotes();
            }
            // 2.55: not one of CcModel's tiles, so saved layouts are untouched and it is always last
            if (section == CcModel.SYSTEM && extra != null && extra.wanted()) {
                Item it = new Item(K_EXTRA);
                it.id = EXTRA_ID;
                it.span = 2;
                it.help = extra.help();
                items.add(it);
            }
        }
        finishPage();
    }

    // ------------------------------------------------------------------ 2.47 the Wi Fi list, a page of its own

    private boolean wifiPage;
    private static final String WIFI_ROW = "wifi:", WIFI_SCAN = "wifiscan", WIFI_SETTINGS = "wifiandroid";

    private void addWifi() {
        List<WifiPlan.Net> nets = host.ccWifiNets();
        Item h = header("sub.head", nets == null ? "WI FI  SCANNING..." : "WI FI NETWORKS", "B or BACK returns to the tiles.");
        h.span = 2;
        items.add(h);
        if (nets != null) for (int i = 0; i < nets.size(); i++) {
            Item it = new Item(K_BUTTON);
            it.id = WIFI_ROW + i;
            it.span = 2;
            it.net = nets.get(i);
            it.kText = "";
            it.help = it.net.current ? "The TV is on this network now." : "Switching can cut ADB and the phone link, so it asks twice.";
            items.add(it);
        }
        for (String id : new String[]{WIFI_SCAN, WIFI_SETTINGS}) {
            Item it = new Item(K_BUTTON);
            it.id = id;
            it.span = 2;
            it.help = id.equals(WIFI_SCAN) ? "Look for networks again." : "Open the Wi Fi page of Android, which can join any network.";
            items.add(it);
        }
    }

    /** True when holding OK here opens more (the WIFI tile). */
    private boolean holdable() {
        if (closing || wifiPage || subApp != null || focus < 0 || focus >= items.size()) return false;
        Item it = items.get(focus);
        return it.enabled && it.id != null && (it.id.equals("q.wifi") || it.id.equals("q.bt"));
    }

    static final int KEY_NOT = 0, KEY_TAKEN = 1, KEY_TAP = 2;
    private int holdDown = -1;
    private final Runnable holdFire = new Runnable() {
        @Override public void run() {
            if (!holdable()) return;
            holdFired = true;
            if (items.get(focus).id.equals("q.bt")) host.ccBtHold(); else openWifi();
        }
    };
    private boolean holdFired;

    /**
     * 2.47: OK on a tile that has a hold waits for the release. @return KEY_NOT when the key is not for this, KEY_TAKEN
     * when it was used here, KEY_TAP when it was let go early and the host does the normal OK.
     */
    int holdKey(int code, boolean down, int repeat) {
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A;
        if (!ok) return KEY_NOT;
        if (down) {
            if (repeat > 0) return holdDown == code ? KEY_TAKEN : KEY_NOT;
            removeCallbacks(holdFire);
            holdDown = -1;
            if (!holdable()) return KEY_NOT;
            holdDown = code;
            holdFired = false;
            postDelayed(holdFire, OkHold.HOLD_MS);
            return KEY_TAKEN;
        }
        if (holdDown != code) return KEY_NOT;
        holdDown = -1;
        removeCallbacks(holdFire);
        return holdFired || !holdable() ? KEY_TAKEN : KEY_TAP;
    }

    private void openWifi() {
        disarm();
        remember();
        boolean here;
        try { here = host.ccWifiList(); } catch (Throwable t) { here = false; }
        if (!here) return;
        wifiPage = true;
        wifiRebuild(true);
        if (reveal != null) startReveal();
    }

    /** The list page was built or a scan answered. */
    private void wifiRebuild(boolean fromTop) {
        int old = focus;
        buildPage();
        setFocus(fromTop ? CcLayout.firstFocusable(focusable) : Math.max(CcLayout.firstFocusable(focusable), Math.min(old, items.size() - 1)));
        if (fromTop) top = 0;
        scrollToFocus();
        updateHelp();
        invalidate();
    }

    private void closeWifi() {
        disarm();
        wifiPage = false;
        buildPage();
        setFocus(CcLayout.remember(spans, focusable, mem[section]));
        top = 0;
        scrollToFocus();
        updateHelp();
        if (reveal != null) startReveal();
        invalidate();
    }

    private boolean wifiRow(Item it) {
        if (it.id.equals(WIFI_SCAN)) {
            host.ccWifiList();
            wifiRebuild(false);
            return true;
        }
        if (it.id.equals(WIFI_SETTINGS)) {
            done(host.ccWifiPick(null));
            return true;
        }
        WifiPlan.Net n = it.net;
        if (n == null) return false;
        int plan = WifiPlan.plan(n);
        if (plan == WifiPlan.NOTHING) return true;
        // switching warns first
        if (plan != WifiPlan.ANDROID_PAGE && !(armedKey != null && armedKey.equals(it.id))) {
            arm(it.id);
            say("SWITCHING CAN CUT ADB AND THE PHONE LINK. OK AGAIN TO SWITCH.");
            invalidate();
            return true;
        }
        disarm();
        done(host.ccWifiPick(n));
        return true;
    }

    private void addApps() {
        List<TaskList.Entry> l = null;
        try { l = host.ccTasks(); } catch (Throwable ignored) {}
        taskCache = l == null ? new ArrayList<>() : l;
        int n = 0;
        for (TaskList.Entry e : taskCache) {
            if (e == null) continue;
            Item it = new Item(K_APP);
            it.id = "app:" + e.pkg;
            it.span = 2;
            it.app = e;
            it.help = "OK opens this app's actions: kill, force stop, open, app info.";
            items.add(it);
            n++;
        }
        if (n == 0) {
            Item it = new Item(K_EMPTY);
            it.span = 2;
            it.focusable = false;
            it.id = "a.empty";
            items.add(it);
        }
    }

    /** 2.23: the notes under the NOTIFICATIONS header. OK opens the app, left or right deletes. */
    private void addNotes() {
        List<NoteModel.Note> l = null;
        try { l = host.ccNotes(); } catch (Throwable ignored) {}
        int n = 0;
        if (l != null) for (NoteModel.Note e : l) {
            if (e == null) continue;
            Item it = new Item(K_NOTE);
            it.id = "note:" + e.id;
            it.span = 2;
            it.note = e;
            it.help = "OK shows what you can do with the note. Left or right deletes it, and Options clears all.";
            items.add(it);
            n++;
        }
        if (n == 0) {
            Item it = new Item(K_EMPTY);
            it.span = 2;
            it.focusable = false;
            it.id = "n.empty";
            items.add(it);
        }
    }

    private void finishPage() {
        int n = items.size();
        spans = new int[n];
        focusable = new boolean[n];
        for (int i = 0; i < n; i++) {
            Item it = items.get(i);
            spans[i] = it.span;
            focusable[i] = it.focusable;
        }
        rowOf = CcLayout.rowOf(spans);
        colOf = CcLayout.colOf(spans);
        rows = CcLayout.rowCount(spans);
        int[] heights = new int[rows];
        for (int i = 0; i < n; i++) {
            int k = items.get(i).kind;
            heights[rowOf[i]] = Math.max(heights[rowOf[i]], k == K_SLIDER ? BOX_UNITS : (k == K_METERS ? METER_UNITS : 1));
        }
        rowStart = CcLayout.starts(heights);
        syncDials();
        gen++;
    }

    void readVolume() {
        if (audio == null) { volError = "NO AUDIO SERVICE"; return; }
        try {
            volMax = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            vol = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            muted = audio.isStreamMute(AudioManager.STREAM_MUSIC);
            fixed = audio.isVolumeFixed();
            volError = null;
        } catch (Throwable t) {
            volError = t.getClass().getSimpleName().toUpperCase(Locale.ROOT);
        }
    }

    /** Re-read the toggles, the texts and the volume without rebuilding the page (after a tile ran). */
    void refreshStates() {
        readVolume();
        for (Item it : items) {
            if (it.kind == K_TOGGLE) it.on = tileOn(it.id);
        }
        syncDials();
        gen++;
        updateHelp();
        invalidate();
    }

    /** The texts of the two boxes and where their dials should be. */
    private void syncDials() {
        long now = android.os.SystemClock.uptimeMillis();
        volShort = volError != null ? volError : (fixed ? "TV" : (muted ? "MUTED" : VolumeMath.percent(vol, volMax) + "%"));
        if (volError == null && !fixed) volE.set(muted || volMax <= 0 ? 0f : vol / (float) volMax, now, GLIDE_MS, !effects);
        try {
            DimHub h = DimHub.get(getContext());
            brightKnown = h.canDraw();
            brightShort = brightKnown ? h.level() + "%" + (h.nightOn() ? " NIGHT" : "") : "NO OVERLAY";
            brightE.set(h.level() / 100f, now, GLIDE_MS, !effects);
        } catch (Throwable t) {
            brightKnown = false;
            brightShort = "";
        }
    }

    // ---------------------------------------------------------------- 2.37 meters: only while the menu is up

    private void startMeters() {
        if (!closing) meters.start(getContext(), onSample);
    }

    /** 2.46: the open menu hears the session start and end. */
    private final Runnable castHeard = this::castChanged;

    private void stopMeters() {
        meters.stop();
        removeCallbacks(sampled);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        CastState.NOW.listener = castHeard;
        host.ccWatch(true);
        castChanged();
        startMeters();
    }

    @Override protected void onDetachedFromWindow() {
        if (CastState.NOW.listener == castHeard) CastState.NOW.listener = null;
        stopMeters();
        host.ccWatch(false);
        removeCallbacks(holdFire);
        endNoteFly();
        hideExtra();
        if (flyView != null) { flyView.release(); flyView = null; }
        super.onDetachedFromWindow();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE) {
            stopMeters();
            hideExtra();
        } else if (getParent() != null) {
            startMeters();
            invalidate();
        }
    }

    // ---------------------------------------------------------------- 2.3 animation

    void anim(TextReveal.Clock clock, TickScheduler ticks, Panel.Fx f, TextReveal.Params text, boolean glassStyle, boolean rightToLeft) {
        fx = f;
        textP.set(text);
        reveal = new TextReveal(clock, this);
        reveal.share(ticks);
        glassy = glassStyle;
        rtl = rightToLeft;
        textP.rtl = rtl;
        themeChanged();
        tag(tagText);
    }

    /** Title and every tile type in, staggered. */
    void startReveal() { startReveal(0); }

    private void startReveal(long delay) {
        if (reveal == null) return;
        if (pw == 0) layoutPanel();
        int k = 0;
        if (lens.length < items.size() + 1) lens = new int[items.size() + 1];
        lens[k++] = titleP.n;
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            prep(it);
            lens[k++] = it.a.n + it.b.n;
        }
        reveal.p.set(textP);
        reveal.startLengths(lens, k, delay);
    }

    /** 2.4: open with the flyout timeline (fa.p set by the caller), the text after the grow starts. */
    void startOpen(long now) {
        if (pw == 0) layoutPanel();
        closing = false;
        fa.p.glide = false;
        fa.open(now, false);
        startReveal(fa.textDelay());
        invalidate();
    }

    /** 2.4: the text clears, then the panel retracts into the right edge. */
    void startClose(long now) {
        closing = true;
        endNoteFly();
        stopMeters();
        hideExtra();
        fa.p.glide = false;
        fa.close(now);
        if (reveal != null) {
            if (reveal.running()) reveal.finish();
            reveal.clear(fa.clearMs());
        }
        invalidate();
    }

    /** One frame. @param now the frame clock, or -1 for text only (2.3 callers). */
    boolean stepAnim(long now) {
        boolean moved = reveal != null && reveal.step();
        if (now >= 0 && fa.step(now)) moved = true;
        if (nclear.active(android.os.SystemClock.uptimeMillis())) moved = true;   // 2.31 CLEAR ANIMATION
        if (armedKey != null && android.os.SystemClock.uptimeMillis() > armedUntil) { disarm(); moved = true; }
        if (moved) invalidate();
        return animating();
    }

    boolean animating() { return (reveal != null && reveal.running()) || fa.running || armedKey != null || nclear.active(android.os.SystemClock.uptimeMillis()); }

    boolean finishAnim() {
        boolean any = reveal != null && reveal.finish();
        any |= fa.finish();
        if (nclear.active(android.os.SystemClock.uptimeMillis())) { nclear.finish(); gCount = 0; any = true; }   // 2.31: any key finishes the clear animation
        if (any) invalidate();
        return any;
    }

    /** Closed and done: the window or view can go. */
    boolean gone() { return closing && fa.gone(); }

    /** The small label top right ("PS BUTTON" by default). */
    void tag(String t) {
        tagText = t;
        tagP.set(t != null ? t : (style == InputMode.STYLE_SONY ? "PS BUTTON" : "MODE BUTTON"), small);
        invalidate();
    }

    private String tagText;

    @Override public void onRevealTick(float rate) { if (fx != null) fx.typeTick(rate); }

    @Override public void onRevealFrame() { invalidate(); }

    @Override public void onRevealDone() { invalidate(); }

    // ---------------------------------------------------------------- text pieces

    private float iconW(Item it, float rowHeight) {
        float sz = rowHeight - Ui.px(12);
        IconCache.Icon ic = it.kind == K_APP ? host.quickIcon(it.app.key) : null;
        return (ic != null && ic.bmp != null && ic.banner ? sz * 16f / 9f : sz) + Ui.px(18);
    }

    private float cellW(Item it) {
        float full = pw - Ui.px(PAD) * 2;
        return it.span >= 2 ? full : (full - Ui.px(GAP)) / 2f;
    }

    /** Builds an item's text pieces when what it shows changed. */
    private void prep(Item it) {
        boolean banner = false;
        if (it.kind == K_APP) {
            IconCache.Icon ic = host.quickIcon(it.app.key);
            banner = ic != null && ic.bmp != null && ic.banner;
        }
        String st = it.kind == K_BUTTON || it.kind == K_HEADER ? (it.id.startsWith("app.") ? it.kText : tileText(it.id)) : null;
        if (st == null) st = "";
        if (it.kind == K_RANGE) st = host.ccRange(it.id) + "%";
        if (it.kind == K_SLIDER) st = isBright(it.id) ? brightShort : volShort;
        if (it.kind == K_TOGGLE) {
            String own = tileText(it.id);   // 2.35: a radio whose state cannot be read says so
            st = own != null ? own : (it.on ? "ON" : "OFF");
        }
        if (it.net != null) st = WifiPlan.detail(it.net);
        if (it.id.equals("q.bt")) it.icons = host.ccBtIcons();
        if (it.kGen == gen && it.kBanner == banner && it.kText.equals(st)) return;
        it.kGen = gen;
        it.kBanner = banner;
        it.kText = st;
        float w = cellW(it) - Ui.px(36);
        switch (it.kind) {
            case K_EXTRA:
                it.a.set(extra.name(), small);   // drawn by the tile, this only paces the type in
                it.b.set("", small);
                break;
            case K_SLIDER: {
                float inside = boxSide() - Ui.px(24);
                it.a.set(TextUtils.ellipsize(labelFor(it), label, inside, TextUtils.TruncateAt.END), label);
                it.b.set(TextUtils.ellipsize(st, value, inside, TextUtils.TruncateAt.END), value);
                break;
            }
            case K_METERS:
                it.a.set("METERS", small);   // drawn by CcArt, this only paces the type in
                it.b.set("", small);
                break;
            case K_APP: {
                float avail = w - iconW(it, Ui.px(ROW) - Ui.px(10)) - value.measureText("IN FRONT") - Ui.px(24);
                it.a.set(TextUtils.ellipsize(it.app.label.toUpperCase(Locale.ROOT), label, Math.max(Ui.px(80), avail), TextUtils.TruncateAt.END), label);
                it.b.set(it.app.foreground ? "IN FRONT" : TaskList.ago(System.currentTimeMillis(), it.app.lastUsed), value);
                break;
            }
            case K_NOTE: {
                NoteModel.Note nn = it.note;
                String who = nn.sender == null || nn.sender.isEmpty() ? "" : nn.sender + ": ";
                String line = ((nn.app == null ? "" : nn.app) + "  " + who + nn.text).replace('\n', ' ').toUpperCase(Locale.ROOT);
                String when = nn.whenMs > 0 ? TaskList.ago(System.currentTimeMillis(), nn.whenMs) : "";
                float avail = w - value.measureText(when) - Ui.px(24);
                it.a.set(TextUtils.ellipsize(line, label, Math.max(Ui.px(80), avail), TextUtils.TruncateAt.END), label);
                it.b.set(when, value);
                break;
            }
            case K_EMPTY:
                it.a.set(it.id.equals("n.empty") ? "NO NOTES YET." : "NO RECENT APPS YET. OPEN ONE FROM VISOR.", small);
                it.b.set("", small);
                break;
            case K_HEADER: {
                CastState cast = it.id.equals(CcModel.CAST_WHO) ? host.ccCast() : null;
                String l = it.id.equals("sub.head") ? it.title : (cast != null
                        ? TextUtils.ellipsize(cast.sender().toUpperCase(Locale.ROOT), small, w * 0.66f, TextUtils.TruncateAt.END).toString()
                        : labelFor(it));
                it.a.set(l, small);
                it.b.set(it.id.equals("sub.head") ? "" : st, small);
                break;
            }
            default: {
                // 2.47: a radio tile gives the room next to its name to what is connected
                float part = it.id.equals("q.wifi") || it.id.equals("q.bt")
                        ? Math.max(0.3f, (w - label.measureText(labelFor(it)) - Ui.px(12)) / w) : 0.5f;
                float vw = st.isEmpty() ? 0f : Math.min(value.measureText(st), w * part) + Ui.px(12);
                CharSequence l = TextUtils.ellipsize(labelFor(it), label, Math.max(Ui.px(60), w - vw), TextUtils.TruncateAt.END);
                it.a.set(l, label);
                it.b.set(TextUtils.ellipsize(st, value, Math.max(Ui.px(40), w * part), TextUtils.TruncateAt.END), value);
                break;
            }
        }
    }

    private String labelFor(Item it) {
        if (it.action >= 0 && it.action < AA_NAME.length) {
            if (armedKey != null && armedKey.equals(it.id)) return "PRESS AGAIN TO CONFIRM";
            return AA_NAME[it.action];
        }
        if (it.net != null) return armedKey != null && armedKey.equals(it.id) ? "PRESS AGAIN TO SWITCH" : it.net.ssid;
        if (WIFI_SCAN.equals(it.id)) return "SCAN AGAIN";
        if (WIFI_SETTINGS.equals(it.id)) return "ANDROID WI FI SETTINGS";
        CcModel.Tile t = tileById(it.id);
        if (t != null && armedKey != null && armedKey.equals(it.id)) return "PRESS AGAIN TO CONFIRM";
        return t == null ? it.id : t.label;
    }

    private static CcModel.Tile tileById(String id) {
        CcModel.Tile t = CcModel.byId(id);
        return t != null ? t : CcModel.castById(id);
    }

    // ---------------------------------------------------------------- volume

    /** dir 1 up, -1 down. Fixed volume boxes forward this to the TV over HDMI-CEC when the system allows it. */
    boolean adjust(int dir) {
        if (audio == null) return false;
        try {
            if (fixed) {
                RemapRunner.volume(getContext(), dir > 0 ? RemapAction.VOL_UP : RemapAction.VOL_DOWN);
            } else {
                int a = dir > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, a, 0);
            }
            refreshStates();
        } catch (Throwable t) {
            volError = t.getClass().getSimpleName().toUpperCase(Locale.ROOT);
        }
        invalidate();
        return true;
    }

    // ---------------------------------------------------------------- 2.31 brightness

    /** The brightness slider tiles (q.bright, d.bright). */
    static boolean isBright(String id) { return id != null && id.endsWith(".bright"); }

    /** dir 1 brighter, -1 darker. */
    boolean adjustBright(int dir) {
        try {
            DimHub h = DimHub.get(getContext());
            h.slide(dir);
            refreshStates();
        } catch (Throwable ignored) {}
        invalidate();
        return true;
    }

    // ---------------------------------------------------------------- theme and layout

    void themeChanged() {
        Ui.Theme t = Ui.T;
        scrimA = glassy ? 0.4f : 0.55f;
        scrim.setColor(Ui.alpha(t.bg0, scrimA));
        fill.setColor(Ui.alpha(t.panel, glassy ? 0.7f : 0.97f));
        cursorP.setColor(t.a);
        art.themeChanged();
        edge.setColor(Ui.alpha(t.a, 0.7f));
        edge.setStrokeWidth(Math.max(1f, Ui.px(2)));
        rule.setColor(Ui.alpha(t.dim, 0.3f));
        rule.setStrokeWidth(Math.max(1f, Ui.px(1)));
        hi.setColor(Ui.alpha(t.a, 0.16f));
        hiEdge.setColor(t.a);
        hiEdge.setStrokeWidth(Math.max(1.5f, Ui.px(2.5f)));
        bar.setColor(t.a);
        barOff.setColor(Ui.alpha(t.dim, 0.25f));
        glass.setColor(Ui.alpha(t.bg0, 0.8f));
        glassEdge.setColor(Ui.alpha(t.a, 0.5f));
        glassEdge.setStrokeWidth(Math.max(1f, Ui.px(1.2f)));
        lit.setColor(Ui.alpha(t.a, 0.30f));
        litEdge.setColor(Ui.alpha(t.a, 0.9f));
        litEdge.setStrokeWidth(Math.max(1f, Ui.px(1.5f)));
        head.setColor(t.text);
        label.setColor(t.text);
        small.setColor(t.dim);
        value.setColor(t.a);
        gen++;
        if (pw > 0) layoutPanel();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { layoutPanel(); }

    private void layoutPanel() {
        pw = Ui.px(960);
        ph = Ui.px(HEAD) + Ui.px(STRIP) + Ui.px(12) + Ui.px(ROW) * VIS_ROWS + Ui.px(FOOT);
        px = Ui.px(1824) - pw;
        py = Math.max(Ui.px(30), (Ui.H - ph) / 2f);
        Ui.cut(shape, px, py, px + pw, py + ph, Ui.px(30), Ui.px(10));
        float a = glassy ? 0.7f : 0.97f;
        fill.setShader(new LinearGradient(px, py, px, py + ph, Ui.alpha(Ui.mix(Ui.T.panel, 0xFFFFFFFF, glassy ? 0.10f : 0.04f), a),
                Ui.alpha(Ui.T.bg0, a), Shader.TileMode.CLAMP));
        titleP.set("CONTROL CENTER", head);
        slashW = head.measureText("// ");
        tagP.set(tagText != null ? tagText : (style == InputMode.STYLE_SONY ? "PS BUTTON" : "MODE BUTTON"), small);
        gen++;
        updateHelp();
    }

    private float gridTop() { return py + Ui.px(HEAD) + Ui.px(STRIP) + Ui.px(12); }

    private float boxSide() { return Ui.px(ROW) * BOX_UNITS - Ui.px(8); }

    /** Item rect in view coordinates, scrolled. The two boxes are squares, together in the middle when they share a row. */
    private void itemRect(int i, RectF out) {
        float full = pw - Ui.px(PAD) * 2, cw = (full - Ui.px(GAP)) / 2f;
        float y = gridTop() + (rowStart[rowOf[i]] - rowStart[Math.min(top, rows)]) * Ui.px(ROW);
        float l = px + Ui.px(PAD);
        Item it = items.get(i);
        if (it.kind == K_SLIDER) {
            float side = boxSide(), x = l + colOf[i] * (cw + Ui.px(GAP)) + (cw - side) / 2f;
            int mate = colOf[i] == 0 ? i + 1 : i - 1;
            if (mate >= 0 && mate < items.size() && rowOf[mate] == rowOf[i] && items.get(mate).kind == K_SLIDER) {
                float mid = px + pw / 2f;
                x = colOf[i] == 0 ? mid - Ui.px(GAP) - side : mid + Ui.px(GAP);
            }
            out.set(x, y + Ui.px(4), x + side, y + Ui.px(4) + side);
        } else if (it.kind == K_METERS) {
            out.set(l, y + Ui.px(4), l + full, y + Ui.px(ROW) * METER_UNITS - Ui.px(4));
        } else if (it.span >= 2) {
            out.set(l, y + Ui.px(4), l + full, y + Ui.px(ROW) - Ui.px(4));
        } else {
            float x = l + colOf[i] * (cw + Ui.px(GAP));
            out.set(x, y + Ui.px(4), x + cw, y + Ui.px(ROW) - Ui.px(4));
        }
    }

    private boolean visibleItem(int i) { return CcLayout.shows(rowStart, VIS_ROWS, Math.min(top, rows), rowOf[i]); }

    private void tabRect(int t, RectF out) {
        float l = px + Ui.px(40), r = px + pw - Ui.px(40), g = Ui.px(8);
        // 2.46: the cast tab is last, and its width grows in and shrinks out with castE
        float e = castE.value(android.os.SystemClock.uptimeMillis());
        int plain = tabs.length - (castTab ? 1 : 0);
        float w = (r - l - g * (plain - 1) - g * e) / (plain + e);
        float y = py + Ui.px(HEAD);
        float x = l + t * (w + g);
        out.set(x, y, x + (t >= plain ? w * e : w), y + Ui.px(STRIP) - Ui.px(12));
    }

    private static String sectionName(int s, boolean mira) {
        return s == CcModel.CAST ? (mira ? "MIRACAST" : "AIRPLAY") : CcModel.SECTION_NAMES[s];
    }

    private int tabIndex() {
        for (int i = 0; i < tabs.length; i++) if (tabs[i] == section) return i;
        return 0;
    }

    // ---------------------------------------------------------------- navigation

    private void scrollToFocus() {
        int row = focus < 0 || focus >= items.size() ? -1 : rowOf[focus];
        top = CcLayout.scrollTop(rowStart, VIS_ROWS, row, top);
    }

    private void remember() { if (focus >= 0 && subApp == null && !wifiPage) mem[section] = focus; }

    /** Every change of focus goes through here, so leaving a box always lets go of it. */
    private void setFocus(int f) {
        if (f != focus) grab.reset();
        focus = f;
    }

    private Item focused() { return focus >= 0 && focus < items.size() ? items.get(focus) : null; }

    private int styleOf(Item it) { return it.kind == K_RANGE ? KnobMath.BAR : isBright(it.id) ? brightStyle : volStyle; }

    private int turned;

    /** 2.40: which way the last key turned a box (1 up, -1 down, 0 it did not), for the slider sounds. */
    int takeTurn() {
        int t = turned;
        turned = 0;
        return t > 0 ? 1 : (t < 0 ? -1 : 0);
    }

    /** The sound of a change: a slider going up or down, else the given one. */
    int sfx(int other) {
        int t = takeTurn();
        return t > 0 ? SoundMap.SLIDER_UP : (t < 0 ? SoundMap.SLIDER_DOWN : other);
    }

    /** An arrow on the focused item. @return KnobMath.MOVE, TURN (the value changed) or STAY (grabbed, not its arrow). */
    private int boxArrow(int dx, int dy) {
        Item it = focused();
        if (it == null || !(it.kind == K_SLIDER || it.kind == K_RANGE) || !it.enabled) return KnobMath.MOVE;
        int what = grab.arrow(styleOf(it), dx, dy, held);
        if (what == KnobMath.TURN) {
            int d = KnobMath.delta(dx, dy);
            if (it.kind == K_RANGE) adjustRange(it.id, d); else if (isBright(it.id)) adjustBright(d); else adjust(d);
            turned = d;
        }
        return what;
    }

    /** 2.46: one percent of an OVERSCAN slider; the picture behind follows. */
    private void adjustRange(String id, int dir) {
        try {
            host.ccRange(id, host.ccRange(id) + dir);
        } catch (Throwable ignored) {}
        gen++;
        invalidate();
    }

    /** OK on a box: grabs it or lets go. */
    private boolean grabBox() {
        grab.ok();
        updateHelp();
        invalidate();
        return true;
    }

    /** Up or down. @return false when there is nothing further (the host may bump). */
    boolean move(int d) {
        disarm();
        int what = boxArrow(0, d);
        if (what != KnobMath.MOVE) return what == KnobMath.TURN;
        return step(d);
    }

    /** Up or down for the focus only (the stick dial and the pointer wheel), never turning a box. */
    boolean step(int d) {
        disarm();
        if (onExtra()) {
            if (extra.move(0, d)) {
                invalidate();
                return true;
            }
            // 2.56: a held volume keeps the highlight where it is, as a held box does
            if (extra.holding()) return false;
        }
        if (focus == CcLayout.STRIP) {
            if (d < 0) return false;
            int f = CcLayout.firstFocusable(focusable);
            if (f < 0) return false;
            setFocus(f);
        } else {
            int f = CcLayout.move(spans, focusable, focus, 0, d);
            if (f == focus) return false;
            setFocus(f);
        }
        remember();
        scrollToFocus();
        updateHelp();
        invalidate();
        return true;
    }

    /** Left or right: another section on the strip, the value of a box, the neighbour tile in a row. */
    boolean change(int d) {
        disarm();
        if (focus == CcLayout.STRIP) return selectTab(TabWrap.next(tabIndex(), d, tabs.length));
        if (focus < 0 || focus >= items.size()) return false;
        Item it = items.get(focus);
        if (it.kind == K_EXTRA && extra.inside()) {
            boolean used = extra.move(d, 0);
            turned = extra.takeTurn();
            return used;
        }
        int what = boxArrow(d, 0);
        if (what != KnobMath.MOVE) return what == KnobMath.TURN;
        if (it.kind == K_NOTE) return deleteNote(it);
        int f = CcLayout.move(spans, focusable, focus, d, 0);
        if (f == focus) return false;
        setFocus(f);
        remember();
        updateHelp();
        invalidate();
        return true;
    }

    /** 2.28 remote mode: what the focused tile is for RemoteSideNav. Only an app tile opens a deeper page. */
    int sideKind() {
        if (focus == CcLayout.STRIP || focus < 0 || focus >= items.size()) return RemoteSideNav.PLAIN;
        Item it = items.get(focus);
        if (it.kind == K_EXTRA) return extra.inside() ? RemoteSideNav.VALUE : RemoteSideNav.PLAIN;
        if (it.kind == K_NOTE) return RemoteSideNav.VALUE;
        if (it.kind == K_SLIDER || it.kind == K_RANGE) return it.enabled && grab.holding() ? RemoteSideNav.VALUE : RemoteSideNav.PLAIN;
        return it.kind == K_APP && it.focusable && it.enabled && !padOff(it) ? RemoteSideNav.ENTRY : RemoteSideNav.PLAIN;
    }

    /** 2.33: the focus is on the section strip (not on an app actions page). RemoteSideNav never applies there. */
    boolean onStrip() { return focus == CcLayout.STRIP && subApp == null && !wifiPage; }

    /** 2.28: nothing to the left of the focus: the first section on the strip, the first column of tiles. */
    boolean atLeft() {
        if (focus == CcLayout.STRIP) return tabIndex() <= 0;
        return focus < 0 || focus >= items.size() || CcLayout.move(spans, focusable, focus, -1, 0) == focus;
    }

    /** 2.28: nothing to the right of the focus. */
    boolean atRight() {
        if (focus == CcLayout.STRIP) return tabIndex() >= tabs.length - 1;
        return focus < 0 || focus >= items.size() || CcLayout.move(spans, focusable, focus, 1, 0) == focus;
    }

    /** 2.28: the actions page of an app is open. */
    boolean subPage() { return subApp != null || wifiPage; }

    /** L1 and R1: previous or next section. */
    boolean tab(int d) {
        disarm();
        if (subApp != null || wifiPage) return false;
        return selectTab(TabWrap.next(tabIndex(), d, tabs.length));
    }

    private boolean selectTab(int idx) {
        if (idx < 0 || idx >= tabs.length || subApp != null || wifiPage) return false;
        if (tabs[idx] == section) return false;
        remember();
        section = tabs[idx];
        buildPage();
        if (focus != CcLayout.STRIP) setFocus(CcLayout.remember(spans, focusable, mem[section]));
        top = 0;
        scrollToFocus();
        updateHelp();
        if (effects) startReveal(); else if (reveal != null) startReveal();
        invalidate();
        return true;
    }

    /**
     * B or Back: lets go of a box, or leaves the app actions page.
     * @return true when it did one of them (the host then does not close the menu)
     */
    boolean back() {
        if (onExtra() && extra.back()) {
            invalidate();
            return true;
        }
        Item cur = focused();
        if (cur != null && (cur.kind == K_SLIDER || cur.kind == K_RANGE) && cur.enabled && grab.release()) {
            updateHelp();
            invalidate();
            return true;
        }
        if (wifiPage) { closeWifi(); return true; }
        if (subApp == null) return false;
        disarm();
        subApp = null;
        buildPage();
        setFocus(CcLayout.remember(spans, focusable, mem[section]));
        top = 0;
        scrollToFocus();
        updateHelp();
        if (reveal != null) startReveal();
        invalidate();
        return true;
    }

    private void disarm() {
        if (armedKey == null) return;
        armedKey = null;
        gen++;
    }

    private void arm(String key) {
        armedKey = key;
        armedUntil = android.os.SystemClock.uptimeMillis() + ARM_MS;
        gen++;
    }

    // 2.24 remote mode: tiles that only a gamepad can use are greyed with GAMEPAD ONLY while the last input is a remote
    private final RemoteBar rbar = new RemoteBar();
    private String[] remoteHints;
    private int hintKey = -1;

    private static boolean padOff(Item it) { return RemoteUi.live() && RemoteUi.padOnlyTile(it.id); }

    boolean ok() {
        if (focus == CcLayout.STRIP) return false;
        if (focus < 0 || focus >= items.size()) return false;
        Item it = items.get(focus);
        if (!it.focusable || !it.enabled || padOff(it)) return false;
        String res = null;
        switch (it.kind) {
            case K_EXTRA: return extra.ok();
            case K_SLIDER: return grabBox();
            case K_RANGE: return grabBox();
            case K_APP: openApp(it.app); return true;
            case K_NOTE: openNoteFly(it.note); return true;
            case K_BUTTON:
            case K_TOGGLE:
                if (it.action >= 0) return runAppAction(it);
                if (wifiPage) return wifiRow(it);
                if (it.id.equals("a.closeall")) return closeAll(it);
                if (host.ccConfirm(it.id) || it.id.equals(CcModel.CAST_END)) {
                    if (!(armedKey != null && armedKey.equals(it.id))) { arm(it.id); invalidate(); return true; }
                    disarm();
                }
                if (it.id.equals("y.setup")) { host.quickSetup(); return true; }
                if (it.id.equals("n.clear")) return clearNotes();
                try { res = host.ccAct(it.id); } catch (Throwable t) { res = "FAILED"; }
                done(res);
                return true;
            default: return false;
        }
    }

    private void done(String res) {
        refreshStates();
        if (res == null) return;
        if (res.length() > 22) say(res); else tag(res);
    }

    /** A longer result goes in the help line until the focus moves. */
    private void say(String text) {
        helpP.set(TextUtils.ellipsize(text, small, pw - Ui.px(80), TextUtils.TruncateAt.END), small);
        invalidate();
    }

    private void openApp(TaskList.Entry e) {
        int[] acts = null;
        try { acts = host.ccAppActions(e); } catch (Throwable ignored) {}
        if (acts == null || acts.length == 0) return;
        remember();
        subApp = e;
        subActs = acts;
        buildPage();
        setFocus(CcLayout.firstFocusable(focusable));
        top = 0;
        scrollToFocus();
        updateHelp();
        if (reveal != null) startReveal();
        invalidate();
    }

    private boolean runAppAction(Item it) {
        TaskList.Entry e = subApp;
        if (e == null) return false;
        boolean confirm = it.action == AA_FORCE;
        if (confirm && !(armedKey != null && armedKey.equals(it.id))) { arm(it.id); invalidate(); return true; }
        disarm();
        String res = null;
        try { res = host.ccAppAct(it.action, e); } catch (Throwable t) { res = "FAILED"; }
        if (it.action == AA_PROTECT) {
            e.protectedApp = !e.protectedApp;
            buildPage();
            focus = Math.min(focus, items.size() - 1);
            gen++;
        }
        done(res);
        return true;
    }

    // ---------------------------------------------------------------- 2.23 notes

    /** Rebuilds the page after the notes changed, keeping the focus near where it was. */
    private void notesChanged() {
        int old = focus;
        buildPage();
        if (old == CcLayout.STRIP) focus = CcLayout.STRIP;
        else focus = Math.max(CcLayout.firstFocusable(focusable), Math.min(old, items.size() - 1));
        if (focus >= 0 && focus < items.size() && !focusable[focus]) focus = CcLayout.firstFocusable(focusable);
        remember();
        scrollToFocus();
        updateHelp();
        invalidate();
    }

    /** Remembers the rows that are about to go and where the others are. Call before the notes are deleted. */
    private void noteClearBegin(boolean all, Item one) {
        try {
            NoteHub nh = NoteHub.get(getContext());
            gCount = 0;
            int n = 0;
            ArrayList<String> ids = new ArrayList<>();
            ArrayList<Float> tops = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                Item it = items.get(i);
                if (it.kind != K_NOTE) continue;
                boolean gone = all || it == one;
                itemRect(i, tmp);
                if (gone) {
                    n++;
                    if (visibleItem(i) && gCount < MAX_GHOST) {
                        gItems[gCount] = it;
                        gR[gCount * 4] = tmp.left; gR[gCount * 4 + 1] = tmp.top; gR[gCount * 4 + 2] = tmp.right; gR[gCount * 4 + 3] = tmp.bottom;
                        gCount++;
                    }
                } else {
                    ids.add(it.id);
                    tops.add(tmp.top);
                }
            }
            prevNoteIds = ids.toArray(new String[0]);
            prevNoteTops = new float[tops.size()];
            for (int i = 0; i < prevNoteTops.length; i++) prevNoteTops[i] = tops.get(i);
            nclear.begin(android.os.SystemClock.uptimeMillis(), gCount, nh.clearMode(), nh.prefs.getBoolean("reduce", false));
            if (!nclear.active(android.os.SystemClock.uptimeMillis())) gCount = 0;
        } catch (Throwable t) {
            gCount = 0;
            nclear.finish();
        }
    }

    /** After the rows were rebuilt: the rows that stay start from where they were. */
    private void noteClearApply() {
        long now = android.os.SystemClock.uptimeMillis();
        if (!nclear.active(now)) return;
        for (Item it : items) {
            it.fromTop = Float.NaN;
            if (it.kind != K_NOTE) continue;
            for (int k = 0; k < prevNoteIds.length; k++) if (prevNoteIds[k].equals(it.id)) { it.fromTop = prevNoteTops[k]; break; }
        }
    }

    private void drawNoteGhost(Canvas c, Ui.Theme t, int g, long now) {
        Item it = gItems[g];
        if (it == null) return;
        float a = nclear.alpha(now, g);
        if (a <= 0.003f) return;
        float l = gR[g * 4], top = gR[g * 4 + 1], r = gR[g * 4 + 2], bottom = gR[g * 4 + 3];
        float dy = -nclear.rise(now, g) * (bottom - top);
        nclear.visible(now, g, it.a.n, it.b.n, gVis);
        int ka = gVis[0], kb = gVis[1];
        float lx = l + Ui.px(18), rx = r - Ui.px(18);
        float base = (top + bottom) / 2f - (label.ascent() + label.descent()) / 2f + dy;
        label.setColor(Ui.alpha(t.text, 0.8f * a));
        value.setColor(Ui.alpha(t.dim, a));
        float xa = rtl ? l + r - lx - it.a.w : lx, xb = rtl ? l + r - rx : rx - it.b.w;
        float ha = TypeDraw.draw(c, it.a, ka, xa, base, label, rtl);
        float hb = TypeDraw.draw(c, it.b, kb, xb, base, value, rtl);
        if (nclear.typing(now, g)) {
            cursorP.setColor(Ui.alpha(t.a, a));
            if (kb > 0) TypeDraw.cursor(c, hb, base, value, cursorP, rtl); else TypeDraw.cursor(c, ha, base, label, cursorP, rtl);
            cursorP.setColor(t.a);
        }
        label.setColor(t.text);
        value.setColor(t.a);
    }

    private boolean deleteNote(Item it) {
        noteClearBegin(false, it);
        String res = null;
        try { res = host.ccNoteDelete(it.note); } catch (Throwable t) { res = "FAILED"; }
        notesChanged();
        noteClearApply();
        done(res);
        return true;
    }

    // ------------------------------------------------------------------ 2.47 a note's flyout over the list

    private static final long FLY_FADE_MS = 180;
    private NoteView flyView;
    private final BtIcons btIcons = new BtIcons();
    private final KnobMath.Ease flyE = new KnobMath.Ease();
    private final Paint flyScrim = Ui.fill();
    private final float[] flyBox = new float[4];
    private float flyX, flyY;

    private void openNoteFly(NoteModel.Note n) {
        try {
            NoteHub nh = NoteHub.get(getContext());
            if (flyView == null) flyView = new NoteView(getContext(), nh);
            flyView.themeChanged();
            nh.listOpen(n, noteList);
            invalidate();
        } catch (Throwable t) {
            done("FAILED");
        }
    }

    private int noteRow(String noteId) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).kind == K_NOTE && items.get(i).note.id.equals(noteId)) return i;
        return -1;
    }

    private final NoteHub.ListHost noteList = new NoteHub.ListHost() {
        @Override public NoteModel.Note listStep(int d) {
            boolean[] notes = new boolean[items.size()];
            for (int i = 0; i < notes.length; i++) notes[i] = items.get(i).kind == K_NOTE;
            int to = NoteListPlan.step(notes, focus, d);
            if (to < 0) return null;
            setFocus(to);
            remember();
            updateHelp();
            invalidate();
            return items.get(to).note;
        }

        @Override public void listRemove(NoteModel.Note n) {
            int row = noteRow(n.id);
            if (row < 0 || closing) return;
            setFocus(row);
            deleteNote(items.get(row));
        }

        @Override public void listClose() { host.quickClose(); }

        @Override public void listRedraw() { invalidate(); }

        @Override public void listDone(String noteId) {
            if (closing || getParent() == null || !inNotes()) { invalidate(); return; }
            notesChanged();   // a note may have been cleared or arrived while the flyout was up
            int row = noteRow(noteId);
            if (row >= 0) { setFocus(row); remember(); updateHelp(); }
            invalidate();
        }
    };

    /** The flyout over the list: the list dims and the note's card with its arrows sits over its row. */
    private void drawNoteFly(Canvas c) {
        if (flyView == null) return;
        NoteHub nh = NoteHub.peek();
        boolean on = nh != null && nh.listing() && !closing;
        long now = android.os.SystemClock.uptimeMillis();
        flyE.set(on ? 1f : 0f, now, FLY_FADE_MS, !effects);
        float a = flyE.value(now);
        boolean fading = flyE.running(now);
        if (a <= 0.001f && !fading) return;
        if (on && focus >= 0 && focus < items.size() && items.get(focus).kind == K_NOTE) {
            itemRect(focus, tmp);
            flyX = px + pw / 2f;
            flyY = tmp.centerY();
        }
        flyScrim.setColor(Ui.alpha(Ui.T.bg0, 0.55f * a));
        c.drawRect(0, 0, getWidth(), getHeight(), flyScrim);
        boolean layered = a < 0.999f;
        if (layered) {
            flyView.cardBounds(flyBox);
            float room = Ui.px(110);
            c.saveLayerAlpha(flyBox[0] - room, flyBox[1] - room, flyBox[0] + flyBox[2] + room, flyBox[1] + flyBox[3] + room, Math.round(255 * a));
        }
        long next = flyView.paintList(c, getWidth(), getHeight(), flyX, flyY, on);
        if (layered) c.restore();
        if (fading || next == 0) postInvalidateOnAnimation();
        else if (next > 0) postInvalidateDelayed(next);
    }

    private void endNoteFly() {
        NoteHub nh = NoteHub.peek();
        if (nh != null && nh.listing()) nh.listEnd();
    }

    private boolean clearNotes() {
        List<NoteModel.Note> l = null;
        try { l = host.ccNotes(); } catch (Throwable ignored) {}
        if (l == null || l.isEmpty()) { tag("NO NOTES"); return true; }
        Item cur = focus >= 0 && focus < items.size() ? items.get(focus) : null;
        String key = cur != null && cur.id.equals("n.clear") ? "n.clear" : "n.clearall";
        if (!(armedKey != null && armedKey.equals(key))) { arm(key); tag("PRESS AGAIN TO CLEAR"); invalidate(); return true; }
        disarm();
        noteClearBegin(true, null);
        String res = null;
        try { res = host.ccNoteClear(); } catch (Throwable t) { res = "FAILED"; }
        notesChanged();
        noteClearApply();
        done(res);
        return true;
    }

    /** True while the NOTIFICATIONS section is showing. */
    boolean inNotes() { return section == CcModel.NOTES && subApp == null && !wifiPage; }

    /** Square: deletes the note in focus. @return true when a note was focused. */
    boolean deleteFocusedNote() {
        if (!inNotes() || focus < 0 || focus >= items.size()) return false;
        Item it = items.get(focus);
        if (it.kind != K_NOTE) return false;
        disarm();
        return deleteNote(it);
    }

    /** Options (START) on the NOTIFICATIONS section: delete every note, after a second press. @return true when taken. */
    boolean optionsKey() {
        if (!inNotes()) return false;
        return clearNotes();
    }

    /** Jumps to a section if its tab is showing. */
    boolean gotoSection(int sec) {
        for (int i = 0; i < tabs.length; i++) if (tabs[i] == sec) {
            if (tabs[i] == section && subApp == null && !wifiPage) return true;
            subApp = null;
            wifiPage = false;
            remember();
            section = sec;
            buildPage();
            setFocus(CcLayout.STRIP);
            top = 0;
            scrollToFocus();
            updateHelp();
            invalidate();
            return true;
        }
        return false;
    }

    private boolean closeAll(Item it) {
        if (!(armedKey != null && armedKey.equals(it.id))) { arm(it.id); tag("CLOSE ALL?"); invalidate(); return true; }
        disarm();
        String res = null;
        try { res = host.ccCloseAll(); } catch (Throwable t) { res = "FAILED"; }
        done(res);
        return true;
    }

    /** 2.35: the real result of a close or a radio switch arrived. */
    /** 2.47: a name or a list was read in the background. */
    private void heard() {
        if (closing || getParent() == null) return;
        if (wifiPage) wifiRebuild(false); else refreshStates();
    }

    private boolean late(String text) {
        if (closing || getParent() == null) return false;
        if (subApp == null && section == CcModel.APPS) {
            int old = focus;
            buildPage();
            if (old != CcLayout.STRIP) focus = Math.max(CcLayout.firstFocusable(focusable), Math.min(old, items.size() - 1));
            scrollToFocus();
        }
        tag(null);
        refreshStates();
        say(text);
        return true;
    }

    /**
     * @return item index, -2 inside the panel but not on an item, -1 outside, or -(TAB_HIT + n) on section tab n.
     */
    int hit(float x, float y) {
        int e = extraIndex();
        if (e >= 0 && visibleItem(e)) {
            itemRect(e, extraRow);
            if (extra.point(x, y, extraRow)) return e;
        }
        for (int i = 0; i < tabs.length; i++) {
            tabRect(i, tmp);
            if (tmp.contains(x, y)) return -(TAB_HIT + i);
        }
        for (int i = 0; i < items.size(); i++) {
            if (!visibleItem(i)) continue;
            Item it = items.get(i);
            if (!it.focusable) continue;
            itemRect(i, tmp);
            if (tmp.contains(x, y)) return i;
        }
        return x >= px && x <= px + pw && y >= py && y <= py + ph ? -2 : -1;
    }

    /** A tab hit from hit(): switch to it. */
    boolean tabClick(int tab) {
        boolean r = selectTab(tab);
        return r;
    }

    boolean focusRow(int i) {
        if (i == focus || i < 0 || i >= items.size() || !items.get(i).focusable) return false;
        setFocus(i);
        remember();
        updateHelp();
        invalidate();
        return true;
    }

    String focusName() {
        if (focus == CcLayout.STRIP) return "SECTIONS";
        if (focus < 0 || focus >= items.size()) return "";
        Item it = items.get(focus);
        if (it.kind == K_APP) return it.app.label;
        if (it.kind == K_NOTE) return it.note.app == null ? "NOTE" : it.note.app;
        if (it.kind == K_EXTRA) return extra.name();
        return labelFor(it);
    }

    /** The one sentence under the grid for the focused tile. */
    private void updateHelp() {
        String h;
        if (focus == CcLayout.STRIP) h = "Left and right change the section. Down goes to the tiles.";
        else if (focus >= 0 && focus < items.size()) {
            Item it = items.get(focus);
            h = it.help == null ? "" : it.help;
            if (it.kind == K_SLIDER && it.enabled) h = boxHelp(it);
            if (it.kind == K_RANGE) h = grab.holding() ? "Left and right change it. OK or BACK lets go." : h + " OK grabs it.";
            if (!it.enabled && it.kind != K_HEADER) h = offReason(it.id) + h;
            if (padOff(it)) h = "Needs a gamepad. " + h;
        } else h = "";
        float w = pw - Ui.px(80);
        helpP.set(TextUtils.ellipsize(h.toUpperCase(Locale.ROOT), small, w, TextUtils.TruncateAt.END), small);
    }

    private String boxHelp(Item it) {
        if (!grab.holding()) return "OK grabs it, then the arrows change it.";
        int s = styleOf(it);
        String keys = s == KnobMath.BAR ? "Left and right change it." : (s == KnobMath.VERTICAL ? "Up and down change it." : "The arrows turn it.");
        return keys + " OK or BACK lets go.";
    }

    private String offReason(String id) {
        if ("d.saver".equals(id)) return "Only works inside Visor. ";
        if ("q.exitgame".equals(id)) return "No game to exit. ";
        if ("n.clear".equals(id)) return "No notes. ";
        return "Needs the overlay service to run outside Visor. ";
    }

    private int ca(int color) { return la >= 0.999f ? color : Ui.alpha(color, la); }

    /** Two pieces in reading order, label first. ax and bx are left to right positions; rtl mirrors them. */
    private void pieces(Canvas c, Item it, int k, float ax, float ay, Paint ap, float bx, float by, Paint bp, boolean cur, float l, float r) {
        int ka = Math.min(k, it.a.n), kb = Math.max(0, Math.min(it.b.n, k - it.a.n));
        float xa = rtl ? l + r - ax - it.a.w : ax, xb = rtl ? l + r - bx - it.b.w : bx;
        float ha = TypeDraw.draw(c, it.a, ka, xa, ay, ap, rtl);
        float hb = TypeDraw.draw(c, it.b, kb, xb, by, bp, rtl);
        if (!cur) return;
        if (ka < it.a.n || it.b.n == 0) TypeDraw.cursor(c, ha, ay, ap, cursorP, rtl);
        else TypeDraw.cursor(c, hb, by, bp, cursorP, rtl);
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas c) {
        if (pw == 0) layoutPanel();
        Ui.Theme t = Ui.T;
        // 2.46: on the cast section the dimming stays light, so the edges of the picture can be seen
        long nowS = android.os.SystemClock.uptimeMillis();
        dimE.set(section == CcModel.CAST ? 0.22f : 1f, nowS, GLIDE_MS, !effects);
        scrim.setColor(Ui.alpha(t.bg0, scrimA * fa.dim * dimE.value(nowS)));
        c.drawRect(0, 0, getWidth(), getHeight(), scrim);
        float g = fa.grow;
        if (g <= 0.001f) return;
        boolean full = g >= 0.999f;
        float gl = px + pw * (1f - g);
        float low = extraBottom();
        if (full) {
            Path panel = shape;
            if (low > py + ph) {
                // 2.55: the panel grows downward with the opening row, nothing above moves
                Ui.cut(tall, px, py, px + pw, low, Ui.px(30), Ui.px(10));
                panel = tall;
            }
            c.drawPath(panel, fill);
            c.drawPath(panel, edge);
        } else {
            // 2.4 flyout: the panel grows out of the right edge, its contents clipped to it
            Ui.cut(grown, gl, py, px + pw, py + ph, Ui.px(30), Ui.px(10));
            c.drawPath(grown, fill);
            c.drawPath(grown, edge);
            drawBrackets(c, tmpOut(gl - Ui.px(8), py - Ui.px(8), px + pw + Ui.px(8), py + ph + Ui.px(8)));
            c.save();
            c.clipRect(gl, py, px + pw, py + ph);
        }
        body(c, t);
        if (!full) c.restore();
        drawNoteFly(c);
        long nowA = android.os.SystemClock.uptimeMillis();
        if (volE.running(nowA) || brightE.running(nowA) || volGrabE.running(nowA) || brightGrabE.running(nowA) || art.moving(nowA) || castE.running(nowA) || dimE.running(nowA)) postInvalidateOnAnimation();
    }

    private int extraIndex() {
        int n = items.size() - 1;
        return extra != null && n >= 0 && items.get(n).kind == K_EXTRA ? n : -1;
    }

    private boolean onExtra() { return focus >= 0 && focus == extraIndex(); }

    private void hideExtra() {
        if (extra != null) extra.shown(false);
    }

    /** Where the open row ends, or 0 when it is not on screen. Also tells it whether it is shown and highlighted. */
    private float extraBottom() {
        if (extra == null) return 0f;
        int i = extraIndex();
        boolean here = i >= 0 && visibleItem(i) && !closing;
        extra.shown(here);
        if (!closing) extra.focus(here && i == focus, effects);
        if (i < 0 || !visibleItem(i)) return 0f;
        itemRect(i, extraRow);
        return extra.bottom(extraRow) + Ui.px(12);
    }

    private void drawExtra(Canvas c) {
        int i = extraIndex();
        if (i < 0 || !visibleItem(i)) return;
        prep(items.get(i));
        itemRect(i, extraRow);
        extra.draw(c, extraRow, glass.getColor(), glassEdge.getColor(), effects, RemoteUi.live(),
                reveal == null ? 1f : reveal.alpha(i + 1));
    }

    private final RectF out2 = new RectF();

    private RectF tmpOut(float l, float tp, float r, float b) { out2.set(l, tp, r, b); return out2; }

    /** Title, strip, tiles and footer. */
    private void body(Canvas c, Ui.Theme t) {
        float x0 = px + Ui.px(40), x1 = px + pw - Ui.px(40);
        float hy = py + Ui.px(62);
        // title: line 0
        la = reveal == null ? 1f : reveal.alpha(0);
        int tk = reveal == null ? titleP.n : Math.min(titleP.n, reveal.visible(0, titleP.n));
        float sl = slashW, tx = rtl ? x1 - titleP.w : x0 + sl;
        head.setColor(ca(t.a));
        c.drawText("//", rtl ? tx - sl : x0, hy, head);
        head.setColor(ca(t.text));
        float hx = TypeDraw.draw(c, titleP, tk, tx, hy, head, rtl);
        if (reveal != null && reveal.cursor(0)) TypeDraw.cursor(c, hx, hy, head, cursorP, rtl);
        float titleA = la;
        la = 1f;
        small.setColor(t.dim);
        c.drawText(tagP.s, rtl ? x0 : x1 - tagP.w, hy - Ui.px(3), small);
        float room = Ui.px(16);
        art.header(c, rtl ? x0 + tagP.w + room : tx + titleP.w + room, rtl ? tx - sl - room : x1 - tagP.w - room, py + Ui.px(46),
                android.os.SystemClock.uptimeMillis(), titleA);
        c.drawLine(x0, py + Ui.px(HEAD) - Ui.px(14), x1, py + Ui.px(HEAD) - Ui.px(14), rule);

        // section strip
        boolean ghost = !castTab && castE.value(android.os.SystemClock.uptimeMillis()) > 0.01f;
        for (int i = 0; i < tabs.length + (ghost ? 1 : 0); i++) {
            tabRect(i, tmp);
            int sec = i < tabs.length ? tabs[i] : CcModel.CAST;
            boolean cur = sec == section;
            boolean f = focus == CcLayout.STRIP && cur;
            Ui.cut(plate, tmp.left, tmp.top, tmp.right, tmp.bottom, Ui.px(10), Ui.px(3));
            if (cur) {
                bar.setColor(f ? t.a : Ui.alpha(t.a, 0.8f));
                c.drawPath(plate, bar);
                bar.setColor(t.a);
                if (f && RemoteUi.live()) {
                    // 2.24: the strip has focus, so the section gets a bold ring
                    hiEdge.setStrokeWidth(Math.max(3f, Ui.px(RemoteUi.FOCUS_SCALE * 2.5f)));
                    hiEdge.setColor(t.text);
                    c.drawPath(plate, hiEdge);
                    hiEdge.setColor(t.a);
                    hiEdge.setStrokeWidth(Math.max(1.5f, Ui.px(2.5f)));
                }
            } else {
                c.drawPath(plate, glassEdge);
            }
            tabP.setColor(cur ? t.bg0 : t.dim);
            String n = sectionName(sec, castMira);
            c.save();
            c.clipRect(tmp);
            c.drawText(n, tmp.centerX() - tabP.measureText(n) / 2f, tmp.centerY() + Ui.px(5), tabP);
            c.restore();
            if (f) drawBrackets(c, tmpOut(tmp.left - Ui.px(3), tmp.top - Ui.px(3), tmp.right + Ui.px(3), tmp.bottom + Ui.px(3)));
        }

        // the tiles, clipped to the grid area
        float gt = gridTop();
        c.save();
        c.clipRect(px, gt, px + pw, gt + Ui.px(ROW) * VIS_ROWS);
        for (int i = 0; i < items.size(); i++) {
            if (!visibleItem(i) || items.get(i).kind == K_EXTRA) continue;
            drawItem(c, t, i);
        }
        long nowG = android.os.SystemClock.uptimeMillis();
        if (nclear.active(nowG)) { for (int g = 0; g < gCount; g++) drawNoteGhost(c, t, g, nowG); }
        else if (gCount > 0) { gCount = 0; }
        c.restore();
        // scroll marks
        int total = rowStart[rows];
        if (total > VIS_ROWS) {
            float th = Ui.px(ROW) * VIS_ROWS, bh = Math.max(Ui.px(24), th * VIS_ROWS / total);
            float by = gt + (th - bh) * Math.min(1f, rowStart[Math.min(top, rows)] / (float) (total - VIS_ROWS));
            c.drawRect(px + pw - Ui.px(14), gt, px + pw - Ui.px(10), gt + th, barOff);
            c.drawRect(px + pw - Ui.px(14), by, px + pw - Ui.px(10), by + bh, bar);
        }

        // footer: the help sentence, then the controller hints. 2.55: it gives way to an open row that reaches it
        float hl = py + ph - Ui.px(52), fy = py + ph - Ui.px(22);
        boolean covered = extraBottom() > hl - Ui.px(26);
        drawExtra(c);
        if (covered) return;
        c.drawLine(x0, hl - Ui.px(26), x1, hl - Ui.px(26), rule);
        small.setColor(Ui.alpha(t.text, 0.86f));
        c.drawText(helpP.s, rtl ? x1 - helpP.w : x0, hl, small);
        small.setColor(t.dim);
        // 2.23: the hints follow the last input at every draw (InputTrack), not the key that opened the menu
        boolean gp = InputTrack.seen() ? InputTrack.gamepad() : gamepad;
        int gs = InputTrack.seen() && gp ? InputTrack.padStyle() : style;
        if (!gp && RemoteUi.live()) {
            // 2.24: key caps for a remote
            if (remoteHints == null || hintKey != RemoteUi.menuKey) {
                remoteHints = RemoteUi.hints(RemoteUi.C_CC, true, RemoteUi.menuKey);
                hintKey = RemoteUi.menuKey;
            }
            rbar.draw(c, remoteHints, x0, fy, x1, 1f);
            return;
        }
        String hint = gp ? (gs == InputMode.STYLE_SONY ? "CROSS SELECT   CIRCLE BACK   L1 R1 SECTIONS" : "A SELECT   B BACK   LB RB SECTIONS")
                : "OK SELECT   BACK CLOSE   LEFT RIGHT SECTIONS";
        c.drawText(hint, x0, fy, small);
    }

    private void drawItem(Canvas c, Ui.Theme t, int i) {
        Item it = items.get(i);
        prep(it);
        itemRect(i, tmp);
        boolean f = i == focus;
        int li = i + 1, units = it.a.n + it.b.n;
        int k = reveal == null ? units : Math.min(units, reveal.visible(li, units));
        la = reveal == null ? 1f : reveal.alpha(li);
        float slide = reveal == null ? 0f : reveal.slide(li) * Ui.u;
        boolean cur = reveal != null && reveal.cursor(li);
        if (la <= 0.001f) { la = 1f; return; }
        boolean padOff = padOff(it);
        float dis = (it.enabled && !padOff) || it.kind == K_HEADER || it.kind == K_EMPTY ? 1f : 0.4f;
        if (slide != 0f) { c.save(); c.translate(slide, 0); }
        float closeDy = 0f;
        if (it.kind == K_NOTE && it.fromTop == it.fromTop) {
            long nowC = android.os.SystemClock.uptimeMillis();
            if (nclear.active(nowC)) closeDy = nclear.closeY(nowC, it.fromTop, tmp.top) - tmp.top;
            else it.fromTop = Float.NaN;
        }
        if (closeDy != 0f) { c.save(); c.translate(0, closeDy); }
        float l = tmp.left, r = tmp.right;
        boolean tile = it.kind == K_BUTTON || it.kind == K_TOGGLE || it.kind == K_SLIDER;
        if (tile) {
            Ui.cut(plate, l, tmp.top, r, tmp.bottom, Ui.px(14), Ui.px(4));
            if (it.kind == K_TOGGLE && it.on) { c.drawPath(plate, lit); c.drawPath(plate, litEdge); }
            else { c.drawPath(plate, glass); c.drawPath(plate, glassEdge); }
        }
        if (f) {
            if (tile) { c.drawPath(plate, hi); }
            drawBrackets(c, tmp);
            if (RemoteUi.live()) {
                // 2.24: a bold ring so the focus is easy to find from the couch
                hiEdge.setStrokeWidth(Math.max(3f, Ui.px(RemoteUi.FOCUS_SCALE * 2.5f)));
                if (tile) c.drawPath(plate, hiEdge); else c.drawRect(l, tmp.top, l + Ui.px(6), tmp.bottom, hi);
                hiEdge.setStrokeWidth(Math.max(1.5f, Ui.px(2.5f)));
            }
        }
        float base = tmp.centerY() - (label.ascent() + label.descent()) / 2f;
        float lx = l + Ui.px(18), rx = r - Ui.px(18);
        label.setColor(ca(Ui.alpha(f ? t.text : Ui.alpha(t.text, 0.8f), dis)));
        value.setColor(ca(Ui.alpha(f || (it.kind == K_TOGGLE && it.on) ? t.a : t.dim, dis)));
        switch (it.kind) {
            case K_APP: {
                float s = tmp.height() - Ui.px(12), iy = tmp.top + Ui.px(6);
                IconCache.Icon ic = host.quickIcon(it.app.key);
                float iw = s;
                bmp.setAlpha(Math.round(255 * la));
                if (ic != null && ic.bmp != null && ic.banner) {
                    iw = s * 16f / 9f;
                    tmp2.set(lx, iy, lx + iw, iy + s);
                    c.drawBitmap(ic.bmp, null, tmp2, bmp);
                } else {
                    boolean plated = !IconCache.originalMode;
                    if (plated) {
                        Ui.cut(plate, lx, iy, lx + s, iy + s, s * 0.18f, s * 0.05f);
                        c.drawPath(plate, glass);
                        c.drawPath(plate, glassEdge);
                    }
                    if (ic != null && ic.bmp != null) {
                        float pad = plated ? s * 0.1f : 0f;
                        tmp2.set(lx + pad, iy + pad, lx + s - pad, iy + s - pad);
                        c.drawBitmap(ic.bmp, null, tmp2, bmp);
                    }
                }
                bmp.setAlpha(255);
                float tx2 = lx + iw + Ui.px(18);
                value.setColor(ca(it.app.foreground ? t.a : t.dim));
                pieces(c, it, k, tx2, base, label, rx - it.b.w, base, value, cur, tx2, rx);
                if (it.app.protectedApp) {
                    small.setColor(ca(t.dim));
                    c.drawText("PROTECTED", rtl ? lx : rx - small.measureText("PROTECTED"), tmp.bottom - Ui.px(8), small);
                    small.setColor(t.dim);
                }
                break;
            }
            case K_NOTE:
                value.setColor(ca(it.note.unread ? t.a : t.dim));
                pieces(c, it, k, lx, base, label, rx - it.b.w, base, value, cur, lx, rx);
                break;
            case K_EMPTY:
                small.setColor(ca(t.dim));
                pieces(c, it, k, lx, tmp.centerY() + Ui.px(6), small, lx, tmp.centerY() + Ui.px(6), small, cur, lx, rx);
                small.setColor(t.dim);
                break;
            case K_HEADER:
                small.setColor(ca(t.dim));
                pieces(c, it, k, lx, tmp.centerY() + Ui.px(6), small, rx - it.b.w, tmp.centerY() + Ui.px(6), small, cur, lx, rx);
                small.setColor(t.dim);
                break;
            case K_SLIDER:
                drawBox(c, t, it, k, cur, f, dis);
                break;
            case K_RANGE:
                drawRange(c, t, it, k, cur, f, base);
                break;
            case K_METERS:
                art.detail(c, tmp, android.os.SystemClock.uptimeMillis(), la);
                break;
            default:
                pieces(c, it, k, lx, base, label, rx - it.b.w, base, value, cur, lx, rx);
                if (it.icons != null) btIcons.draw(c, it.icons, rtl ? l + r - rx : rx, tmp.centerY(), Ui.px(28), rtl, ca(f || it.on ? t.a : t.dim));
                break;
        }
        if (padOff) {
            small.setColor(ca(t.dim));
            c.drawText(RemoteUi.TAG, rtl ? l + Ui.px(18) : r - Ui.px(18) - small.measureText(RemoteUi.TAG), tmp.bottom - Ui.px(8), small);
            small.setColor(t.dim);
        }
        if (closeDy != 0f) c.restore();
        if (slide != 0f) c.restore();
        la = 1f;
        label.setColor(t.text);
        value.setColor(t.a);
    }

    /** A volume or brightness box in tmp: the name, the control in its chosen style and the value. */
    private void drawBox(Canvas c, Ui.Theme t, Item it, int k, boolean cur, boolean f, float dis) {
        boolean bright = isBright(it.id);
        long now = android.os.SystemClock.uptimeMillis();
        int s = styleOf(it);
        boolean known = bright ? brightKnown : volError == null && !fixed;
        float v = known ? (bright ? brightE : volE).value(now) : -1f;
        float a = la * dis, l = tmp.left, r = tmp.right, cx = tmp.centerX();
        // 2.39: the grabbed look fades and closes in on OK, and runs backwards on the way out
        KnobMath.Ease ge = bright ? brightGrabE : volGrabE;
        ge.set(f && it.enabled && grab.holding() ? 1f : 0f, now, GLIDE_MS, !effects);
        float g = ge.value(now);
        if (g > 0.01f) drawGrab(c, t, g, la * g);
        if (s == KnobMath.KNOB) art.knob(c, tmp, v, knobCcw, a);
        else art.bar(c, tmp, Math.max(0f, v), s == KnobMath.VERTICAL, rtl, a);
        value.setColor(ca(Ui.alpha(f ? t.a : t.dim, dis)));
        float by = tmp.bottom - Ui.px(s == KnobMath.KNOB ? 38 : 30);
        pieces(c, it, k, cx - it.a.w / 2f, tmp.top + Ui.px(36), label, cx - it.b.w / 2f, by, value, cur, l, r);
        if (g > 0.01f) {
            String hint = "OK OR BACK TO LET GO";
            small.setColor(Ui.alpha(t.text, g * a));
            c.drawText(hint, cx - small.measureText(hint) / 2f, tmp.bottom - Ui.px(10), small);
            small.setColor(t.dim);
        }
    }

    /** 2.46: an OVERSCAN row: the name, a bar and the percent, with the boxes' grabbed ring. */
    private void drawRange(Canvas c, Ui.Theme t, Item it, int k, boolean cur, boolean f, float base) {
        float l = tmp.left, r = tmp.right;
        boolean held = f && grab.holding();
        if (held) drawGrab(c, t, 1f, la);
        Ui.cut(plate, l, tmp.top, r, tmp.bottom, Ui.px(14), Ui.px(4));
        if (!held) { c.drawPath(plate, glass); c.drawPath(plate, glassEdge); if (f) c.drawPath(plate, hi); }
        value.setColor(ca(f ? t.a : t.dim));
        pieces(c, it, k, l + Ui.px(18), base, label, r - Ui.px(18) - it.b.w, base, value, cur, l, r);
        float bl = l + (r - l) * 0.42f, br = l + (r - l) * 0.80f, my = tmp.centerY(), bh = Ui.px(5);
        if (rtl) { float x = bl; bl = l + r - br; br = l + r - x; }
        float v = (host.ccRange(it.id) - AirMath.OVER_MIN) / (float) (AirMath.OVER_MAX - AirMath.OVER_MIN);
        float knob = rtl ? br - (br - bl) * v : bl + (br - bl) * v;
        barOff.setColor(Ui.alpha(t.dim, 0.25f * la));
        c.drawRect(bl, my - bh / 2f, br, my + bh / 2f, barOff);
        bar.setColor(Ui.alpha(t.a, la));
        c.drawRect(rtl ? knob : bl, my - bh / 2f, rtl ? br : knob, my + bh / 2f, bar);
        c.drawRect(knob - Ui.px(5), my - Ui.px(16), knob + Ui.px(5), my + Ui.px(16), bar);
        bar.setColor(t.a);
        barOff.setColor(Ui.alpha(t.dim, 0.25f));
    }

    /** 2.39: the glowing ring of a grabbed box in tmp. g (0..1) moves it inward from the edge, alpha fades it. */
    private void drawGrab(Canvas c, Ui.Theme t, float g, float alpha) {
        float in = Ui.px(6) * g;
        Ui.cut(ring, tmp.left + in, tmp.top + in, tmp.right - in, tmp.bottom - in, Ui.px(12), Ui.px(4));
        ringFill.setColor(Ui.alpha(t.a, 0.18f * alpha));
        c.drawPath(ring, ringFill);
        ringGlow.setStrokeWidth(Math.max(4f, Ui.px(11)));
        ringGlow.setColor(Ui.alpha(t.a, 0.30f * alpha));
        c.drawPath(ring, ringGlow);
        ringEdge.setStrokeWidth(Math.max(2f, Ui.px(3.5f)));
        ringEdge.setColor(Ui.alpha(t.text, alpha));
        c.drawPath(ring, ringEdge);
    }

    private void drawBrackets(Canvas c, RectF r) {
        float a = Ui.px(14);
        c.drawLine(r.left, r.top, r.left + a, r.top, hiEdge);
        c.drawLine(r.left, r.top, r.left, r.top + a, hiEdge);
        c.drawLine(r.right, r.top, r.right - a, r.top, hiEdge);
        c.drawLine(r.right, r.top, r.right, r.top + a, hiEdge);
        c.drawLine(r.left, r.bottom, r.left + a, r.bottom, hiEdge);
        c.drawLine(r.left, r.bottom, r.left, r.bottom - a, hiEdge);
        c.drawLine(r.right, r.bottom, r.right - a, r.bottom, hiEdge);
        c.drawLine(r.right, r.bottom, r.right, r.bottom - a, hiEdge);
    }
}
