package com.nokoding.deck;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.tv.TvContract;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Deck: a D-pad and gamepad first HUD home screen. Single activity, plain framework views. */
public final class HomeActivity extends Activity implements Engine.Host, IconCache.Listener, TestScreen.Host {

    static final String STOCK_HOME = "com.google.android.apps.tv.launcherx";
    static final int Z_TOP = 0, Z_MAIN = 1, Z_DOCK = 2;
    /** The top bar buttons, left to right. NOTIFICATIONS can be turned off (2.40). */
    static final int TOP_NOTES = 0, TOP_NET = 1, TOP_SYS = 2;
    static final long LONG_MS = 550, TRAVEL_MS = 200, IDLE_MS = 120;
    static final int NONE = Integer.MIN_VALUE;
    static final int T_CONTROLS = 0, T_APPS = 1, T_SYSTEM = 2;   // 2.36: the tabs of SetupMap.TOPS

    // wheel geometry (design px)
    static final float WCX = 960, WCY = 470, CW = 560, CH = 315, WR = 860, STEP = 26f;
    static final int SLOTS = 9;
    // grid geometry
    static final int COLS = 5;
    static final float GX = 96, GY = 216, GW = 288, GH = 162, GPX = 360, GPY = 214;
    // custom color presets: primary h s v, secondary h s v
    static final String[] PRESET_NAMES = {"PICK", "NEON ROSE", "ACID", "DEEP SEA", "SUNSET", "ICE"};
    static final int[][] PRESETS = {
            null,
            {330, 82, 100, 271, 66, 97},
            {80, 90, 100, 150, 85, 90},
            {190, 90, 100, 230, 70, 100},
            {20, 90, 100, 340, 80, 100},
            {200, 20, 100, 210, 60, 90}};

    private static boolean guardInstalled;

    SharedPreferences prefs;
    AppStore store;
    IconCache icons;
    Engine engine;
    Sounds sounds;
    Gyro gyro;
    Pad pad;
    final HumModel hum = new HumModel();
    final Handler h = new Handler(Looper.getMainLooper());
    private ExecutorService work;
    private boolean safeMode, destroyed, resumed, iconsReleased, refreshing, refreshAgain;
    private long lastRefresh;

    // settings
    boolean grid, reduce, lite, clock24, showHidden, showAll, statsOn, gyroOn, panFollow, stickRight;
    // 2.7 settings: clock seconds and second clock, wallpaper, screensaver
    boolean clockSec, saverMotion, saverStats;
    String clock2 = "";
    String wallSel = Wallpapers.SKYLINE;
    int saverStyle = DreamRules.CLOCK_AND_WALLPAPER, saverDim = DreamRules.DIM_DEFAULT;
    int themeIdx, volume;
    String packName;
    final int[] custom = new int[6];
    boolean hapticsOn, humOn, lightPulse, pointerFx, hideCursor;
    // 2.1 settings
    boolean gyroFollow, themedCursor, recentsOn, recentsSystem, psSeen;
    int recentsCount, playerLedMode;
    // 2.2 settings
    int stickSpeed = StickRoute.DEFAULT_SPEED, gyroStrength = 100;
    String iconPack = "";
    private final StickRoute.Limiter spinLimit = new StickRoute.Limiter();
    /** 2.2 full screen controller test (gamepad or gyro), or null. It gets every input while open. */
    TestScreen test;
    private String testRow = "";
    /** 2.6: where closeTest goes instead of back to PAD (the remap screens). Set after showTest, cleared when the test goes. */
    private Runnable testBack;
    // 2.6 button remap: Deck's own copy of the decision (the overlay service has the other, for other apps)
    private RemapGate remapGate;
    /** 2.9 combos: two held buttons run an action. Checked before the single button rules. */
    private ComboGate comboGate;
    private SharedPreferences.OnSharedPreferenceChangeListener remapListener;
    private KeyEvent remapSwapped;
    private android.hardware.input.InputManager.InputDeviceListener testDevices;
    /** 2.3 gyro calibration: saved per controller. calFromTest: return to the gyro test after it. */
    GyroCalStore calStore;
    private boolean calFromTest;
    // 2.3 options flyout animation: one spec for every menu, its values in prefs under anim.flyout.KEY
    AnimSpec anim;
    private AnimSpec.Store animStore;
    final TickScheduler typeTicks = new TickScheduler();
    HudToast hudToast;
    /** The tile or chip whose icon is flying in the open flyout (it fades while the icon is away). */
    private View flySource;
    private final TextReveal.Params scratchText = new TextReveal.Params(), scratchConfirm = new TextReveal.Params();
    private final FlyoutAnim.Params scratchFly = new FlyoutAnim.Params();
    private final RectF flyRect = new RectF();
    private boolean pushedBack;
    final Panel.Fx typeFx = rate -> { if (sounds != null) sounds.play(SoundMap.TYPE_TICK, rate); };
    private String iconZipStatus = "NO ICON ZIPS INSTALLED THIS RUN";
    Recents recents = new Recents();
    private List<Recents.Entry> sysEntries;
    private boolean usageGranted;
    private String dockSig = "";
    QuickMenu quick;
    /** 2.4: a quick menu playing its close (text clears, panel retracts), removed when gone. */
    private QuickMenu quickOut;
    Rule dockRule;
    File iconsDir;
    private String zipStatus = "NO ZIPS INSTALLED THIS RUN";
    private PadReport report;
    int rumble, feel, lightMode, lightBright, pointerStrength, glowSize;
    final int[] lightHsv = new int[3];
    // pointer (DualSense touchpad cursor, mouse): hover to focus, click, scroll
    private boolean cursorIn, pointerAnim;
    private float cursorX, cursorY, scrollAcc;
    private int pointerEvents;
    private long lastButtonPress = -100000;
    private final float[] push = new float[2];
    private final RectF hit = new RectF();
    CursorGlow glow;

    // views
    Abs root, wheelBox, gridBox, gridInner;
    Panorama pano;
    /** 2.7: the wallpaper pack drawn over the panorama (visible only while a pack is loaded). */
    WallpaperView wall;
    VideoLayer videoLayer;
    HudView hud;
    StatsView stats;
    HudText focusLabel, status, clock, clock2v, date, title, sub, empty;
    Chip netBtn, sysBtn, notesBtn;
    final ArrayList<Chip> dock = new ArrayList<>();
    final TileView[] slots = new TileView[SLOTS];
    final ArrayList<TileView> gridTiles = new ArrayList<>();
    FocusFrame frame;
    Panel panel;

    // state
    ArrayList<AppStore.App> list = new ArrayList<>();
    int zone = Z_MAIN, mainIdx, wheelTarget, topIdx = TOP_NET, dockIdx, gridFirstRow = -1;
    Spring wheelPos, tiltX, tiltY, gridScroll, offX, offY;
    final PanModel pan = new PanModel();
    private final RectF tr = new RectF(), cur = new RectF(), from = new RectF();
    private long tweenStart = -100000;
    private boolean frameSnap = true, lockArmed;
    private float tRotX, tRotY, tCam;
    private String mainTag = "";
    private ArrayList<AppStore.App> scanCache;

    // input
    int mode = InputMode.REMOTE, glyphStyle = InputMode.STYLE_GENERIC, padId = -1;
    private long lastInput;
    private boolean keyHeld;
    private boolean okTracking, okLong, backTracking, backLong;
    private long okDown, backDown;
    final StickDial dial = new StickDial();
    private int navDx, navDy;

    private SimpleDateFormat fmtDate;
    private TimeZone tz = TimeZone.getDefault();
    private final char[] clockBuf = new char[ClockFmt.MAX_CHARS];
    private long dateMinute = -1;
    // 2.7 wallpaper: one decoded wallpaper at a time
    File wallDir;
    private WallpaperSpec wallSpec;
    private AnimSpec wallOpts;
    private PrefStore wallStore;
    private int wallGen;
    private boolean wallReleased;
    String wallStatus = "BUILT-IN SKYLINE";
    private String wallZipStatus = "NO WALLPAPER ZIPS INSTALLED THIS RUN";
    private Panel.Row wallStatRow;
    private Panel wallStatPanel;
    // 2.7 screensaver preview inside Deck (the real one is DeckDream)
    private DreamRoot preview;
    private boolean previewFromTests;   // 2.36: DREAM NOTE TEST goes back to TESTS
    private boolean saverPageMissing;
    private ActivityManager am;
    private BroadcastReceiver pkgReceiver;
    private String link = "OFF";

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("deck", MODE_PRIVATE);
        TutorialModel.airPlay(AirControl.available(this));
        InputWatch.init(prefs);
        installCrashGuard(prefs);
        // 2.29: the LINK LOG notes why this process started, and LINK KEEP ALIVE looks at the settings (opening Deck is a start path too)
        try { LinkLog.processStart(this, "HOME SCREEN"); LinkKeep.get(this).request("home screen opened"); } catch (Throwable ignored) {}
        earlyCmd(getIntent());
        // 2.8: a game profile left the display changed (Deck was killed): undo it before anything else
        try { ProfileRunner.get(this).startupRestore(); } catch (Throwable ignored) {}
        calStore = new GyroCalStore(prefs);
        animStore = new AnimSpec.Store() {
            @Override public String get(String k) { try { return prefs.getString(k, null); } catch (Throwable t) { return null; } }
            @Override public void put(String k, String v) { prefs.edit().putString(k, v).apply(); }
            @Override public void remove(String k) { prefs.edit().remove(k).apply(); }
        };
        if (shouldSafeMode()) {
            showSafeMode();
            return;
        }
        UpdateService.get(this).keepApk();   // 2.40: one previous APK stays for ROLL BACK
        AdbAutoConnect.onStart(this);   // 2.36: reconnect Deck's own adb client if it has paired before, off this thread
        readSettings();
        remapInit();
        Ui.loadFonts(getAssets());
        initMetrics();
        store = new AppStore(this, prefs);
        icons = new IconCache(this);
        icons.setListener(this);
        try {
            File ext = getExternalFilesDir(null);
            iconsDir = ext == null ? null : new File(ext, "icons");
        } catch (Throwable t) {
            iconsDir = null;
        }
        icons.overrideDir = iconsDir;
        try {
            File ext2 = getExternalFilesDir(null);
            wallDir = ext2 == null ? null : new File(ext2, "wallpapers");
            ControllerDraw.modelsDir = ext2 == null ? null : new File(ext2, "models");
            if (ControllerDraw.modelsDir != null) ControllerDraw.modelsDir.mkdirs();   // 2.17: so adb push has a folder
            PackHost.get(this).fixModels();   // 2.26: the gyro test reads the active preset's models, if it has any
            final android.content.res.AssetManager am = getAssets();
            ModelObj.bundled = name -> am.open("models/" + name);   // 2.18: the models that ship in the app
        } catch (Throwable t) {
            wallDir = null;
        }
        wallStore = new PrefStore(prefs);
        PackHost.listener = this::packsChanged;   // 2.26: a phone switched the preset
        icons.iconPack = iconPack;
        icons.overrideOff = new HashSet<>(OrderList.splitSet(prefs.getString("iconOff", "")));
        IconCache.originalMode = prefs.getInt("iconMode", 0) == 1;
        engine = new Engine(this);
        sounds = new Sounds(this);
        sounds.master = volume / 100f;
        sounds.mute = prefs.getBoolean("mute", false);
        if (Build.VERSION.SDK_INT >= 31) {
            try { gyro = new Gyro(); gyro.follow = gyroFollow; gyro.filter.scale = gyroStrength / 100f; gyro.store = calStore; } catch (Throwable t) { gyro = null; }
            try { pad = new Pad(); } catch (Throwable t) { pad = null; }
        }
        am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        work = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(() -> {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                r.run();
            }, "deck-work");
            t.setDaemon(true);
            return t;
        });
        String focusKey;
        if (saved != null) {
            focusKey = saved.getString("focusKey");
            zone = saved.getInt("zone", Z_MAIN);
        } else {
            focusKey = prefs.getString("lastKey", null);
        }
        if (!store.loadCached()) {
            try { store.apply(AppStore.query(this, showAll, store.extras), new ArrayList<AppStore.Input>()); } catch (Throwable ignored) {}
        }
        buildUi();
        rebuildLists(focusKey);
        registerPackageReceiver();
        prepareIconFolder();
        prepareWallpaperFolder();
        handleCmd(getIntent());
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (safeMode) return;
        engine.start();
        if (iconsReleased) {
            iconsReleased = false;
            rebindIcons();
        }
        if (wallReleased && preview == null) {
            wallReleased = false;
            applyWallpaper();
        }
        // 2.33: a picture of the screensaver is waiting (CROSS FADE): it covers Deck and fades away. 2.32: the screensaver faded to black and woke, so Deck fades in.
        try {
            if (root != null && preview == null) {
                long nowMs = SystemClock.uptimeMillis();
                if (!beginShot(DreamShot.claim(nowMs)) && DreamHandoff.claim(nowMs)) beginHomeFade();
            }
        } catch (Throwable ignored) {}
        // 2.4: the PS overlay records launches too, so pick up its writes
        try { recents = Recents.load(prefs.getString("recents", "")); } catch (Throwable ignored) {}
        refresh(false);
        h.removeCallbacks(soundInit);
        h.postDelayed(soundInit, 400);
    }

    private final Runnable soundInit = () -> {
        if (destroyed || sounds == null) return;
        sounds.ensure();
        installZips(false, false, () -> {});
        installIconZips(false);
        installWallpaperZips(false);
    };

    /**
     * 2.2: unpacks new icon pack zips in files/icons on the worker thread, then reloads icons.
     * pick = true (deck_cmd reload_icons): if exactly one new pack came in, switch to it.
     */
    private void installIconZips(final boolean pick) { installIconZips(pick, null); }

    private void installIconZips(final boolean pick, final Runnable after) {
        final File dir = iconsDir;
        if (work == null || dir == null) { reloadIcons(); if (after != null) after.run(); return; }
        try {
            work.execute(() -> {
                ArrayList<PackZip.Result> rs = null;
                try { rs = IconPacks.installZips(dir); } catch (Throwable ignored) {}
                final ArrayList<PackZip.Result> res = rs == null ? new ArrayList<PackZip.Result>() : rs;
                h.post(() -> {
                    if (destroyed) return;
                    int okN = 0;
                    String only = null;
                    StringBuilder st = new StringBuilder();
                    for (PackZip.Result r : res) {
                        if (st.length() > 0) st.append("  //  ");
                        if (r.ok) { okN++; only = r.name; st.append("INSTALLED ").append(r.name.toUpperCase(Locale.ROOT)).append(" (").append(r.files).append(" ICONS)"); }
                        else st.append(r.zip.toUpperCase(Locale.ROOT)).append(": ").append(r.error);
                    }
                    if (st.length() > 0) iconZipStatus = st.toString();
                    if (pick && okN == 1 && !only.equals(iconPack)) {
                        setIconPack(only);
                        toast("Icon pack " + only + " installed and selected");
                    } else if (okN > 0) {
                        toast(okN == 1 ? "Icon pack " + only + " installed" : okN + " icon packs installed");
                    } else if (!res.isEmpty()) {
                        toast("Icon pack zip failed: " + res.get(0).error);
                    }
                    if (okN > 0 || pick || after != null) reloadIcons();
                    if (after != null) after.run();
                });
            });
        } catch (Throwable t) {
            reloadIcons();
            if (after != null) after.run();
        }
    }

    private void setIconPack(String name) {
        iconPack = name == null ? "" : name;
        prefs.edit().putString("iconPack", iconPack).apply();
        if (icons != null) icons.iconPack = iconPack;
    }

    /**
     * Unpacks new zips on the worker thread, then reloads the current pack if needed.
     * pick = true (from deck_cmd): if exactly one new pack came in, switch to it.
     * 2.42: ask = true (the person asked for a reload): a pack that needs its sounds matched opens the review.
     */
    private void installZips(final boolean pick, final boolean ask, final Runnable after) {
        if (work == null || sounds == null) return;
        try {
            work.execute(() -> {
                ArrayList<PackZip.Result> rs = null;
                try { rs = sounds.installZips(); } catch (Throwable ignored) {}
                ArrayList<String> w = null;
                try { w = SmartPacks.waiting(sounds.packsDir()); } catch (Throwable ignored) {}
                final ArrayList<String> waiting = w == null ? new ArrayList<String>() : w;
                final ArrayList<PackZip.Result> res = rs == null ? new ArrayList<PackZip.Result>() : rs;
                h.post(() -> {
                    if (destroyed || sounds == null) return;
                    boolean reloadCurrent = false;
                    String only = null;
                    int okN = 0;
                    StringBuilder st = new StringBuilder();
                    for (PackZip.Result r : res) {
                        if (st.length() > 0) st.append("  //  ");
                        if (r.ok) {
                            okN++;
                            only = r.name;
                            if (r.name.equals(packName)) reloadCurrent = true;
                            st.append("INSTALLED ").append(r.name.toUpperCase(Locale.ROOT)).append(" (").append(r.files).append(" FILES)");
                        } else {
                            st.append(r.zip.toUpperCase(Locale.ROOT)).append(": ").append(r.error);
                        }
                    }
                    if (st.length() > 0) zipStatus = st.toString();
                    if (pick && okN == 1 && only != null && !only.equals(packName)) {
                        packName = only;
                        prefs.edit().putString("soundPack", packName).apply();
                        toast("Sound pack " + only + " installed and selected");
                        reloadCurrent = true;
                    } else if (okN > 0) {
                        toast(okN == 1 ? "Sound pack " + only + " installed" : okN + " sound packs installed");
                    } else if (!res.isEmpty()) {
                        toast("Sound pack zip failed: " + res.get(0).error);
                    }
                    if (reloadCurrent || !packName.equals(sounds.pack) || pick) sounds.loadPack(packName, pick || okN > 0);
                    after.run();
                    // 2.42: the new pack first, else the first one still waiting
                    String match = only != null && waiting.contains(only) ? only : null;
                    if (ask && match == null && !waiting.isEmpty()) match = waiting.get(0);
                    if (match == null) return;
                    if (ask && root != null && test == null && !ccUp()) openSoundMatch(match);
                    else toast("Sound pack " + match + " needs its sounds matched. Open Install pack.");
                });
            });
        } catch (Throwable t) {
            after.run();
        }
    }

    /** 2.47: Deck's home while it is in front, for the PS menu service and the casting bridge. */
    @android.annotation.SuppressLint("StaticFieldLeak")
    static HomeActivity front;
    /** 2.53: a paired phone asked for the ADB LAB to be opened. It only opens the screen. */
    static boolean wantAdbLab;

    @Override
    protected void onResume() {
        super.onResume();
        if (safeMode) return;
        resumed = true;
        front = this;
        if (PsService.live != null) PsService.live.homeResumed();
        musicIdle = SystemClock.uptimeMillis();   // 2.49
        h.removeCallbacks(musicAfter);
        h.postDelayed(musicAfter, 5000);
        h.post(this::showWifiAsk);
        // 2.33: if Deck was only paused (not stopped) behind the screensaver, onStart did not run, so the picture is claimed here
        try { if (root != null && preview == null && !shotRun.active() && DreamShot.pending()) beginShot(DreamShot.claim(SystemClock.uptimeMillis())); } catch (Throwable ignored) {}
        try {   // 2.31 software dim: inside Deck the layer is Deck's own when the overlay service is off
            DimHub dh = DimHub.get(this);
            if (!dh.started()) dh.start();
            if (dimDeck == null) dimDeck = new DimInDeck(this);
            dh.attachDeck(dimDeck);
            dh.onScreen(true);
            dimIn.load(dh, stickVol.holdKey);
            dh.deckListener = this::loadTouchVol;
            dh.offerListener = () -> openNightTest(true);
        } catch (Throwable ignored) {}
        NoteHub.get(this).homeBadge = this::updateNoteBadge;
        updateNoteBadge();   // 2.28: a held PS menu key over a toast opens the control center here
        if (prefs != null) PerfRunner.bundleHome(this, prefs);   // 2.17: a game profile's volume goes back when you return to Deck
        refreshFormats();
        h.removeCallbacks(clockTick);
        h.removeCallbacks(statusTick);
        h.removeCallbacks(statsTick);
        if (wall != null) wall.setRunning(true);
        clockTick.run();
        statusTick.run();
        statsTick.run();
        h.removeCallbacks(stable);
        h.postDelayed(stable, 15000);
        syncFromPrefs();
        if (!offerScheduled) { offerScheduled = true; h.postDelayed(this::maybeOfferTutorial, 2500); }
        syncMode(null);   // 2.23: the overlay service saw the last key while another app was in front
        updateGyro();
        updatePad();
        refreshRecents();
        if (test != null) test.resume();
        ProfileRunner.get(this).setDeckUi(profileUi);
        CodeBoard.home(this, codeScreen);   // 2.46: a waiting AirPlay code shows in full here
        askForCode();
        UpdateService.get(this).onHome(true);   // 2.25: a due update check, and a ready update
        if (wantAdbLab) {   // 2.53
            wantAdbLab = false;
            h.postDelayed(() -> { if (resumed && root != null && test == null && preview == null) openAdbHome(null); }, 300);
        }
    }

    /** 2.46: one OVERSCAN slider of CASTING, ADVANCED, in percent. */
    private void overscanRow(Panel p, Panel.Row unset, String key) {
        final Panel.Row row = p.add(unset.slider(AirMath.OVER_MIN, AirMath.OVER_MAX, 1,
                AirMath.clampOver(prefs.getInt(key, AirMath.OVER_NORMAL))));
        row.change(() -> {
            prefs.edit().putInt(key, AirMath.clampOver(row.val)).apply();
            AirControl.sync(this, prefs);
        });
    }

    private boolean codePushed;

    /** 2.46: the full AirPlay code screen on Deck's home. */
    private final CodeBoard.Spot codeScreen = new CodeBoard.Spot() {
        private CodeView view;

        @Override
        public boolean show(String digits, String who) {
            if (root == null) return false;
            if (view == null || view.leavingNow() || view.getParent() != root) {
                drop();
                view = new CodeView(HomeActivity.this, true);
                root.put(view, 0, 0, 1920, 1080);
            }
            view.bringToFront();
            view.present(digits, who, false, prefs.getBoolean("reduce", false));
            return true;
        }

        @Override
        public void hide() {
            final CodeView v = view;
            if (v != null) v.leave(() -> {
                if (view == v) drop();
            });
        }

        private void drop() {
            if (view != null && view.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) view.getParent()).removeView(view);
            view = null;
        }

        @Override
        public void armed(boolean on) {
        }

        @Override
        public void finishAnimation() {
            if (view != null) view.finishAnimation();
        }
    };

    /** A code asked while Deck's main process was not there to hear it: the receiver says it again. */
    // ------------------------------------------------------------------ 2.46 TYPE A NAME

    private NameBox nameBox;

    private void typeName() {
        if (root == null || nameBox != null) return;
        nameBox = new NameBox(this, AirControl.name(prefs), reduce, typed -> {
            nameBox = null;
            String n = AirConfig.typedName(typed);
            if (n == null || destroyed) return;
            prefs.edit().putString(AirConfig.P_NAME, n).apply();
            AirControl.sync(this, prefs);   // the receivers start again under the new name
            h.post(() -> { if (!destroyed && panel != null) openSetup(SetupMap.CASTING, "TYPE A NAME"); });
        });
        root.addView(nameBox, new Abs.LP(0, 0, Ui.W, Ui.H));
    }

    /** 2.47: the password of the Wi Fi network picked in the control center. */
    void showWifiAsk() {
        if (root == null || nameBox != null || safeMode) return;
        final String[] ask = WifiHost.takeAsk();
        if (ask != null) wifiBox(ask[0], ask[1], "PASSWORD FOR " + ask[0]);
    }

    private void wifiBox(String ssid, String type, String title) {
        InputWatch.secret = true;
        nameBox = NameBox.password(this, title, reduce, typed -> {
            nameBox = null;
            InputWatch.secret = false;
            if (typed == null || destroyed) return;
            if (!WifiPlan.passwordOk(typed)) {
                h.postDelayed(() -> { if (!destroyed && nameBox == null) wifiBox(ssid, type, "A PASSWORD HAS 8 TO 63 CHARACTERS"); }, 200);
                return;
            }
            toast("SWITCHING TO " + ssid);
            WifiHost.join(this, ssid, type, typed, this::toast, () -> startFirst(new Intent(Settings.ACTION_WIFI_SETTINGS), new Intent(Settings.ACTION_SETTINGS)));
        });
        root.addView(nameBox, new Abs.LP(0, 0, Ui.W, Ui.H));
    }

    private void askForCode() {
        AirControl.event(this, AirControl.EVENT_ASK, null);
    }

    /** 2.8: the control center in the PS overlay writes some switches to prefs while another app is in front. */
    private void syncFromPrefs() {
        try {
            boolean g = prefs.getBoolean("gyro", true);
            if (g != gyroOn) { gyroOn = g; }
            boolean rd = prefs.getBoolean("reduce", false);
            if (rd != reduce) { reduce = rd; applyEffects(); }
            RemoteBar.load(prefs);
            applyRemoteUi();
            if (sounds != null) sounds.mute = prefs.getBoolean("mute", false);
            loadTouchVol();
            AirControl.sync(this, prefs);   // 2.44: ALWAYS ON comes back here if Android stopped the receiver
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onPause() {
        if (front == this) front = null;
        showHeldMirror(0);
        ProfileRunner.get(this).setDeckUi(null);
        stickVol.release();   // the up of a held key goes to whatever comes to the front
        try { DimHub dh = DimHub.get(this); dimIn.release(dh); if (dimDeck != null) dh.detachDeck(dimDeck); dh.deckListener = null; dh.offerListener = null; } catch (Throwable ignored) {}
        NoteHub.get(this).homeBadge = null;
        CodeBoard.homeGone(codeScreen);
        if (nameBox != null) nameBox.close(null);
        super.onPause();
        if (safeMode) return;
        resumed = false;
        finishHomeFade();   // 2.32
        finishShot();   // 2.33
        UpdateService.get(this).onHome(false);   // 2.25: a game or video may be in front now, so no install by itself
        if (preview != null) stopPreview(false);
        if (wall != null) wall.setRunning(false);
        h.removeCallbacks(clockTick);
        h.removeCallbacks(statusTick);
        h.removeCallbacks(statsTick);
        h.removeCallbacks(musicAfter);
        h.removeCallbacks(stable);
        h.removeCallbacks(navRepeat);
        navDx = 0;
        navDy = 0;
        keyHeld = false;
        h.removeCallbacks(remapTick);
        if (comboGate != null) comboGate.reset();
        if (remapGate != null) remapGate.reset();   // the up of a held button would go to the app we are leaving
        if (gyro != null) gyro.stop();
        if (pad != null) pad.detach();
        cursorIn = false;
        AppStore.App a = focusedApp();
        if (a != null) prefs.edit().putString("lastKey", a.key).apply();
        if (report != null) { report.close(); report = null; }
        if (test != null) test.pause();   // sensor listeners only while the test is on screen
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (safeMode) return;
        engine.stop();
        releaseWallpaper();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        try { if (dimDeck != null) DimHub.get(this).forgetDeck(dimDeck); } catch (Throwable ignored) {}   // 2.47
        try { finishShot(); } catch (Throwable ignored) {}   // 2.33
        PackHost.listener = null;
        h.removeCallbacksAndMessages(null);
        try { if (remapListener != null) prefs.unregisterOnSharedPreferenceChangeListener(remapListener); } catch (Throwable ignored) {}
        if (!safeMode) {
            try { if (pkgReceiver != null) unregisterReceiver(pkgReceiver); } catch (Throwable ignored) {}
            if (engine != null) engine.stop();
            if (icons != null) icons.shutdown();
            if (work != null) work.shutdownNow();
            if (sounds != null) sounds.release();
            if (gyro != null) gyro.stop();
            if (pad != null) pad.detach();
            if (stats != null) stats.detach();
            if (test != null) removeTest();
        }
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (safeMode) return;
        AppStore.App a = focusedApp();
        if (a != null) out.putString("focusKey", a.key);
        out.putInt("zone", zone);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (earlyCmd(intent)) {
            if (!safeMode && root != null) goTopLevel();
            return;
        }
        if (safeMode || root == null) return;
        if (handleCmd(intent)) return;
        // Home pressed while we are in front (MAIN + HOME, delivered here because of singleTask):
        // close overlays and return to the top level view. Other relaunches do the same.
        goTopLevel();
    }

    /** Close the quick menu and any panel, put focus back on the apps. */
    private void goTopLevel() {
        if (nameBox != null) nameBox.close(null);
        if (preview != null) stopPreview(false);
        if (test != null) removeTest();
        if (quick != null) closeQuick(false);
        if (panel != null) { panel.onBack = null; panel.afterClose = null; closePanel(); }
        if (!list.isEmpty() && zone != Z_MAIN) setZone(Z_MAIN, 0, 0);
    }

    /** deck_cmd extra from adb (see DeckCmd). Unknown values are ignored. @return true if handled. */
    private boolean handleCmd(Intent intent) {
        if (intent == null || safeMode) return false;
        String v;
        try {
            v = intent.getStringExtra(DeckCmd.EXTRA);
        } catch (Throwable t) {
            return false;
        }
        int cmd = DeckCmd.parse(v);
        try { intent.removeExtra(DeckCmd.EXTRA); } catch (Throwable ignored) {}
        switch (cmd) {
            case DeckCmd.RELOAD_PACKS:
                if (sounds != null) { sounds.ensure(); installZips(true, true, () -> {}); }
                return true;
            case DeckCmd.RELOAD_ICONS:
                installIconZips(true);
                toast("Icons reloaded");
                return true;
            case DeckCmd.RELOAD_WALLPAPERS:
                // 2.7: unpack new wallpaper zips and reload the wallpaper
                installWallpaperZips(true);
                toast("Wallpapers reloaded");
                return true;
            case DeckCmd.RELOAD_THEMES:
                // 2.17: a theme file was pushed with adb; nothing is applied until it is loaded in the theme editor
                toast(ThemeStore.list(themesDir()).size() + " theme files found. Load one in Setup → SYSTEM → LOOK → ADVANCED → THEME EDITOR.");
                return true;
            case DeckCmd.RESTORE_DISPLAY:
                return true;   // 2.8: handled by earlyCmd
            case DeckCmd.EXIT_GAME: {
                // 2.12: from a phone, when a game is on screen
                String r = PerfRunner.exitGame(this, prefs, null);
                toast(r == null ? "No game to exit" : "Closing the game");
                return true;
            }
            case DeckCmd.OPEN_TUTORIAL:
                // 2.9: the tutorial, from a phone
                if (root == null) return true;
                if (test != null) removeTest();
                if (quick != null) closeQuick(false);
                openTutorial(false);
                return true;
            case DeckCmd.PREVIEW_SAVER:
                // 2.7: the screensaver preview, so it can be tried from a phone
                if (root == null) return true;
                if (test != null) removeTest();
                if (quick != null) closeQuick(false);
                startPreview();
                return true;
            case DeckCmd.OPEN_INPUTS:
                // 2.6: a remapped button that opens the TV inputs list
                if (root == null) return true;
                if (test != null) removeTest();
                if (quick != null) closeQuick(false);
                openInputs();
                return true;
            case DeckCmd.OPEN_SETUP:
                // 2.4: OPEN SETUP in the PS overlay menu
                if (root == null) return true;
                if (test != null) removeTest();
                if (quick != null) closeQuick(false);
                openSettings(T_CONTROLS, null);
                return true;
            case DeckCmd.EXPORT_SETTINGS:
                toast(UpdateService.get(this).exportSettings() ? "Settings saved to files/backup" : "Could not save the settings");
                return true;
            case DeckCmd.IMPORT_SETTINGS: {
                // 2.40: after a reinstall, docs/updates.md
                int got = UpdateService.get(this).importSettings();
                if (got < 0) { toast("No settings file in files/backup"); return true; }
                toast(got + " settings read. Visor restarts");
                h.postDelayed(() -> {
                    // a new process, so nothing keeps the old values
                    startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                    Process.killProcess(Process.myPid());
                }, 1200);
                return true;
            }
            case DeckCmd.OPEN_UPDATES:
                // 2.36: OK on the new version note
                if (root == null) return true;
                if (test != null) removeTest();
                if (quick != null) closeQuick(false);
                openUpdates(null);
                return true;
            default:
                return false;
        }
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (safeMode) return;
        h.post(this::checkSize);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (safeMode || icons == null) return;
        if (level >= TRIM_MEMORY_BACKGROUND) {
            releaseIcons();
            if (sounds != null) sounds.release();
        } else if (level >= TRIM_MEMORY_UI_HIDDEN || level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL) {
            icons.trimHalf();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        if (safeMode || icons == null) return;
        if (resumed) icons.trimHalf(); else releaseIcons();
    }

    private final Runnable stable = () -> {
        try { prefs.edit().putInt("crashN", 0).apply(); } catch (Throwable ignored) {}
    };

    // ------------------------------------------------------------------ settings

    private void readSettings() {
        grid = "grid".equals(prefs.getString("layout", "wheel"));
        themeIdx = Math.max(0, Math.min(Ui.THEMES.length - 1, prefs.getInt("theme", 0)));
        clock24 = prefs.getBoolean("clock24", false);
        clockSec = prefs.getBoolean("clockSec", false);
        clock2 = prefs.getString("clock2", "");
        if (clock2 == null || ClockFmt.zoneIndex(clock2) < 0) clock2 = "";
        wallSel = Wallpapers.normalize(prefs.getString("wallpaper", Wallpapers.SKYLINE));
        saverStyle = DreamRules.clampStyle(prefs.getInt("saverStyle", DreamRules.CLOCK_AND_WALLPAPER));
        saverDim = DreamRules.clampDim(prefs.getInt("saverDim", DreamRules.DIM_DEFAULT));
        saverMotion = prefs.getBoolean("saverMotion", true);
        saverStats = prefs.getBoolean("saverStats", false);
        reduce = prefs.getBoolean("reduce", false);
        RemoteBar.load(prefs);   // 2.24 remote mode UI and remote menu key
        showHidden = prefs.getBoolean("showHidden", false);
        showAll = prefs.getBoolean("showAll", false);
        statsOn = prefs.getBoolean("stats", true);
        gyroOn = prefs.getBoolean("gyro", true);
        ModelObj.lightDetail = prefs.getBoolean("modelLight", true);   // LIGHT (12,000 triangles) unless the user chose FULL
        panFollow = !"opposite".equals(prefs.getString("panDir", "follow"));
        stickRight = !"left".equals(prefs.getString("stick", "right"));
        volume = Math.max(0, Math.min(100, prefs.getInt("volume", 70)));
        packName = prefs.getString("soundPack", "");
        if (packName == null) packName = "";
        int[] def = PRESETS[1];
        String[] k = {"cAh", "cAs", "cAv", "cBh", "cBs", "cBv"};
        for (int i = 0; i < 6; i++) custom[i] = prefs.getInt(k[i], def[i]);
        hapticsOn = prefs.getBoolean("haptics", true);
        humOn = prefs.getBoolean("hum", true);
        rumble = prefs.getInt("rumble", 50);
        feel = Math.max(0, Math.min(2, prefs.getInt("feel", HapticPatterns.CRISP)));
        lightMode = Math.max(0, Math.min(2, prefs.getInt("lightMode", 1)));
        lightBright = prefs.getInt("lightBright", 60);
        lightPulse = prefs.getBoolean("lightPulse", true);
        pointerFx = prefs.getBoolean("pointerFx", true);
        hideCursor = prefs.getBoolean("hideCursor", false);
        pointerStrength = prefs.getInt("pointerStrength", 70);
        glowSize = prefs.getInt("glowSize", 100);
        lightHsv[0] = prefs.getInt("lH", 300);
        lightHsv[1] = prefs.getInt("lS", 85);
        lightHsv[2] = prefs.getInt("lV", 100);
        gyroFollow = !"opposite".equals(prefs.getString("gyroDir", "follow"));
        themedCursor = prefs.getBoolean("themedCursor", true);
        recentsOn = prefs.getBoolean("recentsDock", true);
        recentsCount = Recents.clampCount(prefs.getInt("recentsCount", Recents.DEFAULT_SHOW));
        recentsSystem = "system".equals(prefs.getString("recentsSrc", "deck"));
        psSeen = prefs.getBoolean("psSeen", false);
        playerLedMode = Math.max(0, Math.min(PlayerLeds.NAMES.length - 1, prefs.getInt("playerLeds", PlayerLeds.OFF)));
        recents = Recents.load(prefs.getString("recents", ""));
        stickSpeed = StickRoute.clampSpeed(prefs.getInt("stickSpeed", StickRoute.DEFAULT_SPEED));
        dial.detent = StickRoute.detent(stickSpeed);
        gyroStrength = Math.round(GyroFilter.clampScale(prefs.getInt("gyroStrength", 100)) * 100);
        iconPack = prefs.getString("iconPack", "");
        if (iconPack == null) iconPack = "";
        anim = AnimConfig.flyout();
        anim.load(animStore);
        rebuildCustomTheme();
        Ui.T = Ui.THEMES[themeIdx];
    }

    /** 2.4: the saved theme into Ui.T, for the PS overlay service when Deck's screen is not running. */
    static void themeFromPrefs(SharedPreferences p) {
        try {
            int[] def = PRESETS[1], c = new int[6];
            String[] k = {"cAh", "cAs", "cAv", "cBh", "cBs", "cBv"};
            for (int i = 0; i < 6; i++) c[i] = p.getInt(k[i], def[i]);
            Ui.THEMES[Ui.CUSTOM] = Ui.custom(Ui.hsv(c[0], c[1] / 100f, c[2] / 100f), Ui.hsv(c[3], c[4] / 100f, c[5] / 100f));
            ThemeSpec spec = ThemeSpec.parse(p.getString(PREF_CTHM, ""));   // 2.17: the theme editor's colours win over the two colour mixer
            if (spec != null) Ui.THEMES[Ui.CUSTOM] = themeOf(spec);
            Ui.T = Ui.THEMES[Math.max(0, Math.min(Ui.THEMES.length - 1, p.getInt("theme", 0)))];
        } catch (Throwable ignored) {}
    }

    private void rebuildCustomTheme() {
        Ui.THEMES[Ui.CUSTOM] = Ui.custom(Ui.hsv(custom[0], custom[1] / 100f, custom[2] / 100f),
                Ui.hsv(custom[3], custom[4] / 100f, custom[5] / 100f));
        ThemeSpec spec = prefs == null ? null : ThemeSpec.parse(prefs.getString(PREF_CTHM, ""));
        if (spec != null) Ui.THEMES[Ui.CUSTOM] = themeOf(spec);
    }

    /** 2.17: the theme editor's saved CUSTOM theme (a ThemeSpec as JSON). When present it replaces the two colour mixer's result. */
    static final String PREF_CTHM = "cthm";

    static Ui.Theme themeOf(ThemeSpec s) {
        return new Ui.Theme("CUSTOM", s.a, s.b, s.bg0, s.bg1, s.panel, s.text, s.dim);
    }

    private void saveCustom() {
        String[] k = {"cAh", "cAs", "cAv", "cBh", "cBs", "cBv"};
        SharedPreferences.Editor e = prefs.edit();
        for (int i = 0; i < 6; i++) e.putInt(k[i], custom[i]);
        e.apply();
    }

    boolean fx3d() { return !reduce; }

    @SuppressWarnings("deprecation")
    private void initMetrics() {
        int w = 1920, hh = 1080;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                Rect b = getWindowManager().getCurrentWindowMetrics().getBounds();
                w = b.width(); hh = b.height();
            } else {
                DisplayMetrics dm = new DisplayMetrics();
                getWindowManager().getDefaultDisplay().getRealMetrics(dm);
                w = dm.widthPixels; hh = dm.heightPixels;
            }
        } catch (Throwable ignored) {}
        if (w < hh) { int t = w; w = hh; hh = t; }
        Ui.init(w, hh);
    }

    private void checkSize() {
        if (root == null || destroyed) return;
        int w = root.getWidth(), hh = root.getHeight();
        if (w <= 0 || hh <= 0) return;
        if (Math.abs(w - Ui.W) > 2 || Math.abs(hh - Ui.H) > 2) {
            AppStore.App a = focusedApp();
            Ui.init(w, hh);
            buildUi();
            rebuildLists(a == null ? null : a.key);
        }
    }

    // ------------------------------------------------------------------ UI construction

    private void buildUi() {
        Context c = this;
        if (preview != null) { try { preview.stop(); } catch (Throwable ignored) {} preview = null; }
        engine.stop();
        engine = new Engine(this);
        engine.start();
        root = new Abs(c);
        root.sizeListener = (w, hh) -> h.post(this::checkSize);


        pano = new Panorama(c);
        root.put(pano, 0, 0, 1920, 1080);
        if (wall != null) wall.release();
        videoLayer = new VideoLayer(c);
        root.put(videoLayer, 0, 0, 1920, 1080);   // 2.17: behind the wallpaper view, plays a video wallpaper
        wall = new WallpaperView(c);
        wall.setVideoLayer(videoLayer);
        wall.setVisibility(View.GONE);
        root.put(wall, 0, 0, 1920, 1080);
        hud = new HudView(c);
        hud.brandName = getString(R.string.app_name).toUpperCase(Locale.ROOT);
        root.put(hud, 0, 0, 1920, 1080);
        stats = new StatsView(c);
        stats.enabled = statsOn;
        root.put(stats, 96, 142, 1728, 54);

        focusLabel = new HudText(c, Ui.HEAD_M, 22, HudText.LEFT).spacing(Ui.LABEL_SPACING);
        root.put(focusLabel, 420, 62, 470, 48);
        status = new HudText(c, Ui.MONO, 17, HudText.RIGHT).dim();
        root.put(status, 880, 70, 410, 36);
        notesBtn = new Chip(c);
        notesBtn.setGlyph(Chip.G_BELL);
        root.put(notesBtn, 1218, 59, 76, 58);
        netBtn = new Chip(c);
        netBtn.setGlyph(Chip.G_WIFI);
        root.put(netBtn, 1306, 59, 76, 58);
        sysBtn = new Chip(c);
        sysBtn.setGlyph(Chip.G_GEAR);
        root.put(sysBtn, 1394, 59, 76, 58);
        date = new HudText(c, Ui.MONO, 17, HudText.RIGHT).dim();
        root.put(date, 1476, 70, 130, 36);
        clock = new HudText(c, Ui.MONO, 44, HudText.RIGHT);
        root.put(clock, 1604, 56, 200, 62);
        clock2v = new HudText(c, Ui.MONO, 15, HudText.RIGHT).dim();
        root.put(clock2v, 1544, 102, 260, 24);
        applyClockZone();

        glow = new CursorGlow(c);
        float gr = glowRadius();
        root.put(glow, 0, 0, gr * 2, gr * 2);
        glow.setVisibility(View.GONE);
        wheelBox = new Abs(c);
        root.put(wheelBox, 0, 0, 1920, 1080);
        gridBox = new Abs(c);
        root.put(gridBox, 0, 0, 1920, 1080);
        gridBox.setClipBounds(new Rect(0, Math.round(Ui.px(198)), Math.round(Ui.px(1920)), Math.round(Ui.px(846))));
        gridInner = new Abs(c);
        gridBox.put(gridInner, 0, 0, 1920, 1080);

        title = new HudText(c, Ui.HEAD, 56, HudText.CENTER).spacing(Ui.HEAD_SPACING);
        root.put(title, 200, 668, 1520, 84);
        sub = new HudText(c, Ui.MONO, 22, HudText.CENTER).dim();
        root.put(sub, 200, 754, 1520, 40);
        empty = new HudText(c, Ui.HEAD_M, 22, HudText.CENTER).spacing(Ui.LABEL_SPACING).accent();
        root.put(empty, 200, 440, 1520, 50);

        float cam = camFor(Ui.px(CW));
        for (int i = 0; i < SLOTS; i++) {
            TileView t = new TileView(c);
            wheelBox.put(t, WCX - CW / 2, WCY - CH / 2, CW, CH);
            t.setCameraDistance(cam);
            t.setVisibility(View.INVISIBLE);
            slots[i] = t;
        }

        frame = new FocusFrame(c);
        root.put(frame, 0, 0, 10, 10);
        hudToast = new HudToast(c);
        root.put(hudToast, 0, 0, 1920, 1080);
        flySource = null;
        pushedBack = false;

        wheelPos = new Spring(engine, 230f, 0.74f, 0.0015f);
        tiltX = new Spring(engine, 170f, 0.42f, 0.03f);
        tiltY = new Spring(engine, 170f, 0.42f, 0.03f);
        gridScroll = new Spring(engine, 200f, 1f, 0.3f);
        offX = new Spring(engine, 30f, 1f, 0.2f);
        offY = new Spring(engine, 30f, 1f, 0.2f);
        notesBtn.focus = new Spring(engine, 300f, 0.7f, 0.002f);
        notesBtn.setCameraDistance(camFor(Ui.px(76)));
        applyHomeNotes(false);
        netBtn.focus = new Spring(engine, 300f, 0.7f, 0.002f);
        sysBtn.focus = new Spring(engine, 300f, 0.7f, 0.002f);
        netBtn.setCameraDistance(camFor(Ui.px(76)));
        sysBtn.setCameraDistance(camFor(Ui.px(76)));
        frameSnap = true;
        panel = null;
        quick = null;
        quickOut = null;
        dockRule = null;
        dock.clear();
        setContentView(root);
        // The opaque panorama covers the screen, so skip the window background fill.
        try { getWindow().setBackgroundDrawable(null); } catch (Throwable ignored) {}
        hud.setMode(mode, glyphStyle, stickRight, false);
        applyRemoteUi();
        applyCursorIcon();
        applyEffects();
        applyWallpaper();
    }

    static float camFor(float widthPx) {
        float dpi = 320f;
        try { dpi = android.content.res.Resources.getSystem().getDisplayMetrics().densityDpi; } catch (Throwable ignored) {}
        return widthPx * 2.8f * dpi / 72f;
    }

    private void applyEffects() {
        if (root == null) return;
        frame.effects = !reduce;
        frame.detail = !lite;
        focusLabel.effects = !reduce && !lite;
        title.effects = !reduce && !lite;
        status.effects = !reduce && !lite;
        hud.effects = !reduce;
        stats.effects = !reduce;
        pano.scanlines = !lite;
        pano.invalidate();
        if (wall != null) wall.setReduce(reduce);
        pan.scale = reduce ? 0.12 : 1.0;
        pan.dir = panFollow ? 1 : -1;
        applyCursorIcon();
        if (quick != null) quick.effects = !reduce;
        if (reduce) {
            tiltX.snap(0);
            tiltY.snap(0);
        }
        updateGyro();
        engine.kick();
    }

    // ------------------------------------------------------------------ lists

    void rebuildLists(String keepKey) {
        if (root == null) return;
        list = store.visible(showHidden);
        int idx = -1;
        if (keepKey != null) for (int i = 0; i < list.size(); i++) if (list.get(i).key.equals(keepKey)) { idx = i; break; }
        if (idx < 0) idx = Math.min(mainIdx, Math.max(0, list.size() - 1));
        mainIdx = Math.max(0, idx);
        wheelTarget = mainIdx;
        buildDock();
        wheelBox.setVisibility(grid ? View.GONE : View.VISIBLE);
        gridBox.setVisibility(grid ? View.VISIBLE : View.GONE);
        title.setVisibility(grid ? View.GONE : View.VISIBLE);
        sub.setVisibility(grid ? View.GONE : View.VISIBLE);
        if (grid) {
            buildGrid();
        } else {
            if (!gridTiles.isEmpty()) { gridInner.removeAllViews(); gridTiles.clear(); }
            for (TileView t : slots) t.vIndex = NONE;
            wheelPos.snap(wheelTarget);
            bindWheel();
        }
        empty.set(list.isEmpty() ? "NO APPS FOUND  //  TRY ADD APP IN THE DOCK" : "");
        if (list.isEmpty() && zone == Z_MAIN) zone = Z_DOCK;
        if (dockIdx >= dock.size()) dockIdx = Math.max(0, dock.size() - 1);
        stats.setTags(list.size(), grid);
        focusChanged(false);
        engine.kick();
    }

    private void buildDock() {
        for (Chip ch : dock) root.removeView(ch);
        dock.clear();
        Chip s = new Chip(this);
        s.setGlyph(Chip.G_GEAR);
        s.setLabel("SETTINGS");
        s.id = "settings";
        s.action = () -> startFirst(new Intent(Settings.ACTION_SETTINGS));
        dock.add(s);
        Chip add = new Chip(this);
        add.setGlyph(Chip.G_PLUS);
        add.setLabel("ADD APP");
        add.id = "add";
        add.action = this::openAddApp;
        dock.add(add);
        if (!store.inputs.isEmpty()) {
            Chip in = new Chip(this);
            in.setGlyph(Chip.G_INPUT);
            in.setLabel("INPUTS");
            in.id = "inputs";
            in.action = this::openInputs;
            dock.add(in);
        }
        for (AppStore.App a : store.dockApps()) {
            final AppStore.App app = a;
            final Chip ch = new Chip(this);
            IconCache.Icon ic = icons.get(a.key);
            ch.setApp(a, ic);
            if (ic == null) icons.request(a);
            ch.id = "app:" + a.key;
            ch.action = () -> launch(app, ch);
            dock.add(ch);
        }
        // 2.1: recent apps after the pins, behind a divider
        ArrayList<AppStore.App> rec = recentsOn ? recentApps(recentsCount, true) : new ArrayList<AppStore.App>();
        StringBuilder sig = new StringBuilder();
        for (AppStore.App a : rec) {
            final AppStore.App app = a;
            final Chip ch = new Chip(this);
            ch.compact = true;
            IconCache.Icon ic = icons.get(a.key);
            ch.setApp(a, ic);
            if (ic == null) icons.request(a);
            ch.id = "recent:" + a.key;
            ch.action = () -> launch(app, ch);
            dock.add(ch);
            sig.append(a.key).append('|');
        }
        dockSig = sig.toString();
        if (dockRule != null) { root.removeView(dockRule); dockRule = null; }
        int at = root.indexOfChild(empty) + 1;
        int fixed = 0, recentN = rec.size();
        for (Chip ch : dock) if (ch.app == null) fixed++;
        int apps = dock.size() - fixed - recentN;
        float gap = 18, fixedW = 232, recentW = 96, ruleW = recentN > 0 ? 30 : 0;
        float recentSpan = recentN == 0 ? 0 : recentN * (recentW + gap) + ruleW + gap;
        float appW = apps == 0 ? 268 : Math.max(88, Math.min(268, (1728 - fixed * (fixedW + gap) - recentSpan - gap * (apps - 1)) / apps));
        float x = 96;
        for (Chip ch : dock) {
            if (ch.compact && dockRule == null && recentN > 0) {
                dockRule = new Rule(this);
                root.putAt(dockRule, at++, x, 872, ruleW, 88);
                x += ruleW + gap;
            }
            float w = ch.compact ? recentW : (ch.app != null ? appW : fixedW);
            ch.focus = new Spring(engine, 300f, 0.7f, 0.002f);
            ch.setCameraDistance(camFor(Ui.px(w)));
            root.putAt(ch, at++, x, 872, w, 88);
            x += w + gap;
        }
    }

    /** Rebuild only the dock (after recents change), keeping focus sensible. */
    private void refreshDock() {
        if (root == null) return;
        String keep = zone == Z_DOCK && dockIdx < dock.size() ? dock.get(dockIdx).id : null;
        buildDock();
        if (keep != null) {
            int idx = -1;
            for (int k = 0; k < dock.size(); k++) if (dock.get(k).id.equals(keep)) idx = k;
            dockIdx = idx >= 0 ? idx : Math.min(dockIdx, Math.max(0, dock.size() - 1));
        } else if (dockIdx >= dock.size()) {
            dockIdx = Math.max(0, dock.size() - 1);
        }
        focusChanged(false);
        engine.kick();
    }

    /** Recent apps from the chosen source, newest first. skipPinned for the dock. */
    ArrayList<AppStore.App> recentApps(int max, boolean skipPinned) {
        ArrayList<AppStore.App> out = new ArrayList<>();
        if (max <= 0 || store == null) return out;
        HashSet<String> live = new HashSet<>();
        for (AppStore.App a : store.all) if (showHidden || !store.hidden.contains(a.key)) live.add(a.key);
        HashSet<String> ex = new HashSet<>();
        if (skipPinned) ex.addAll(store.pinned);
        List<Recents.Entry> src = recentsSystem && usageGranted && sysEntries != null && !sysEntries.isEmpty() ? sysEntries : recents.list;
        for (String k : Recents.pick(src, max, ex, live)) {
            AppStore.App a = store.find(k);
            if (a != null) out.add(a);
        }
        return out;
    }

    /** Re-read the system usage source if chosen, then refresh the dock if the recents changed. */
    private void refreshRecents() {
        if (root == null || store == null) return;
        if (!recentsSystem) {
            sysEntries = null;
            checkDockRecents();
            return;
        }
        final HashMap<String, String> map = new HashMap<>();
        for (AppStore.App a : store.all) if (!map.containsKey(a.cn.getPackageName())) map.put(a.cn.getPackageName(), a.key);
        final Context app = getApplicationContext();
        try {
            work.execute(() -> {
                final boolean g = SysUsage.granted(app);
                final List<Recents.Entry> l = g ? SysUsage.query(app, map, 7) : null;
                h.post(() -> {
                    if (destroyed) return;
                    usageGranted = g;
                    sysEntries = l;
                    checkDockRecents();
                });
            });
        } catch (Throwable ignored) {}
    }

    private void checkDockRecents() {
        StringBuilder sig = new StringBuilder();
        if (recentsOn) for (AppStore.App a : recentApps(recentsCount, true)) sig.append(a.key).append('|');
        if (!sig.toString().equals(dockSig)) refreshDock();
    }

    private void bindWheel() {
        int n = list.size();
        if (n == 0) {
            for (TileView t : slots) { t.vIndex = NONE; t.setVisibility(View.INVISIBLE); }
            return;
        }
        int w = WheelMath.window(n, SLOTS), first = WheelMath.first(wheelPos.value, n, SLOTS);
        for (TileView t : slots) if (t.vIndex != NONE && (t.vIndex < first || t.vIndex >= first + w)) t.vIndex = NONE;
        for (int v = first; v < first + w; v++) {
            boolean have = false;
            for (TileView t : slots) if (t.vIndex == v) { have = true; break; }
            if (have) continue;
            for (TileView t : slots) {
                if (t.vIndex == NONE) {
                    int ai = WheelMath.wrap(v, n);
                    AppStore.App a = list.get(ai);
                    IconCache.Icon ic = icons.get(a.key);
                    t.bind(a, ic, store.hidden.contains(a.key), ai);
                    t.vIndex = v;
                    if (ic == null) icons.request(a);
                    break;
                }
            }
        }
        for (TileView t : slots) {
            int vis = t.vIndex != NONE ? View.VISIBLE : View.INVISIBLE;
            if (t.getVisibility() != vis) t.setVisibility(vis);
        }
    }

    private void buildGrid() {
        gridInner.removeAllViews();
        gridTiles.clear();
        int rows = (list.size() + COLS - 1) / COLS;
        float cam = camFor(Ui.px(GW));
        for (int i = 0; i < list.size(); i++) {
            AppStore.App a = list.get(i);
            TileView t = new TileView(this);
            t.focus = new Spring(engine, 300f, 0.7f, 0.002f);
            t.setCameraDistance(cam);
            t.bind(a, null, store.hidden.contains(a.key), i);
            gridInner.put(t, GX + (i % COLS) * GPX, GY + (i / COLS) * GPY, GW, GH);
            gridTiles.add(t);
        }
        gridInner.setLayoutParams(new Abs.LP(0, 0, Math.round(Ui.px(1920)),
                Math.round(Ui.px(GY + Math.max(1, rows) * GPY + 200))));
        gridFirstRow = -1;
        updateGridScroll(true);
    }

    private void updateGridScroll(boolean snap) {
        int rows = (list.size() + COLS - 1) / COLS;
        int r = mainIdx / COLS;
        int first = Math.max(0, Math.min(r - 1, Math.max(0, rows - 3)));
        float target = -first * Ui.px(GPY);
        if (snap) gridScroll.snap(target); else gridScroll.to(target);
        if (first != gridFirstRow) {
            gridFirstRow = first;
            bindGridRows();
        }
    }

    private void bindGridRows() {
        int lo = (gridFirstRow - 1) * COLS, hi = (gridFirstRow + 4) * COLS - 1;
        for (int i = 0; i < gridTiles.size(); i++) {
            TileView t = gridTiles.get(i);
            AppStore.App a = t.app;
            if (a == null) continue;
            if (i >= lo && i <= hi) {
                IconCache.Icon ic = icons.reuse(a.key, t.icon);
                t.setIcon(ic);
                if (ic == null) icons.request(a);
            } else {
                t.setIcon(null);
            }
        }
    }

    private void rebindIcons() {
        if (root == null) return;
        if (grid) bindGridRows();
        else for (TileView t : slots) {
            if (t.app == null || t.vIndex == NONE) continue;
            IconCache.Icon ic = icons.reuse(t.app.key, t.icon);
            t.setIcon(ic);
            if (ic == null) icons.request(t.app);
        }
        for (Chip c : dock) {
            if (c.app == null) continue;
            IconCache.Icon ic = icons.reuse(c.app.key, c.icon);
            c.setIcon(ic);
            if (ic == null) icons.request(c.app);
        }
    }

    /** Drop the cache and every bitmap that is not on screen right now. */
    private void releaseIcons() {
        icons.evictAll();
        if (root != null) {
            for (TileView t : slots) if (t.vIndex == NONE || Math.abs(t.vIndex - wheelTarget) > 2) t.setIcon(null);
            int lo = gridFirstRow * COLS, hi = (gridFirstRow + 3) * COLS - 1;
            for (int i = 0; i < gridTiles.size(); i++) if (i < lo || i > hi) gridTiles.get(i).setIcon(null);
        }
        iconsReleased = true;
    }

    @Override
    public void onIcon(String key, IconCache.Icon icon) {
        if (root == null || destroyed) return;
        if (!grid) {
            for (TileView t : slots) if (t.app != null && t.vIndex != NONE && key.equals(t.app.key)) t.setIcon(icon);
        } else {
            int lo = (gridFirstRow - 1) * COLS, hi = (gridFirstRow + 4) * COLS - 1;
            for (int i = Math.max(0, lo); i <= Math.min(gridTiles.size() - 1, hi); i++) {
                TileView t = gridTiles.get(i);
                if (t.app != null && key.equals(t.app.key)) t.setIcon(icon);
            }
        }
        for (Chip c : dock) if (c.app != null && key.equals(c.app.key)) c.setIcon(icon);
        if (quick != null) quick.invalidate();
        if (panel != null && panel.flyout && key.equals(panel.flyKey)) panel.setIcon(icon);
    }

    // ------------------------------------------------------------------ refresh

    private void refresh(boolean force) {
        if (work == null || destroyed) return;
        long now = SystemClock.uptimeMillis();
        if (!force && now - lastRefresh < 3000) return;
        if (refreshing) { refreshAgain = true; return; }
        refreshing = true;
        lastRefresh = now;
        final Context app = getApplicationContext();
        final boolean all = showAll;
        final ArrayList<String> extras = new ArrayList<>(store.extras);
        try {
            work.execute(() -> {
                ArrayList<AppStore.App> fresh = null;
                ArrayList<AppStore.Input> inputs = null;
                try {
                    fresh = AppStore.query(app, all, extras);
                    inputs = AppStore.queryInputs(app);
                } catch (Throwable ignored) {}
                final ArrayList<AppStore.App> f = fresh;
                final ArrayList<AppStore.Input> in = inputs == null ? new ArrayList<AppStore.Input>() : inputs;
                h.post(() -> {
                    refreshing = false;
                    if (destroyed) return;
                    if (f != null && (!f.isEmpty() || store.all.isEmpty())) {
                        AppStore.App cur = focusedApp();
                        if (store.apply(f, in)) rebuildLists(cur == null ? null : cur.key);
                    }
                    if (refreshAgain) { refreshAgain = false; refresh(true); }
                });
            });
        } catch (Throwable t) {
            refreshing = false;
        }
    }

    private void registerPackageReceiver() {
        pkgReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent i) {
                try {
                    Uri d = i.getData();
                    String pkg = d == null ? null : d.getSchemeSpecificPart();
                    if (pkg != null && icons != null) icons.forget(pkg);
                } catch (Throwable ignored) {}
                scanCache = null;
                psApps = null;
                h.removeCallbacks(pkgRefresh);
                h.postDelayed(pkgRefresh, 500);
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(pkgReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(pkgReceiver, f);
        } catch (Throwable t) {
            pkgReceiver = null;
        }
    }

    private final Runnable pkgRefresh = () -> {
        rebindIcons();
        refresh(true);
    };

    // ------------------------------------------------------------------ frame loop

    @Override
    public boolean wantsFrames(long now) {
        return pan.moving || lockArmed || hum.active() || pointerAnim || now - tweenStart < TRAVEL_MS + 30
                || (panel != null && (panel.closing || panel.wantsFrames(now))) || (gyro != null && gyro.moving(now))
                || (quick != null && quick.animating()) || quickOut != null || (hudToast != null && hudToast.animating());
    }

    @Override
    public boolean onSlowFrames() {
        if (lite) return true;
        if (!resumed || panel != null) return false; // only judge plain home screen motion
        // v2: lite only drops scanlines, glitch, sheen and shadows. Pan and tilt keep working.
        lite = true;
        applyEffects();
        return true;
    }

    @Override
    public void onFrame(long now, float dt) {
        if (root == null) return;
        boolean d3 = fx3d();
        if (gyro != null && gyro.active) gyro.frame(dt, now);
        hum.update(now, dt);
        int ha = hum.poll(now);
        if (ha >= 0 && rumbleReady() && humOn) pad.hum(ha * rumble / 100);
        pan.update(dt);
        if (grid) applyGrid(d3, dt); else applyWheel(d3);
        boolean free = panel == null && quick == null;
        applyChip(notesBtn, zone == Z_TOP && topIdx == TOP_NOTES && free, d3);
        applyChip(netBtn, zone == Z_TOP && topIdx == TOP_NET && free, d3);
        applyChip(sysBtn, zone == Z_TOP && topIdx == TOP_SYS && free, d3);
        for (int i = 0; i < dock.size(); i++) applyChip(dock.get(i), zone == Z_DOCK && dockIdx == i && free, d3);
        // 2.3 text and flyout animations, all on this frame's time
        if (panel != null) panel.stepAnim(now);
        if (quick != null) quick.stepAnim(now);
        if (quickOut != null) { quickOut.stepAnim(now); if (quickOut.gone()) removeQuickOut(); }
        if (hudToast != null) hudToast.stepAnim();
        applyPanel();
        applyFrame(now);
        float u = Ui.u;
        double px = pan.x * pan.scale * u + offX.value, py = pan.y * pan.scale * u + offY.value;
        if (!pano.isPlain()) pano.setPan(px, py);
        if (wall != null) wall.setPan(px, py);
    }

    private float gyroRx() { return gyro != null && gyro.active ? gyro.filter.rx : 0f; }

    private float gyroRy() { return gyro != null && gyro.active ? gyro.filter.ry : 0f; }

    private void applyWheel(boolean d3) {
        int n = list.size();
        float pos = wheelPos.value;
        if (n > 0) {
            int w = WheelMath.window(n, SLOTS), first = WheelMath.first(pos, n, SLOTS), have = 0;
            boolean stale = false;
            for (TileView t : slots) {
                if (t.vIndex == NONE) continue;
                if (t.vIndex < first || t.vIndex >= first + w) stale = true; else have++;
            }
            if (stale || have < w) bindWheel();
        }
        float u = Ui.u;
        boolean mainFocused = zone == Z_MAIN && panel == null;
        float grx = gyroRx(), gry = gyroRy();
        for (TileView t : slots) {
            if (t.vIndex == NONE) continue;
            float d = t.vIndex - pos, ad = Math.abs(d);
            if (ad > 3.6f) { t.setAlpha(0f); continue; }
            double th = Math.toRadians(d * STEP);
            float near1 = Math.max(0f, 1f - ad);
            float x = (float) Math.sin(th) * WR * u + (mainFocused ? gry * 0.9f * u * near1 : 0f);
            float y = (float) (1 - Math.cos(th)) * 44f * u;
            float sc = 1f / (1f + 0.32f * ad) * (1f + (mainFocused ? 0.06f : 0.02f) * near1);
            float w = Math.max(0f, 1f - 0.35f * ad);
            float ry = d3 ? d * STEP * 0.85f + tiltY.value * w + (mainFocused ? gry * near1 : 0f) : 0f;
            float rx = d3 ? tiltX.value * w + (mainFocused ? grx * near1 : 0f) : 0f;
            float al = Ui.clamp(1f - 0.25f * ad, 0f, 1f) * WheelMath.edgeAlpha(d, n, SLOTS);
            if (ad > 3f) al *= (3.6f - ad) / 0.6f;
            if (!mainFocused) al *= 0.85f;
            t.setTranslationX(x);
            t.setTranslationY(y);
            t.setScaleX(sc);
            t.setScaleY(sc);
            t.setRotationY(ry);
            t.setRotationX(rx);
            t.setAlpha(al);
            t.setTranslationZ((5f - ad) * 4f * u + (ad < 0.5f ? 14f * u : 0f));
            t.setShadow(d3 && !lite && ad < 0.5f);
        }
    }

    private void applyGrid(boolean d3, float dt) {
        gridInner.setTranslationY(gridScroll.value);
        int fc = mainIdx % COLS, fr = mainIdx / COLS;
        float u = Ui.u, grx = gyroRx(), gry = gyroRy();
        boolean mainFocused = zone == Z_MAIN && panel == null;
        boolean pushOn = pointerActive() && d3 && panel == null;
        float radius = 1.5f * GW * u, maxPush = 22f * u * pointerStrength / 100f;
        int lo = (gridFirstRow - 1) * COLS, hi = (gridFirstRow + 4) * COLS - 1;
        boolean anim = false;
        for (int i = 0; i < gridTiles.size(); i++) {
            TileView t = gridTiles.get(i);
            float f = t.focus.value;
            int c = i % COLS, r = i / COLS;
            float sc = 1f + 0.08f * f;
            t.setScaleX(sc);
            t.setScaleY(sc);
            t.setAlpha(mainFocused ? 0.66f + 0.34f * f : 0.6f);
            t.setTranslationZ(f * 20f * u);
            boolean me = i == mainIdx && mainFocused;
            // pointer push: tiles near the cursor move away; the hovered tile stays put and tilts instead
            float cxT = t.getLeft() + t.getWidth() / 2f, cyT = t.getTop() + t.getHeight() / 2f + gridScroll.value;
            if (pushOn && !me && i >= lo && i <= hi) PointerMath.push(cxT - cursorX, cyT - cursorY, radius, maxPush, push);
            else { push[0] = 0f; push[1] = 0f; }
            if (t.pdx != push[0] || t.pdy != push[1]) {
                float ox = t.pdx, oy = t.pdy;
                t.pdx = PointerMath.ease(t.pdx, push[0], 0.22f, dt);
                t.pdy = PointerMath.ease(t.pdy, push[1], 0.22f, dt);
                if (Math.abs(t.pdx - push[0]) < 0.1f && Math.abs(t.pdy - push[1]) < 0.1f) { t.pdx = push[0]; t.pdy = push[1]; }
                if (Math.abs(t.pdx - ox) + Math.abs(t.pdy - oy) > 0.05f) anim = true;
            }
            t.setTranslationX(t.pdx + (me ? gry * 0.9f * u : 0f));
            t.setTranslationY(t.pdy);
            float hrx = 0f, hry = 0f;
            if (me && pushOn) {
                // the hovered tile tilts toward the cursor: that edge goes away from the viewer
                float k = 8f * pointerStrength / 100f;
                hry = k * Ui.clamp((cursorX - cxT) / (t.getWidth() / 2f), -1f, 1f);
                hrx = k * Ui.clamp((cursorY - cyT) / (t.getHeight() / 2f), -1f, 1f);
            }
            if (d3) {
                float wy = r == fr ? Math.max(0f, 1f - Math.abs(c - fc) * 0.3f) : 0f;
                float wx = c == fc ? Math.max(0f, 1f - Math.abs(r - fr) * 0.45f) : 0f;
                if (i == mainIdx) { wy = 1f; wx = 1f; }
                t.setRotationY(tiltY.value * wy + (me ? gry + hry : 0f));
                t.setRotationX(tiltX.value * wx + (me ? grx + hrx : 0f));
            } else {
                t.setRotationY(0f);
                t.setRotationX(0f);
            }
            t.setShadow(d3 && !lite && f > 0.5f);
        }
        pointerAnim = anim;
    }

    private void applyChip(Chip c, boolean focused, boolean d3) {
        if (c == null || c.focus == null) return;
        c.focus.to(focused ? 1f : 0f);
        float f = c.focus.value;
        float sc = 1f + 0.07f * f;
        c.setScaleX(sc);
        c.setScaleY(sc);
        c.setAlpha(0.82f + 0.18f * f);
        c.setRotationY(d3 && focused ? tiltY.value * 0.6f + gyroRy() : 0f);
        c.setRotationX(d3 && focused ? tiltX.value * 0.6f + gyroRx() : 0f);
    }

    private void applyPanel() {
        if (panel == null || panel.open == null) { pushBack(0f); return; }
        if (panel.flyout) {
            // 2.3 flyout: it draws its own motion; the home screen dims (scrim) and pushes back
            panel.setAlpha(1f);
            panel.setScaleX(1f);
            panel.setScaleY(1f);
            pushBack(panel.dim());
            float away = panel.away();
            if (flySource != null && away > 0f) flySource.setAlpha(flySource.getAlpha() * (1f - 0.9f * away));
            if (panel.closing && panel.gone()) removePanelNow();
            return;
        }
        pushBack(0f);
        float v = Ui.clamp(panel.open.value, 0f, 1.2f);
        panel.setAlpha(Ui.clamp(v, 0f, 1f));
        float s = 0.96f + 0.04f * v;
        panel.setScaleX(s);
        panel.setScaleY(s);
        if (panel.closing && !panel.open.active && panel.open.value < 0.05f) removePanelNow();
    }

    /** Behind an open flyout the wheel or grid shrinks a little, as if pushed back. */
    private void pushBack(float k) {
        if (k <= 0f && !pushedBack) return;
        float sc = 1f - 0.04f * Ui.clamp(k, 0f, 1f);
        if (wheelBox != null) { wheelBox.setScaleX(sc); wheelBox.setScaleY(sc); }
        if (gridBox != null) { gridBox.setScaleX(sc); gridBox.setScaleY(sc); }
        pushedBack = k > 0f;
    }

    /** Takes the panel away now (end of its close, or a key during the close). */
    private void removePanelNow() {
        if (panel == null) return;
        Panel p = panel;
        Runnable after = p.afterClose;
        p.afterClose = null;
        root.removeView(p);
        panel = null;
        flySource = null;
        pushBack(0f);
        focusChanged(true);
        engine.kick();
        if (after != null) h.post(after);
    }

    /** Where the reticle should be, in root coordinates. */
    private boolean target(RectF out) {
        tRotX = 0; tRotY = 0; tCam = camFor(Ui.px(CW));
        if (preview != null) return false;   // 2.21: the screensaver preview covers everything, so no reticle behind or over it
        float u = Ui.u;
        // 2.4.1: a full screen test, the quick menu (draws its own brackets) and a growing flyout own no reticle
        int owner = FrameGate.owner(test != null, quick != null, panel != null && !panel.closing, panel == null || panel.frameReady());
        if (owner == FrameGate.HIDDEN) return false;
        if (panel != null && !panel.closing) {
            panel.rowRect(panel.focus, out);
            float s = panel.getScaleX(), cx = Ui.W / 2f, cy = Ui.H / 2f;
            out.set(cx + (out.left - cx) * s, cy + (out.top - cy) * s, cx + (out.right - cx) * s, cy + (out.bottom - cy) * s);
            frame.setCut(0.30f, 0.08f);
            frame.setTag(null);
            return true;
        }
        switch (zone) {
            case Z_MAIN: {
                if (list.isEmpty()) return false;
                frame.setCut(TileView.CUT_BIG, TileView.CUT_SMALL);
                frame.setTag(mainTag);
                if (!grid) {
                    float w = CW * u * 1.06f, hh = CH * u * 1.06f;
                    out.set(WCX * u - w / 2, WCY * u - hh / 2, WCX * u + w / 2, WCY * u + hh / 2);
                    if (fx3d()) { tRotX = tiltX.value + gyroRx(); tRotY = tiltY.value + gyroRy(); }
                    return true;
                }
                if (mainIdx >= gridTiles.size()) return false;
                TileView t = gridTiles.get(mainIdx);
                float sc = t.getScaleX();
                float cx = t.getLeft() + t.getWidth() / 2f + t.getTranslationX();
                float cy = t.getTop() + t.getHeight() / 2f + gridScroll.value + t.getTranslationY();
                float w = t.getWidth() * sc, hh = t.getHeight() * sc;
                out.set(cx - w / 2, cy - hh / 2, cx + w / 2, cy + hh / 2);
                tRotX = t.getRotationX(); tRotY = t.getRotationY(); tCam = t.getCameraDistance();
                return true;
            }
            case Z_TOP: {
                chipRect(topChip(topIdx), out);
                frame.setCut(0.24f, 0.06f);
                frame.setTag(null);
                return true;
            }
            default: {
                if (dock.isEmpty()) return false;
                chipRect(dock.get(Math.min(dockIdx, dock.size() - 1)), out);
                frame.setCut(0.24f, 0.06f);
                frame.setTag(null);
                return true;
            }
        }
    }

    private void chipRect(Chip c, RectF out) {
        float sc = c.getScaleX();
        float cx = c.getLeft() + c.getWidth() / 2f, cy = c.getTop() + c.getHeight() / 2f;
        float w = c.getWidth() * sc, hh = c.getHeight() * sc;
        out.set(cx - w / 2, cy - hh / 2, cx + w / 2, cy + hh / 2);
        tRotX = c.getRotationX(); tRotY = c.getRotationY(); tCam = c.getCameraDistance();
    }

    private void applyFrame(long now) {
        boolean has = target(tr);
        frame.setVisibility(has ? View.VISIBLE : View.INVISIBLE);
        if (!has) {
            // 2.4.1: nothing waits to lock on behind a test screen, and the frame loop may sleep
            if (test != null) { lockArmed = false; frame.setTag(null); }
            return;
        }
        if (frameSnap) {
            cur.set(tr);
            from.set(tr);
            tweenStart = now - TRAVEL_MS;
            frameSnap = false;
            frame.setLocked(true);
            lockArmed = false;
        }
        // outline travels to the new element with an eased slide, brackets stay open
        float p = Ui.clamp((now - tweenStart) / (float) TRAVEL_MS, 0f, 1f);
        float e = 1f - (1f - p) * (1f - p) * (1f - p);
        cur.set(from.left + (tr.left - from.left) * e, from.top + (tr.top - from.top) * e,
                from.right + (tr.right - from.right) * e, from.bottom + (tr.bottom - from.bottom) * e);
        float m = Ui.px(FocusFrame.MARGIN);
        int w = Math.max(1, Math.round(cur.width() + m * 2)), hh = Math.max(1, Math.round(cur.height() + m * 2));
        Abs.setBoundsNow(frame, 0, 0, w, hh);
        frame.setPivotX(w / 2f);
        frame.setPivotY(hh / 2f);
        frame.setTranslationX(cur.centerX() - w / 2f);
        frame.setTranslationY(cur.centerY() - hh / 2f);
        frame.setCameraDistance(tCam);
        frame.setRotationX(tRotX);
        frame.setRotationY(tRotY);
        frame.setTranslationZ(Ui.px(60));

        // lock-on plays once: after arrival and about 120 ms of idle input, never while held
        boolean wheelSettled = grid || zone != Z_MAIN || panel != null || Math.abs(wheelPos.value - wheelTarget) < 0.06f;
        boolean held = keyHeld || dial.active || navDx != 0 || navDy != 0;
        if (lockArmed && p >= 1f && wheelSettled && !held && now - lastInput >= IDLE_MS) {
            lockArmed = false;
            frame.lock(now);
            fx(SoundMap.LOCK_ON);
            pulseLight();
            flashPlayers();
        }

        boolean ptr = pointerActive();
        if (ptr && fx3d()) frame.setArc(PointerMath.angle(cur.centerX(), cur.centerY(), cursorX, cursorY), 1f);
        else frame.setArc(0f, 0f);

        // top bar, settings and pointer: a small static offset by focus or cursor position
        float ox = 0f, oy = 0f;
        if (panel != null || zone == Z_TOP || ptr) {
            float s = (panFollow ? 1f : -1f) * (float) pan.scale;
            float px = ptr ? cursorX : cur.centerX(), py = ptr ? cursorY : cur.centerY();
            ox = s * Ui.clamp((px - Ui.W / 2f) / (Ui.W / 2f), -1f, 1f) * Ui.px(28);
            oy = s * Ui.clamp((py - Ui.H / 2f) / (Ui.H / 2f), -1f, 1f) * Ui.px(18);
        }
        offX.to(ox);
        offY.to(oy);
    }

    // ------------------------------------------------------------------ focus

    AppStore.App focusedApp() {
        if (zone == Z_MAIN && mainIdx >= 0 && mainIdx < list.size()) return list.get(mainIdx);
        if (zone == Z_DOCK && dockIdx < dock.size()) {
            AppStore.App a = dock.get(dockIdx).app;
            if (a != null) return a;
        }
        return mainIdx >= 0 && mainIdx < list.size() ? list.get(mainIdx) : null;
    }

    private void setZone(int z, int dx, int dy) {
        if (z == Z_MAIN && list.isEmpty()) z = dy < 0 ? Z_TOP : Z_DOCK;
        if (z == Z_DOCK && dock.isEmpty()) return;
        zone = z;
        fx(SoundMap.MOVE);
        moved(dx, dy);
    }

    /** After any focus move, with the D-pad direction that caused it. */
    private void moved(int dx, int dy) {
        if (fx3d()) {
            // +rotationY sends the right edge away, -rotationX the top edge: cards lean into the move
            if (dx != 0) tiltY.kick(dx * 230f);
            if (dy != 0) tiltX.kick(dy * 210f);
        }
        if (panel == null && zone != Z_TOP) pan.step(dx, dy);
        focusChanged(true);
    }

    private void bump(int dx, int dy) {
        if (fx3d()) {
            if (dx != 0) tiltY.kick(-dx * 120f);
            if (dy != 0) tiltX.kick(-dy * 110f);
        }
        engine.kick();
    }

    /** 2.47: the Wi Fi button names the network while it has the focus. */
    private String netLabel() {
        if (!"WIFI".equals(link)) return "NETWORK";
        WifiHost.refresh(this, () -> { if (!destroyed && root != null && zone == Z_TOP && topIdx == TOP_NET) focusChanged(false); });
        String n = WifiHost.label(this);
        if (WifiHost.CONNECTED.equals(n) || WifiHost.NOT_CONNECTED.equals(n)) return "NETWORK  WIFI " + n;
        return "WIFI  " + (n.length() > 24 ? n.substring(0, n.offsetByCodePoints(0, n.codePointCount(0, 22))) + "..." : n);
    }

    private void focusChanged(boolean animate) {
        if (hud != null) hud.setRemoteCtx(zone == Z_TOP ? RemoteUi.C_TOP : (zone == Z_DOCK ? RemoteUi.C_DOCK : RemoteUi.C_HOME));
        if (root == null) return;
        long now = SystemClock.uptimeMillis();
        if (grid) {
            for (int i = 0; i < gridTiles.size(); i++) {
                TileView t = gridTiles.get(i);
                float tgt = (i == mainIdx && zone == Z_MAIN) ? 1f : 0f;
                if (animate) t.focus.to(tgt); else t.focus.snap(tgt);
            }
            updateGridScroll(!animate);
        } else {
            if (animate) wheelPos.to(wheelTarget); else wheelPos.snap(wheelTarget);
        }
        mainTag = list.isEmpty() ? "" : String.format(Locale.ROOT, "%02d/%02d", mainIdx + 1, list.size());
        String lbl;
        if (quick != null) {
            lbl = quick.focusName();
        } else if (panel != null && !panel.closing) {
            Panel.Row r = panel.current();
            lbl = panel.focus == -1 && panel.hasTabs() ? panel.tabNames.get(panel.tab) : (r == null ? "" : r.label);
        } else if (zone == Z_TOP) {
            lbl = topIdx == TOP_NOTES ? "NOTIFICATIONS" : (topIdx == TOP_NET ? netLabel() : "VISOR SETUP");
        } else if (zone == Z_DOCK && dockIdx < dock.size()) {
            Chip c = dock.get(dockIdx);
            lbl = c.app != null ? c.app.label : c.label;
        } else {
            AppStore.App a = mainIdx < list.size() ? list.get(mainIdx) : null;
            lbl = a == null ? "" : a.label;
        }
        focusLabel.set("> ", lbl.toUpperCase(Locale.ROOT));
        if (animate) focusLabel.glitch();
        if (playerLedMode == PlayerLeds.WHEEL) updatePlayerLeds();
        if (!grid) {
            AppStore.App a = mainIdx < list.size() ? list.get(mainIdx) : null;
            String nt = a == null ? "" : a.label.toUpperCase(Locale.ROOT);
            boolean changed = !nt.equals(title.text);
            title.set(nt);
            if (a != null) {
                String kind = a.system ? "SYSTEM APP" : "USER APP";
                if (store.hidden.contains(a.key)) kind += "  //  HIDDEN";
                String hold = mode == InputMode.GAMEPAD ? (glyphStyle == InputMode.STYLE_SONY ? "SQUARE" : "X") + " FOR OPTIONS" : "HOLD OK FOR OPTIONS";
                sub.set(String.format(Locale.ROOT, "%02d / %02d  //  %s  //  %s", mainIdx + 1, list.size(), kind, hold));
            } else {
                sub.set("");
            }
            if (animate && changed) title.glitch();
        }
        if (animate) {
            from.set(cur);
            tweenStart = now;
            frame.unlock(now);
            lockArmed = true;
        } else {
            frameSnap = true;
        }
        engine.kick();
    }

    // ------------------------------------------------------------------ input mode

    /**
     * 2.23: the mode is whatever InputTrack says (the last device used, written by this window, by the overlay
     * service's key filter and by the screensaver). This runs for the first press of every key, and from
     * onResume, so a remote used while a game was in front is noticed the moment Deck comes back.
     */
    private void trackInput(InputEvent e, int keyCode) {
        lastInput = SystemClock.uptimeMillis();
        syncMode(e == null ? null : e.getDevice());
    }

    /** Brings Deck's own mode in line with the shared last input tracker. */
    private void syncMode(InputDevice dev) {
        if (!InputTrack.seen() || hud == null) return;
        int m = InputTrack.mode();
        if (m == mode && (m != InputMode.GAMEPAD || (padId == InputTrack.padId() && glyphStyle == InputTrack.padStyle()))) return;
        InputDevice d = dev;
        if (m == InputMode.GAMEPAD && (d == null || d.getId() != InputTrack.deviceId())) {
            try { d = InputDevice.getDevice(InputTrack.deviceId()); } catch (Throwable ignored) { d = null; }
        }
        setMode(m, d);
    }

    private void setMode(int m, InputDevice dev) {
        if (m == InputMode.GAMEPAD && dev != null && !dev.isVirtual()) {
            int st = InputMode.style(dev.getVendorId());
            boolean changedPad = dev.getId() != padId || st != glyphStyle;
            padId = dev.getId();
            glyphStyle = st;
            if (changedPad && m == mode) {
                hud.setMode(mode, glyphStyle, stickRight, false);
                if (panel != null) panel.setGamepad(true, glyphStyle);
                updateGyro();
                updatePad();
            }
        }
        if (m == mode) return;
        mode = m;
        if (m != InputMode.POINTER) {
            cursorIn = false;
            if (glow != null) glow.setVisibility(View.GONE);
            engine.kick();
        }
        hud.setMode(mode, glyphStyle, stickRight, true);
        if (panel != null) panel.setGamepad(mode == InputMode.GAMEPAD, glyphStyle);
        status.glitch();
        updateStatus();
        focusChanged(false);
        updateGyro();
        updatePad();
        fx(mode == InputMode.GAMEPAD ? SoundMap.MODE_GAMEPAD : SoundMap.MODE_REMOTE);
        applyRemoteUi();
    }

    // ------------------------------------------------------------------ 2.24 remote mode UI

    private final RemoteCcKey ccKey = new RemoteCcKey();
    private long ccDown;
    private final Runnable ccHold = new Runnable() {
        @Override public void run() {
            try { if (!destroyed && ccKey.due(SystemClock.uptimeMillis())) { KeyTrace.note(0, -1, 0, "", 0, true, "WINDOW", "HOLD TIME UP: CONTROL CENTER OPENS"); openCcFromRemote(); } } catch (Throwable ignored) {}
        }
    };

    /** The focus frame and the HUD follow the remote UI: bold focus in remote mode, the old look otherwise. */
    private void applyRemoteUi() {
        if (frame == null || hud == null) return;
        frame.setStrong(mode == InputMode.REMOTE && RemoteUi.enabled);
        hud.invalidate();
        if (panel != null) panel.invalidate();
    }

    /**
     * 2.24: the chosen remote key opens the control center when it is held (REMOTE MENU KEY). Called for every key.
     * @return true when this key up ended an opening hold, so the short press action must not run
     */
    private boolean remoteHold(KeyEvent e, boolean down, boolean first) {
        int r = ccKey.onKeyEv(RemoteUi.menuKey, RemoteUi.learned, InputWatch.keyId(e), down, first, RemoteUi.live() && test == null && preview == null, SystemClock.uptimeMillis());
        if (r == RemoteCcKey.ARM) { ccDown = e.getDownTime(); h.postDelayed(ccHold, RemoteCcKey.HOLD_MS + 10); InputWatch.trace(e, "WINDOW", "REMOTE MENU KEY HOLD TIMER STARTED"); }
        else if (r == RemoteCcKey.DISARM) { h.removeCallbacks(ccHold); return ccKey.takeUpFired(); }
        return false;
    }

    /** 2.28: the key is Menu, or the learned key of REMOTE MENU KEY (and the remote UI setting is on). */
    private boolean menuLike(KeyEvent e, int code) {
        if (code == KeyEvent.KEYCODE_MENU) return true;
        return RemoteUi.enabled && RemoteCcKey.clamp(RemoteUi.menuKey) == RemoteCcKey.LEARNED && RemoteCcKey.matchesKey(RemoteUi.menuKey, RemoteUi.learned, InputWatch.keyId(e));
    }

    /** 2.28: a short press opens Setup (or closes it), a hold opens the control center (already done by remoteHold). */
    private boolean menuKeyEvent(KeyEvent e, int code, boolean down) {
        if (down) return true;
        int a = RemoteMenuFlow.upAction(false, quick != null, panel != null && !panel.closing && "settings".equals(panel.kind));
        InputWatch.trace(e, "WINDOW", a == RemoteMenuFlow.OPEN_SETUP ? "SHORT PRESS OPENS SETUP" : (a == RemoteMenuFlow.CLOSE_SETUP ? "SHORT PRESS CLOSES SETUP" : "SHORT PRESS LEAVES THE CONTROL CENTER FOR SETUP"));
        if (a == RemoteMenuFlow.QUICK_TO_SETUP) { closeQuick(false); openSettings(T_CONTROLS, null); }
        else if (a == RemoteMenuFlow.CLOSE_SETUP) closePanel();
        else if (a == RemoteMenuFlow.OPEN_SETUP) openSettings(T_CONTROLS, null);
        return true;
    }

    // ------------------------------------------------------------------ 2.40 the NOTIFICATIONS button on home

    private boolean homeNotesOn = true;

    private Chip topChip(int i) { return i == TOP_NOTES ? notesBtn : (i == TOP_NET ? netBtn : sysBtn); }

    /** Setup, SYSTEM, NOTIFICATIONS, HOME NOTES BUTTON. The button fades in and out. */
    private void applyHomeNotes(boolean animate) {
        homeNotesOn = prefs.getBoolean("homeNotes", true);
        if (notesBtn == null) return;
        // the status words give the button its room
        root.put(status, 880, 70, homeNotesOn ? 326 : 410, 36);
        notesBtn.animate().cancel();
        boolean move = animate && !reduce;
        if (homeNotesOn) {
            notesBtn.setVisibility(View.VISIBLE);
            if (move) { notesBtn.setAlpha(0f); notesBtn.animate().alpha(1f).setDuration(220).withEndAction(null); }
            else notesBtn.setAlpha(1f);
        } else {
            if (zone == Z_TOP && topIdx == TOP_NOTES) topIdx = TOP_NET;
            final Chip b = notesBtn;
            if (move) b.animate().alpha(0f).setDuration(220).withEndAction(() -> b.setVisibility(View.GONE));
            else b.setVisibility(View.GONE);
        }
    }

    /** The unread count on the button. */
    private void updateNoteBadge() {
        if (notesBtn != null) notesBtn.setBadge(NoteHub.get(this).unreadCount(), reduce);
    }

    /** OK on the button: the same list a held expand key opens. */
    private void openNotesList() {
        if (test != null || preview != null || keepView != null) return;
        if (PsService.live != null) { PsService.live.openNotes(); return; }   // 2.47: one control center, the service's
        openQuick();
        if (quick == null) return;
        quick.gotoSection(CcModel.NOTES);
        NoteHub.get(this).markAllRead();
        focusChanged(true);
    }

    private void openCcFromRemote() {
        if (test != null || preview != null || keepView != null) return;
        toggleQuick(ccKey.holding() ? ccDown : 0);
    }

    private void updateGyro() {
        if (gyro == null) return;
        boolean want = resumed && gyroOn && !reduce && mode == InputMode.GAMEPAD && padId >= 0 && test == null;
        try {
            if (want && (!gyro.active || gyro.deviceId != padId)) gyro.start(padId);
            else if (!want && gyro.active) gyro.stop();
        } catch (Throwable ignored) {}
        engine.kick();
    }

    // ------------------------------------------------------------------ controller extras

    /** Sound plus the matching rumble pattern. */
    void fx(int ev) {
        sounds.play(ev);
        if (ev >= 0 && ev < HapticPatterns.FOR_SOUND.length) haptic(HapticPatterns.FOR_SOUND[ev]);
    }

    private void tickFx(boolean heavy) {
        sounds.play(SoundMap.WHEEL_TICK);
        haptic(heavy ? HapticPatterns.DETENT_HEAVY : HapticPatterns.TICK);
    }

    /** Every 5th item, and the wrap from last to first (or back), gets a heavier detent. */
    private boolean heavyDetent(int dir, int n) {
        return mainIdx % 5 == 0 || (dir > 0 && mainIdx == 0) || (dir < 0 && mainIdx == n - 1);
    }

    private boolean rumbleReady() {
        return pad != null && pad.hasVibrators() && hapticsOn && rumble > 0 && mode == InputMode.GAMEPAD;
    }

    private void haptic(int pattern) {
        if (pattern < 0 || !rumbleReady()) return;
        pad.play(pattern, feel, rumble, humOn ? hum.current() * rumble / 100 : 0);
    }

    private void updatePad() {
        if (pad == null) return;
        boolean want = resumed && mode == InputMode.GAMEPAD && padId >= 0;
        try {
            if (want) {
                if (pad.deviceId != padId) pad.attach(InputDevice.getDevice(padId));
                applyLight();
                updatePlayerLeds();
            } else if (pad.deviceId >= 0) {
                pad.detach();
            }
        } catch (Throwable ignored) {}
    }

    private int lightColor(int brightness) {
        int c = lightMode == 2 ? Ui.hsv(lightHsv[0], lightHsv[1] / 100f, lightHsv[2] / 100f) : Ui.T.a;
        float k = Math.max(0, Math.min(100, brightness)) / 100f;
        return Color.argb(255, Math.round(Color.red(c) * k), Math.round(Color.green(c) * k), Math.round(Color.blue(c) * k));
    }

    void applyLight() {
        if (pad == null || pad.deviceId < 0) return;
        try {
            if (lightMode == 0 || mode != InputMode.GAMEPAD) pad.releaseLight();
            else pad.setLight(lightColor(lightBright));
        } catch (Throwable ignored) {}
    }

    private final Runnable lightRestore = this::applyLight;

    /** Wheel position or battery on the five player LEDs. Only sends when the pattern changes. */
    void updatePlayerLeds() {
        if (pad == null || pad.deviceId < 0 || !pad.hasPlayerLeds()) return;
        try {
            switch (playerLedMode) {
                case PlayerLeds.WHEEL:
                    pad.setPlayerMask(PlayerLeds.wheelMask(mainIdx, list.size(), PlayerLeds.LEDS));
                    break;
                case PlayerLeds.BATTERY:
                    pad.setPlayerMask(PlayerLeds.batteryMask(pad.battery(), PlayerLeds.LEDS));
                    break;
                default:
                    if (!flashOn) pad.restorePlayers(); // OFF and LOCK_FLASH idle: the system's player number
                    break;
            }
        } catch (Throwable ignored) {}
    }

    private boolean flashOn;
    private final Runnable flashEnd = () -> { flashOn = false; updatePlayerLeds(); };

    /** Lock-on flash: all five LEDs blink once. Reduce effects turns it off. */
    private void flashPlayers() {
        if (playerLedMode != PlayerLeds.LOCK_FLASH || reduce || pad == null || !pad.hasPlayerLeds() || mode != InputMode.GAMEPAD) return;
        try {
            flashOn = true;
            pad.setPlayerMask(PlayerLeds.ALL);
            h.removeCallbacks(flashEnd);
            h.postDelayed(flashEnd, 170);
        } catch (Throwable ignored) {
            flashOn = false;
        }
    }

    // ------------------------------------------------------------------ pointer mode

    float glowRadius() { return 1.5f * GW * Math.max(50, Math.min(150, glowSize)) / 100f; }

    boolean pointerActive() { return mode == InputMode.POINTER && cursorIn && pointerFx; }

    void applyCursorIcon() {
        if (root == null) return;
        try {
            PointerIcon pi = null;
            if (hideCursor) pi = PointerIcon.getSystemIcon(this, PointerIcon.TYPE_NULL);
            else if (themedCursor) pi = CursorIcon.get(!reduce);
            root.setPointerIcon(pi);
        } catch (Throwable ignored) {}
    }

    private void enterPointer(InputDevice dev) {
        lastInput = SystemClock.uptimeMillis();
        InputWatch.pointer(dev, lastInput);
        if (mode != InputMode.POINTER) setMode(InputMode.POINTER, dev);
    }

    private void pointerEvent(MotionEvent e) {
        pointerEvents++;
        int act = e.getActionMasked();
        switch (act) {
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE: {
                enterPointer(e.getDevice());
                cursorIn = true;
                cursorX = e.getX();
                cursorY = e.getY();
                boolean show = pointerFx && fx3d();
                if (show) {
                    if (glow.getVisibility() != View.VISIBLE) glow.setVisibility(View.VISIBLE);
                    glow.moveTo(cursorX, cursorY);
                } else if (glow.getVisibility() != View.GONE) {
                    glow.setVisibility(View.GONE);
                }
                hoverAt(cursorX, cursorY);
                engine.kick();
                break;
            }
            case MotionEvent.ACTION_HOVER_EXIT:
                cursorIn = false;
                glow.setVisibility(View.GONE);
                engine.kick();
                break;
            case MotionEvent.ACTION_SCROLL: {
                enterPointer(e.getDevice());
                float v = e.getAxisValue(MotionEvent.AXIS_VSCROLL), hs = e.getAxisValue(MotionEvent.AXIS_HSCROLL);
                scrollAcc += Math.abs(hs) > Math.abs(v) ? hs : -v;
                if (Math.abs(scrollAcc) >= 1f) finishAnims();
                while (scrollAcc >= 1f) { scrollAcc -= 1f; pointerScroll(1); }
                while (scrollAcc <= -1f) { scrollAcc += 1f; pointerScroll(-1); }
                break;
            }
            case MotionEvent.ACTION_BUTTON_PRESS: {
                enterPointer(e.getDevice());
                int b = e.getActionButton();
                finishAnims();   // 2.3: a click finishes any running animation, then applies
                if (b == MotionEvent.BUTTON_SECONDARY || b == MotionEvent.BUTTON_BACK) { back(); break; }
                lastButtonPress = SystemClock.uptimeMillis();
                pointerClick(e.getX(), e.getY());
                break;
            }
            default:
                break;
        }
    }

    private boolean inside(View v, float x, float y) {
        return v != null && v.getVisibility() == View.VISIBLE && x >= v.getLeft() && x < v.getRight() && y >= v.getTop() && y < v.getBottom();
    }

    private void pointerFocus(int z, int idx) {
        boolean same = zone == z && (z == Z_TOP ? topIdx == idx : z == Z_DOCK ? dockIdx == idx : mainIdx == idx || !grid);
        if (same) return;
        zone = z;
        if (z == Z_TOP) topIdx = idx;
        else if (z == Z_DOCK) dockIdx = idx;
        else if (grid) mainIdx = idx;
        sounds.play(SoundMap.MOVE);
        focusChanged(true);
    }

    /** Hover to focus. @return true if the cursor is over something focusable. */
    private boolean hoverAt(float x, float y) {
        if (quick != null) {
            int r = quick.hit(x, y);
            if (r >= 0 && !noteFlyUp() && quick.focusRow(r)) { sounds.play(SoundMap.MOVE); focusChanged(true); }
            return r >= 0 || r == -2;
        }
        if (panel != null && !panel.closing) {
            int r = panel.hit(x, y);
            if (r >= 0) {
                if (panel.focusRow(r)) { sounds.play(SoundMap.MOVE); focusChanged(true); }
                return true;
            }
            return r == -2;
        }
        if (homeNotesOn && inside(notesBtn, x, y)) { pointerFocus(Z_TOP, TOP_NOTES); return true; }
        if (inside(netBtn, x, y)) { pointerFocus(Z_TOP, TOP_NET); return true; }
        if (inside(sysBtn, x, y)) { pointerFocus(Z_TOP, TOP_SYS); return true; }
        for (int i = 0; i < dock.size(); i++) if (inside(dock.get(i), x, y)) { pointerFocus(Z_DOCK, i); return true; }
        if (list.isEmpty()) return false;
        float u = Ui.u;
        if (grid) {
            if (y < Ui.px(198) || y > Ui.px(846)) return false;
            float gx = (x - GX * u) / (GPX * u), gy = (y - gridScroll.value - GY * u) / (GPY * u);
            int c = (int) Math.floor(gx), r = (int) Math.floor(gy);
            if (c < 0 || c >= COLS || r < 0) return false;
            if ((gx - c) * GPX > GW || (gy - r) * GPY > GH) return false;
            int i = r * COLS + c;
            if (i >= list.size()) return false;
            pointerFocus(Z_MAIN, i);
            return true;
        }
        float w = CW * u * 0.53f, hh = CH * u * 0.53f;
        if (Math.abs(x - WCX * u) < w && Math.abs(y - WCY * u) < hh) { pointerFocus(Z_MAIN, mainIdx); return true; }
        return false;
    }

    /** Wheel tile under the cursor (nearest to the center wins), or null. */
    private TileView wheelTileAt(float x, float y) {
        TileView best = null;
        float bd = Float.MAX_VALUE;
        for (TileView t : slots) {
            if (t.vIndex == NONE || t.getAlpha() < 0.2f) continue;
            t.getHitRect(tmpRect);
            if (!tmpRect.contains((int) x, (int) y)) continue;
            float d = Math.abs(t.vIndex - wheelPos.value);
            if (d < bd) { bd = d; best = t; }
        }
        return best;
    }

    private final Rect tmpRect = new Rect();

    private void pointerClick(float x, float y) {
        if (quick != null) {
            int r = quick.hit(x, y);
            if (noteFlyUp()) NoteHub.peek().listCancel();   // 2.47
            else if (r >= 0) { quick.focusRow(r); click(); }
            else if (r <= -QuickMenu.TAB_HIT) { if (quick.tabClick(-(r + QuickMenu.TAB_HIT))) { fx(SoundMap.TOGGLE); focusChanged(true); } }
            else if (r == -1) closeQuick(true);
            return;
        }
        if (panel != null && !panel.closing) {
            int r = panel.hit(x, y);
            if (r >= 0) { panel.focusRow(r); click(); }
            else if (r == -2) { if (panel.selectTab(panel.hitTab)) { fx(SoundMap.TOGGLE); focusChanged(true); } }
            return;
        }
        if (!grid && !list.isEmpty()) {
            TileView t = wheelTileAt(x, y);
            if (t != null && t.vIndex != wheelTarget) {
                // click a neighbor: spin it to the center
                int n = list.size(), d = t.vIndex - wheelTarget;
                zone = Z_MAIN;
                wheelTarget = t.vIndex;
                mainIdx = WheelMath.wrap(wheelTarget, n);
                tickFx(heavyDetent(d, n));
                moved(d > 0 ? 1 : -1, 0);
                return;
            }
            if (t != null) {
                pointerFocus(Z_MAIN, mainIdx);
                click();
                return;
            }
        }
        if (!hoverAt(x, y)) return;
        click();
    }

    private void pointerScroll(int dir) {
        if (quick != null) { quickStep(dir); return; }
        if (panel != null && !panel.closing) {
            if (panel.move(dir)) { sounds.play(SoundMap.MOVE); focusChanged(true); } else if (panel.scrollBy(dir)) focusChanged(true);
            return;
        }
        if (list.isEmpty()) return;
        if (zone != Z_MAIN) { zone = Z_MAIN; focusChanged(true); }
        if (!grid) { navLinear(dir); return; }
        int n = list.size(), nr = mainIdx / COLS + dir, c = mainIdx % COLS;
        if (nr < 0 || nr * COLS >= n) { bump(0, dir); return; }
        mainIdx = Math.min(nr * COLS + c, n - 1);
        sounds.play(SoundMap.MOVE);
        moved(0, dir);
    }

    private String pointerStatus() {
        return pointerEvents > 0 ? "YES (" + pointerEvents + " EVENTS)" : "NO, NO HOVER EVENTS YET";
    }

    private void pulseLight() {
        if (!lightPulse || lightMode == 0 || pad == null || !pad.hasLight() || mode != InputMode.GAMEPAD) return;
        try { pad.setLight(lightColor(100)); } catch (Throwable ignored) {}
        h.removeCallbacks(lightRestore);
        h.postDelayed(lightRestore, 160);
    }

    private String padStatus(boolean light) {
        if (pad == null) return "NEEDS ANDROID 12";
        if (pad.deviceId < 0) {
            if (padId >= 0) {
                try { pad.attach(InputDevice.getDevice(padId)); } catch (Throwable ignored) {}
            }
            if (pad.deviceId < 0) return "PRESS A GAMEPAD BUTTON TO DETECT";
        }
        return light ? pad.lightStatus : pad.hapticStatus;
    }

    private String gyroStatus() {
        if (gyro == null) return "NEEDS ANDROID 12";
        try {
            return gyro.active ? "FOUND, ACTIVE" : gyro.probe(padId);
        } catch (Throwable t) {
            return "UNAVAILABLE";
        }
    }

    // ------------------------------------------------------------------ keys

    // ------------------------------------------------------------------ 2.40 the emergency key

    private final SafeChord safeChord = new SafeChord();
    private final Runnable safeChordDue = () -> { if (safeChord.due(SystemClock.uptimeMillis())) openSafeMenu(false); };

    private void safeKey(KeyEvent e) {
        try {
            long now = e.getEventTime();
            boolean was = safeChord.armed(), taps = false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) taps = safeChord.down(e.getKeyCode(), e.getRepeatCount(), now);
            else if (e.getAction() == KeyEvent.ACTION_UP) safeChord.up(e.getKeyCode(), now);
            if (safeChord.armed() != was) {
                h.removeCallbacks(safeChordDue);
                if (safeChord.armed()) h.postDelayed(safeChordDue, SafeChord.HOLD_MS + 50);
            }
            if (taps) openSafeMenu(false);
        } catch (Throwable ignored) {}
    }

    private void openSafeMenu(boolean rollback) {
        safeChord.reset();
        try {
            startActivity(new Intent(this, SafeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(SafeActivity.EXTRA_ROLLBACK, rollback));
        } catch (Throwable t) {
            toast("Could not open the safe menu");
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        safeKey(e);   // 2.40: the emergency key, before anything can take the key
        musicIdle = SystemClock.uptimeMillis();   // 2.49
        if (safeMode) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (e.getAction() == KeyEvent.ACTION_UP && safeMenu != null) safeMenu.back();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        if (root == null) return super.dispatchKeyEvent(e);
        stickVol.onKey(e);   // 2.10 stick volume: tracks the hold key before any screen can use the key, never takes it
        boolean dimTake = false;
        try {   // 2.31 software dim: any key is someone being there, and the R1 hold gesture (R1 itself is never taken here, see the shoulder case)
            DimHub dh = DimHub.get(this);
            dh.activity();
            if (dimIn.enabled()) dimTake = dimIn.onKey(dh, e);
        } catch (Throwable ignored) {}
        if (dimTake && test == null && preview == null) return true;
        InputWatch.trace(e, "WINDOW", "SAW" + (test != null ? " (A TEST SCREEN IS OPEN)" : ""));
        // 2.23: every key says which device is in use, before any screen, test, remap or preview can take the key
        InputWatch.key(e, SystemClock.uptimeMillis());
        if (CodeBoard.key(e, true)) return true;   // 2.46: the AirPlay code screen takes Back, Down, OK and the arrows
        // 2.47: a note's flyout over the in-window control center's list has the keys (with the service off)
        NoteHub listHub = NoteHub.peek();
        if (quick != null && listHub != null && listHub.listKey(e, InputWatch.padKey(e))) return true;
        if (quick != null) {   // 2.47: OK on a tile with a hold acts on release
            int held = quick.holdKey(e.getKeyCode(), e.getAction() == KeyEvent.ACTION_DOWN, e.getRepeatCount());
            if (held == QuickMenu.KEY_TAP) { fx(SoundMap.SELECT); quick.ok(); focusChanged(true); }
            if (held != QuickMenu.KEY_NOT) return true;
        }
        if (nameBox != null) {   // 2.46: the text field and the keyboard have every key but Back
            if (!NameBox.cancels(e.getKeyCode())) return super.dispatchKeyEvent(e);
            if (e.getAction() == KeyEvent.ACTION_UP) nameBox.close(null);
            return true;
        }
        if (preview != null) {
            // 2.32: a card in the preview takes its keys first (the same rule as the real screensaver), then the key plays the exit
            NoteHub pnh = NoteHub.peek();
            if (pnh != null && !preview.leaving() && PsService.live == null && pnh.dreamUp && pnh.onKey(e, InputWatch.padKey(e), true, true)) return true;
            if (preview.musicKey(e)) return true;   // 2.49
            if (preview.wakeKey(e)) preview.requestWake(DreamExitPlan.fresh(e.getAction() == KeyEvent.ACTION_DOWN, e.getRepeatCount()));
            return true;
        }
        // 2.32: a fresh key press finishes a running fade at once (the fade in after the screensaver, a test screen fading in or out), then the key applies.
        // A release does not: the key that woke the screensaver or opened the test is still going up.
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            if (homeFade.active()) finishHomeFade();
            if (shotRun.active()) finishShot();   // 2.33
            if (testOut != null) dropTestOut();
            if (testUnder != null) dropUnder();
        }
        if (test != null) {
            int k = e.getKeyCode();
            // volume keys from the remote still reach the system; everything else stays in the test
            boolean vol = k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE;
            if (vol && !test.fromTestPad(e) && !test.wantsAllKeys()) return super.dispatchKeyEvent(e);
            lastInput = SystemClock.uptimeMillis();
            if (k == KeyEvent.KEYCODE_BUTTON_MODE && !psSeen) { psSeen = true; prefs.edit().putBoolean("psSeen", true).apply(); }
            try { test.key(e); } catch (Throwable t) { closeTest("Test closed after an error"); }
            return true;
        }
        // 2.6 button remap: the rules decide first. A taken button never reaches the code below, a swapped one
        // goes on as the key it is read as (inside Deck only). Any error here lets the key through untouched.
        try {
            if (comboDeck(e)) { InputWatch.trace(e, "WINDOW", "TAKEN BY A REMAP COMBO"); return true; }
            int rr = remapDeck(e);
            if (rr == 1) { InputWatch.trace(e, "WINDOW", "TAKEN BY A REMAP RULE"); return true; }
            if (rr == 2 && remapSwapped != null) e = remapSwapped;
        } catch (Throwable t) {
            if (remapGate != null) remapGate.reset();
        }
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean first = down && e.getRepeatCount() == 0;
        try {
            // 2.3: never block input. A key press finishes any running animation at once, then applies.
            if (keepView == null && touchVol.onKey(this, e)) return true;   // 2.8 touchpad volume fallback
            if (keepView != null) {
                // 2.8: the KEEP or REVERT prompt of a game profile owns every key
                if (down && first) {
                    if (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) ProfileRunner.get(this).keep();
                    else if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_ESCAPE) ProfileRunner.get(this).revert();
                }
                return true;
            }
            if (first) finishAnims();
            if (first) trackInput(e, code);
            else lastInput = SystemClock.uptimeMillis();
            if (remoteHold(e, down, first)) { InputWatch.trace(e, "WINDOW", "END OF A HOLD, NOTHING MORE"); return true; }   // 2.24
            if (menuLike(e, code)) return menuKeyEvent(e, code, down);   // 2.28: Menu and the learned key
            int tabStep = RemoteUi.tabStep(code);
            if (tabStep != 0 && RemoteUi.live()) {
                // 2.24: Channel and Page keys switch sections (Setup, control center) or jump a few apps
                if (down) shoulder(tabStep);
                return true;
            }
            if (down && e.getRepeatCount() > 0) keyHeld = true;
            if (!down) keyHeld = false;
            if (code == KeyEvent.KEYCODE_BUTTON_MODE) {
                // PS button on a DualSense. Some boxes swallow it; Setup shows whether it ever arrived.
                if (!psSeen) { psSeen = true; prefs.edit().putBoolean("psSeen", true).apply(); }
                if (first) { InputWatch.trace(e, "WINDOW", "BUTTON_MODE OPENS THE CONTROL CENTER ON PRESS (DEVICE KIND " + (InputWatch.padKey(e) ? "PAD" : "REMOTE") + ")"); toggleQuick(e.getDownTime()); }
                return true;
            }
            if (quick != null && (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_BUTTON_START)) {
                if (!down) { closeQuick(false); openSettings(T_CONTROLS, null); }
                return true;
            }
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT:  if (down) nav(-1, 0); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: if (down) nav(1, 0); return true;
                case KeyEvent.KEYCODE_DPAD_UP:    if (down) nav(0, -1); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:  if (down) nav(0, 1); return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                case KeyEvent.KEYCODE_BUTTON_A:
                    okKey(e);
                    return true;
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_ESCAPE:
                case KeyEvent.KEYCODE_BUTTON_B:
                    backKey(e);
                    return true;
                case KeyEvent.KEYCODE_MENU:
                case KeyEvent.KEYCODE_BUTTON_START:
                    if (!down) {
                        if (panel != null && !panel.closing && "settings".equals(panel.kind)) closePanel();
                        else openSettings(T_CONTROLS, null);
                    }
                    return true;
                case KeyEvent.KEYCODE_BUTTON_X:
                    if (first && quick == null && (panel == null || panel.closing)) longPress();
                    return true;
                case KeyEvent.KEYCODE_BUTTON_Y:
                    if (first && quick == null && (panel == null || panel.closing)) setLayout(!grid);
                    return true;
                case KeyEvent.KEYCODE_BUTTON_L1:
                case KeyEvent.KEYCODE_BUTTON_R1:
                    // 2.31: when this key is the brightness hold key, the shoulder switch waits for the key to come up, and only happens if
                    // no brightness gesture (stick or R3) was made meanwhile. R1 alone still switches, just on release.
                    if (dimIn.stickOwned() && dimIn.holdKey() == code) {
                        if (dimIn.tap) shoulder(code == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1);
                        return true;
                    }
                    if (down) shoulder(code == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1);
                    return true;
                case KeyEvent.KEYCODE_BUTTON_SELECT:
                    if (first && quick == null && (panel == null || panel.closing)) setStats(!statsOn);
                    return true;
                case KeyEvent.KEYCODE_BUTTON_L2:
                case KeyEvent.KEYCODE_BUTTON_R2:
                case KeyEvent.KEYCODE_BUTTON_THUMBL:
                case KeyEvent.KEYCODE_BUTTON_THUMBR:
                    return true;
                default:
                    break;
            }
        } catch (Throwable t) {
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private void shoulder(int d) {
        if (quick != null) { if (quick.tab(d)) { fx(SoundMap.TOGGLE); focusChanged(true); } else bump(d, 0); return; }
        if (panel != null && !panel.closing) {
            if (panel.switchTab(d)) { fx(SoundMap.TOGGLE); moved(d, 0); }
            else bump(d, 0);
            return;
        }
        if (zone == Z_MAIN && !list.isEmpty()) {
            for (int i = 0; i < (grid ? COLS : 5); i++) navLinear(d);
        }
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (safeMode || root == null || nameBox != null) return super.dispatchGenericMotionEvent(e);
        if (quick == null && ccUp() && InputMode.has(e.getSource(), InputMode.SRC_JOYSTICK)) return true;   // 2.47: the sticks steer the menu on top
        if (CodeBoard.showing() && InputMode.has(e.getSource(), InputMode.SRC_JOYSTICK)) {   // 2.46: the pad's D-pad or stick down dismisses the code
            boolean pushed = e.getAxisValue(MotionEvent.AXIS_HAT_Y) > 0.5f || e.getAxisValue(MotionEvent.AXIS_Y) > 0.6f;
            if (pushed && !codePushed) CodeBoard.stickDown();
            codePushed = pushed;
            return true;
        }
        try { if (touchVol.enabled()) touchVol.onMotion(this, e); } catch (Throwable ignored) {}   // 2.8 touchpad volume
        try {   // 2.31 software dim: a stick or pointer that really moves brings an idle dim back, and R1 plus the stick sets the brightness
            DimHub dh = DimHub.get(this);
            if (DimInput.significant(e)) { dh.activity(); musicIdle = SystemClock.uptimeMillis(); }
            if (preview == null && test == null && dimIn.onMotion(dh, e)) return true;
        } catch (Throwable ignored) {}
        // 2.10 stick volume: while the hold key is down the right stick spins the volume and does nothing else
        try { if (stickVol.held() && preview == null && test == null && stickVol.onMotion(this, e)) return true; } catch (Throwable ignored) {}
        if (preview != null) {
            if (preview.wakeMotion(e)) preview.requestWake(false);
            return true;
        }
        if (test != null) {
            try {
                if (InputMode.has(e.getSource(), InputMode.CLASS_POINTER)) test.pointer(e); else test.joystick(e);
            } catch (Throwable t) { closeTest("Test closed after an error"); }
            return true;
        }
        if (InputMode.has(e.getSource(), InputMode.CLASS_POINTER)) {
            try { pointerEvent(e); } catch (Throwable ignored) {}
            return true;
        }
        if (InputMode.has(e.getSource(), InputMode.SRC_JOYSTICK) && e.getAction() == MotionEvent.ACTION_MOVE) {
            try { joystick(e); } catch (Throwable ignored) {}
            return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }

    /** Mouse or touchpad clicks also arrive as touch events: click once on release if no button event came. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (safeMode || root == null) return super.dispatchTouchEvent(e);
        try { if (touchVol.enabled()) touchVol.onMotion(this, e); } catch (Throwable ignored) {}   // 2.8 touchpad volume
        try { DimHub.get(this).activity(); } catch (Throwable ignored) {}   // 2.31
        musicIdle = SystemClock.uptimeMillis();
        if (preview != null) {
            if (preview.wakeTouch(e)) preview.requestWake(e.getActionMasked() == MotionEvent.ACTION_DOWN);
            return true;
        }
        if (test != null) {
            try { test.touch(e); } catch (Throwable t) { closeTest("Test closed after an error"); }
            return true;
        }
        try {
            int src = e.getSource();
            if (InputMode.has(src, InputDevice.SOURCE_MOUSE) || InputMode.has(src, InputDevice.SOURCE_TOUCHPAD)) {
                pointerEvents++;
                if (e.getActionMasked() == MotionEvent.ACTION_UP && SystemClock.uptimeMillis() - lastButtonPress > 400) {
                    finishAnims();
                    enterPointer(e.getDevice());
                    cursorX = e.getX();
                    cursorY = e.getY();
                    pointerClick(cursorX, cursorY);
                }
                return true;
            }
        } catch (Throwable ignored) {}
        return super.dispatchTouchEvent(e);
    }

    private static float axis(MotionEvent e, InputDevice dev, int axis) {
        float v = e.getAxisValue(axis);
        if (dev != null) {
            InputDevice.MotionRange r = dev.getMotionRange(axis, e.getSource());
            if (r != null && Math.abs(v) <= r.getFlat()) return 0f;
        }
        return v;
    }

    private void joystick(MotionEvent e) {
        InputDevice dev = e.getDevice();
        boolean zr = dev == null || dev.getMotionRange(MotionEvent.AXIS_Z, e.getSource()) != null;
        float lx = axis(e, dev, MotionEvent.AXIS_X), ly = axis(e, dev, MotionEvent.AXIS_Y);
        float rx = axis(e, dev, zr ? MotionEvent.AXIS_Z : MotionEvent.AXIS_RX);
        float ry = axis(e, dev, zr ? MotionEvent.AXIS_RZ : MotionEvent.AXIS_RY);
        float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X), hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        // Ignore drift and trigger noise: only a real push counts as input (keeps lock-on and mode stable).
        boolean real = Math.max(Math.max(Math.abs(lx), Math.abs(ly)), Math.max(Math.abs(rx), Math.abs(ry))) > StickDial.DEAD_IN
                || Math.abs(hx) > 0.5f || Math.abs(hy) > 0.5f || dial.active || navDx != 0 || navDy != 0;
        if (!real) return;
        lastInput = SystemClock.uptimeMillis();
        // 2.23: only a real push makes it a gamepad. Following a stick back to centre (dial, held direction) does not.
        boolean push = Math.max(Math.max(Math.abs(lx), Math.abs(ly)), Math.max(Math.abs(rx), Math.abs(ry))) > StickDial.DEAD_IN
                || Math.abs(hx) > 0.5f || Math.abs(hy) > 0.5f;
        if (push) {
            InputWatch.motion(e, InputMode.GAMEPAD, SystemClock.uptimeMillis());
            syncMode(dev);   // 2.23.1: a stick or trigger is a gamepad, a hat follows the device's last evidence
        }

        NoteHub nh0 = NoteHub.peek();
        if (nh0 != null && nh0.fly.active && nh0.flyStick(Math.abs(hx) > 0.5f ? hx : lx, Math.abs(hy) > 0.5f ? hy : ly)) { setNavDir(0, 0); return; }

        // 2.2: the WHEEL STICK is the spinner. It only scrolls items in what has focus and never
        // changes zone, tab or screen (StickRoute). Rotating it around the rim gives detent ticks.
        dial.update(stickRight ? rx : lx, stickRight ? ry : ly, e.getEventTime());
        if (dial.ticks != 0) spinTicks(dial.ticks);
        if (dial.flickX != 0 || dial.flickY != 0) spinFlick(dial.flickX, dial.flickY);

        // the other stick and the hat behave like a D-pad with repeat
        int ndx = hx > 0.5f ? 1 : (hx < -0.5f ? -1 : 0), ndy = hy > 0.5f ? 1 : (hy < -0.5f ? -1 : 0);
        if (ndx == 0 && ndy == 0) {
            float ax = stickRight ? lx : rx, ay = stickRight ? ly : ry;
            float th = (navDx != 0 || navDy != 0) ? 0.4f : 0.6f;
            if (Math.max(Math.abs(ax), Math.abs(ay)) > th) {
                if (Math.abs(ax) >= Math.abs(ay)) ndx = ax > 0 ? 1 : -1; else ndy = ay > 0 ? 1 : -1;
            }
        }
        setNavDir(ndx, ndy);
    }

    private void setNavDir(int dx, int dy) {
        if (dx == navDx && dy == navDy) return;
        navDx = dx;
        navDy = dy;
        h.removeCallbacks(navRepeat);
        if (dx != 0 || dy != 0) {
            finishAnims();
            nav(dx, dy);
            h.postDelayed(navRepeat, 380);
        } else {
            keyHeld = false;
        }
    }

    private final Runnable navRepeat = new Runnable() {
        @Override public void run() {
            if ((navDx == 0 && navDy == 0) || destroyed) return;
            keyHeld = true;
            lastInput = SystemClock.uptimeMillis();
            nav(navDx, navDy);
            h.postDelayed(this, 110);
        }
    };

    /** Where the spinner stick acts right now. */
    private int spinContext() {
        if (quick != null || (panel != null && !panel.closing)) return StickRoute.CTX_LIST;
        if (zone == Z_MAIN && !list.isEmpty()) return grid ? StickRoute.CTX_GRID : StickRoute.CTX_WHEEL;
        return StickRoute.CTX_OTHER_ZONE;
    }

    /** Spinner rotation: items move at most at the WHEEL STICK SPEED cap. Never leaves the list. */
    private void spinTicks(int t) {
        finishAnims();
        int ctx = spinContext();
        if (StickRoute.action(StickRoute.SPINNER, ctx) == StickRoute.A_NONE) { bump(t > 0 ? 1 : -1, 0); return; }
        long now = SystemClock.uptimeMillis();
        float rate = StickRoute.rate(ctx, stickSpeed);
        int ok = spinLimit.take(t, now, rate);
        if (ok == 0) return;
        int s = ok > 0 ? 1 : -1;
        if (ctx != StickRoute.CTX_LIST) hum.scaleTo(rate);
        for (int i = 0; i < Math.abs(ok); i++) {
            if (ctx != StickRoute.CTX_LIST) hum.onTick(now);   // the hum follows the items that really move
            spinStep(ctx, s);
        }
    }

    /** One spinner item step inside the current list. */
    private void spinStep(int ctx, int s) {
        switch (ctx) {
            case StickRoute.CTX_LIST:
                if (quick != null) {
                    if (quick.step(s)) { tickFx(false); focusChanged(true); } else bump(0, s);
                } else if (panel != null) {
                    if (StickRoute.listStep(panel.focus, panel.rows().size(), s) == panel.focus) bump(0, s);
                    else if (panel.move(s)) { tickFx(false); moved(0, s); } else bump(0, s);
                }
                break;
            case StickRoute.CTX_WHEEL:
                wheelNav(s, 0);                    // left or right only: the wheel wraps forever
                break;
            case StickRoute.CTX_GRID: {
                int n = list.size(), ni = StickRoute.gridStep(mainIdx, n, s);
                if (ni == mainIdx) { bump(s, 0); break; }
                mainIdx = ni;
                tickFx(heavyDetent(s, n));
                moved(s, 0);
                break;
            }
            default:
                break;
        }
    }

    /** A quick push and release of the spinner: one step in that direction, still inside the list. */
    private void spinFlick(int fx, int fy) {
        finishAnims();
        int ctx = spinContext();
        if (StickRoute.action(StickRoute.SPINNER, ctx) == StickRoute.A_NONE) { bump(fx, fy); return; }
        if (spinLimit.take(1, SystemClock.uptimeMillis(), StickRoute.rate(ctx, stickSpeed)) == 0) return;
        switch (ctx) {
            case StickRoute.CTX_LIST:
                if (fy != 0) spinStep(ctx, fy);   // left and right would change tabs or values: ignored
                break;
            case StickRoute.CTX_WHEEL:
                if (fx != 0) wheelNav(fx, 0);     // up and down would leave the wheel: ignored
                break;
            case StickRoute.CTX_GRID: {
                int n = list.size(), ni = StickRoute.gridMove(mainIdx, n, COLS, fx, fy);
                if (ni == mainIdx) { bump(fx, fy); break; }
                mainIdx = ni;
                fx(SoundMap.MOVE);
                moved(fx, fy);
                break;
            }
            default:
                break;
        }
    }

    /** One item next or previous, used by the stick dial and the shoulder buttons. */
    private void navLinear(int s) {
        if (quick != null) { quickStep(s); return; }
        if (panel != null && !panel.closing) {
            if (panel.move(s)) { tickFx(false); moved(0, s); } else bump(0, s);
            return;
        }
        if (zone == Z_MAIN) {
            int n = list.size();
            if (n <= 1) { bump(s, 0); return; }
            if (grid) {
                mainIdx = WheelMath.wrap(mainIdx + s, n);
                tickFx(heavyDetent(s, n));
                moved(s, 0);
            } else {
                wheelNav(s, 0);
            }
            return;
        }
        nav(s, 0);
    }

    private void okKey(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) {
                okTracking = true;
                okLong = false;
                okDown = e.getDownTime();
            } else if (okTracking && !okLong && e.getEventTime() - okDown >= LONG_MS) {
                okLong = true;
                longPress();
            }
        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            boolean canceled = (e.getFlags() & KeyEvent.FLAG_CANCELED) != 0;
            if (okTracking && !okLong && !canceled) {
                if (e.getEventTime() - okDown >= LONG_MS) longPress(); else click();
            }
            okTracking = false;
        }
    }

    private void backKey(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) {
                backTracking = true;
                backLong = false;
                backDown = e.getDownTime();
            } else if (backTracking && !backLong && e.getEventTime() - backDown >= LONG_MS) {
                backLong = true;
                if (quick == null && (panel == null || panel.closing)) openSettings(T_CONTROLS, null);
            }
        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            boolean canceled = (e.getFlags() & KeyEvent.FLAG_CANCELED) != 0;
            if (backTracking && !backLong && !canceled) {
                if (e.getEventTime() - backDown >= LONG_MS && quick == null && (panel == null || panel.closing)) openSettings(T_CONTROLS, null);
                else back();
            }
            backTracking = false;
        }
    }

    private void back() {
        if (quick != null) { if (quick.back()) { fx(SoundMap.BACK); focusChanged(true); } else closeQuick(true); return; }
        if (panel != null && !panel.closing) {
            fx(SoundMap.BACK);
            if (panel.onBack != null) panel.onBack.run(); else closePanel();
            return;
        }
        // Home screen: consume Back, just bring focus home.
        if (zone != Z_MAIN && !list.isEmpty()) {
            fx(SoundMap.BACK);
            setZone(Z_MAIN, 0, zone == Z_TOP ? 1 : -1);
        } else {
            bump(0, 0);
        }
    }

    private void nav(int dx, int dy) {
        if (quick != null) { quickNav(dx, dy); return; }
        if (panel != null && !panel.closing) {
            if (dy != 0) {
                if (panel.move(dy)) { fx(SoundMap.MOVE); moved(0, dy); } else bump(0, dy);
            } else if (dx != 0) {
                if (remoteSide(dx, panel.sideKind(), panel.leftmost(), true, panel.subPage(), panel.onStrip())) return;
                boolean onTabs = panel.focus == -1;
                if (panel.change(dx)) {
                    fx(SoundMap.TOGGLE);
                    if (onTabs) moved(dx, 0);
                    else if (fx3d()) tiltY.kick(dx * 120f);
                } else {
                    bump(dx, 0);
                }
            }
            return;
        }
        switch (zone) {
            case Z_MAIN:
                if (list.isEmpty()) { setZone(dy < 0 ? Z_TOP : Z_DOCK, dx, dy); return; }
                if (grid) gridNav(dx, dy); else wheelNav(dx, dy);
                break;
            case Z_TOP:
                if (dx != 0) {
                    int n = topIdx + dx;
                    if (n >= (homeNotesOn ? TOP_NOTES : TOP_NET) && n <= TOP_SYS) { topIdx = n; fx(SoundMap.MOVE); moved(dx, 0); } else bump(dx, 0);
                } else if (dy > 0) {
                    setZone(list.isEmpty() ? Z_DOCK : Z_MAIN, 0, dy);
                } else bump(0, dy);
                break;
            default:
                if (dx != 0) {
                    int n = dockIdx + dx;
                    if (n >= 0 && n < dock.size()) { dockIdx = n; fx(SoundMap.MOVE); moved(dx, 0); } else bump(dx, 0);
                } else if (dy < 0) {
                    setZone(list.isEmpty() ? Z_TOP : Z_MAIN, 0, dy);
                } else bump(0, dy);
                break;
        }
    }

    private void wheelNav(int dx, int dy) {
        int n = list.size();
        if (dx != 0) {
            if (n <= 1) { bump(dx, 0); return; }
            wheelTarget += dx;
            int shift = WheelMath.rebase(wheelTarget, n);
            if (shift != 0) {
                wheelTarget -= shift;
                wheelPos.shift(shift);
                for (TileView t : slots) if (t.vIndex != NONE) t.vIndex -= shift;
            }
            mainIdx = WheelMath.wrap(wheelTarget, n);
            tickFx(heavyDetent(dx, n));
            moved(dx, 0);
        } else if (dy < 0) {
            setZone(Z_TOP, 0, dy);
        } else {
            if (dock.isEmpty()) bump(0, dy); else setZone(Z_DOCK, 0, dy);
        }
    }

    private void gridNav(int dx, int dy) {
        int n = list.size();
        int r = mainIdx / COLS, c = mainIdx % COLS;
        if (dx != 0) {
            int nc = c + dx, ni = mainIdx + dx;
            if (nc >= 0 && nc < COLS && ni >= 0 && ni < n) { mainIdx = ni; fx(SoundMap.MOVE); moved(dx, 0); } else bump(dx, 0);
            return;
        }
        int nr = r + dy;
        if (nr < 0) { setZone(Z_TOP, 0, dy); return; }
        if (nr * COLS >= n) {
            if (dock.isEmpty()) bump(0, dy); else setZone(Z_DOCK, 0, dy);
            return;
        }
        mainIdx = Math.min(nr * COLS + c, n - 1);
        fx(SoundMap.MOVE);
        moved(0, dy);
    }

    private void click() {
        if (quick != null) {
            fx(SoundMap.SELECT);
            quick.ok();
            return;
        }
        if (panel != null && !panel.closing) {
            Panel.Row r = panel.current();
            boolean sub = r != null && (r.sub || r.keepOk);   // 2.42: a preview row plays its own sound
            if (panel.ok() && !sub) fx(SoundMap.SELECT);
            frame.unlock(SystemClock.uptimeMillis());
            lockArmed = true;
            return;
        }
        switch (zone) {
            case Z_MAIN:
                if (mainIdx < list.size()) launch(list.get(mainIdx), grid && mainIdx < gridTiles.size() ? gridTiles.get(mainIdx) : centerSlot());
                break;
            case Z_TOP:
                if (topIdx == TOP_NOTES) openNotesList(); else if (topIdx == TOP_NET) openNetwork(); else openSettings(T_CONTROLS, null);
                break;
            default:
                if (dockIdx < dock.size()) {
                    Chip c = dock.get(dockIdx);
                    if (c.action != null) c.action.run();
                }
                break;
        }
    }

    private View centerSlot() {
        for (TileView t : slots) if (t.vIndex == wheelTarget) return t;
        return null;
    }

    private void longPress() {
        if (quick != null || (panel != null && !panel.closing)) return;
        if (zone == Z_MAIN && mainIdx < list.size()) openTileMenu(list.get(mainIdx));
        else if (zone == Z_DOCK && dockIdx < dock.size() && dock.get(dockIdx).app != null) openDockMenu(dock.get(dockIdx).app);
        else if (zone == Z_TOP) openSettings(T_CONTROLS, null);
    }

    // ------------------------------------------------------------------ actions

    private void launch(final AppStore.App a, final View from) {
        if (a == null) return;
        // 2.12 performance mode: close the background apps when a game (or a chosen app) starts
        try {
            String pr = PerfRunner.consider(this, prefs, a.cn.getPackageName());
            if (pr != null) toast(pr);
        } catch (Throwable ignored) {}
        // 2.8: LAUNCH WITH PROFILE: apply the display profile first (a new value asks KEEP or REVERT here)
        try {
            if (ProfileRunner.get(this).launchWith(a.cn.getPackageName(), () -> launchNow(a, from))) return;
        } catch (Throwable ignored) {}
        launchNow(a, from);
    }

    private void launchNow(AppStore.App a, View from) {
        if (a == null) return;
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(a.leanback ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER)
                .setComponent(a.cn)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        Bundle opts = null;
        try {
            if (from != null && from.getWidth() > 0)
                opts = ActivityOptions.makeScaleUpAnimation(from, 0, 0, from.getWidth(), from.getHeight()).toBundle();
        } catch (Throwable ignored) {}
        try {
            startActivity(i, opts);
            fx(SoundMap.LAUNCH);
            noteLaunch(a);
            return;
        } catch (Throwable ignored) {}
        try {
            PackageManager pm = getPackageManager();
            Intent li = pm.getLeanbackLaunchIntentForPackage(a.cn.getPackageName());
            if (li == null) li = pm.getLaunchIntentForPackage(a.cn.getPackageName());
            if (li != null) {
                li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(li);
                fx(SoundMap.LAUNCH);
                noteLaunch(a);
                return;
            }
        } catch (Throwable ignored) {}
        fx(SoundMap.ERROR);
        toast("Could not open " + a.label);
        refresh(true);
    }

    /** Recents source A: launches made through Deck. The dock catches up in onResume. */
    private void noteLaunch(AppStore.App a) {
        recents.record(a.key, System.currentTimeMillis());
        prefs.edit().putString("recents", recents.save()).apply();
    }

    private boolean startFirst(Intent... candidates) {
        for (Intent i : candidates) {
            if (i == null) continue;
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return true;
            } catch (Throwable ignored) {}
        }
        if (sounds != null) fx(SoundMap.ERROR);
        toast("Not available on this device");
        return false;
    }

    private void openNetwork() {
        startFirst(new Intent(Settings.ACTION_WIFI_SETTINGS),
                new Intent(Settings.ACTION_WIRELESS_SETTINGS),
                new Intent(Settings.ACTION_SETTINGS));
    }

    private boolean canResolve(Intent i) {
        try { return i.resolveActivity(getPackageManager()) != null; } catch (Throwable t) { return false; }
    }

    private Intent stockHomeIntent() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(STOCK_HOME);
    }

    private boolean stockHomeEnabled() {
        try {
            ApplicationInfo ai = getPackageManager().getApplicationInfo(STOCK_HOME, 0);
            return ai.enabled && canResolve(stockHomeIntent());
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ 2.2 controller tests

    private void openPadTestChooser() {
        final Panel p = new Panel(this, "padtest", "Gamepad test");
        p.onBack = () -> openSetup(SetupMap.TESTS, "GAMEPAD TEST");
        p.add(new Panel.Row("FULL TEST").info("BUTTONS STAY LIT. PRESS ALL 16 TO FINISH").ok(() -> openPadTest(true)));
        p.add(new Panel.Row("QUICK TEST").info("A BUTTON LIGHTS ONLY WHILE HELD").ok(() -> openPadTest(false)));
        p.add(new Panel.Row("HOW TO EXIT").two("BACK ON THE REMOTE, HOLD START + SELECT FOR 2 S, CLICK EXIT WITH THE CURSOR, OR TURN THE CONTROLLER OFF"));
        p.add(new Panel.Row("OPTIONAL BUTTONS").two("THE PS OR GUIDE BUTTON AND THE TOUCHPAD CLICK ARE SHOWN BUT NOT COUNTED. MANY BOXES SWALLOW THEM."));
        openPanel(p);
    }

    private void openPadTest(boolean full) {
        showTest(new PadTestView(this, this, reduce, full, padId), "GAMEPAD TEST");
    }

    /** 2.23: Setup, SYSTEM, INPUT LAB: what the last key or button said about its device, and the verdict. */
    private void openInputLab() {
        showTest(new InputLabView(this, this, reduce), "INPUT LAB");
        testBack = () -> openSettings(T_CONTROLS, "INPUT LAB");
    }

    private void openGyroTest() {
        showTest(new GyroTestView(this, this, reduce, padId, gyroFollow, gyroStrength, gyroOn, calStore), "GYRO TEST");
    }

    /** 2.3: the three step gyro calibration. fromTest: go back to the gyro test when it closes. */
    private void openGyroCal(boolean fromTest) {
        calFromTest = fromTest;
        showTest(new GyroCalView(this, this, reduce, padId, calStore), "GYRO CALIBRATION");
    }

    @Override public void testCalibrate() {
        if (test == null) return;
        removeTest();
        openGyroCal(true);
    }

    private void showTest(TestScreen v, String row) {
        if (root == null) return;
        if (remapGate != null) remapGate.reset();
        if (test != null) removeTest();
        if (quick != null) closeQuick(false);
        final Panel underPanel = panel;   // 2.32: the panel stays under the test screen until its fade in is over, so nothing cuts
        panel = null;
        flySource = null;
        pushBack(0f);
        if (hudToast != null) hudToast.dismiss();
        h.removeCallbacks(navRepeat);
        navDx = 0;
        navDy = 0;
        keyHeld = false;
        dial.update(0f, 0f, SystemClock.uptimeMillis());   // a stick held while the test opens must not stay "active" behind it
        lockArmed = false;
        testRow = row;
        test = v;
        root.addView(v, new Abs.LP(0, 0, Ui.W, Ui.H));
        fadeTestIn(v, underPanel);
        if (glow != null) glow.setVisibility(View.GONE);
        try {
            android.hardware.input.InputManager im = getSystemService(android.hardware.input.InputManager.class);
            if (im != null) {
                testDevices = new android.hardware.input.InputManager.InputDeviceListener() {
                    @Override public void onInputDeviceAdded(int id) {}
                    @Override public void onInputDeviceChanged(int id) {}
                    @Override public void onInputDeviceRemoved(int id) { if (test != null) test.deviceRemoved(id); }
                };
                im.registerInputDeviceListener(testDevices, h);
            }
        } catch (Throwable ignored) {}
        updateGyro();
        fx(SoundMap.MENU_OPEN);
    }

    // ------------------------------------------------------------------ 2.32 test screens and the tutorial fade in and out

    private static final long TEST_FADE_MS = 200;
    private TestScreen testOut;
    private Panel testUnder;

    /** The test screen fades in over whatever was there (the old panel goes when it is done). Reduce effects: at once. Any key finishes it. */
    private void fadeTestIn(final TestScreen v, final Panel under) {
        testUnder = under;
        if (reduce) { dropUnder(); return; }
        v.setAlpha(0f);
        v.animate().alpha(1f).setDuration(TEST_FADE_MS).withEndAction(this::dropUnder).start();
    }

    private void dropUnder() {
        Panel p = testUnder;
        testUnder = null;
        if (p != null && root != null) root.removeView(p);
        TestScreen t = test;
        if (t != null) { t.animate().cancel(); t.setAlpha(1f); }
    }

    /** A leaving test screen is gone at once (a key, another test, the end of Deck). */
    private void dropTestOut() {
        TestScreen o = testOut;
        testOut = null;
        if (o == null) return;
        o.animate().cancel();
        if (root != null) root.removeView(o);
    }

    /** Takes the test screen away without opening anything else. */
    private void removeTest() { removeTest(false); }

    /** fade: the screen fades out over what comes next (the Setup panel opening under it) instead of vanishing. */
    private void removeTest(boolean fade) {
        TestScreen v = test;
        if (v == null) return;
        dropTestOut();
        dropUnder();
        test = null;
        testBack = null;
        try { v.stop(); } catch (Throwable ignored) {}
        if (root != null) {
            if (fade && !reduce && !destroyed) {
                testOut = v;
                v.animate().cancel();
                v.animate().alpha(0f).setDuration(TEST_FADE_MS).withEndAction(this::dropTestOut).start();
            } else {
                root.removeView(v);
            }
        }
        try {
            android.hardware.input.InputManager im = getSystemService(android.hardware.input.InputManager.class);
            if (im != null && testDevices != null) im.unregisterInputDeviceListener(testDevices);
        } catch (Throwable ignored) {}
        testDevices = null;
        updateGyro();
        focusChanged(false);
        if (v instanceof TutorialView) h.postDelayed(this::maybeOfferGyroIntro, 1500);
    }

    @Override public void closeTest(String toast) {
        if (test == null) return;
        boolean backToGyroTest = test instanceof GyroCalView && calFromTest;
        Runnable back = testBack;
        calFromTest = false;
        removeTest(true);   // 2.32: the screen fades out while Setup opens under it
        fx(SoundMap.MENU_CLOSE);
        if (toast != null) toast(toast);
        if (back != null) back.run();
        else if (backToGyroTest) openGyroTest();
        else openSetupRow(testRow);
    }

    @Override public void testFx(int ev) { fx(ev); }

    /** 2.4.1: the navigator stick is the one that is not the WHEEL STICK. */
    @Override public boolean testNavStickLeft() { return stickRight; }

    // ------------------------------------------------------------------ PS quick menu

    private static boolean noteFlyUp() {
        NoteHub nh = NoteHub.peek();
        return nh != null && nh.listing();
    }

    boolean windowCcOpen() { return quick != null; }

    boolean windowCcClosing() { return quickOut != null; }

    /** A control center is up over home, in this window or the service's. */
    private boolean ccUp() {
        PsService s = PsService.live;
        return quick != null || (s != null && s.menuUp());
    }

    /** 2.47: the PS button, a held menu key or a remap on home. The one owner of the control center decides. */
    private void toggleQuick(long press) {
        PsService s = PsService.live;
        if (s != null) { s.control(CcOwner.TOGGLE, press, mode == InputMode.GAMEPAD); return; }
        int a = CcOwner.NOW.request(CcOwner.TOGGLE, press, false, quick != null, quickOut != null, false, false);
        if (a == CcOwner.OPEN_WINDOW) openQuick();
        else if (a == CcOwner.CLOSE_WINDOW) closeQuick(true);
    }

    /** 2.47: the service's menu is about to cover home: put away what Deck's own menu would have. */
    void overlayCcOpens() {
        if (root == null) return;
        if (panel != null) { panel.onBack = null; closePanel(); }
        h.removeCallbacks(navRepeat);
        h.removeCallbacks(ccHold);
        navDx = 0;
        navDy = 0;
        keyHeld = false;
        okTracking = false;
        backTracking = false;
    }

    /** 2.47: tiles of the service's menu that open one of Deck's own screens. */
    void saverFromCc() { if (root != null) startPreview(); }

    void profileFromCc(String pkg) {
        if (root == null) return;
        if (pkg == null) openProfiles(null); else openProfile(pkg);
    }

    // ---- 2.47: with the service off, a cast that arrives waits until this window's control center closes
    private boolean mirrorHeld;

    /** @return true when the mirror screen has to wait: it would cover the open control center. */
    boolean holdMirror() {
        if (quick == null) return false;
        mirrorHeld = true;
        return true;
    }

    private void showHeldMirror(long after) {
        if (!mirrorHeld) return;
        mirrorHeld = false;
        final android.content.Context app = getApplicationContext();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> AirControl.event(app, AirControl.EVENT_SHOW, null), after);
    }

    private void openQuick() {
        if (root == null || quick != null) return;
        if (panel != null) { panel.onBack = null; closePanel(); }
        QuickMenu q = new QuickMenu(this, ccHost);
        q.effects = !reduce;
        q.gamepad = mode == InputMode.GAMEPAD;
        q.style = glyphStyle;
        AnimConfig.reveal(anim, AnimConfig.QUICK, reduce, scratchText);
        q.anim(engine, typeTicks, typeFx, scratchText, AnimConfig.glass(anim), AnimConfig.rtl(anim));
        AnimConfig.flyout(anim, AnimConfig.QUICK, reduce, q.fa.p);
        removeQuickOut();
        root.addView(q, new Abs.LP(0, 0, Ui.W, Ui.H));
        quick = q;
        // 2.4: the same flyout as the app menus (panel grows, text types in), without the icon glide
        q.startOpen(engine.now());
        fx(AnimConfig.sound(anim) ? SoundMap.FLYOUT_OPEN : SoundMap.MENU_OPEN);
        focusChanged(true);
        engine.kick();
    }

    void closeQuick(boolean sound) {
        final QuickMenu q = quick;
        if (q == null) return;
        if (q.inNotes()) NoteHub.get(this).markAllRead();   // the list was on screen, so nothing in it is new
        quick = null;
        removeQuickOut();
        q.startClose(engine.now());
        if (q.gone()) root.removeView(q); else quickOut = q;
        if (sound) fx(AnimConfig.sound(anim) ? SoundMap.FLYOUT_CLOSE : SoundMap.MENU_CLOSE);
        focusChanged(true);
        engine.kick();
        showHeldMirror(260);
    }

    private void removeQuickOut() {
        if (quickOut == null) return;
        if (root != null) root.removeView(quickOut);
        quickOut = null;
    }

    /** 2.37: the stick dial, the shoulder buttons and the pointer wheel only move the focus, they never turn a box. */
    private void quickStep(int d) {
        if (quick == null) return;
        if (quick.step(d)) { fx(SoundMap.MOVE); focusChanged(true); } else bump(0, d);
    }

    private void quickNav(int dx, int dy) {
        if (quick == null) return;
        quick.held = keyHeld;
        if (dy != 0) {
            if (quick.move(dy)) { fx(quick.sfx(SoundMap.MOVE)); focusChanged(true); } else bump(0, dy);
        } else if (dx != 0) {
            if (remoteSide(dx, quick.sideKind(), quick.atLeft(), quick.atRight(), quick.subPage(), quick.onStrip())) return;
            if (quick.change(dx)) fx(quick.sfx(SoundMap.TOGGLE)); else bump(dx, 0);
        }
    }

    /**
     * 2.28 remote mode: Samsung style Left and Right (see RemoteSideNav). Right enters a deeper row like OK, Left goes back like Back.
     * Only the first press of a key does it, so a held key cannot walk through pages. A gamepad is never affected.
     * @return true when the key was handled here
     */
    private boolean remoteSide(int dx, int kind, boolean atLeft, boolean atRight, boolean subPage, boolean onStrip) {
        int a = RemoteSideNav.act(RemoteUi.live(), dx, kind, atLeft, atRight, subPage, onStrip);
        if (a == RemoteSideNav.STEP) return false;
        if (keyHeld) return true;
        if (a == RemoteSideNav.ENTER) click(); else back();
        return true;
    }

    /** 2.8: the control center's tiles. What Deck's own window and the PS overlay share lives in CcHost. */
    private final CcHost ccHost = new CcHost(new CcHost.Env() {
        @Override public Context ctx() { return HomeActivity.this; }
        @Override public SharedPreferences prefs() { return prefs; }
        @Override public AppStore store() { return store; }
        @Override public IconCache.Icon icon(AppStore.App a) {
            IconCache.Icon ic = icons.get(a.key);
            if (ic == null) icons.request(a);
            return ic;
        }
        @Override public String foreground() { return null; }
        @Override public boolean service() { return PsService.live != null; }
        @Override public boolean global(int action) {
            PsService sv = PsService.live;
            return sv != null && sv.global(action);
        }
        @Override public boolean forceStop(String pkg) {
            PsService sv = PsService.live;
            return sv != null && sv.forceStop(pkg);
        }
        @Override public void closeThen(Runnable r, long ms) {
            closeQuick(false);
            h.postDelayed(r, ms);
        }
        @Override public void startThenClose(Runnable r) { closeQuick(false); r.run(); }
        @Override public void setup() { closeQuick(false); openSettings(T_CONTROLS, null); }
        @Override public void close() { closeQuick(true); }
        @Override public void wifiPassword(String ssid, String type) {
            WifiHost.ask(ssid, type);
            closeQuick(false);
            showWifiAsk();
        }
        @Override public boolean live() { return true; }
        @Override public boolean liveOn(String id) { return false; }
        @Override public String liveText(String id) { return null; }
        @Override public String liveAct(String id) {
            if (id.equals("d.saver")) { closeQuick(false); startPreview(); }
            return null;
        }
        @Override public String profile(String pkg) { closeQuick(false); openProfile(pkg); return null; }
        @Override public String profileQuick() { closeQuick(false); openProfiles(null); return null; }
        @Override public String restoreDisplay() { return ProfileRunner.get(HomeActivity.this).restoreNow(); }
        @Override public String profileText() {
            int n = ProfileRunner.get(HomeActivity.this).profiles().count();
            return n == 0 ? "NONE SET" : n + " SET";
        }
        @Override public String restartDeck() { closeQuick(false); recreate(); return null; }
        @Override public void toast(String t) { HomeActivity.this.toast(t); }
    });

    /** 2.8: the KEEP or REVERT prompt of a game profile, in front of Deck. */
    private KeepView keepView;
    private final DimInput dimIn = new DimInput();   // 2.31
    private DimInDeck dimDeck;
    private final ProfileRunner.Ui profileUi = new ProfileRunner.Ui() {
        @Override public void showKeep(GameProfiles.Profile p) {
            if (root == null || keepView != null) return;
            KeepView k = new KeepView(HomeActivity.this);
            k.set(profileLine(p), DisplayRules.KEEP_SECONDS, mode == InputMode.GAMEPAD);
            root.addView(k, new Abs.LP(0, 0, Ui.W, Ui.H));
            keepView = k;
            DimHub.get(HomeActivity.this).keepUp = true;
        }
        @Override public void keepTick(int seconds) { if (keepView != null) keepView.setSeconds(seconds); }
        @Override public void hideKeep() {
            if (keepView != null && root != null) root.removeView(keepView);
            keepView = null;
            DimHub.get(HomeActivity.this).keepUp = false;
        }
        @Override public void toast(String t) { HomeActivity.this.toast(t); }
    };

    private String profileLine(GameProfiles.Profile p) {
        String name = p.pkg;
        AppStore.App a = null;
        if (store != null) for (AppStore.App x : store.all) if (x.cn.getPackageName().equals(p.pkg)) { a = x; break; }
        if (a != null) name = a.label;
        return name.toUpperCase(Locale.ROOT) + "  " + p.scalePct + " PERCENT";
    }

    private void openPanel(Panel p) {
        Panel old = panel;
        boolean replacing = old != null;
        // 2.3: a refresh of the same screen (after an action) does not replay the text animation
        boolean refresh = replacing && p.kind.equals(old.kind) && p.title.equals(old.title);
        boolean docked = replacing && old.flyout && p.flyout && !old.closing;
        if (old != null) root.removeView(old);
        if (!p.flyout) { flySource = null; pushBack(0f); }
        panel = p;
        p.setGamepad(mode == InputMode.GAMEPAD, glyphStyle);
        String screen = AnimConfig.screenFor(p.kind);
        AnimConfig.reveal(anim, screen, reduce, scratchText);
        AnimConfig.reveal(anim, AnimConfig.CONFIRM, reduce, scratchConfirm);
        p.anim(engine, typeTicks, typeFx, scratchText, scratchConfirm, AnimConfig.glass(anim), AnimConfig.rtl(anim));
        // 2.5: a refresh quiets this one reveal only. 2.4.1 set NONE on the parameters the panel keeps,
        // and the panel stayed on NONE for every later tab switch.
        if (refresh) p.quietNext();
        p.setReduce(reduce);
        if (p.flyout) {
            AnimConfig.flyout(anim, screen, reduce, scratchFly);
            p.fa.p.set(scratchFly);
        }
        p.open = new Spring(engine, 260f, 0.78f, 0.002f);
        boolean still = p.flyout || reduce;   // reduce effects: the panel is there at once
        float start = still ? 1f : (replacing ? 0.7f : 0f);
        p.open.snap(start);
        p.setAlpha(start);
        root.addView(p, root.indexOfChild(frame), new Abs.LP(0, 0, Ui.W, Ui.H));
        p.open.to(1f);
        p.startOpen(engine.now(), docked);
        if (p.flyout && !docked) fx(AnimConfig.sound(anim) ? SoundMap.FLYOUT_OPEN : SoundMap.MENU_OPEN);
        else if (!replacing) fx(SoundMap.MENU_OPEN);
        focusChanged(true);
        engine.kick();
    }

    void closePanel() {
        if (panel == null || panel.closing) return;
        panel.closing = true;
        if (panel.flyout) {
            panel.startClose(engine.now());
            fx(AnimConfig.sound(anim) ? SoundMap.FLYOUT_CLOSE : SoundMap.MENU_CLOSE);
        } else {
            if (reduce) panel.open.snap(0f); else panel.open.to(0f);
            fx(SoundMap.MENU_CLOSE);
        }
        focusChanged(true);
        engine.kick();
    }

    /** Close the panel with its animation, then run next (the preview goes back to its options this way). */
    private void closePanelThen(Runnable next) {
        if (panel == null) { if (next != null) next.run(); return; }
        panel.afterClose = next;
        closePanel();
    }

    /**
     * 2.3 options flyout for one item: the focused tile's (or chip's) icon glides to the dock and
     * the panel grows beside it. Replacing a flyout (Change icon, and back) keeps the icon docked.
     */
    private void openFlyout(Panel p, AppStore.App a) {
        boolean docked = panel != null && panel.flyout && !panel.closing;
        if (docked) {
            flyRect.set(panel.flyFrom);
        } else {
            if (!focusRect(flyRect)) flyRect.set(Ui.W / 2f - Ui.px(280), Ui.H / 2f - Ui.px(158), Ui.W / 2f + Ui.px(280), Ui.H / 2f + Ui.px(158));
            flySource = focusView();
        }
        IconCache.Icon ic = null;
        if (a != null) {
            ic = icons.get(a.key);
            if (ic == null) icons.request(a);
            p.flyKey = a.key;
        }
        p.flyout(flyRect, ic, a == null ? "SAMPLE APP" : a.label, AnimConfig.rightSide(anim));
        openPanel(p);
    }

    /** Where the focused app tile or dock chip is now, in root px. */
    private boolean focusRect(RectF out) {
        float u = Ui.u;
        if (zone == Z_DOCK && dockIdx < dock.size()) { chipRect(dock.get(dockIdx), out); return true; }
        if (list.isEmpty()) return false;
        if (!grid) {
            float w = CW * u * 1.06f, hh = CH * u * 1.06f;
            out.set(WCX * u - w / 2, WCY * u - hh / 2, WCX * u + w / 2, WCY * u + hh / 2);
            return true;
        }
        if (mainIdx >= gridTiles.size()) return false;
        TileView t = gridTiles.get(mainIdx);
        float sc = t.getScaleX();
        float cx = t.getLeft() + t.getWidth() / 2f + t.getTranslationX(), cy = t.getTop() + t.getHeight() / 2f + gridScroll.value + t.getTranslationY();
        out.set(cx - t.getWidth() * sc / 2, cy - t.getHeight() * sc / 2, cx + t.getWidth() * sc / 2, cy + t.getHeight() * sc / 2);
        return true;
    }

    private View focusView() {
        if (zone == Z_DOCK && dockIdx < dock.size()) return dock.get(dockIdx);
        if (zone != Z_MAIN || list.isEmpty()) return null;
        if (grid) return mainIdx < gridTiles.size() ? gridTiles.get(mainIdx) : null;
        return centerSlot();
    }

    /**
     * 2.3: a key press, stick move or click during an animation finishes every animation at
     * once (open, close, typing, toast); the input is then applied as usual.
     */
    private boolean finishAnims() {
        boolean any = false;
        if (panel != null) {
            if (panel.finishAnim()) any = true;
            if (panel.open != null && panel.open.active) { panel.open.snap(panel.closing ? 0f : 1f); any = true; }
            if (panel.closing) { removePanelNow(); any = true; }
            else if (any) applyPanel();
        }
        if (quick != null && quick.finishAnim()) any = true;
        if (quickOut != null) { removeQuickOut(); any = true; }
        if (hudToast != null && hudToast.finishAnim()) any = true;
        if (any) engine.kick();
        return any;
    }

    private void setLayout(boolean g) {
        if (g == grid) return;
        grid = g;
        prefs.edit().putString("layout", grid ? "grid" : "wheel").apply();
        AppStore.App a = mainIdx < list.size() ? list.get(mainIdx) : null;
        rebuildLists(a == null ? null : a.key);
        fx(SoundMap.TOGGLE);
    }

    private void setStats(boolean on) {
        statsOn = on;
        prefs.edit().putBoolean("stats", on).apply();
        stats.enabled = on;
        stats.invalidate();
        h.removeCallbacks(statsTick);
        statsTick.run();
        fx(SoundMap.TOGGLE);
    }

    private static String onOff(boolean b) { return b ? "ON" : "OFF"; }

    // ------------------------------------------------------------------ 2.36 Setup: three tabs, menus and ADVANCED screens

    /** A tab of Setup: CONTROLS, APPS AND GAMES or SYSTEM. SetupMap says which rows each one has. */
    private void openSettings(int tab, String row) {
        final Panel p = new Panel(this, "settings", getString(R.string.app_name) + " setup");
        for (int i = 0; i < SetupMap.TOPS.length; i++) {
            p.tab(SetupMap.TAB_NAMES[i]);
            for (String id : SetupMap.rows(SetupMap.TOPS[i])) addSetupRow(p, SetupMap.TOPS[i], id);
        }
        p.selectLabel(tab, row);
        openPanel(p);
    }

    /** A screen under a tab, with row selected (null for the first). A tab name opens the tab itself. */
    private void openSetup(final String screen, String row) {
        int top = SetupMap.tab(screen);
        if (top >= 0) { openSettings(top, row); return; }
        final Panel p = setupPanel(screen);
        p.onBack = () -> openSetup(SetupMap.parent(screen), SetupMap.opener(screen));
        if (SetupMap.SYSTEM_ADV.equals(screen)) PackHost.get(this).refresh();
        for (String id : SetupMap.rows(screen)) addSetupRow(p, screen, id);
        p.selectLabel(0, row);
        openPanel(p);
    }

    /** Opens the screen that holds this row. For returns from a test or a learn screen. */
    private void openSetupRow(String row) {
        String screen = SetupMap.screenOf(row);
        openSetup(screen == null ? SetupMap.CONTROLS : screen, row);
    }

    private Panel setupPanel(String screen) {
        String title = SetupMap.title(screen);
        switch (screen) {
            case SetupMap.CONTROLS_ADV: return new Panel(this, "ctladv", title);
            case SetupMap.APPS_ADV: return new Panel(this, "appsadv", title);
            case SetupMap.LOOK: return new Panel(this, "look", title);
            case SetupMap.LOOK_ADV: return new Panel(this, "lookadv", title);
            case SetupMap.SOUND: return new Panel(this, "soundfeel", title);
            case SetupMap.SOUND_ADV: return new Panel(this, "soundadv", title);
            case SetupMap.PHONE: return new Panel(this, "phone", title);
            case SetupMap.PHONE_ADV: return new Panel(this, "phoneadv", title);
            case SetupMap.SPOTIFY: return new Panel(this, "spotify", title);
            case SetupMap.PLAY: return new Panel(this, "playontv", title);
            case SetupMap.NOTES: return new Panel(this, "notes", title);
            case SetupMap.NOTES_ADV: return new Panel(this, "notesadv", title);
            case SetupMap.UPDATES: return new Panel(this, "updates", title);
            case SetupMap.UPDATES_ADV: return new Panel(this, "updadv", title);
            case SetupMap.TESTS: return new Panel(this, "testmenu", title);
            case SetupMap.PHONE_TESTS: return new Panel(this, "phonetests", title);
            case SetupMap.IOS: return new Panel(this, "iosalerts", title);
            case SetupMap.SYSTEM_ADV: return new Panel(this, "sysadv", title);
            case SetupMap.BRIGHT: return new Panel(this, "bright", title);
            case SetupMap.CASTING: return new Panel(this, "casting", title);
            case SetupMap.CASTING_ADV: return new Panel(this, "castadv", title);
            default: return new Panel(this, "brightadv", title);
        }
    }

    private static Panel.Row rowNamed(Panel p, String label) {
        for (Panel.Row r : p.rows()) if (label.equals(r.label)) return r;
        return null;
    }

    private void addAdvancedRow(Panel p, final String screen) {
        for (final String s : SetupMap.SCREENS) {
            if (screen.equals(SetupMap.parent(s)) && SetupMap.ADVANCED.equals(SetupMap.opener(s))) {
                p.add(new Panel.Row("ADVANCED").sub().ok(() -> openSetup(s, null)));
                return;
            }
        }
    }

    /** A hold key chooser over TV_KEYS: the values and the current index. */
    private static String[] holdKeyNames() {
        String[] n = new String[TV_KEYS.length];
        for (int i = 0; i < n.length; i++) n[i] = i == 0 ? "OFF" : "HOLD " + TouchVol.holdKeyName(TV_KEYS[i]);
        return n;
    }

    private static int holdKeyIndex(int code) {
        for (int i = 0; i < TV_KEYS.length; i++) if (TV_KEYS[i] == code) return i;
        return 0;
    }

    private String psButtonStatus() {
        String list = a11yList();
        int st = psStatus();
        boolean seenSvc = prefs.getBoolean(PsService.PREF_SEEN, false);
        return PsSetup.statusLine(st, PsSetup.listed(list), a11yOn())
                + "  //  SEEN ON THE VISOR HOME SCREEN: " + (psSeen ? "YES" : "NO, PRESS IT THERE ONCE")
                + "  //  SEEN BY THE OVERLAY SERVICE: " + (st != PsSetup.ON && !seenSvc ? "SERVICE NOT RUNNING" : (seenSvc ? "YES" : "NO"))
                + "  //  " + PsSetup.verdict(st, psSeen, seenSvc);
    }

    private String dimStatusText() {
        DimHub hub = DimHub.get(this);
        return hub.status() + "  //  EXTRA DIM: " + hub.extraStatus + "  //  NIGHT LIGHT: " + hub.nightStatus();
    }

    private static String warmthText(DimHub dim, int kelvin) {
        return NightColor.warmText(kelvin) + (dim.clamped(kelvin) ? "  THIS TV STOPS AT 2600K" : "");
    }

    private void openNightTest(boolean offer) {
        try { startActivity(new Intent(this, NightTestActivity.class).putExtra(NightTestActivity.EXTRA_OFFER, offer)); }
        catch (Throwable t) { toast("The test could not open"); }
    }

    /** One Setup row, by its label. The code of a row is the same wherever SetupMap puts it: same pref key, same effect. */
    /** 2.37: what one direction of the notification flyout does. */
    private void flyRow(Panel p, final NoteHub hub, Panel.Row row, int dir) {
        final String key = FlyoutMap.KEYS[dir];
        final Panel.Row r = p.add(row.values(hub.flyChoice(dir), FlyoutMap.NAMES));
        r.change(() -> { prefs.edit().putInt(key, r.sel).apply(); hub.changed(); });
    }

    /** 2.37: how a control center box is drawn. */
    private void styleRow(Panel p, Panel.Row row, final String key) {
        final Panel.Row r = p.add(row.values(KnobMath.style(prefs.getInt(key, KnobMath.KNOB)), KnobMath.STYLE_NAMES));
        r.change(() -> prefs.edit().putInt(key, r.sel).apply());
    }

    /** 2.67: which app opens a site's links. Twitch has a row only when there is something to pick. */
    private void addSiteRow(final Panel p, Panel.Row row, final String site) {
        final PlayDoor play = PlayDoors.get();
        if (play == null) return;
        final java.util.List<String[]> apps = play.siteApps(this, site);
        final String kept = play.chosenSite(this, site);
        if ("TWITCH".equals(site) && apps.size() < 2 && kept.isEmpty()) return;
        final String[] names = new String[apps.size() + 2], values = new String[apps.size() + 2];
        names[0] = apps.isEmpty() ? "NO APP FOUND" : "NOT PICKED YET";
        values[0] = "";
        names[1] = "ASK EVERY TIME";
        values[1] = "ask";
        for (int i = 0; i < apps.size(); i++) {
            values[i + 2] = apps.get(i)[0];
            names[i + 2] = apps.get(i)[1].toUpperCase(Locale.ROOT);
        }
        final int was = Math.max(0, java.util.Arrays.asList(values).indexOf(kept));
        final Panel.Row pick = p.add(row.values(was, names));
        pick.change(() -> play.chooseSite(this, site, values[pick.sel]));
    }

    private void addSetupRow(final Panel p, final String screen, String id) {
        final DimHub dim = DimHub.get(this);
        final DimConfig dc = dim.cfg;
        final NoteHub hub = NoteHub.get(this);
        switch (id) {
            case SetupMap.ADVANCED: {
                // the public build has no updater, so its UPDATES menu has nothing to put there
                if (SetupMap.UPDATES.equals(screen) && !UpdateService.get(this).available()) {
                    p.add(new Panel.Row("ABOUT UPDATES").two("THIS BUILD HAS NO INTERNET PERMISSION, SO IT NEVER CONTACTS GITHUB. UPDATE IT BY HAND, SEE docs/updates.md."));
                } else addAdvancedRow(p, screen);
                break;
            }
            case SetupMap.BUTTONS: {
                RemapTable t = RemapPrefs.table(prefs);
                for (int code : RemapKey.STANDARD_FIRST) addRemapRow(p, RemapKey.pack(code, 0, 0, 0), t);
                for (int i = 0; i < t.size(); i++) {
                    long k = t.keyAt(i);
                    if (RemapKey.cls(k) != RemapKey.STANDARD || firstFive(k)) continue;
                    addRemapRow(p, k, t);
                }
                break;
            }

            // ---------------------------------------------------------- CONTROLS
            case "REMOTE MODE UI": {
                // 2.24 remote mode: how the screens adapt while a remote is the last input
                final Panel.Row rui = p.add(new Panel.Row("REMOTE MODE UI").values(RemoteUi.enabled ? 0 : 1, "AUTO", "OFF"));
                rui.change(() -> {
                    prefs.edit().putInt(RemoteBar.PREF_ON, rui.sel).apply();
                    RemoteBar.load(prefs);
                    applyRemoteUi();
                });
                break;
            }
            case "REMOTE MENU KEY": {
                final Panel.Row rmk = p.add(new Panel.Row("REMOTE MENU KEY").values(RemoteCcKey.clamp(RemoteUi.menuKey), RemoteCcKey.NAMES));
                rmk.change(() -> {
                    prefs.edit().putInt(RemoteBar.PREF_KEY, rmk.sel).apply();
                    RemoteBar.load(prefs);
                    hud.invalidate();
                    if (rmk.sel == RemoteCcKey.LEARNED) openMenuKeyLearn();
                });
                break;
            }
            case "WHEEL STICK": {
                final Panel.Row sk = p.add(new Panel.Row("WHEEL STICK").values(stickRight ? 0 : 1, "RIGHT", "LEFT"));
                sk.change(() -> {
                    stickRight = sk.sel == 0;
                    prefs.edit().putString("stick", stickRight ? "right" : "left").apply();
                    hud.setMode(mode, glyphStyle, stickRight, false);
                });
                break;
            }
            case "GYRO SWAY": {
                final Panel.Row gy = p.add(new Panel.Row("GYRO SWAY").values(gyroOn ? 1 : 0, "OFF", "ON"));
                gy.change(() -> {
                    gyroOn = gy.sel == 1;
                    prefs.edit().putBoolean("gyro", gyroOn).apply();
                    updateGyro();
                });
                break;
            }
            case "TOUCHPAD VOLUME": {
                // 2.8 touchpad volume: hold a key and drag a finger on the touchpad
                final Panel.Row tvk = p.add(new Panel.Row("TOUCHPAD VOLUME").values(holdKeyIndex(touchVol.holdKey), holdKeyNames()));
                tvk.change(() -> { prefs.edit().putInt(TouchVolInput.K_KEY, TV_KEYS[tvk.sel]).apply(); loadTouchVol(); });
                break;
            }
            case "STICK VOLUME": {
                // 2.10 stick volume: hold a key and spin the right stick
                final Panel.Row svk = p.add(new Panel.Row("STICK VOLUME").values(holdKeyIndex(stickVol.holdKey), holdKeyNames()));
                svk.change(() -> { prefs.edit().putInt(StickVolInput.K_KEY, TV_KEYS[svk.sel]).apply(); loadTouchVol(); });
                break;
            }
            case "LEARN A BUTTON":
                p.add(new Panel.Row("LEARN A BUTTON").sub().ok(this::showRemapLearn));
                break;
            case "COMBOS":
                p.add(new Panel.Row("COMBOS").info(comboSummary()).sub().ok(() -> openCombos(null)));
                break;
            case "REMAPS ON": {
                final Panel.Row ro = p.add(new Panel.Row("REMAPS ON").values(RemapPrefs.master(prefs) ? 1 : 0, "OFF", "ON"));
                ro.change(() -> prefs.edit().putBoolean(RemapPrefs.KEY_MASTER, ro.sel == 1).apply());
                break;
            }
            case "INPUT LAB":
                p.add(new Panel.Row("INPUT LAB").sub().ok(this::openInputLab));
                break;

            // ---------------------------------------------------------- CONTROLS, ADVANCED
            case "WHEEL STICK SPEED": {
                final Panel.Row ssp = p.add(new Panel.Row("WHEEL STICK SPEED").values(StickRoute.speedIndex(stickSpeed), StickRoute.SPEED_NAMES));
                ssp.change(() -> {
                    stickSpeed = StickRoute.SPEEDS[ssp.sel];
                    prefs.edit().putInt("stickSpeed", stickSpeed).apply();
                    dial.detent = StickRoute.detent(stickSpeed);
                    spinLimit.reset();
                });
                break;
            }
            case "GYRO SENSOR": {
                final Panel.Row gs = p.add(new Panel.Row("GYRO SENSOR").info(gyroStatus()));
                gs.ok(() -> { gs.info = gyroStatus(); p.invalidate(); });
                break;
            }
            case "GYRO DIRECTION": {
                final Panel.Row gd = p.add(new Panel.Row("GYRO DIRECTION").values(gyroFollow ? 0 : 1, "FOLLOW", "OPPOSITE"));
                gd.change(() -> {
                    gyroFollow = gd.sel == 0;
                    prefs.edit().putString("gyroDir", gyroFollow ? "follow" : "opposite").apply();
                    if (gyro != null) gyro.follow = gyroFollow;
                });
                break;
            }
            case "GYRO STRENGTH": {
                final Panel.Row gst = p.add(new Panel.Row("GYRO STRENGTH").slider(25, 200, 25, gyroStrength));
                gst.change(() -> {
                    gyroStrength = gst.val;
                    prefs.edit().putInt("gyroStrength", gyroStrength).apply();
                    if (gyro != null) gyro.filter.scale = gyroStrength / 100f;
                });
                break;
            }
            case "TOUCHPAD DIRECTION": {
                final Panel.Row tvd = p.add(new Panel.Row("TOUCHPAD DIRECTION").values(touchVol.dir, "UP AND DOWN", "LEFT AND RIGHT"));
                tvd.change(() -> { prefs.edit().putInt(TouchVolInput.K_DIR, tvd.sel).apply(); loadTouchVol(); });
                break;
            }
            case "TOUCHPAD SENSITIVITY": {
                String[] sens = new String[TouchVol.SENS_STEPS.length];
                for (int i = 0; i < sens.length; i++) sens[i] = TouchVol.sensName(i);
                final Panel.Row tvs = p.add(new Panel.Row("TOUCHPAD SENSITIVITY").values(touchVol.sens, sens));
                tvs.change(() -> { prefs.edit().putInt(TouchVolInput.K_SENS, tvs.sel).apply(); loadTouchVol(); });
                break;
            }
            case "TOUCHPAD INVERT": {
                final Panel.Row tvi = p.add(new Panel.Row("TOUCHPAD INVERT").values(touchVol.invert ? 1 : 0, "OFF", "ON"));
                tvi.change(() -> { prefs.edit().putBoolean(TouchVolInput.K_INV, tvi.sel == 1).apply(); loadTouchVol(); });
                break;
            }
            case "TOUCHPAD SEEN": {
                final Panel.Row tvz = p.add(new Panel.Row("TOUCHPAD SEEN").two(touchSeenText()));
                tvz.ok(() -> { tvz.info = touchSeenText(); p.invalidate(); });
                break;
            }
            case "STICK VOLUME SPEED": {
                final Panel.Row svs = p.add(new Panel.Row("STICK VOLUME SPEED").values(stickVol.speed, StickVol.SPEED_NAMES));
                svs.change(() -> { prefs.edit().putInt(StickVolInput.K_SPEED, svs.sel).apply(); loadTouchVol(); });
                break;
            }
            case "STICK VOLUME INVERT": {
                final Panel.Row svi = p.add(new Panel.Row("STICK VOLUME INVERT").values(stickVol.invert ? 1 : 0, "OFF", "ON"));
                svi.change(() -> { prefs.edit().putBoolean(StickVolInput.K_INV, svi.sel == 1).apply(); loadTouchVol(); });
                break;
            }
            case "BRIGHTNESS KEY": {
                final Panel.Row bk = p.add(new Panel.Row("BRIGHTNESS KEY").values(holdKeyIndex(dc.holdKey), holdKeyNames()));
                bk.change(() -> { prefs.edit().putInt(DimConfig.K_KEY, TV_KEYS[bk.sel]).apply(); dim.reload(); });
                break;
            }
            case "BRIGHTNESS STICK": {
                final Panel.Row bs = p.add(new Panel.Row("BRIGHTNESS STICK").values(dc.stickMode, DimStick.MODE_NAMES));
                bs.change(() -> { prefs.edit().putInt(DimConfig.K_STICK, bs.sel).apply(); dim.reload(); });
                break;
            }
            case "BRIGHTNESS INVERT": {
                final Panel.Row bi = p.add(new Panel.Row("BRIGHTNESS INVERT").values(dc.invert ? 1 : 0, "OFF", "ON"));
                bi.change(() -> { prefs.edit().putBoolean(DimConfig.K_INVERT, bi.sel == 1).apply(); dim.reload(); });
                break;
            }
            case "EXPAND KEY":
                p.add(new Panel.Row("EXPAND KEY").info(ExpandKey.prefText(hub.expandPref())).sub().ok(this::openExpandKey));
                break;
            case "REMAP OUTSIDE VISOR":
                p.add(new Panel.Row("REMAP OUTSIDE VISOR").info(psStatus() == PsSetup.ON ? "ON" : "OFF, NEEDS THE OVERLAY SERVICE"));
                break;
            case "REMAP IN GAMES": {
                final Panel.Row rg = p.add(new Panel.Row("REMAP IN GAMES").values(prefs.getBoolean(RemapTable.KEY_GAMES, false) ? 1 : 0, "OFF", "ON"));
                rg.change(() -> prefs.edit().putBoolean(RemapTable.KEY_GAMES, rg.sel == 1).apply());
                break;
            }
            case "RESET ALL REMAPS":
                p.add(new Panel.Row("RESET ALL REMAPS").danger().confirm("PRESS OK AGAIN TO RESET ALL REMAPS").ok(() -> {
                    int n = RemapPrefs.resetAll(prefs);
                    reloadRemap();
                    toast(n == 0 ? "Nothing was remapped. Advanced switches are off." : "All button remaps reset (" + n + ")");
                    openSetup(SetupMap.CONTROLS_ADV, "RESET ALL REMAPS");
                }));
                break;
            case "ADVANCED REMAP":
                p.add(new Panel.Row("ADVANCED REMAP").sub().ok(() -> showRemapWarning(false)));
                break;
            case "PS BUTTON STATUS":
                p.add(new Panel.Row("PS BUTTON STATUS").two(psButtonStatus()));
                break;
            case "OPENING APPS FROM THE OVERLAY": {
                String l = prefs.getString(PsService.PREF_LAUNCH, "");
                p.add(new Panel.Row("OPENING APPS FROM THE OVERLAY").info("ok".equals(l) ? "WORKS" : ("blocked".equals(l) ? "BLOCKED BY ANDROID" : "NOT TRIED YET")));
                break;
            }
            case "SHOW ENABLE COMMANDS":
                p.add(new Panel.Row("SHOW ENABLE COMMANDS").sub().ok(this::openPsCommands));
                break;
            case "TEST PS OVERLAY":
                p.add(new Panel.Row("TEST PS OVERLAY").ok(() -> {
                    PsService s = PsService.live;
                    if (s == null) { fx(SoundMap.ERROR); toast("The PS overlay service is not running. See SHOW ENABLE COMMANDS."); return; }
                    if (!s.openTest()) { fx(SoundMap.ERROR); toast("The overlay window could not open"); }
                }));
                break;
            case "OVERLAY CAPTURE": {
                final Panel.Row cap = p.add(new Panel.Row("OVERLAY CAPTURE").values(prefs.getBoolean(PsService.PREF_CAPTURE, true) ? 1 : 0, "OFF", "ON"));
                cap.change(() -> prefs.edit().putBoolean(PsService.PREF_CAPTURE, cap.sel == 1).apply());
                break;
            }
            case "GAMES KEEP THE PS BUTTON": {
                final Panel.Row gk = p.add(new Panel.Row("GAMES KEEP THE PS BUTTON").values(prefs.getBoolean(PsRules.KEY_GAMES, true) ? 1 : 0, "OFF", "ON"));
                gk.change(() -> prefs.edit().putBoolean(PsRules.KEY_GAMES, gk.sel == 1).apply());
                break;
            }
            case "POINTER SEEN": {
                final Panel.Row pseen = p.add(new Panel.Row("POINTER SEEN").info(pointerStatus()));
                pseen.ok(() -> { pseen.info = pointerStatus(); p.invalidate(); });
                break;
            }

            // ---------------------------------------------------------- APPS AND GAMES
            case "ADD APP":
                p.add(new Panel.Row("ADD APP").sub().ok(this::openAddApp));
                break;
            case "SHOW ALL APPS": {
                final Panel.Row sa = p.add(new Panel.Row("SHOW ALL APPS").values(showAll ? 1 : 0, "OFF", "ON"));
                sa.change(() -> {
                    showAll = sa.sel == 1;
                    prefs.edit().putBoolean("showAll", showAll).apply();
                    refresh(true);
                });
                break;
            }
            case "SHOW HIDDEN APPS": {
                final Panel.Row sh = p.add(new Panel.Row("SHOW HIDDEN APPS").values(showHidden ? 1 : 0, "OFF", "ON"));
                sh.change(() -> {
                    showHidden = sh.sel == 1;
                    prefs.edit().putBoolean("showHidden", showHidden).apply();
                    AppStore.App a = mainIdx < list.size() ? list.get(mainIdx) : null;
                    rebuildLists(a == null ? null : a.key);
                });
                break;
            }
            case "RECENT APPS IN DOCK": {
                final Panel.Row rd = p.add(new Panel.Row("RECENT APPS IN DOCK").values(recentsOn ? 1 : 0, "OFF", "ON"));
                rd.change(() -> { recentsOn = rd.sel == 1; prefs.edit().putBoolean("recentsDock", recentsOn).apply(); refreshDock(); });
                break;
            }
            case "GAME PROFILES":
                p.add(new Panel.Row("GAME PROFILES").info(profileSummary()).sub().ok(() -> openProfiles(null)));
                break;
            case "PERFORMANCE MODE":
                p.add(new Panel.Row("PERFORMANCE MODE").info(PerfMode.NAMES[PerfRunner.mode(prefs)]).sub().ok(() -> openPerf(null)));
                break;
            case "CONTROL CENTER TILES":
                p.add(new Panel.Row("CONTROL CENTER TILES").info(ccSummary()).sub().ok(() -> openPsMenu(null)));
                break;
            case "RECENT COUNT": {
                final Panel.Row rc = p.add(new Panel.Row("RECENT COUNT").slider(0, Recents.MAX_SHOW, 1, recentsCount));
                rc.change(() -> { recentsCount = rc.val; prefs.edit().putInt("recentsCount", recentsCount).apply(); refreshDock(); });
                break;
            }
            case "RECENTS SOURCE": {
                final Panel.Row rs2 = p.add(new Panel.Row("RECENTS SOURCE").values(recentsSystem ? 1 : 0, "VISOR", "SYSTEM USAGE"));
                rs2.change(() -> {
                    recentsSystem = rs2.sel == 1;
                    prefs.edit().putString("recentsSrc", recentsSystem ? "system" : "deck").apply();
                    Panel.Row u = rowNamed(p, "USAGE ACCESS");
                    if (u != null) u.info = usageStatus();
                    p.invalidate();
                    refreshRecents();
                });
                break;
            }
            case "USAGE ACCESS": {
                final Panel.Row usage = p.add(new Panel.Row("USAGE ACCESS").two(usageStatus()));
                usage.ok(() -> {
                    usageGranted = SysUsage.granted(this);
                    usage.info = usageStatus();
                    p.invalidate();
                    refreshRecents();
                });
                break;
            }
            case "PS BUTTON APPS":
                p.add(new Panel.Row("PS BUTTON APPS").sub().ok(() -> openPsApps(0)));
                break;
            case "PROTECTED APPS":
                p.add(new Panel.Row("PROTECTED APPS").info(String.valueOf(ccHost.protectUser().size())));
                break;
            case "CLEAR PROTECT LIST":
                p.add(new Panel.Row("CLEAR PROTECT LIST").ok(() -> { ccHost.saveProtect(new java.util.HashSet<String>()); openSetup(SetupMap.APPS_ADV, "PROTECTED APPS"); }));
                break;
            case "RESET LAYOUT":
                p.add(new Panel.Row("RESET LAYOUT").danger().confirm("PRESS OK AGAIN TO RESET").ok(() -> {
                    store.resetLayout();
                    rebuildLists(null);
                    refresh(true);
                    toast("Layout reset");
                }));
                break;

            // ---------------------------------------------------------- SYSTEM
            case "LOOK":
                p.add(new Panel.Row("LOOK").info(Ui.THEMES[themeIdx].name).sub().ok(() -> openSetup(SetupMap.LOOK, null)));
                break;
            case "SOUND AND FEEL":
                p.add(new Panel.Row("SOUND AND FEEL").info(packName.isEmpty() ? "BUILT-IN" : packName.toUpperCase(Locale.ROOT)).sub().ok(() -> openSetup(SetupMap.SOUND, null)));
                break;
            case "PHONE LINK": {
                if (SetupMap.SYSTEM.equals(screen)) {
                    p.add(new Panel.Row("PHONE LINK").info(prefs.getBoolean(NoteHub.P_LINK, false) ? "ON" : "OFF").sub().ok(() -> openSetup(SetupMap.PHONE, null)));
                    break;
                }
                final Panel.Row link = p.add(new Panel.Row("PHONE LINK").values(prefs.getBoolean(NoteHub.P_LINK, false) ? 1 : 0, "OFF", "ON"));
                link.change(() -> {
                    prefs.edit().putBoolean(NoteHub.P_LINK, link.sel == 1).apply();
                    noteRefresh(p, "PHONE LINK", 600);
                });
                break;
            }
            case "NOTIFICATIONS":
                p.add(new Panel.Row("NOTIFICATIONS").info(noteSummary()).sub().ok(() -> openSetup(SetupMap.NOTES, null)));
                break;
            case "CASTING":
                if (AirControl.available(this)) {
                    AirControl.migrate(prefs);
                    int on = (AirControl.mode(prefs) == AirConfig.OFF ? 0 : 1) + (AirControl.miraMode(prefs) == AirConfig.OFF ? 0 : 1);
                    p.add(new Panel.Row("CASTING").info(on == 0 ? "OFF" : on + " OF 2 ON").sub().ok(() -> openSetup(SetupMap.CASTING, null)));
                }
                break;
            case "AIRPLAY": {
                final Panel.Row air = p.add(new Panel.Row("AIRPLAY").values(AirControl.mode(prefs), AirConfig.MODE_NAMES));
                air.change(() -> {
                    AirControl.setMode(this, prefs, air.sel);
                    offerCastCheck(p, air.sel);
                    noteRefresh(p, "AIRPLAY", 900);
                });
                break;
            }
            case "MIRACAST (WINDOWS)": {
                final Panel.Row mira = p.add(new Panel.Row("MIRACAST (WINDOWS)").values(AirControl.miraMode(prefs), AirConfig.MODE_NAMES));
                mira.change(() -> {
                    AirControl.setMiraMode(this, prefs, mira.sel);
                    offerCastCheck(p, mira.sel);
                    noteRefresh(p, "MIRACAST (WINDOWS)", 900);
                });
                break;
            }
            case "RECEIVER NAME": {
                final String[] names = AirConfig.nameChoices(AirControl.name(prefs));
                final Panel.Row name = p.add(new Panel.Row("RECEIVER NAME").values(AirConfig.indexOf(names, AirControl.name(prefs)), names));
                name.change(() -> {
                    prefs.edit().putString(AirConfig.P_NAME, names[name.sel]).apply();
                    AirControl.sync(this, prefs);
                });
                break;
            }
            case "TYPE A NAME":
                p.add(new Panel.Row("TYPE A NAME").info(AirControl.name(prefs)).ok(this::typeName));
                break;
            case "REQUIRE CODE": {
                // 2.46: without the PS menu service a code can only be shown on Deck's home
                final Panel.Row code = p.add(new Panel.Row("REQUIRE CODE").values(prefs.getBoolean(AirConfig.P_CODE, false) ? 1 : 0,
                        "OFF", PsService.live != null ? "ON" : "ON (VISOR HOME ONLY)"));
                code.change(() -> {
                    prefs.edit().putBoolean(AirConfig.P_CODE, code.sel == 1).apply();
                    AirControl.sync(this, prefs);
                });
                break;
            }
            case "STATUS":
                p.add(new Panel.Row("STATUS").two((AirControl.status(this, prefs) + AirControl.serviceNote(prefs, PsService.live != null))
                        .toUpperCase(Locale.ROOT)).ok(() -> openSetup(SetupMap.CASTING, "STATUS")));
                break;
            case "RESOLUTION": {
                final Panel.Row res = p.add(new Panel.Row("RESOLUTION").values(AirControl.res(prefs), AirConfig.RES_NAMES));
                res.change(() -> AirControl.setRes(this, prefs, res.sel));
                break;
            }
            case "PICTURE TIMING": {
                final Panel.Row time = p.add(new Panel.Row("PICTURE TIMING")
                        .values(prefs.getBoolean(AirConfig.P_SMOOTH, false) ? 1 : 0, AirConfig.TIMING_NAMES));
                time.change(() -> {
                    prefs.edit().putBoolean(AirConfig.P_SMOOTH, time.sel == 1).apply();
                    AirControl.sync(this, prefs);
                });
                break;
            }
            case "CAST CHECK":
                p.add(new Panel.Row("CAST CHECK").info("WHAT THIS TV CAN DO").sub().ok(() -> openCastCheck(null)));
                break;
            case "PICTURE FIT": {
                final Panel.Row fit = p.add(new Panel.Row("PICTURE FIT").values(AirControl.fit(prefs), AirConfig.FIT_NAMES));
                fit.change(() -> {
                    prefs.edit().putInt(AirConfig.P_FIT, fit.sel).apply();
                    AirControl.sync(this, prefs);
                });
                break;
            }
            case "OVERSCAN SIZE":
                overscanRow(p, new Panel.Row("OVERSCAN SIZE"), AirConfig.P_OVER);
                break;
            case "OVERSCAN WIDTH":
                overscanRow(p, new Panel.Row("OVERSCAN WIDTH"), AirConfig.P_OVER_W);
                break;
            case "OVERSCAN HEIGHT":
                overscanRow(p, new Panel.Row("OVERSCAN HEIGHT"), AirConfig.P_OVER_H);
                break;
            case "RESET OVERSCAN":
                p.add(new Panel.Row("RESET OVERSCAN").ok(() -> {
                    prefs.edit().remove(AirConfig.P_OVER).remove(AirConfig.P_OVER_W).remove(AirConfig.P_OVER_H).apply();
                    AirControl.sync(this, prefs);
                    openSetup(SetupMap.CASTING_ADV, "RESET OVERSCAN");
                }));
                break;
            case "H.265": {
                final Panel.Row hevc = p.add(new Panel.Row("H.265").values(prefs.getBoolean(AirConfig.P_H265, false) ? 1 : 0, "OFF", "ON"));
                hevc.change(() -> {
                    prefs.edit().putBoolean(AirConfig.P_H265, hevc.sel == 1).apply();
                    AirControl.sync(this, prefs);
                });
                break;
            }
            case "AUDIO LATENCY": {
                String[] ms = new String[AirConfig.DELAYS_MS.length];
                for (int i = 0; i < ms.length; i++) ms[i] = AirConfig.DELAYS_MS[i] + " MS";
                final Panel.Row lat = p.add(new Panel.Row("AUDIO LATENCY")
                        .values(AirConfig.delayIndex(prefs.getInt(AirConfig.P_DELAY, AirConfig.DELAY_DEFAULT_MS)), ms));
                lat.change(() -> {
                    prefs.edit().putInt(AirConfig.P_DELAY, AirConfig.DELAYS_MS[lat.sel]).apply();
                    AirControl.sync(this, prefs);
                });
                break;
            }
            case "LOG":
                p.add(new Panel.Row("LOG").sub().ok(() -> openAirLog(null)));
                break;
            case "UPDATES":
                p.add(new Panel.Row("UPDATES").info(UpdateService.get(this).summary()).sub().ok(() -> openUpdates(null)));
                break;
            case "ADB LAB":
                p.add(new Panel.Row("ADB LAB").info("CONNECT AND SETUP").sub().ok(() -> openAdbHome(null)));
                break;
            case "TESTS":
                p.add(new Panel.Row("TESTS").sub().ok(() -> openSetup(SetupMap.TESTS, null)));
                break;
            case "DIAGNOSTICS":
                // the public build has none of the phone checks, so it has no page for them
                if (PointerDoors.get() == null && PlayDoors.get() == null && IosDoors.get() == null) break;
                p.add(new Panel.Row("DIAGNOSTICS").sub().ok(() -> openSetup(SetupMap.PHONE_TESTS, null)));
                break;
            case "PLAY ON TV":
                // 2.67: the player and the site apps have a page of their own. The public build has none of it
                if (PlayDoors.get() == null) break;
                p.add(new Panel.Row("PLAY ON TV").sub().ok(() -> openSetup(SetupMap.PLAY, null)));
                break;
            case "SPOTIFY": {
                // the public build has no such tile and so no page
                final PageTile spot = PageTile.create(this);
                if (spot != null) p.add(new Panel.Row("SPOTIFY").info(spot.signedIn() ? "SIGNED IN" : "NOT SIGNED IN").sub().ok(() -> openSetup(SetupMap.SPOTIFY, null)));
                break;
            }
            case "VERSION":
                p.add(new Panel.Row("VERSION").info(appVersion()));
                break;
            case "TUTORIAL":
                p.add(new Panel.Row("TUTORIAL").info(tutorialSummary()).sub().ok(() -> openTutorial(false)));
                break;

            // ---------------------------------------------------------- SYSTEM, LOOK
            case "LAYOUT": {
                final Panel.Row layout = p.add(new Panel.Row("LAYOUT").values(grid ? 1 : 0, "WHEEL", "GRID"));
                layout.change(() -> setLayout(layout.sel == 1));
                break;
            }
            case "THEME": {
                String[] names = new String[Ui.THEMES.length];
                for (int i = 0; i < names.length; i++) names[i] = Ui.THEMES[i].name;
                final Panel.Row theme = p.add(new Panel.Row("THEME").values(themeIdx, names).swatch());
                theme.change(() -> {
                    themeIdx = theme.sel;
                    prefs.edit().putInt("theme", themeIdx).apply();
                    applyTheme();
                });
                break;
            }
            case "CUSTOM COLORS":
                p.add(new Panel.Row("CUSTOM COLORS").sub().ok(this::openCustomColors));
                break;
            case "CLOCK": {
                final Panel.Row clk = p.add(new Panel.Row("CLOCK").values(clock24 ? 1 : 0, "12 HOUR", "24 HOUR"));
                clk.change(() -> {
                    clock24 = clk.sel == 1;
                    prefs.edit().putBoolean("clock24", clock24).apply();
                    updateClock();
                });
                break;
            }
            case "CLOCK SECONDS": {
                final Panel.Row csec = p.add(new Panel.Row("CLOCK SECONDS").values(clockSec ? 1 : 0, "OFF", "ON"));
                csec.change(() -> {
                    clockSec = csec.sel == 1;
                    prefs.edit().putBoolean("clockSec", clockSec).apply();
                    restartClock();
                });
                break;
            }
            case "STATS PANEL": {
                final Panel.Row st = p.add(new Panel.Row("STATS PANEL").values(statsOn ? 1 : 0, "OFF", "ON"));
                st.change(() -> setStats(st.sel == 1));
                break;
            }
            case "WALLPAPER": {
                // 2.7 wallpapers: the chooser applies live behind this panel
                final String[] wpacks = Wallpapers.list(wallDir);
                final Panel.Row wp = p.add(new Panel.Row("WALLPAPER").values(Wallpapers.choiceIndex(wallSel, wpacks), Wallpapers.choices(wpacks)));
                wp.change(() -> {
                    wallSel = Wallpapers.selFor(wp.sel, wpacks);
                    prefs.edit().putString("wallpaper", wallSel).apply();
                    applyWallpaper();
                    p.invalidate();
                });
                break;
            }
            case "ICON MODE": {
                final Panel.Row im = p.add(new Panel.Row("ICON MODE").values(IconCache.originalMode ? 1 : 0, "SHARPER", "ORIGINAL"));
                im.change(() -> {
                    IconCache.originalMode = im.sel == 1;
                    prefs.edit().putInt("iconMode", im.sel).apply();
                    reloadIcons();
                });
                break;
            }
            case "ICON PACK": {
                final String[] ipacks = IconPacks.list(iconsDir);
                String[] ichoices = new String[ipacks.length + 1];
                ichoices[0] = "NONE (APP ICONS)";
                int isel = 0;
                for (int i = 0; i < ipacks.length; i++) {
                    ichoices[i + 1] = ipacks[i].toUpperCase(Locale.ROOT);
                    if (ipacks[i].equals(iconPack)) isel = i + 1;
                }
                final Panel.Row ip = p.add(new Panel.Row("ICON PACK").values(isel, ichoices));
                ip.change(() -> {
                    setIconPack(ip.sel == 0 ? "" : ipacks[ip.sel - 1]);
                    reloadIcons();
                    p.invalidate();
                });
                break;
            }
            case "SCREENSAVER":
                p.add(new Panel.Row("SCREENSAVER").info(saverSummary()).sub().ok(() -> openSaver(null)));
                break;
            case "BRIGHTNESS AND NIGHT LIGHT":
                p.add(new Panel.Row("BRIGHTNESS AND NIGHT LIGHT").info(brightSummary()).sub().ok(() -> openSetup(SetupMap.BRIGHT, null)));   // 2.31
                break;
            case "TRANSITION": {
                final Panel.Row trIn = p.add(new Panel.Row("TRANSITION").values(TransitionStyle.clampIn(prefs.getInt(TransitionStyle.PREF_IN, TransitionStyle.FADE)), TransitionStyle.NAMES));
                trIn.change(() -> prefs.edit().putInt(TransitionStyle.PREF_IN, trIn.sel).apply());
                break;
            }
            case "REDUCE EFFECTS": {
                final Panel.Row red = p.add(new Panel.Row("REDUCE EFFECTS").values(reduce ? 1 : 0, "OFF", "ON"));
                red.change(() -> {
                    reduce = red.sel == 1;
                    prefs.edit().putBoolean("reduce", reduce).apply();
                    applyEffects();
                    p.setReduce(reduce);
                    // an animated wallpaper is decoded again: its first frame as a still under Reduce effects, the animation without
                    if (wallSpec != null && wallSpec.type == WallpaperSpec.ANIMATED) applyWallpaper();
                });
                break;
            }

            // ---------------------------------------------------------- SYSTEM, LOOK, ADVANCED
            case "THEME EDITOR":
                p.add(new Panel.Row("THEME EDITOR").sub().ok(() -> openThemeEditor(null)));
                break;
            case "SECOND CLOCK ZONE": {
                String[] zoneNames = new String[ClockFmt.ZONE_NAMES.length + 1];
                zoneNames[0] = "OFF";
                System.arraycopy(ClockFmt.ZONE_NAMES, 0, zoneNames, 1, ClockFmt.ZONE_NAMES.length);
                final Panel.Row z2 = p.add(new Panel.Row("SECOND CLOCK ZONE").values(ClockFmt.zoneIndex(clock2) + 1, zoneNames));
                z2.change(() -> {
                    clock2 = z2.sel == 0 ? "" : ClockFmt.ZONE_IDS[z2.sel - 1];
                    prefs.edit().putString("clock2", clock2).apply();
                    applyClockZone();
                    restartClock();
                });
                break;
            }
            case "WALLPAPER OPTIONS":
                p.add(new Panel.Row("WALLPAPER OPTIONS").sub().disabled(!Wallpapers.isPack(wallSel)).ok(() -> openWallpaperOptions(null)));
                break;
            case "WALLPAPER STATUS":
                wallStatRow = p.add(new Panel.Row("WALLPAPER STATUS").two(wallStatus));
                wallStatPanel = p;
                break;
            case "WALLPAPER FOLDER":
                p.add(new Panel.Row("WALLPAPER FOLDER").two("Android/data/" + getPackageName() + "/files/wallpapers  (PACK FOLDERS OR .ZIP FILES)"));
                break;
            case "RELOAD WALLPAPERS":
                p.add(new Panel.Row("RELOAD WALLPAPERS").ok(() -> installWallpaperZips(false, true, () -> {
                    if (panel == p && !p.closing) openSetup(SetupMap.LOOK_ADV, "RELOAD WALLPAPERS");
                })));
                break;
            case "ICON PACK STATUS":
                p.add(new Panel.Row("ICON PACK STATUS").two(iconPackStatus()));
                break;
            case "RELOAD ICONS":
                p.add(new Panel.Row("RELOAD ICONS").ok(() -> installIconZips(false, () -> {
                    toast("Icons reloaded");
                    // reopen so the status row is current
                    if (panel == p && !p.closing) openSetup(SetupMap.LOOK_ADV, "RELOAD ICONS");
                })));
                break;
            case "CUSTOM ICON FOLDER":
                p.add(new Panel.Row("CUSTOM ICON FOLDER").two("Android/data/" + getPackageName() + "/files/icons  (<PACKAGE>.PNG OR .WEBP, OR AN ICON PACK .ZIP)"));
                break;
            case "TRANSITION OUT": {
                final Panel.Row trOut = p.add(new Panel.Row("TRANSITION OUT").values(TransitionStyle.clampOut(prefs.getInt(TransitionStyle.PREF_OUT, 0)), TransitionStyle.OUT_NAMES));
                trOut.change(() -> prefs.edit().putInt(TransitionStyle.PREF_OUT, trOut.sel).apply());
                break;
            }
            case "CLEAR ANIMATION": {
                final Panel.Row clr = p.add(new Panel.Row("CLEAR ANIMATION").values(hub.clearMode(), NoteClear.NAMES));
                clr.change(() -> prefs.edit().putInt(NoteHub.P_CLEAR, clr.sel).apply());
                break;
            }
            case "FLYOUT UP": flyRow(p, hub, new Panel.Row("FLYOUT UP"), NoteFlyout.UP); break;
            case "FLYOUT DOWN": flyRow(p, hub, new Panel.Row("FLYOUT DOWN"), NoteFlyout.DOWN); break;
            case "FLYOUT LEFT": flyRow(p, hub, new Panel.Row("FLYOUT LEFT"), NoteFlyout.LEFT); break;
            case "FLYOUT RIGHT": flyRow(p, hub, new Panel.Row("FLYOUT RIGHT"), NoteFlyout.RIGHT); break;
            case "CONTROL CENTER VOLUME STYLE": styleRow(p, new Panel.Row("CONTROL CENTER VOLUME STYLE"), KnobMath.K_VOL_STYLE); break;
            case "CONTROL CENTER BRIGHTNESS STYLE": styleRow(p, new Panel.Row("CONTROL CENTER BRIGHTNESS STYLE"), KnobMath.K_BRIGHT_STYLE); break;
            case "KNOB DIRECTION": {
                final Panel.Row kd = p.add(new Panel.Row("KNOB DIRECTION").values(prefs.getInt(KnobMath.K_KNOB_DIR, 0), KnobMath.DIR_NAMES));
                kd.change(() -> prefs.edit().putInt(KnobMath.K_KNOB_DIR, kd.sel).apply());
                break;
            }
            case "FLYOUT ARROWS": {
                final Panel.Row flyArrows = p.add(new Panel.Row("FLYOUT ARROWS").values(hub.arrowsOn() ? 1 : 0, "OFF", "ON"));
                flyArrows.change(() -> { prefs.edit().putBoolean(NoteHub.P_ARROWS, flyArrows.sel == 1).apply(); hub.changed(); });
                break;
            }
            case "OPTIONS FLYOUT":
                p.add(new Panel.Row("OPTIONS FLYOUT").info(animSummary()).sub().ok(() -> openAnimOptions(null)));
                break;
            case "PAN DIRECTION": {
                final Panel.Row pd = p.add(new Panel.Row("PAN DIRECTION").values(panFollow ? 0 : 1, "FOLLOW", "OPPOSITE"));
                pd.change(() -> {
                    panFollow = pd.sel == 0;
                    prefs.edit().putString("panDir", panFollow ? "follow" : "opposite").apply();
                    pan.dir = panFollow ? 1 : -1;
                });
                break;
            }
            case "POINTER EFFECTS": {
                final Panel.Row pf = p.add(new Panel.Row("POINTER EFFECTS").values(pointerFx ? 1 : 0, "OFF", "ON"));
                pf.change(() -> { pointerFx = pf.sel == 1; prefs.edit().putBoolean("pointerFx", pointerFx).apply(); });
                break;
            }
            case "EFFECT STRENGTH": {
                final Panel.Row es = p.add(new Panel.Row("EFFECT STRENGTH").slider(0, 100, 10, pointerStrength));
                es.change(() -> { pointerStrength = es.val; prefs.edit().putInt("pointerStrength", pointerStrength).apply(); });
                break;
            }
            case "GLOW SIZE": {
                final Panel.Row gz = p.add(new Panel.Row("GLOW SIZE").slider(50, 150, 10, glowSize));
                gz.change(() -> {
                    glowSize = gz.val;
                    prefs.edit().putInt("glowSize", glowSize).apply();
                    float gr = glowRadius();
                    root.put(glow, 0, 0, gr * 2, gr * 2);
                });
                break;
            }
            case "THEMED CURSOR": {
                final Panel.Row tc = p.add(new Panel.Row("THEMED CURSOR").values(themedCursor ? 1 : 0, "OFF", "ON"));
                tc.change(() -> { themedCursor = tc.sel == 1; prefs.edit().putBoolean("themedCursor", themedCursor).apply(); applyCursorIcon(); });
                break;
            }
            case "HIDE SYSTEM CURSOR": {
                final Panel.Row hc = p.add(new Panel.Row("HIDE SYSTEM CURSOR").values(hideCursor ? 1 : 0, "OFF", "ON"));
                hc.change(() -> { hideCursor = hc.sel == 1; prefs.edit().putBoolean("hideCursor", hideCursor).apply(); applyCursorIcon(); });
                break;
            }

            // ---------------------------------------------------------- SYSTEM, SOUND AND FEEL
            case "SOUND PACK": {
                final String[] packDirs = sounds.listPacks();
                String[] choices = new String[packDirs.length + 1];
                choices[0] = "BUILT-IN";
                int sel = 0;
                for (int i = 0; i < packDirs.length; i++) {
                    choices[i + 1] = packDirs[i].toUpperCase(Locale.ROOT);
                    if (packDirs[i].equals(packName)) sel = i + 1;
                }
                final Panel.Row pk = p.add(new Panel.Row("SOUND PACK").values(sel, choices));
                pk.change(() -> {
                    packName = pk.sel == 0 ? "" : packDirs[pk.sel - 1];
                    prefs.edit().putString("soundPack", packName).apply();
                    sounds.loadPack(packName, true);
                    p.invalidate();
                    if (needsMatch(packName)) toast("Sounds not matched yet. Open Install pack.");
                });
                break;
            }
            case "VOLUME": {
                final Panel.Row vol = p.add(new Panel.Row("VOLUME").slider(0, 100, 10, volume));
                vol.change(() -> {
                    volume = vol.val;
                    sounds.master = volume / 100f;
                    prefs.edit().putInt("volume", volume).apply();
                });
                break;
            }
            case "MUTE": {
                final Panel.Row mu = p.add(new Panel.Row("MUTE").values(sounds.mute ? 1 : 0, "OFF", "ON"));
                mu.change(() -> {
                    sounds.mute = mu.sel == 1;
                    prefs.edit().putBoolean("mute", sounds.mute).apply();
                });
                break;
            }
            case "NOTE SOUND": {
                final Panel.Row snd = p.add(new Panel.Row("NOTE SOUND").values(prefs.getBoolean(NoteHub.P_SOUND, true) ? 1 : 0, "OFF", "ON"));
                snd.change(() -> prefs.edit().putBoolean(NoteHub.P_SOUND, snd.sel == 1).apply());
                break;
            }
            case "HAPTICS": {
                final Panel.Row hp = p.add(new Panel.Row("HAPTICS").values(hapticsOn ? 1 : 0, "OFF", "ON"));
                hp.change(() -> { hapticsOn = hp.sel == 1; prefs.edit().putBoolean("haptics", hapticsOn).apply(); haptic(HapticPatterns.TOGGLE); });
                break;
            }
            case "RUMBLE STRENGTH": {
                int rs = 0;
                for (int i = 0; i < HapticPatterns.STRENGTHS.length; i++) if (HapticPatterns.STRENGTHS[i] == rumble) rs = i;
                final Panel.Row rb = p.add(new Panel.Row("RUMBLE STRENGTH").values(rs, "OFF", "25%", "50%", "75%", "100%"));
                rb.change(() -> {
                    rumble = HapticPatterns.STRENGTHS[rb.sel];
                    prefs.edit().putInt("rumble", rumble).apply();
                    haptic(HapticPatterns.SELECT);
                });
                break;
            }
            case "RUMBLE ON NEW NOTE": {
                final Panel.Row rum = p.add(new Panel.Row("RUMBLE ON NEW NOTE").values(prefs.getBoolean(NoteHub.P_RUMBLE, false) ? 1 : 0, "OFF", "ON"));
                rum.change(() -> prefs.edit().putBoolean(NoteHub.P_RUMBLE, rum.sel == 1).apply());
                break;
            }
            case "LIGHT BAR": {
                final Panel.Row lb = p.add(new Panel.Row("LIGHT BAR").values(lightMode, "OFF", "MATCH THEME", "CUSTOM").disabled(!lightExposed()));
                lb.change(() -> { lightMode = lb.sel; prefs.edit().putInt("lightMode", lightMode).apply(); applyLight(); });
                break;
            }
            case "LIGHT COLOR":
                p.add(new Panel.Row("LIGHT COLOR").sub().ok(this::openLightColor).disabled(!lightExposed()));
                break;
            case "PLAYER LEDS": {
                boolean leds = pad != null && pad.deviceId >= 0 && pad.hasPlayerLeds();
                final Panel.Row plr = p.add(new Panel.Row("PLAYER LEDS").values(playerLedMode, PlayerLeds.NAMES).disabled(pad != null && pad.deviceId >= 0 && !leds));
                plr.change(() -> {
                    playerLedMode = plr.sel;
                    prefs.edit().putInt("playerLeds", playerLedMode).apply();
                    flashOn = false;
                    if (pad != null) pad.restorePlayers();
                    updatePlayerLeds();
                    if (playerLedMode == PlayerLeds.LOCK_FLASH) flashPlayers();
                    p.invalidate();
                });
                break;
            }
            case "LOW BATTERY NOTE": {
                final Panel.Row lbn = p.add(new Panel.Row("LOW BATTERY NOTE").values(prefs.getBoolean(PadBattery.PREF_ON, true) ? 1 : 0, "OFF", "ON"));
                lbn.change(() -> prefs.edit().putBoolean(PadBattery.PREF_ON, lbn.sel == 1).apply());
                break;
            }

            // ---------------------------------------------------------- SYSTEM, SOUND AND FEEL, ADVANCED
            case "FEEL": {
                final Panel.Row fl = p.add(new Panel.Row("FEEL").values(feel, HapticPatterns.PRESET_NAMES));
                fl.change(() -> { feel = fl.sel; prefs.edit().putInt("feel", feel).apply(); haptic(HapticPatterns.SELECT); });
                break;
            }
            case "WHEEL HUM": {
                final Panel.Row hm = p.add(new Panel.Row("WHEEL HUM").values(humOn ? 1 : 0, "OFF", "ON"));
                hm.change(() -> { humOn = hm.sel == 1; prefs.edit().putBoolean("hum", humOn).apply(); });
                break;
            }
            case "LIGHT BRIGHTNESS": {
                final Panel.Row lbr = p.add(new Panel.Row("LIGHT BRIGHTNESS").slider(0, 100, 10, lightBright).disabled(!lightExposed()));
                lbr.change(() -> { lightBright = lbr.val; prefs.edit().putInt("lightBright", lightBright).apply(); applyLight(); });
                break;
            }
            case "PULSE ON LOCK-ON": {
                final Panel.Row lp = p.add(new Panel.Row("PULSE ON LOCK-ON").values(lightPulse ? 1 : 0, "OFF", "ON").disabled(!lightExposed()));
                lp.change(() -> { lightPulse = lp.sel == 1; prefs.edit().putBoolean("lightPulse", lightPulse).apply(); pulseLight(); });
                break;
            }
            case "NOTE SOUND FILE": {
                final String[] noteFiles = NoteSoundFile.scan(sounds == null ? null : sounds.packsDir());
                final Panel.Row sndFile = p.add(new Panel.Row("NOTE SOUND FILE").values(NoteSoundFile.indexOf(noteFiles, prefs.getString(NoteSoundFile.PREF, "")), NoteSoundFile.choices(noteFiles)));
                sndFile.change(() -> { prefs.edit().putString(NoteSoundFile.PREF, NoteSoundFile.specAt(noteFiles, sndFile.sel)).apply(); hub.previewNoteSound(); });
                break;
            }
            case "INSTALL PACK":
                p.add(new Panel.Row("INSTALL PACK").sub().ok(this::openInstallPack));
                break;
            case "RELOAD PACKS":
                p.add(new Panel.Row("RELOAD PACKS").ok(() -> installZips(false, true, () -> {
                    sounds.loadPack(packName, true);
                    if (panel == p && !p.closing) openSetup(SetupMap.SOUND_ADV, "RELOAD PACKS");
                })));
                break;
            case "PACK STATUS":
                p.add(new Panel.Row("PACK STATUS").info(sounds.status));
                break;
            case "ZIP STATUS":
                p.add(new Panel.Row("ZIP STATUS").two(zipStatus));
                break;
            case "FOLDER":
                p.add(new Panel.Row("FOLDER").two("Android/data/" + getPackageName() + "/files/soundpacks  (FOLDERS OR .ZIP FILES)"));
                break;
            case "RUMBLE STATUS":
                p.add(new Panel.Row("RUMBLE STATUS").info(padStatus(false)));
                break;
            case "LIGHT STATUS": {
                String ls = padStatus(true);
                p.add(new Panel.Row("LIGHT STATUS").two(lightExposed() ? ls : "LIGHT BAR: " + (pad != null && pad.deviceId >= 0 ? Pad.COMING_SOON : ls)));
                break;
            }
            case "PLAYER LEDS STATUS":
                p.add(new Panel.Row("PLAYER LEDS STATUS").info(pad == null ? "NEEDS ANDROID 12" : (pad.deviceId < 0 ? "PRESS A GAMEPAD BUTTON TO DETECT" : pad.playerStatus)));
                break;

            // ---------------------------------------------------------- SYSTEM, PHONE LINK
            case "LINK STATUS":
                p.add(new Panel.Row("LINK STATUS").info(hub.linkStatus));
                break;
            case "PAIRED DEVICES":
                p.add(new Panel.Row("PAIRED DEVICES").info(hub.devices().size() + " PAIRED").sub().ok(() -> openPairedDevices(null)));
                break;
            case "LINK ADDRESS": {
                String addr = NoteNet.address(this);
                p.add(new Panel.Row("LINK ADDRESS").info(addr.isEmpty() ? "NO NETWORK ADDRESS" : addr + ":" + hub.port()));
                break;
            }
            case "LINK PORT": {
                int ps = 0;
                for (int i = 0; i < LINK_PORTS.length; i++) if (LINK_PORTS[i] == hub.port()) ps = i;
                String[] pnames = new String[LINK_PORTS.length];
                for (int i = 0; i < pnames.length; i++) pnames[i] = String.valueOf(LINK_PORTS[i]);
                final Panel.Row port = p.add(new Panel.Row("LINK PORT").values(ps, pnames));
                port.change(() -> prefs.edit().putInt(NoteHub.P_PORT, LINK_PORTS[port.sel]).apply());
                break;
            }
            case "LINK KEEP ALIVE": {
                // 2.29: ON by default. Holds a Wi-Fi lock, a bounded wake lock and a quiet service so the box answers after hours of idle.
                final Panel.Row keepAlive = p.add(new Panel.Row("LINK KEEP ALIVE").values(LinkKeep.keepOn(prefs) ? 1 : 0, "OFF", "ON"));
                keepAlive.change(() -> prefs.edit().putBoolean(LinkKeepPlan.P_KEEP, keepAlive.sel == 1).apply());
                break;
            }
            case "SPOTIFY TILE": {
                // 2.56: ON by default. The public build has no tile and so no row
                if (PageTile.create(this) == null) break;
                final Panel.Row tile = p.add(new Panel.Row("SPOTIFY TILE").values(prefs.getBoolean(PageTile.PREF, true) ? 1 : 0, "OFF", "ON"));
                tile.change(() -> prefs.edit().putBoolean(PageTile.PREF, tile.sel == 1).apply());
                break;
            }
            case "SPOTIFY SIGN OUT": {
                // 2.55: the public build has no such tile and so no row
                final PageTile spot = PageTile.create(this);
                if (spot != null) p.add(new Panel.Row("SPOTIFY SIGN OUT").info(spot.signedIn() ? "SIGNED IN" : "NOT SIGNED IN").ok(() -> {
                    toast(spot.signedIn() ? "Spotify removed from this TV" : "Not signed in");
                    spot.signOut();
                    noteRefresh(p, "SPOTIFY SIGN OUT", 300);
                }));
                break;
            }
            case "LINK LOG":
                p.add(new Panel.Row("LINK LOG").info(LinkLog.get(this).store.size() + " LINES").sub().ok(() -> openLinkLog(null)));
                break;
            case "MOUSE AND KEYBOARD CHECK": {
                // 2.62: the public build has no such door and so no row
                final PointerDoor pointer = PointerDoors.get();
                if (pointer == null) break;
                p.add(new Panel.Row("MOUSE AND KEYBOARD CHECK").line(prefs.getString("vmkCheck", "NOT RUN YET. NEEDS ADB LAB CONNECTED.")).ok(() -> {
                    toast("Checking, this takes a few seconds");
                    pointer.check(this, line -> {
                        prefs.edit().putString("vmkCheck", line).apply();
                        toast(line);
                        if (panel == p && !p.closing) openSetup(SetupMap.PHONE_TESTS, "MOUSE AND KEYBOARD CHECK");
                    });
                }));
                break;
            }
            case "PLAY ON TV PLAYER": {
                // 2.63: the public build has no such door and so no row
                final PlayDoor play = PlayDoors.get();
                if (play == null) break;
                final java.util.List<String[]> found = play.players(this);
                final String[] names = new String[found.size() + 2], values = new String[found.size() + 2];
                names[0] = "NOT PICKED YET";
                values[0] = "";
                names[1] = "ASK EVERY TIME";
                values[1] = "ask";
                for (int i = 0; i < found.size(); i++) {
                    values[i + 2] = found.get(i)[0];
                    names[i + 2] = found.get(i)[1].toUpperCase(Locale.ROOT);
                }
                final int was = Math.max(0, java.util.Arrays.asList(values).indexOf(play.chosen(this)));
                final Panel.Row player = p.add(new Panel.Row("PLAY ON TV PLAYER").values(was, names));
                player.change(() -> play.choose(this, values[player.sel]));
                break;
            }
            case "YOUTUBE APP":
                addSiteRow(p, new Panel.Row("YOUTUBE APP"), "YOUTUBE");
                break;
            case "TWITCH APP":
                addSiteRow(p, new Panel.Row("TWITCH APP"), "TWITCH");
                break;
            case "PLAY TEST": {
                final PlayDoor play = PlayDoors.get();
                if (play == null) break;
                p.add(new Panel.Row("PLAY TEST").line(prefs.getString("playTest", "NOT RUN YET. PLAYS A SHORT CLIP IN A PLAYER YOU PICK.")).ok(() -> play.test(this, line -> {
                    toast(line);
                    if (panel == p && !p.closing) openSetup(SetupMap.PHONE_TESTS, "PLAY TEST");
                })));
                break;
            }
            case "IPHONE ALERTS TEST": {
                // 2.61: the public build asks for no Bluetooth permission and has no such screen
                final IosDoor ios = IosDoors.get();
                if (ios == null) break;
                final Panel.Row t = p.add(new Panel.Row("IPHONE ALERTS TEST"));
                if (Build.VERSION.SDK_INT < 31) t.line("NEEDS ANDROID 12").disabled(true);
                else t.line(prefs.getString("ancsTest", "NOT RUN YET. NEEDS AN IPHONE OR IPAD NEARBY.")).ok(() -> runAncs(false, SetupMap.PHONE_TESTS, "IPHONE ALERTS TEST"));
                break;
            }

            // ---------------------------------------------------------- 2.64 SYSTEM, PHONE LINK, IPHONE AND IPAD ALERTS
            case "IPHONE AND IPAD ALERTS": {
                final IosDoor ios = IosDoors.get();
                if (ios == null) break;
                p.add(new Panel.Row("IPHONE AND IPAD ALERTS").info(ios.status(this)).sub().ok(() -> openSetup(SetupMap.IOS, null)));
                break;
            }
            case "ALERTS ON THIS TV": {
                final IosDoor ios = IosDoors.get();
                if (ios == null) break;
                final Panel.Row on = p.add(new Panel.Row("ALERTS ON THIS TV").values(prefs.getBoolean(IosDoor.PREF_ON, false) ? 1 : 0, "OFF", "ON"));
                on.disabled(Build.VERSION.SDK_INT < 31).change(() -> {
                    prefs.edit().putBoolean(IosDoor.PREF_ON, on.sel == 1).apply();
                    // nothing paired, or no permission yet: the pairing screen sees to both
                    if (on.sel == 1 && !ios.ready(this)) runAncs(true, SetupMap.IOS, "ALERTS ON THIS TV");
                    else noteRefresh(p, "ALERTS ON THIS TV", 600);
                });
                break;
            }
            case "ALERTS STATUS": {
                final IosDoor ios = IosDoors.get();
                if (ios == null) break;
                p.add(new Panel.Row("ALERTS STATUS").line(ios.status(this)).ok(() -> openSetup(SetupMap.IOS, "ALERTS STATUS")));
                break;
            }
            case "PAIR AN IPHONE OR IPAD": {
                if (IosDoors.get() == null) break;
                final Panel.Row pair = p.add(new Panel.Row("PAIR AN IPHONE OR IPAD").sub());
                if (Build.VERSION.SDK_INT < 31) pair.disabled(true);
                else pair.ok(() -> runAncs(true, SetupMap.IOS, "PAIR AN IPHONE OR IPAD"));
                break;
            }

            // ---------------------------------------------------------- SYSTEM, NOTIFICATIONS
            case "HOME NOTES BUTTON": {
                final Panel.Row hn = p.add(new Panel.Row("HOME NOTES BUTTON").values(prefs.getBoolean("homeNotes", true) ? 1 : 0, "OFF", "ON"));
                hn.change(() -> { prefs.edit().putBoolean("homeNotes", hn.sel == 1).apply(); applyHomeNotes(true); });
                break;
            }
            case "SHOW NOTIFICATIONS": {
                final Panel.Row on = p.add(new Panel.Row("SHOW NOTIFICATIONS").values(hub.enabled() ? 1 : 0, "OFF", "ON"));
                on.change(() -> {
                    prefs.edit().putBoolean(NoteHub.P_ON, on.sel == 1).apply();
                    if (on.sel == 0) { hub.store.clearToasts(); }
                    hub.changed();
                });
                break;
            }
            case "NOTIFICATION ACCESS": {
                final Panel.Row acc = p.add(new Panel.Row("NOTIFICATION ACCESS").info(hub.listenerUp ? "ON" : "OFF").sub());
                acc.ok(() -> {
                    if (!startFirst(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))) toast("Use the adb line under ADVANCED");
                });
                break;
            }
            case "PER-APP RULES":
                p.add(new Panel.Row("PER-APP RULES").info(noteRuleCount(hub) + " APPS").sub().ok(() -> openNoteRules(null)));
                break;
            case "TOAST TIME": {
                int ts = 1;
                for (int i = 0; i < NoteModel.TOAST_SECONDS.length; i++) if (NoteModel.TOAST_SECONDS[i] == hub.toastSeconds()) ts = i;
                String[] tn = new String[NoteModel.TOAST_SECONDS.length];
                for (int i = 0; i < tn.length; i++) tn[i] = NoteModel.TOAST_SECONDS[i] + " SECONDS";
                final Panel.Row toastT = p.add(new Panel.Row("TOAST TIME").values(ts, tn));
                toastT.change(() -> prefs.edit().putInt(NoteHub.P_TOAST, NoteModel.TOAST_SECONDS[toastT.sel]).apply());
                break;
            }
            case "SCENE TIME": {
                int ss = 1;
                for (int i = 0; i < NoteModel.SCENE_SECONDS.length; i++) if (NoteModel.SCENE_SECONDS[i] == hub.sceneSeconds()) ss = i;
                String[] sn = new String[NoteModel.SCENE_SECONDS.length];
                for (int i = 0; i < sn.length; i++) sn[i] = NoteModel.SCENE_SECONDS[i] + " SECONDS";
                final Panel.Row sceneT = p.add(new Panel.Row("SCENE TIME").values(ss, sn));
                sceneT.change(() -> prefs.edit().putInt(NoteHub.P_SCENE, NoteModel.SCENE_SECONDS[sceneT.sel]).apply());
                break;
            }
            case "NOTE STYLE": {
                final Panel.Row look = p.add(new Panel.Row("NOTE STYLE").values(hub.discordStyle() ? 1 : 0, "VISOR", "DISCORD"));
                look.change(() -> {
                    prefs.edit().putInt(NoteHub.P_STYLE, look.sel).apply();
                    hub.changed();
                    h.post(() -> openSetup(SetupMap.NOTES, "NOTE STYLE"));   // TOAST POSITION names the other side
                });
                break;
            }
            case "VOICE REPLY": {
                if (!hub.micBuild()) { p.add(new Panel.Row("VOICE REPLY").info("NOT IN THIS BUILD")); break; }
                final Panel.Row vr = p.add(new Panel.Row("VOICE REPLY").values(prefs.getBoolean(NoteHub.P_REPLY, true) ? 1 : 0, "OFF", "ON"));
                vr.change(() -> {
                    prefs.edit().putBoolean(NoteHub.P_REPLY, vr.sel == 1).apply();
                    if (vr.sel == 1) askMicrophone();
                    hub.changed();
                });
                break;
            }
            case "REPLY KEY":
                p.add(new Panel.Row("REPLY KEY").info(hub.replyKey() > 0 ? ExpandKey.keyName(hub.replyKey()) : "HOLD OK").sub().ok(this::openReplyKey));
                break;
            case "MUTE GOOGLE BEEP": {
                final Panel.Row beep = p.add(new Panel.Row("MUTE GOOGLE BEEP").values(prefs.getBoolean(NoteHub.P_BEEP, true) ? 1 : 0, "OFF", "ON"));
                beep.change(() -> prefs.edit().putBoolean(NoteHub.P_BEEP, beep.sel == 1).apply());
                break;
            }
            case "REPLY LANGUAGE": {
                final Panel.Row lang = p.add(new Panel.Row("REPLY LANGUAGE").values(VoiceReply.clampLang(prefs.getInt(NoteHub.P_LANG, 0)), VoiceReply.LANG_NAMES));
                lang.change(() -> prefs.edit().putInt(NoteHub.P_LANG, lang.sel).apply());
                break;
            }
            case "SEND WITHOUT REVIEW": {
                final Panel.Row raw = p.add(new Panel.Row("SEND WITHOUT REVIEW").values(prefs.getBoolean(NoteHub.P_NOREVIEW, false) ? 1 : 0, "OFF", "ON"));
                raw.change(() -> prefs.edit().putBoolean(NoteHub.P_NOREVIEW, raw.sel == 1).apply());
                break;
            }
            case "MICROPHONE ACCESS":
                p.add(new Panel.Row("MICROPHONE ACCESS").info(!hub.micBuild() ? "NOT IN THIS BUILD" : (VoiceRunner.granted(this) ? "ON" : "OFF")).sub().ok(() -> {
                    if (!hub.micBuild()) return;
                    if (VoiceRunner.granted(this)) toast("Visor already has the microphone");
                    else askMicrophone();
                }));
                break;
            case "TOAST POSITION": {
                final String side = hub.discordStyle() ? " LEFT" : " RIGHT";
                final Panel.Row pos = p.add(new Panel.Row("TOAST POSITION").values(hub.bottom() ? 1 : 0, "TOP" + side, "BOTTOM" + side));
                pos.change(() -> { prefs.edit().putInt(NoteHub.P_POS, pos.sel).apply(); hub.changed(); });
                break;
            }
            case "DO NOT DISTURB": {
                final Panel.Row dnd = p.add(new Panel.Row("DO NOT DISTURB").values(hub.dndMode(), "OFF", "1 HOUR", "UNTIL I TURN IT OFF"));
                dnd.change(() -> hub.setDnd(dnd.sel));
                break;
            }
            case "WAKE PANEL DELAY": {
                // 2.31: the wake waits for the TV panel (HDMI CEC), the sleep waits a moment after the transition before the lock
                final Panel.Row wakeDelay = p.add(new Panel.Row("WAKE PANEL DELAY").values(TransitionTiming.clampWake(prefs.getInt(TransitionTiming.PREF_WAKE, TransitionTiming.WAKE_DEFAULT)), TransitionTiming.WAKE_NAMES));
                wakeDelay.change(() -> prefs.edit().putInt(TransitionTiming.PREF_WAKE, wakeDelay.sel).apply());
                break;
            }
            case "SLEEP SETTLE": {
                final Panel.Row sleepSettle = p.add(new Panel.Row("SLEEP SETTLE").values(TransitionTiming.clampSettle(prefs.getInt(TransitionTiming.PREF_SETTLE, TransitionTiming.SETTLE_DEFAULT)), TransitionTiming.SETTLE_NAMES));
                sleepSettle.change(() -> prefs.edit().putInt(TransitionTiming.PREF_SETTLE, sleepSettle.sel).apply());
                break;
            }
            case "NOTE CLOCK FONT":
                p.add(new Panel.Row("NOTE CLOCK FONT").info(ClockFont.NAMES[ClockFont.clamp(prefs.getInt(ClockFont.PREF, ClockFont.DEFAULT))]).sub().ok(this::openClockFont));
                break;
            case "GRANT WITH ADB":
                p.add(new Panel.Row("GRANT WITH ADB").two(ADB_ALLOW));
                break;
            case "OVERLAY SERVICE":
                p.add(new Panel.Row("OVERLAY SERVICE").info(PsService.live != null ? "ON" : "OFF"));
                break;

            // ---------------------------------------------------------- SYSTEM, UPDATES
            case "UPDATE STATUS":
                p.add(new Panel.Row("UPDATE STATUS").two(UpdateService.get(this).statusText()));
                break;
            case "CHECK NOW": {
                final UpdateService u = UpdateService.get(this);
                if (!u.available()) break;
                p.add(new Panel.Row("CHECK NOW").ok(() -> {
                    u.checkNow();
                    Panel.Row st = rowNamed(p, "UPDATE STATUS");
                    st.info = u.statusText();
                    p.invalidate();
                    updateWatch(p, u, u.phase(), st);
                }));
                break;
            }
            case "INSTALL NOW": {
                final UpdateService u = UpdateService.get(this);
                if (!u.available() || u.phase() != UpdateText.READY) break;
                p.add(new Panel.Row("INSTALL NOW").confirm("PRESS OK AGAIN TO INSTALL. VISOR RESTARTS WHEN ANDROID IS DONE").ok(() -> {
                    u.installNow();
                    toast("Installing the update");
                    Panel.Row st = rowNamed(p, "UPDATE STATUS");
                    st.info = u.statusText();
                    p.invalidate();
                    updateWatch(p, u, u.phase(), st);
                }));
                break;
            }
            case "PREVIOUS VERSION":
                p.add(new Panel.Row("PREVIOUS VERSION").info(UpdateService.get(this).previousText()).ok(() -> toast("Visor keeps the one version from before the last update")));
                break;
            case "ROLL BACK":
                p.add(new Panel.Row("ROLL BACK").sub().ok(() -> openSafeMenu(true)));
                break;
            case "AUTO CHECK": {
                final UpdateService u = UpdateService.get(this);
                if (!u.available()) break;
                final Panel.Row ac = p.add(new Panel.Row("AUTO CHECK").values(UpdateModel.checkIndex(u.checkMode()), UpdateModel.CHECK_NAMES));
                ac.change(() -> u.setCheckMode(UpdateModel.checkMode(ac.sel)));
                break;
            }
            case "BETAS": {
                final UpdateService u = UpdateService.get(this);
                final Panel.Row bt = p.add(new Panel.Row("BETAS").values(u.betas() ? 1 : 0, "OFF", "ON"));
                bt.change(() -> u.setBetas(bt.sel == 1));
                break;
            }
            case "AUTO INSTALL": {
                final UpdateService u = UpdateService.get(this);
                final Panel.Row ai = p.add(new Panel.Row("AUTO INSTALL").values(u.autoInstall() ? 1 : 0, "OFF", "ON"));
                ai.change(() -> u.setAutoInstall(ai.sel == 1));
                break;
            }
            case "INSTALL PERMISSION":
                p.add(new Panel.Row("INSTALL PERMISSION").info(UpdateService.get(this).mayInstall() ? "ALLOWED" : "NOT ALLOWED YET"));
                break;
            case "ALLOW INSTALLS WITH ADB":
                p.add(new Panel.Row("ALLOW INSTALLS WITH ADB").two(UpdateText.ADB_INSTALL_ALLOW));
                break;
            case "ABOUT UPDATES":
                p.add(new Panel.Row("ABOUT UPDATES").two("VISOR ASKS GITHUB FOR THE NEWEST RELEASE, DOWNLOADS THE APK, CHECKS ITS SHA-256 AGAINST THE RELEASE NOTES, AND ONLY THEN ASKS ANDROID TO INSTALL IT. ANDROID INSTALLS IT ONLY IF IT IS SIGNED WITH THE SAME KEY. NOTHING INSTALLS OVER A GAME OR VIDEO. SEE docs/updates.md."));
                break;

            // ---------------------------------------------------------- SYSTEM, TESTS
            case "GAMEPAD TEST":
                p.add(new Panel.Row("GAMEPAD TEST").sub().ok(this::openPadTestChooser));
                break;
            case "GYRO TEST":
                p.add(new Panel.Row("GYRO TEST").sub().ok(this::openGyroTest));
                break;
            case "3D MODEL DETAIL": {
                final Panel.Row md = p.add(new Panel.Row("3D MODEL DETAIL").values(ModelObj.lightDetail ? 1 : 0, "FULL (EVERY TRIANGLE)", "LIGHT (12,000 TRIANGLES)"));
                md.change(() -> {
                    ModelObj.lightDetail = md.sel == 1;
                    prefs.edit().putBoolean("modelLight", ModelObj.lightDetail).apply();
                });
                break;
            }
            case "GYRO CALIBRATION":
                p.add(new Panel.Row("GYRO CALIBRATION").sub().ok(() -> openGyroCal(false)));
                break;
            case "CALIBRATION":
                p.add(new Panel.Row("CALIBRATION").two(calStore.status(padId)));
                break;
            case "RESET CALIBRATION":
                p.add(new Panel.Row("RESET CALIBRATION").danger().confirm("PRESS OK AGAIN TO CLEAR IT").ok(() -> {
                    InputDevice d = GyroCalStore.pad(padId);
                    if (d == null) { fx(SoundMap.ERROR); toast("No controller connected"); return; }
                    calStore.clear(d);
                    if (gyro != null) gyro.cal = new GyroCal();
                    Panel.Row cal = rowNamed(p, "CALIBRATION");
                    if (cal != null) cal.info = calStore.status(padId);
                    p.invalidate();
                    toast("Gyro calibration cleared");
                }));
                break;
            case "CONTROLLER REPORT":
                p.add(new Panel.Row("CONTROLLER REPORT").sub().ok(this::openControllerReport));
                break;
            case "TEST HAPTICS":
                p.add(new Panel.Row("TEST HAPTICS").sub().ok(() -> openTests(1)));
                break;
            case "TEST SOUNDS":
                p.add(new Panel.Row("TEST SOUNDS").sub().ok(() -> openTests(0)));
                break;
            case "TEST NOTE":
                p.add(new Panel.Row("TEST NOTE").ok(() -> { hub.testNote("THIS IS A TEST NOTE FROM VISOR."); toast("Test note sent"); }));
                break;
            case "REPLY TEST NOTE":
                p.add(new Panel.Row("REPLY TEST NOTE").ok(() -> {
                    if (hub.micBuild() && !VoiceRunner.granted(this)) askMicrophone();
                    hub.replyTestNote();
                    toast("Reply test note sent");
                }));
                break;
            case "PREVIEW TRANSITION":
                p.add(new Panel.Row("PREVIEW TRANSITION").sub().ok(this::openTransitionPreview));
                break;
            case "PREVIEW CLEAR":
                p.add(new Panel.Row("PREVIEW CLEAR").ok(() -> { hub.previewClear(); toast("Three test notes, then they clear"); }));
                break;
            case "DREAM NOTE TEST":
                p.add(new Panel.Row("DREAM NOTE TEST").ok(() -> {   // 2.32
                    startPreview();
                    if (preview != null) { previewFromTests = true; hub.dreamNoteTest(); }
                }));
                break;
            case "WAKE TEST":
                p.add(new Panel.Row("WAKE TEST").ok(() -> {
                    hub.wakeTest();
                    toast("Turn the TV off now. Visor tries to wake it in 10 seconds.");
                    noteRefresh(p, "WAKE RESULT", 14000);
                }));
                break;
            case "WAKE RESULT":
                p.add(new Panel.Row("WAKE RESULT").two(hub.wakeResult));
                break;
            case "SLEEP TEST":
                p.add(new Panel.Row("SLEEP TEST").ok(() -> {
                    hub.sleepTest();
                    toast("Visor plays the sleep transition in 5 seconds, then locks the screen.");
                    noteRefresh(p, "SLEEP RESULT", 10000);
                }));
                break;
            case "SLEEP RESULT":
                p.add(new Panel.Row("SLEEP RESULT").two(hub.sleepResult));
                break;
            case "NOTIFICATION LAB":
                p.add(new Panel.Row("NOTIFICATION LAB").info(hub.labCopy().size() + " NOTES, " + hub.keyLogCopy().size() + " KEYS").sub().ok(() -> openNoteLab()));
                break;
            case "DIM TEST":
                p.add(new Panel.Row("DIM TEST").ok(() -> toast(dim.test())));
                break;

            // ---------------------------------------------------------- SYSTEM, ADVANCED
            case "DEFAULT HOME":
                p.add(new Panel.Row("DEFAULT HOME").info(homeStatus()));
                break;
            case "PACK PRESET": {
                final PackHost ph = PackHost.get(this);
                final java.util.List<PackStore.Preset> presets = ph.store.list();
                String act = ph.active();
                String[] names = new String[presets.size() + 1];
                names[0] = "BUILT-IN (NONE)";
                int sel = 0;
                for (int i = 0; i < presets.size(); i++) {
                    PackStore.Preset pr = presets.get(i);
                    names[i + 1] = (pr.favorite ? "FAVORITE  " : "") + pr.name.toUpperCase(Locale.ROOT);
                    if (pr.id.equals(act)) sel = i + 1;
                }
                final Panel.Row pre = p.add(new Panel.Row("PACK PRESET").values(sel, names));
                pre.change(() -> ph.activate(pre.sel == 0 ? "" : presets.get(Math.min(pre.sel, presets.size()) - 1).id));
                break;
            }
            case "PACKS ON TV": {
                PackHost ph = PackHost.get(this);
                p.add(new Panel.Row("PACKS ON TV").info(ph.store.list().size() + " OF " + PackStore.MAX_PRESETS + " PRESETS, " + PackStore.mb(ph.store.used()) + " OF " + ph.budgetMb() + " MB"));
                break;
            }
            case "PACK BUDGET": {
                final PackHost ph = PackHost.get(this);
                int bs = 2;
                String[] bn = new String[PackApply.BUDGET_MB.length];
                for (int i = 0; i < bn.length; i++) { bn[i] = PackApply.BUDGET_MB[i] + " MB"; if (PackApply.BUDGET_MB[i] == ph.budgetMb()) bs = i; }
                final Panel.Row bud = p.add(new Panel.Row("PACK BUDGET").values(bs, bn));
                bud.change(() -> { ph.setBudgetMb(PackApply.BUDGET_MB[bud.sel]); openSetup(SetupMap.SYSTEM_ADV, "PACK BUDGET"); });
                break;
            }
            case "MANAGE PRESETS":
                p.add(new Panel.Row("MANAGE PRESETS").info(PackHost.get(this).store.list().size() + " ON THIS TV").sub().ok(() -> openPackList(null)));
                break;
            case "PACK LINK":
                p.add(new Panel.Row("PACK LINK").info(prefs.getBoolean(NoteHub.P_LINK, false) ? "PHONE LINK IS ON" : "TURN PHONE LINK ON IN SYSTEM, PHONE LINK"));
                break;
            case "ABOUT PACKS":
                p.add(new Panel.Row("ABOUT PACKS").two("OPEN PACKS IN THE VISOR LINK APP ON YOUR PHONE, BUILD A PRESET AND SEND IT. THE TV KEEPS A FEW, FAVORITES FIRST. SOUNDS, ICONS, A THEME, A WALLPAPER AND 3D MODELS CAN BE IN ONE. THE ADB SCRIPTS STILL WORK."));
                break;
            case "RESTORE DISPLAY":
                p.add(new Panel.Row("RESTORE DISPLAY").ok(() -> toast(ProfileRunner.get(this).restoreNow())));
                break;
            case "ANDROID SETTINGS":
                p.add(new Panel.Row("ANDROID SETTINGS").ok(() -> startFirst(new Intent(Settings.ACTION_SETTINGS))));
                break;
            case "INPUT":
                p.add(new Panel.Row("INPUT").info(mode == InputMode.GAMEPAD ? "GAMEPAD" : (mode == InputMode.POINTER ? "POINTER" : "REMOTE")));
                break;
            case "FONTS":
                p.add(new Panel.Row("FONTS").info(Ui.fontStatus));
                break;

            // ---------------------------------------------------------- BRIGHTNESS AND NIGHT LIGHT
            case "BRIGHTNESS": {
                final Panel.Row br = p.add(new Panel.Row("BRIGHTNESS").slider(dc.floor, 100, 5, dc.level));
                br.change(() -> dim.setLevel(br.val, DimFade.STEP));
                break;
            }
            case "NIGHT LIGHT": {
                final Panel.Row nl = p.add(new Panel.Row("NIGHT LIGHT").values(dc.night ? 1 : 0, "OFF", "ON"));
                nl.change(() -> dim.setNight(nl.sel == 1, false));
                break;
            }
            case "WARMTH": {
                final Panel.Row wm = p.add(new Panel.Row("WARMTH").slider(0, NightColor.WARM_STEPS, 1, NightColor.stepOfKelvin(dc.warmK)));
                wm.valueText = warmthText(dim, dc.warmK);
                wm.change(() -> {
                    int k = NightColor.kelvinOfStep(wm.val);
                    prefs.edit().putInt(DimConfig.K_WARMTH, k).apply();
                    dim.warmthChanged();
                    wm.valueText = warmthText(dim, k);
                });
                break;
            }
            case "BEDTIME WARMTH": {
                final Panel.Row bw = p.add(new Panel.Row("BEDTIME WARMTH").slider(0, NightColor.WARM_STEPS, 1, NightColor.stepOfKelvin(dc.bedK)));
                bw.valueText = warmthText(dim, dc.bedK);
                bw.change(() -> {
                    int k = NightColor.kelvinOfStep(bw.val);
                    prefs.edit().putInt(DimConfig.K_BED_K, k).apply();
                    dim.warmthChanged();
                    bw.valueText = warmthText(dim, k);
                });
                break;
            }
            case "BEDTIME": {
                String[] bt = new String[NightPlan.BED_TIMES.length];
                for (int i = 0; i < bt.length; i++) bt[i] = i == 0 ? "OFF" : DimSchedule.clock(NightPlan.BED_TIMES[i]);
                final Panel.Row bd = p.add(new Panel.Row("BEDTIME").values(NightPlan.bedIndex(dc.bed), bt));
                bd.change(() -> { prefs.edit().putInt(DimConfig.K_BED, NightPlan.BED_TIMES[bd.sel]).apply(); dim.warmthChanged(); });
                break;
            }
            case "NIGHT LIGHT TEST":
                p.add(new Panel.Row("NIGHT LIGHT TEST").ok(() -> openNightTest(false)));
                break;
            case "NIGHT LIGHT SCHEDULE": {
                final Panel.Row sc = p.add(new Panel.Row("NIGHT LIGHT SCHEDULE").values(dc.schedule ? 1 : 0, "OFF", "ON"));
                sc.change(() -> { prefs.edit().putBoolean(DimConfig.K_SCHED, sc.sel == 1).putBoolean(DimConfig.K_SCHED_LAST, false).apply(); dim.reload(); });
                break;
            }
            case "NIGHT LIGHT START": {
                String[] st = new String[DimSchedule.STARTS.length];
                for (int i = 0; i < st.length; i++) st[i] = DimSchedule.clock(DimSchedule.STARTS[i]);
                final Panel.Row nst = p.add(new Panel.Row("NIGHT LIGHT START").values(DimSchedule.nearest(DimSchedule.STARTS, dc.startMin), st));
                nst.change(() -> { prefs.edit().putInt(DimConfig.K_START, DimSchedule.STARTS[nst.sel]).putBoolean(DimConfig.K_SCHED_LAST, false).apply(); dim.reload(); });
                break;
            }
            case "NIGHT LIGHT END": {
                String[] en = new String[DimSchedule.ENDS.length];
                for (int i = 0; i < en.length; i++) en[i] = DimSchedule.clock(DimSchedule.ENDS[i]);
                final Panel.Row nen = p.add(new Panel.Row("NIGHT LIGHT END").values(DimSchedule.nearest(DimSchedule.ENDS, dc.endMin), en));
                nen.change(() -> { prefs.edit().putInt(DimConfig.K_END, DimSchedule.ENDS[nen.sel]).putBoolean(DimConfig.K_SCHED_LAST, false).apply(); dim.reload(); });
                break;
            }
            case "IDLE DIM TIME": {
                final Panel.Row idt = p.add(new Panel.Row("IDLE DIM TIME").values(dc.idleTime, DimIdle.TIME_NAMES));
                idt.change(() -> { prefs.edit().putInt(DimConfig.K_IDLE_TIME, idt.sel).apply(); dim.reload(); AirControl.picture(this, prefs); });
                break;
            }
            case "UNDIM ON MOVEMENT": {
                if (!AirControl.available(this)) break;   // casting and the screenshot look are in the private build only
                final Panel.Row um = p.add(new Panel.Row("UNDIM ON MOVEMENT").values(dc.undim, LookPlan.NAMES));
                um.change(() -> { prefs.edit().putInt(DimConfig.K_UNDIM, um.sel).apply(); dim.reload(); AirControl.picture(this, prefs); });
                break;
            }
            case "IDLE DIM LEVEL": {
                String[] il = new String[DimMath.IDLE_LEVELS.length];
                for (int i = 0; i < il.length; i++) il[i] = DimMath.IDLE_LEVELS[i] + " PERCENT";
                final Panel.Row idl = p.add(new Panel.Row("IDLE DIM LEVEL").values(DimMath.idleLevelIndex(dc.idleLevel), il));
                idl.change(() -> { prefs.edit().putInt(DimConfig.K_IDLE_LEVEL, DimMath.IDLE_LEVELS[idl.sel]).apply(); dim.reload(); });
                break;
            }
            case "DIM FLOOR": {
                String[] fl = new String[DimMath.FLOORS.length];
                for (int i = 0; i < fl.length; i++) fl[i] = DimMath.FLOORS[i] + " PERCENT";
                final Panel.Row dfl = p.add(new Panel.Row("DIM FLOOR").values(DimMath.floorIndex(dc.floor), fl));
                dfl.change(() -> { prefs.edit().putInt(DimConfig.K_FLOOR, DimMath.FLOORS[dfl.sel]).apply(); dim.reload(); openSetup(SetupMap.BRIGHT_ADV, "DIM FLOOR"); });
                break;
            }
            case "DIM METHOD": {
                final Panel.Row dme = p.add(new Panel.Row("DIM METHOD").values(dc.method, DimConfig.METHOD_NAMES));
                dme.change(() -> {
                    prefs.edit().putInt(DimConfig.K_METHOD, dme.sel).apply();
                    dim.reload();
                    Panel.Row d = rowNamed(p, "DIM STATUS");
                    if (d != null) d.info = dimStatusText();
                    p.invalidate();
                });
                break;
            }
            case "NIGHT LIGHT METHOD": {
                final Panel.Row nme = p.add(new Panel.Row("NIGHT LIGHT METHOD").values(dc.nightWay, NightLadder.NAMES));
                nme.change(() -> {
                    prefs.edit().putInt(DimConfig.K_WAY, nme.sel).apply();
                    dim.reload();
                    Panel.Row d = rowNamed(p, "DIM STATUS");
                    if (d != null) d.info = dimStatusText();
                    p.invalidate();
                });
                break;
            }
            case "DIM STATUS":
                p.add(new Panel.Row("DIM STATUS").two(dimStatusText()));
                break;
            case "RESET DIM":
                p.add(new Panel.Row("RESET DIM").danger().confirm("PRESS OK AGAIN TO RESET IT").ok(() -> {
                    dim.resetAll();
                    toast("Brightness and night light back to normal");
                    openSetup(SetupMap.BRIGHT_ADV, "RESET DIM");
                }));
                break;
            default:
                break;
        }
    }

    // ------------------------------------------------------------------ 2.25 self update from GitHub

    /** Reopens the UPDATES screen, or just refreshes its status row, while the updater works. Docs: docs/updates.md. */
    private void updateWatch(final Panel p, final UpdateService u, final int shown, final Panel.Row st) {
        h.postDelayed(() -> {
            if (panel != p || p.closing) return;
            if (u.phase() != shown) {
                Panel.Row c = p.current();
                openUpdates(c == null ? "UPDATE STATUS" : c.label);
                return;
            }
            st.info = u.statusText();
            p.invalidate();
            if (UpdateText.busy(shown)) updateWatch(p, u, shown, st);
        }, 1000);
    }

    /** Setup, SYSTEM, UPDATES (2.25): look for a newer Deck on GitHub, download it, check it and install it. */
    private void openUpdates(String row) {
        final UpdateService u = UpdateService.get(this);
        openSetup(SetupMap.UPDATES, row == null ? (u.available() ? "CHECK NOW" : "UPDATE STATUS") : row);
        final Panel p = panel;
        if (p != null && UpdateText.busy(u.phase())) updateWatch(p, u, u.phase(), rowNamed(p, "UPDATE STATUS"));
    }

    // ------------------------------------------------------------------ 2.8 control center, game profiles, touchpad volume

    static final int[] TV_KEYS = {0, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_START};

    private final TouchVolInput touchVol = new TouchVolInput();

    private final StickVolInput stickVol = new StickVolInput();

    private void loadTouchVol() {
        if (prefs == null) return;
        touchVol.load(prefs);
        stickVol.load(prefs);
        try { dimIn.load(DimHub.get(this), stickVol.holdKey); } catch (Throwable ignored) {}   // 2.31
    }

    private String touchSeenText() {
        if (!touchVol.enabled()) return "TOUCHPAD VOLUME IS OFF. CHOOSE A HOLD KEY ABOVE, THEN HOLD IT AND TOUCH THE PAD, THEN COME BACK AND PRESS OK.";
        if (touchVol.events == 0) return "NOTHING YET. HOLD THE KEY, TOUCH THE PAD, THEN PRESS OK HERE. IF IT STAYS EMPTY THE BOX DOES NOT SHOW THE PAD TO VISOR: THE FALLBACK IS THE D-PAD WHILE YOU HOLD THE KEY.";
        return touchVol.lastSeen + "  (" + touchVol.events + " EVENTS)";
    }

    private String ccSummary() {
        CcPrefs c = ccHost.ccPrefs();
        return c.isDefault() ? "DEFAULT" : "CHANGED";
    }

    private String profileSummary() {
        int n = ProfileRunner.get(this).profiles().count();
        return n == 0 ? "NONE" : String.valueOf(n);
    }

    /** Setup, APPS AND GAMES, CONTROL CENTER TILES: which tiles show in the control center, and their order. */
    private void openPsMenu(String row) {
        final Panel p = new Panel(this, "psmenu", "Control center tiles");
        p.onBack = () -> openSettings(T_APPS, "CONTROL CENTER TILES");
        final CcPrefs c = ccHost.ccPrefs();
        for (int s = 0; s < CcModel.COUNT; s++) {
            final int sec = s;
            int shown = c.visible(s).size(), total = CcModel.defaults(s).size();
            if (s == CcModel.QUICK && !AirControl.available(this)) { total--; if (!c.hidden("d.airplay")) shown--; }   // 2.44: not in the public build
            p.add(new Panel.Row(CcModel.SECTION_NAMES[s]).info(shown + " OF " + total + " SHOWN").sub().ok(() -> openPsMenuSection(sec, null)));
        }
        p.add(new Panel.Row("RESET PS MENU").ok(() -> {
            CcHost.saveTiles(prefs, CcPrefs.defaults());
            toast("PS menu back to the defaults");
            openPsMenu("RESET PS MENU");
        }));
        p.selectLabel(0, row == null ? CcModel.SECTION_NAMES[0] : row);
        openPanel(p);
    }

    private void openPsMenuSection(final int sec, String row) {
        final Panel p = new Panel(this, "psmenu", "PS menu: " + CcModel.SECTION_NAMES[sec]);
        p.onBack = () -> openPsMenu(CcModel.SECTION_NAMES[sec]);
        final CcPrefs c = CcPrefs.parse(ccHost.ccPrefs().save());
        for (final CcModel.Tile t : c.order(sec)) {
            if ("d.airplay".equals(t.id) && !AirControl.available(this)) continue;
            final boolean hideable = CcPrefs.canHide(t.id);
            final Panel.Row r = hideable
                    ? new Panel.Row(t.label).values(c.hidden(t.id) ? 1 : 0, "SHOWN", "HIDDEN", "MOVE UP", "MOVE DOWN")
                    : new Panel.Row(t.label).values(0, "ALWAYS SHOWN", "MOVE UP", "MOVE DOWN");
            r.change(() -> {
                // 0 shown, 1 hidden, 2 up, 3 down. A tile that cannot be hidden has ALWAYS SHOWN, UP, DOWN
                int sel = hideable ? r.sel : (r.sel == 0 ? -1 : r.sel + 1);
                if (sel == 0 || sel == 1) { c.setHidden(t.id, sel == 1); }
                else if (sel == 2 || sel == 3) {
                    if (sel == 2) c.moveUp(t.id); else c.moveDown(t.id);
                }
                CcHost.saveTiles(prefs, c);
                if (sel >= 2) { openPsMenuSection(sec, t.label); }
            });
            p.add(r);
        }
        p.selectLabel(0, row == null ? c.order(sec).get(0).label : row);
        openPanel(p);
    }


    // ------------------------------------------------------------------ 2.23 notifications

    private static final int[] LINK_PORTS = {8765, 8766, 8780, 9000, 9100};
    private static final String ADB_ALLOW = "adb shell cmd notification allow_listener " + "com.nokoding.deck/com.nokoding.deck.DeckNoteService";

    private String noteSummary() {
        NoteHub hub = NoteHub.get(this);
        if (!hub.enabled()) return "OFF";
        return hub.listenerUp ? "ON" : "NEEDS ACCESS";
    }

    /** Reopens the screen a while later so a test result shows up, if it is still on screen. */
    private void noteRefresh(final Panel p, final String row, long ms) {
        h.postDelayed(() -> { if (panel == p && !p.closing) openSetup(p.kind, row); }, ms);
    }

    // ------------------------------------------------------------------ 2.26 packs from the phone

    /** A preset changed from the phone: read the saved choices again and reload what they point at. */
    private void packsChanged() {
        if (destroyed || prefs == null) return;
        try {
            readSettings();
            if (sounds != null) sounds.loadPack(packName, false);
            if (icons != null) { icons.iconPack = iconPack; reloadIcons(); }
            applyWallpaper();
            applyTheme();
        } catch (Throwable ignored) {
            // a half applied preset is better than a crash
        }
    }

    /** Setup, SYSTEM, ADVANCED, MANAGE PRESETS: favorite and delete. */
    private void openPackList(String row) {
        final PackHost ph = PackHost.get(this);
        final PackStore st = ph.refresh();
        final Panel p = new Panel(this, "packlist", "Presets on this TV");
        p.onBack = () -> openSetup(SetupMap.SYSTEM_ADV, "MANAGE PRESETS");
        java.util.List<PackStore.Preset> list = st.list();
        if (list.isEmpty()) p.add(new Panel.Row("NO PRESETS YET").two("SEND ONE FROM VISOR LINK, PACKS, SEND TO TV."));
        for (final PackStore.Preset pr : list) {
            final String nm = pr.name.toUpperCase(Locale.ROOT);
            final Panel.Row f = p.add(new Panel.Row(nm).values(pr.favorite ? 1 : 0, "NORMAL", "FAVORITE"));
            f.change(() -> st.setFavorite(pr.id, f.sel == 1));
            p.add(new Panel.Row("DELETE  " + nm).info(PackStore.mb(pr.bytes())).danger().confirm("PRESS OK AGAIN TO DELETE THIS PRESET").ok(() -> {
                ph.deletePreset(pr.id);
                openPackList(null);
            }));
        }
        p.selectLabel(0, row == null ? (list.isEmpty() ? "NO PRESETS YET" : list.get(0).name.toUpperCase(Locale.ROOT)) : row);
        openPanel(p);
    }

    private int noteRuleCount(NoteHub hub) { return notePackages(hub).size(); }

    /** Apps with a saved rule or a mute, plus the apps that posted a note since Deck started. */
    private java.util.ArrayList<String> notePackages(NoteHub hub) {
        java.util.ArrayList<String> out = new java.util.ArrayList<>(hub.rules().packages(System.currentTimeMillis()));
        for (NoteModel.Note n : hub.store.list) if (n.pkg != null && NoteRules.plainPkg(n.pkg) && !out.contains(n.pkg)) out.add(n.pkg);
        java.util.Collections.sort(out);
        return out;
    }

    /** 2.23.1: Setup, NOTIFICATIONS, NOTE CLOCK FONT: a preview of the filled clock, Left and Right change the font. */
    private void openClockFont() {
        showTest(new ClockFontView(this, this, reduce), "NOTE CLOCK FONT");
        testBack = () -> openSetup(SetupMap.NOTES_ADV, "NOTE CLOCK FONT");
    }

    /** 2.28: Setup, NOTIFICATIONS, PREVIEW TRANSITION: plays the wake, sleep and Back transitions on a mock scene. */
    private void openTransitionPreview() {
        showTest(new TransitionPreviewView(this, this, reduce, prefs), "PREVIEW TRANSITION");
        testBack = () -> openSetup(SetupMap.TESTS, "PREVIEW TRANSITION");
    }

    /** 2.28: Setup, CONTROLS, REMOTE MENU KEY, PRESS A KEY: press the remote key to use. */
    private void openMenuKeyLearn() {
        showTest(new MenuKeyLearnView(this, this, reduce, RemoteUi.learned, (key, dev) -> {
            prefs.edit().putString(RemoteBar.PREF_LEARN, RemapKey.valid(key) ? RemapKey.id(key) : "")
                    .putString(RemoteBar.PREF_LEARN_DEV, dev == null ? "" : dev)
                    .putInt(RemoteBar.PREF_KEY, RemoteCcKey.LEARNED).apply();
            RemoteBar.load(prefs);
        }), "REMOTE MENU KEY");
        testBack = () -> openSettings(T_CONTROLS, "REMOTE MENU KEY");
    }

    private void openExpandKey() {
        final NoteHub hub = NoteHub.get(this);
        showTest(new KeyPickView(this, this, reduce, hub.expandPref(), code -> prefs.edit().putInt(NoteHub.P_EXPAND, code).apply()), "EXPAND KEY");
        testBack = () -> openSetup(SetupMap.CONTROLS_ADV, "EXPAND KEY");
    }

    private static final int ASK_MIC = 238;
    private static final String MIC_ADB = "adb shell pm grant com.nokoding.deck android.permission.RECORD_AUDIO";

    /** 2.38: asks Android for the microphone. A box that shows no dialog can be granted with MIC_ADB. */
    private void askMicrophone() {
        NoteHub hub = NoteHub.get(this);
        if (!hub.micBuild() || VoiceRunner.granted(this)) return;
        try { requestPermissions(new String[]{VoiceRunner.PERMISSION}, ASK_MIC); } catch (Throwable t) { toast("Use: " + MIC_ADB); }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // 2.52: back from CAST CHECK, finished or stopped
        final String row = resultCode == RESULT_OK ? null : "RUN THE CHECK";
        if (requestCode == ASK_ANCS && !safeMode) h.post(() -> { if (!destroyed) openSetup(ancsScreen, ancsRow); });
        if (requestCode == ASK_CAST_CHECK && !safeMode) h.post(() -> { if (!destroyed) openCastCheck(row); });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == ASK_BARS) {
            if (!MusicBars.permitted(this)) toast("No microphone. From a computer or phone: " + MIC_ADB);
            else MusicBars.say(this, MusicBars.NOT_TRIED);
            final Panel m = panel;
            if (m != null && !m.closing && "Music screen".equalsIgnoreCase(m.title)) openMusic("MUSIC BARS");
            return;
        }
        if (requestCode != ASK_MIC) return;
        if (!VoiceRunner.granted(this)) toast("No microphone. From a computer or phone: " + MIC_ADB);
        final Panel p = panel;
        if (p != null && !p.closing && SetupMap.title(SetupMap.NOTES_ADV).equalsIgnoreCase(p.title)) openSetup(SetupMap.NOTES_ADV, "MICROPHONE ACCESS");
    }

    private void openReplyKey() {
        final NoteHub hub = NoteHub.get(this);
        showTest(new KeyPickView(this, this, reduce, hub.replyKey(), true, code -> prefs.edit().putInt(NoteHub.P_REPLY_KEY, code).apply()), "REPLY KEY");
        testBack = () -> openSetup(SetupMap.NOTES_ADV, "REPLY KEY");
    }

    /** Setup, SYSTEM, NOTIFICATIONS, PER-APP RULES: when each app may wake the TV, and KEEP. */
    private void openNoteRules(String row) {
        final NoteHub hub = NoteHub.get(this);
        final Panel p = new Panel(this, "noterules", "Per-app rules");
        p.onBack = () -> openSetup(SetupMap.NOTES, "PER-APP RULES");
        final NoteRules rules = hub.rules();
        java.util.ArrayList<String> pk = notePackages(hub);
        if (pk.isEmpty()) {
            p.add(new Panel.Row("NO APPS YET").two("AN APP SHOWS UP HERE AFTER IT POSTS A NOTE, OR AFTER YOU PICK A RULE FOR IT ON A CARD."));
        }
        for (final String pkg : pk) {
            String name = pkg;
            for (NoteModel.Note n : hub.store.list) if (pkg.equals(n.pkg) && n.app != null && !n.app.isEmpty()) { name = n.app; break; }
            name = name.toUpperCase(Locale.ROOT);
            final Panel.Row r = p.add(new Panel.Row(name).values(rules.rule(pkg), NoteModel.WAKE_NAMES));
            r.change(() -> { rules.setRule(pkg, r.sel); hub.saveRules(); });
            final Panel.Row k = p.add(new Panel.Row("KEEP  " + name).values(rules.keep(pkg) ? 1 : 0, "OFF", "ON"));
            k.change(() -> { rules.setKeep(pkg, k.sel == 1); hub.saveRules(); });
        }
        p.add(new Panel.Row("UNMUTE ALL APPS").ok(() -> {
            for (String pkg : notePackages(hub)) rules.unmute(pkg);
            hub.saveRules();
            toast("Mutes cleared");
        }));
        p.add(new Panel.Row("ABOUT APP RULES").two("ALWAYS WAKE: EVERY NOTE FROM THE APP MAY WAKE THE TV. DM AND MENTION ONLY: ONLY A DIRECT MESSAGE OR A MENTION. NEVER WAKE: A POP UP IF THE TV IS ON, NO WAKE. KEEP: THE NOTE STAYS UNTIL YOU CLEAR IT, EVEN IF THE APP POSTS IT AS ONGOING."));
        p.selectLabel(0, row == null ? (pk.isEmpty() ? "NO APPS YET" : "UNMUTE ALL APPS") : row);
        openPanel(p);
    }

    /** Setup, SYSTEM, NOTIFICATIONS, PAIRED DEVICES: the phones that may send notes, and a new pairing. */
    private void openPairedDevices(String row) {
        final NoteHub hub = NoteHub.get(this);
        final Panel p = new Panel(this, "notedevices", "Paired devices");
        p.onBack = () -> openSetup(SetupMap.PHONE, "PAIRED DEVICES");
        p.add(new Panel.Row("PAIR NEW DEVICE").sub().ok(() -> {
            if (!prefs.getBoolean(NoteHub.P_LINK, false)) { toast("Turn PHONE LINK on first"); return; }
            if (!hub.listenerUp) { toast("Give Visor notification access first"); return; }
            showTest(new PairView(this, this, reduce, hub, NoteNet.address(this), hub.port()), "PAIR NEW DEVICE");
            testBack = () -> openPairedDevices("PAIR NEW DEVICE");
        }));
        long now = System.currentTimeMillis();
        final PointerDoor pointer = PointerDoors.get();   // 2.62: who may and who does control the TV
        final String controlling = pointer == null ? null : pointer.controller();
        if (controlling != null) p.add(new Panel.Row("IN CONTROL NOW").info(controlling.toUpperCase(Locale.ROOT)));
        for (final PairBook.Device d : hub.devices()) {
            p.add(new Panel.Row(d.name.toUpperCase(Locale.ROOT)).info("PAIRED " + PairBook.ago(d.pairedAt, now) + ", SEEN " + PairBook.ago(d.lastSeen, now))
                    .confirm("PRESS OK AGAIN TO REMOVE THIS DEVICE").ok(() -> { hub.removeDevice(d.id); openPairedDevices("PAIR NEW DEVICE"); }));
            if (pointer != null && pointer.allowed(this, d.id)) p.add(new Panel.Row("MAY CONTROL THE TV").info(d.name.toUpperCase(Locale.ROOT))
                    .confirm("PRESS OK AGAIN TO TAKE CONTROL AWAY").ok(() -> { pointer.forget(this, d.id); openPairedDevices("PAIR NEW DEVICE"); }));
        }
        p.add(new Panel.Row("REMOVE ALL").danger().confirm("PRESS OK AGAIN TO REMOVE EVERY DEVICE").ok(() -> {
            hub.removeAllDevices();
            toast("All devices removed");
            openPairedDevices("PAIR NEW DEVICE");
        }));
        p.add(new Panel.Row("ABOUT PAIRING").two("PAIR OPENS A 2 MINUTE WINDOW WITH A QR CODE AND A 6 DIGIT CODE. THE PHONE GETS A TOKEN AND THE TV KEEPS ONLY ITS HASH. THE LINK IS PLAIN HTTP ON YOUR HOME NETWORK, NOT ENCRYPTED. SEE docs/notifications.md."));
        p.selectLabel(0, row == null ? "PAIR NEW DEVICE" : row);
        openPanel(p);
    }

    /** Setup, SYSTEM, NOTIFICATIONS, NOTIFICATION LAB: the last 20 raw notifications and what Deck decided. Memory only. */
    private void openNoteLab() {
        final NoteHub hub = NoteHub.get(this);
        final Panel p = new Panel(this, "notelab", "Notification lab");
        p.onBack = () -> openSetup(SetupMap.TESTS, "NOTIFICATION LAB");
        java.util.ArrayList<String> lab = hub.labCopy();
        if (lab.isEmpty()) p.add(new Panel.Row("NOTHING YET").two("POST A NOTIFICATION OR PRESS TEST NOTE. EVERY ONE SHOWS UP HERE WITH THE REASON VISOR SHOWED OR SKIPPED IT."));
        int i = 1;
        for (String e : lab) { String name = "NOTE " + (i++); p.add(new Panel.Row(name).two(e.replace("\n", "   //   "))); }
        // 2.23.1: the keys the NOTE SCENE saw, so a Back that does nothing can be read here
        java.util.ArrayList<String> keys = hub.keyLogCopy();
        i = 1;
        for (String e : keys) { String name = "KEY " + (i++); p.add(new Panel.Row(name).two(e)); }
        p.add(new Panel.Row("ABOUT THE LAB").two("THE LAST 20 NOTES AND THE LAST 30 KEYS SEEN BY THE NOTE SCENE ARE KEPT IN MEMORY ONLY. THEY ARE NEVER SAVED AND ARE GONE WHEN VISOR RESTARTS. A KEY LINE SAYS WHO SAW THE KEY AND WHAT THE CARDS DID WITH IT."));
        p.selectLabel(0, lab.isEmpty() ? "NOTHING YET" : "NOTE 1");
        openPanel(p);
    }

    /**
     * 2.29: Setup, SYSTEM, NOTIFICATIONS, LINK LOG. The phone receiver's own log: how it is doing now, the LATENCY line of the last 20
     * notes, the power state, the last wake, and the newest lines of the saved file. It shows on screen and sits in a file on the box.
     * Nothing is copied or sent anywhere, and no token or note text is ever written to it.
     */
    private void openLinkLog(String row) {
        final NoteHub hub = NoteHub.get(this);
        final LinkLog log = LinkLog.get(this);
        final Panel p = new Panel(this, "linklog", "Link log");
        p.onBack = () -> openSetup(SetupMap.PHONE_ADV, "LINK LOG");
        p.add(new Panel.Row("LINK HEALTH").two(hub.linkStatus + ".  LAST REQUEST: " + NoteServer.lastRequestText() + ".  " + LinkKeep.stateText(this)));
        p.add(new Panel.Row("LATENCY").two(log.latency.line() + ". THIS IS THE TV SIDE ONLY, FROM THE REQUEST ARRIVING TO THE CARD BEING DRAWN."));
        java.util.ArrayList<LinkLatency.Sample> rec = log.latency.recent();
        for (int i = 0; i < Math.min(5, rec.size()); i++) p.add(new Panel.Row("NOTE " + (i + 1)).two(LinkLatency.sampleLine(rec.get(i))));
        p.add(new Panel.Row("POWER NOW").two(LinkPower.line(this, -1)));
        p.add(new Panel.Row("LAST WAKE").two(hub.wakeLine));
        p.add(new Panel.Row("REFRESH LOG").ok(() -> openLinkLog("REFRESH LOG")));
        p.add(new Panel.Row("CLEAR LINK LOG").danger().confirm("PRESS OK AGAIN TO CLEAR THE LINK LOG").ok(() -> { log.clear(); openLinkLog("REFRESH LOG"); }));
        p.add(new Panel.Row("ABOUT THE LINK LOG").two("NOTHING IS COPIED OR SENT OFF THIS BOX. THE LOG SHOWS HERE AND SITS IN A FILE IN VISOR'S OWN FOLDER: " + log.path()
                + ". NO TOKEN AND NO NOTE TEXT IS EVER WRITTEN. THE NEWEST LINES ARE FIRST. SEE docs/link-keepalive.md."));
        java.util.ArrayList<String> lines = log.lines(80);
        if (lines.isEmpty()) p.add(new Panel.Row("NO LOG YET").two("THE LOG FILLS WHEN THE RECEIVER STARTS, WHEN A REQUEST ARRIVES AND WHEN A NOTE WAKES THE TV."));
        for (String ln : lines) {
            String stamp = ln.length() > 14 ? ln.substring(0, 14) : ln;
            String rest = ln.length() > 16 ? ln.substring(16).trim() : "";
            p.add(new Panel.Row(stamp).two(rest));
        }
        p.selectLabel(0, row == null ? "LINK HEALTH" : row);
        openPanel(p);
    }

    // ------------------------------------------------------------------ 2.61 IPHONE ALERTS TEST, 2.64 the pairing screen

    private static final int ASK_ANCS = 2610;
    /** Where Back from that screen returns to. */
    private String ancsScreen = SetupMap.PHONE, ancsRow = "IPHONE AND IPAD ALERTS";

    /** Named by text: the public build has no such screen. feature: opened to pair for the alerts, not as the test. */
    private void runAncs(boolean feature, String screen, String row) {
        ancsScreen = screen;
        ancsRow = row;
        try {
            startActivityForResult(new Intent().setClassName(this, "com.nokoding.deck.AncsTestActivity")
                    .putExtra("reduce", reduce).putExtra("feature", feature), ASK_ANCS);
        } catch (Throwable t) {
            toast("COULD NOT START THE SCREEN");
        }
    }

    // ------------------------------------------------------------------ 2.52 CAST CHECK

    private static final String CAST_ASKED = "castCheckAsked";
    private static final int ASK_CAST_CHECK = 2520;
    private Runnable castOffer;

    /** The first time a receiver is turned on, once the row has been left alone for a moment. Casting is on already. */
    private void offerCastCheck(final Panel from, int mode) {
        if (castOffer != null) h.removeCallbacks(castOffer);
        castOffer = null;
        if (mode == AirConfig.OFF || prefs.getBoolean(CAST_ASKED, false)) return;
        castOffer = () -> {
            castOffer = null;
            Panel now = panel;
            // the row was refreshed meanwhile, so any casting menu counts, and nothing else does
            if (now == null || now.closing || !now.kind.equals(from.kind)) return;
            prefs.edit().putBoolean(CAST_ASKED, true).apply();
            final Panel p = new Panel(this, "castcheck", "Check casting?");
            p.onBack = () -> openSetup(SetupMap.CASTING, "CAST CHECK");
            p.add(new Panel.Row("BEFORE YOU CAST").two("CASTING IS ON. A CHECK OF ABOUT 15 SECONDS CAN SHOW WHICH RESOLUTION THIS TV HANDLES. IT STAYS UNDER CASTING IF YOU WANT IT LATER."));
            p.add(new Panel.Row("RUN IT").ok(this::runCastCheck));
            p.add(new Panel.Row("NOT NOW").ok(() -> openSetup(SetupMap.CASTING, "CAST CHECK")));
            p.selectLabel(0, "RUN IT");
            openPanel(p);
        };
        h.postDelayed(castOffer, 1600);
    }

    /** Named by text: the public build has no such screen. */
    private void runCastCheck() {
        if (CastState.NOW.on) {
            toast("NOT WHILE A CAST RUNS");
            return;
        }
        try {
            startActivityForResult(new Intent().setClassName(this, "com.nokoding.deck.CastCheckActivity")
                    .putExtra(AirControl.X_REDUCE, reduce), ASK_CAST_CHECK);
        } catch (Throwable t) {
            toast("COULD NOT START THE CHECK");
        }
    }

    private void openCastCheck(String row) {
        final Panel p = new Panel(this, "castcheck", "Cast check");
        p.onBack = () -> openSetup(SetupMap.CASTING, "CAST CHECK");
        p.add(new Panel.Row("RUN THE CHECK").info("ABOUT 15 SECONDS").ok(this::runCastCheck));
        String[] l = prefs.getString("castCheck", "").split("\n");
        if (l.length >= 7) {
            final int best = "1".equals(l[0]) ? AirConfig.RES_1080P30 : "2".equals(l[0]) ? AirConfig.RES_1080P60 : AirConfig.RES_720P60;
            p.add(new Panel.Row("RESULT").two(l[1]));
            p.add(new Panel.Row("USE IT").info(AirConfig.RES_NAMES[best]).ok(() -> {
                AirControl.setRes(this, prefs, best);
                toast("RESOLUTION IS " + AirConfig.RES_NAMES[best]);
                openCastCheck("USE IT");
            }));
            p.add(new Panel.Row("720P 60").two(l[2]));
            p.add(new Panel.Row("1080P 30").two(l[3]));
            p.add(new Panel.Row("1080P 60").two(l[4]));
            p.add(new Panel.Row("THIS TV").two(l[5]));
            p.add(new Panel.Row("WI-FI").two(l[6]));
        }
        String[] last = AirControl.lastCast(this).split("\n");
        p.add(new Panel.Row("LAST CAST").two(last.length >= 4 ? last[2] + ". " + last[3]
                : "NO MIRACAST SESSION YET. VISOR CANNOT TEST A COMPUTER BY ITSELF, SO CAST FOR A MINUTE AND LOOK AGAIN."));
        p.add(new Panel.Row("ABOUT THE CHECK").two("IT DECODES VISOR'S OWN TEST PICTURES. IT DOES NOT TEST THE WI-FI OR THE COMPUTER, AND IT CHANGES NOTHING UNTIL YOU PRESS USE IT."));
        p.selectLabel(0, row != null ? row : l.length >= 7 ? "USE IT" : "RUN THE CHECK");
        openPanel(p);
    }

    /** 2.44: what the casting receivers wrote down. They run in their own process, so this reads their file. */
    private void openAirLog(String row) {
        final Panel p = new Panel(this, "airlog", "Casting log");
        p.onBack = () -> openSetup(SetupMap.CASTING_ADV, "LOG");
        final Panel.Row detail = p.add(new Panel.Row("DETAILED LOG").values(prefs.getBoolean(AirConfig.P_DEBUG, false) ? 1 : 0, "OFF", "ON"));
        detail.change(() -> {
            prefs.edit().putBoolean(AirConfig.P_DEBUG, detail.sel == 1).apply();
            AirControl.sync(this, prefs);
        });
        p.add(new Panel.Row("REFRESH LOG").ok(() -> openAirLog("REFRESH LOG")));
        p.add(new Panel.Row("CLEAR CASTING LOG").danger().confirm("PRESS OK AGAIN TO CLEAR THE CASTING LOG")
                .ok(() -> { AirControl.clearLog(this); openAirLog("REFRESH LOG"); }));
        java.util.ArrayList<String> lines = AirControl.log(this, 80);
        if (lines.isEmpty()) p.add(new Panel.Row("NO LOG YET").two("THE LOG FILLS WHEN A RECEIVER STARTS AND WHEN A PHONE OR COMPUTER CONNECTS."));
        int n = 1;
        for (String ln : lines) p.add(new Panel.Row("LINE " + n++).two(ln.toUpperCase(Locale.ROOT)));
        p.selectLabel(0, row == null ? "DETAILED LOG" : row);
        openPanel(p);
    }

    /** Setup, SYSTEM, PERFORMANCE MODE (2.12): close the background apps when a game starts. */
    private void openPerf(String row) {
        final Panel p = new Panel(this, "perf", "Performance mode");
        p.onBack = () -> openSettings(T_APPS, "PERFORMANCE MODE");
        final Panel.Row mode = p.add(new Panel.Row("MODE").values(PerfRunner.mode(prefs), PerfMode.NAMES));
        mode.change(() -> prefs.edit().putInt(PerfRunner.PREF_MODE, mode.sel).apply());
        p.add(new Panel.Row("CHOSEN APPS").info(PerfRunner.chosen(prefs).size() + " CHOSEN").sub().ok(() -> openPerfApps()));
        p.add(new Panel.Row("CLOSE BACKGROUND NOW").confirm("PRESS OK AGAIN TO CLOSE THE BACKGROUND APPS").ok(() -> {
            final Panel perf = p;
            toast(PerfRunner.closeOthers(this, prefs, null, () -> { if (panel == perf && !perf.closing) openPerf("CLOSE BACKGROUND NOW"); }));
            openPerf("CLOSE BACKGROUND NOW");
        }));
        p.add(new Panel.Row("LAST RESULT").two(prefs.getString(PerfRunner.PREF_LAST, "NOTHING CLOSED YET. USE CLOSE BACKGROUND NOW OR LAUNCH A GAME.")));
        p.add(new Panel.Row("ABOUT PERFORMANCE MODE").two("WHEN A GAME STARTS, VISOR ENDS THE BACKGROUND PROCESSES OF YOUR OTHER RECENT APPS SO THE GAME HAS MORE MEMORY AND CPU. FREE RAM IS READ BEFORE AND AFTER AND SHOWN HERE. ANDROID KEEPS SOME APPS ALIVE AND RESTARTS OTHERS, SO THE GAIN CAN BE SMALL. VISOR, THE HOME APP, THE GAME AND PROTECTED APPS STAY. THEY START AGAIN WHEN YOU OPEN THEM, WHICH TAKES A MOMENT."));
        p.add(new Panel.Row("EXIT GAME").two("THE CONTROL CENTER (PS BUTTON) HAS AN EXIT GAME TILE IN QUICK. IT GOES BACK TO VISOR AND CLOSES THE GAME. THE APP LIST NEEDS USAGE ACCESS, SEE docs/performance-mode.md."));
        p.selectLabel(0, row == null ? "MODE" : row);
        openPanel(p);
    }

    private void openPerfApps() {
        final Panel p = new Panel(this, "perfapps", "Performance mode: chosen apps");
        p.onBack = () -> openPerf("CHOSEN APPS");
        final java.util.Set<String> chosen = PerfRunner.chosen(prefs);
        java.util.TreeMap<String, String> sorted = new java.util.TreeMap<>();
        if (store != null) for (AppStore.App a : store.all) {
            if (a.system && !a.leanback) continue;
            String pk = a.cn.getPackageName();
            if (!KillCmd.validPackage(pk) || pk.equals(getPackageName())) continue;
            sorted.put(a.label.toUpperCase(Locale.ROOT) + "\u0000" + pk, pk);
        }
        for (final java.util.Map.Entry<String, String> en : sorted.entrySet()) {
            final String pk = en.getValue();
            final Panel.Row r = new Panel.Row(en.getKey().substring(0, en.getKey().indexOf('\u0000'))).values(chosen.contains(pk) ? 1 : 0, "OFF", "ON");
            r.change(() -> {
                java.util.Set<String> c = PerfRunner.chosen(prefs);
                if (r.sel == 1) c.add(pk); else c.remove(pk);
                PerfRunner.saveChosen(prefs, c);
            });
            p.add(r);
        }
        if (sorted.isEmpty()) p.add(new Panel.Row("NO APPS FOUND").two("VISOR'S APP LIST IS EMPTY"));
        openPanel(p);
    }

    /** Setup, SYSTEM, GAME PROFILES: the list. */
    private void openProfiles(String row) {
        final Panel p = new Panel(this, "profiles", "Game profiles");
        p.onBack = () -> openSettings(T_APPS, "GAME PROFILES");
        final ProfileRunner pr = ProfileRunner.get(this);
        for (final GameProfiles.Profile g : pr.profiles().list()) {
            p.add(new Panel.Row(appLabelFor(g.pkg)).info(g.scalePct + "%  " + GameProfiles.methodName(g.method)).sub().ok(() -> openProfile(g.pkg)));
        }
        p.add(new Panel.Row("ADD A PROFILE").sub().ok(() -> openProfileApps()));
        p.add(new Panel.Row("DISPLAY ACCESS").two(DisplayControl.granted(this)
                ? "GRANTED. VISOR CAN CHANGE THE DISPLAY ITSELF (EXPERIMENTAL, NOT TESTED ON A TV)."
                : "NOT GRANTED. FOR THE VISOR DISPLAY METHOD RUN ONCE: " + DisplayControl.GRANT));
        p.add(new Panel.Row("RESTORE DISPLAY").ok(() -> { toast(pr.restoreNow()); }));
        p.add(new Panel.Row("IF THE PICTURE LOOKS WRONG").two("FROM YOUR PHONE: " + DisplayState.DOC_RESTORE));
        p.selectLabel(0, row == null ? "ADD A PROFILE" : row);
        openPanel(p);
    }

    private String appLabelFor(String pkg) {
        if (store != null) for (AppStore.App a : store.all) if (a.cn.getPackageName().equals(pkg)) return a.label.toUpperCase(Locale.ROOT);
        return pkg;
    }

    private void openProfileApps() {
        final Panel p = new Panel(this, "profiles", "Game profiles: pick an app");
        p.onBack = () -> openProfiles("ADD A PROFILE");
        java.util.TreeMap<String, String> sorted = new java.util.TreeMap<>();
        if (store != null) for (AppStore.App a : store.all) {
            if (a.system && !a.leanback) continue;
            if (!KillCmd.validPackage(a.cn.getPackageName()) || a.cn.getPackageName().equals(getPackageName())) continue;
            sorted.put(a.label.toUpperCase(Locale.ROOT) + "\u0000" + a.cn.getPackageName(), a.cn.getPackageName());
        }
        for (final java.util.Map.Entry<String, String> en : sorted.entrySet()) {
            final String pkg = en.getValue();
            p.add(new Panel.Row(en.getKey().substring(0, en.getKey().indexOf('\u0000'))).ok(() -> {
                ProfileRunner pr = ProfileRunner.get(this);
                if (pr.profiles().get(pkg) == null) { GameProfiles.Profile np = new GameProfiles.Profile(pkg); np.method = GameProfiles.M_DISPLAY_HELPER; pr.profiles().put(np); pr.save(); }
                openProfile(pkg);
            }));
        }
        if (sorted.isEmpty()) p.add(new Panel.Row("NO APPS FOUND").two("VISOR'S APP LIST IS EMPTY"));
        openPanel(p);
    }

    /** One app's profile: scale, method, the restore rules, and the exact commands. */
    private void openProfile(final String pkg) {
        final ProfileRunner pr = ProfileRunner.get(this);
        final GameProfiles.Profile g0 = pr.profiles().get(pkg);
        if (g0 == null) { openProfiles(null); return; }
        final GameProfiles.Profile g = g0.copy();
        final Panel p = new Panel(this, "profile", appLabelFor(pkg));
        p.onBack = () -> openProfiles(appLabelFor(pkg));
        int[] panel = DisplayControl.panelSize(this);
        DisplayState saved = DisplayState.parse(prefs.getString(ProfileRunner.PREF_ORIG, ""));
        final int ow = saved.valid ? saved.w : (panel == null ? 1920 : panel[0]);
        final int oh = saved.valid ? saved.h : (panel == null ? 1080 : panel[1]);
        final int od = saved.valid ? saved.dpi : (DisplayControl.currentDpi(this) > 0 ? DisplayControl.currentDpi(this) : 320);
        String[] scales = new String[DisplayRules.SCALES.length];
        int ssel = 0;
        for (int i = 0; i < scales.length; i++) {
            scales[i] = DisplayRules.label(DisplayRules.SCALES[i], ow, oh, od);
            if (DisplayRules.SCALES[i] == g.scalePct) ssel = i;
        }
        final Panel.Row sc = p.add(new Panel.Row("SCALE").values(ssel, scales));
        String[] methods = new String[4];
        for (int i = 0; i < 4; i++) methods[i] = GameProfiles.methodName(i);
        if (ProfileRunner.deckDisplayBlocked(prefs)) methods[GameProfiles.M_DISPLAY_DECK] += " (BLOCKED ON THIS BOX)";
        methods[GameProfiles.M_DISPLAY_HELPER] += " (RECOMMENDED)";
        final Panel.Row me = p.add(new Panel.Row("METHOD").values(g.method, methods));
        final Panel.Row ar = p.add(new Panel.Row("AUTO RESTORE").values(g.autoRestore ? 1 : 0, "OFF", "ON"));
        final Panel.Row lw = p.add(new Panel.Row("LAUNCH WITH PROFILE").values(g.launchWith ? 1 : 0, "OFF", "ON"));
        final Panel.Row pf = p.add(new Panel.Row("PERFORMANCE MODE FOR THIS GAME").values(g.perf, GameBundle.perfName(0), GameBundle.perfName(1), GameBundle.perfName(2)));
        String[] vols = new String[GameBundle.VOLUMES.length];
        for (int i = 0; i < vols.length; i++) vols[i] = GameBundle.volumeName(GameBundle.VOLUMES[i]);
        final Panel.Row vo = p.add(new Panel.Row("VOLUME FOR THIS GAME").values(GameBundle.volumeIndex(g.volume), vols));
        final Panel.Row what = new Panel.Row("WHAT IT DOES").two(profileWhat(g));
        final Panel.Row cmd = new Panel.Row("ADB COMMAND").two(profileCmd(g, ow, oh, od));
        final Panel.Row ph = new Panel.Row("FROM A PHONE (TERMUX)").two(profilePhone(g));
        Runnable save = () -> {
            g.scalePct = DisplayRules.SCALES[sc.sel];
            g.method = me.sel;
            g.autoRestore = ar.sel == 1;
            g.launchWith = lw.sel == 1;
            g.perf = pf.sel;
            g.volume = GameBundle.VOLUMES[vo.sel];
            pr.profiles().put(g);
            pr.save();
            what.info = profileWhat(g);
            cmd.info = profileCmd(g, ow, oh, od);
            ph.info = profilePhone(g);
            p.invalidate();
        };
        sc.change(save);
        me.change(save);
        ar.change(save);
        lw.change(save);
        pf.change(save);
        vo.change(save);
        p.add(what);
        p.add(ph);
        p.add(cmd);
        p.add(new Panel.Row("REMOVE PROFILE").ok(() -> { pr.profiles().remove(pkg); pr.save(); openProfiles(null); }));
        openPanel(p);
    }

    private String profileWhat(GameProfiles.Profile g) {
        switch (g.method) {
            case GameProfiles.M_GAME_MODE: return "ANDROID'S GAME MODE DOWNSCALE FOR THIS APP ONLY. ONLY FOR APPS THAT DECLARE THEMSELVES A GAME, TAKES EFFECT WHEN THE GAME STARTS, NEEDS ADB. VISOR CANNOT RUN IT.";
            case GameProfiles.M_DISPLAY_DECK: return "VISOR CHANGES THE WHOLE DISPLAY WHILE THE APP IS IN FRONT AND PUTS IT BACK AFTER " + (DisplayRules.GRACE_MS / 1000) + " SECONDS AWAY. ADVANCED AND EXPERIMENTAL. NEEDS THE GRANT COMMAND (GAME PROFILES, DISPLAY ACCESS). SOME TV BOXES HIDE THE CALL (THE ONN DOES" + (ProfileRunner.deckDisplayBlocked(prefs) ? ", AND VISOR HAS SEEN IT REFUSE HERE" : "") + "): THEN USE THE PHONE HELPER METHOD. THE APP RESTARTS ITS SCREEN WHEN THE SIZE CHANGES.";
            case GameProfiles.M_DISPLAY_HELPER: return "THE RECOMMENDED METHOD ON THIS BOX. THE WHOLE DISPLAY, CHANGED FROM YOUR PHONE WITH THE TERMUX HELPER (SEE FROM A PHONE BELOW). RUN OFF WHEN YOU ARE DONE.";
            default: return "ONLY SHOWS THE COMMANDS, TO RUN BY HAND. NOTHING IS CHANGED BY VISOR.";
        }
    }

    private String profileCmd(GameProfiles.Profile g, int ow, int oh, int od) {
        String[] on = ProfileCmd.on(g.method, g.pkg, g.scalePct, DisplayState.of(ow, oh, od));
        String[] off = ProfileCmd.off(g.method, g.pkg);
        if (on == null || off == null) return g.scalePct == 100 ? "100 PERCENT CHANGES NOTHING" : "NOT AVAILABLE";
        StringBuilder b = new StringBuilder("ON: ");
        for (int i = 0; i < on.length; i++) b.append(i == 0 ? "" : "; ").append(ProfileCmd.adb(on[i]));
        b.append("   OFF: ");
        for (int i = 0; i < off.length; i++) b.append(i == 0 ? "" : "; ").append(ProfileCmd.adb(off[i]));
        return b.toString();
    }

    private String profilePhone(GameProfiles.Profile g) {
        String m = g.method == GameProfiles.M_GAME_MODE ? "game" : "display";
        return "bash deck/tools/game-profile.sh TVIP:PORT " + g.pkg + " on " + (g.scalePct >= 100 ? 75 : g.scalePct) + " " + m;
    }

    // ------------------------------------------------------------------ 2.9 tutorial and combos

    private boolean offerScheduled;

    private String tutorialSummary() {
        TutorialProgress tp = TutorialProgress.parse(prefs.getString(TutorialProgress.PREF, ""));
        return tp.doneCount() + " OF " + TutorialModel.count();
    }

    /**
     * The tutorial. fromSetup: closing returns to Setup, SYSTEM. The first run offers it by itself once.
     * Leaving early counts as a skip and it is not offered again by itself.
     */
    private void openTutorial(final boolean auto) {
        if (root == null) return;
        TutorialProgress tp = TutorialProgress.parse(prefs.getString(TutorialProgress.PREF, ""));
        int start = auto ? 0 : tp.resumeIndex();
        TutorialView tutorial = new TutorialView(this, this, reduce, tp, start, str -> prefs.edit().putString(TutorialProgress.PREF, str).apply(), tutorialStore());
        tutorial.setAir(new TutorialView.AirChoice() {
            @Override public int mode() { return AirControl.mode(prefs); }
            @Override public void set(int mode) { AirControl.setMode(HomeActivity.this, prefs, mode); }
        });
        showTest(tutorial, "TUTORIAL");
        if (auto) testBack = () -> { };
        else testBack = () -> openSettings(T_SYSTEM, "TUTORIAL");
    }

    /** 2.41: what the tutorial's button drawing reads and saves: the same remaps and combos as Setup, CONTROLS. */
    private TutorialMap.Store tutorialStore() {
        return new TutorialMap.Store() {
            private boolean scanning;
            @Override public RemapTable.Rule rule(long key) { return remapRule(key); }
            @Override public void save(long key, RemapTable.Rule r) { saveRemap(key, r); }
            @Override public ComboTable combos() { return ComboTable.parse(prefs.getString(ComboTable.PREF, "")); }
            @Override public void saveCombos(ComboTable t) {
                prefs.edit().putString(ComboTable.PREF, t.save()).apply();
                reloadRemap();
            }
            @Override public int flags() { return RemapPrefs.flags(prefs); }
            @Override public boolean remapsOn() { return RemapPrefs.master(prefs); }
            @Override public boolean inputs() { return hasInputs(); }
            @Override public boolean service() { return PsService.live != null; }
            @Override public int menuKey() { return RemoteUi.menuKey; }
            @Override public long learned() { return RemoteUi.learned; }
            @Override public String appName(String pkg) { return appLabel(pkg); }
            @Override public java.util.List<String[]> apps() {
                if (scanCache == null) { scan(); return null; }
                ArrayList<String[]> out = new ArrayList<>();
                HashSet<String> seen = new HashSet<>();
                for (AppStore.App a : scanCache) {
                    String pkg = a.cn.getPackageName();
                    if (seen.add(pkg)) out.add(new String[]{a.label, pkg});
                }
                return out;
            }
            private void scan() {
                if (scanning) return;
                scanning = true;
                final Context app = getApplicationContext();
                try {
                    work.execute(() -> {
                        ArrayList<AppStore.App> l = null;
                        try { l = AppStore.scanAll(app); } catch (Throwable ignored) {}
                        final ArrayList<AppStore.App> res = l;
                        h.post(() -> {
                            scanning = false;
                            if (destroyed || res == null) return;
                            scanCache = res;
                            if (test instanceof TutorialView) ((TutorialView) test).appsReady();
                        });
                    });
                } catch (Throwable ignored) {}
            }
        };
    }

    /** True when the connected controller reports a gyroscope (Android 12 and newer can ask). */
    private boolean padHasGyro() {
        try {
            if (android.os.Build.VERSION.SDK_INT < 31) return false;
            android.view.InputDevice d = GyroCalStore.pad(padId);
            if (d == null) return false;
            android.hardware.SensorManager sm = d.getSensorManager();
            return sm != null && !sm.getSensorList(android.hardware.Sensor.TYPE_GYROSCOPE).isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 2.18: the first time the home screen is showing with a gyro controller connected, open the gyro test with a welcome. Once. */
    private void maybeOfferGyroIntro() {
        try {
            if (destroyed || safeMode || root == null || prefs == null) return;
            boolean showing = resumed && panel == null && test == null && !ccUp() && preview == null;
            TutorialProgress tp = TutorialProgress.parse(prefs.getString(TutorialProgress.PREF, ""));
            if (!GyroIntro.shouldOffer(prefs.getBoolean(GyroIntro.PREF, false), tp.shouldOffer(), showing, padHasGyro())) return;
            prefs.edit().putBoolean(GyroIntro.PREF, true).apply();   // asked once, by showing it
            GyroTestView v = new GyroTestView(this, this, reduce, padId, gyroFollow, gyroStrength, gyroOn, calStore);
            v.setIntro(true);
            showTest(v, "GYRO TEST");
            testBack = () -> { };
        } catch (Throwable ignored) {}
    }

    /** Once, a moment after Deck starts: the tutorial is offered if it was never finished or skipped. */
    private void maybeOfferTutorial() {
        try {
            if (destroyed || safeMode || root == null || !resumed) return;
            if (panel != null || test != null || ccUp() || preview != null) return;
            TutorialProgress tp = TutorialProgress.parse(prefs.getString(TutorialProgress.PREF, ""));
            if (!tp.shouldOffer()) { maybeOfferGyroIntro(); return; }
            // asked once: leaving it in any way counts, so a crash or a power cut cannot make it come back every start
            tp.dismiss();
            prefs.edit().putString(TutorialProgress.PREF, tp.save()).apply();
            openTutorial(true);
        } catch (Throwable ignored) {}
    }

    private String comboSummary() {
        int n = ComboTable.parse(prefs.getString(ComboTable.PREF, "")).size();
        return n == 0 ? "NONE" : String.valueOf(n);
    }

    private static String comboKeyName(long k) { return RemapKey.name(k); }

    private void saveCombos(ComboTable t) {
        prefs.edit().putString(ComboTable.PREF, t.save()).apply();
        reloadRemap();
    }

    /** Setup, REMAP, COMBOS: the list. */
    private void openCombos(String row) {
        final Panel p = new Panel(this, "combos", "Button combos");
        p.onBack = () -> openSettings(T_CONTROLS, "COMBOS");
        final ComboTable t = ComboTable.parse(prefs.getString(ComboTable.PREF, ""));
        for (int i = 0; i < t.size(); i++) {
            final ComboTable.Combo c = t.get(i);
            p.add(new Panel.Row(ComboTable.describe(c, HomeActivity::comboKeyName)).info(RemapAction.name(c.action)).sub().ok(() -> openCombo(c.a, c.b)));
        }
        p.add(new Panel.Row("NEW COMBO").sub().ok(this::showComboLearn));
        p.add(new Panel.Row("HOW COMBOS WORK").two("HOLD ONE BUTTON AND PRESS ANOTHER. THE FIRST STILL GOES TO THE APP, ONLY THE SECOND IS TAKEN. OUTSIDE VISOR THEY NEED THE OVERLAY SERVICE, AND IN GAMES THE SWITCH REMAP IN GAMES."));
        p.add(new Panel.Row("COMBOS OUTSIDE VISOR").info(psStatus() == PsSetup.ON ? "ON" : "OFF, NEEDS THE OVERLAY SERVICE"));
        p.selectLabel(0, row == null ? "NEW COMBO" : row);
        openPanel(p);
    }

    private void showComboLearn() {
        showTest(new ComboLearnView(this, this, reduce, (a, b) -> {
            ComboTable t = ComboTable.parse(prefs.getString(ComboTable.PREF, ""));
            if (!ComboTable.canAdd(t, a, b)) {
                if (test != null) test.exit("That combo cannot be added. The list may be full.");
                return;
            }
            // a new combo has no action yet: the next screen asks for one, and nothing is saved until it is chosen
            testBack = () -> openCombo(a, b);
            if (test != null) test.exit(null);
        }), "NEW COMBO");
        testBack = () -> openCombos("NEW COMBO");
    }

    /** One combo: its action, clear, and where it works. */
    private void openCombo(final long a, final long b) {
        final ComboTable t = ComboTable.parse(prefs.getString(ComboTable.PREF, ""));
        final ComboTable.Combo c = t.find(a, b);
        final Panel p = new Panel(this, "combo", ComboTable.describe(c != null ? c : new ComboTable.Combo(a, b), HomeActivity::comboKeyName));
        p.onBack = () -> openCombos(null);
        p.add(new Panel.Row("ACTION").info(c == null ? "NOT CHOSEN YET" : RemapAction.name(c.action)).sub().ok(() -> openComboActions(a, b)));
        if (c != null) {
            p.add(new Panel.Row("CLEAR THIS COMBO").danger().confirm("PRESS OK AGAIN TO CLEAR IT").ok(() -> {
                saveCombos(ComboTable.parse(prefs.getString(ComboTable.PREF, "")).without(a, b));
                toast("Combo cleared");
                openCombos(null);
            }));
        }
        p.add(new Panel.Row("WHERE IT WORKS").two("IN VISOR, AND IN OTHER APPS WHILE THE OVERLAY SERVICE IS ON. IN GAMES ONLY WITH REMAP IN GAMES. THE FIRST BUTTON ALWAYS REACHES THE APP."));
        openPanel(p);
    }

    private void openComboActions(final long a, final long b) {
        final Panel p = new Panel(this, "comboact", "Combo action");
        p.onBack = () -> openCombo(a, b);
        ComboTable.Combo cur = ComboTable.parse(prefs.getString(ComboTable.PREF, "")).find(a, b);
        String curLabel = null;
        for (final int act : RemapAction.picker(false, hasInputs())) {
            if (act == RemapAction.DEFAULT || act == RemapAction.NOTHING || RemapAction.deckKey(act)) continue;
            Panel.Row row = new Panel.Row(RemapAction.name(act)).id(RemapAction.helpId(act));
            if (cur != null && cur.action == act) { row.info("NOW"); curLabel = RemapAction.name(act); }
            else if (RemapAction.needsService(act) && PsService.live == null) row.info("NEEDS SERVICE");
            row.ok(() -> {
                if (act == RemapAction.APP) openComboApps(a, b); else applyComboAction(a, b, act, "");
            });
            p.add(row);
        }
        p.selectLabel(0, curLabel);
        openPanel(p);
    }

    private void applyComboAction(long a, long b, int action, String arg) {
        ComboTable t = ComboTable.parse(prefs.getString(ComboTable.PREF, ""));
        ComboTable.Combo c = new ComboTable.Combo(a, b);
        c.action = action;
        c.arg = arg == null ? "" : arg;
        c.label = "";
        if (!ComboTable.validAction(c.action, c.arg, c.a, c.b) || !ComboTable.canSet(t, c)) {
            fx(SoundMap.ERROR);
            toast("That action cannot be used for this combo.");
            openCombo(a, b);
            return;
        }
        saveCombos(t.with(c));
        fx(SoundMap.SELECT);
        if (RemapAction.needsService(action) && PsService.live == null) toast("Saved. Outside Visor this needs the overlay service.");
        openCombo(a, b);
    }

    private void openComboApps(final long a, final long b) {
        final Panel p = new Panel(this, "remapapp", "Launch app");
        p.onBack = () -> openComboActions(a, b);
        if (scanCache != null) fillComboApps(p, scanCache, a, b);
        else p.add(new Panel.Row("SCANNING INSTALLED APPS").info("PLEASE WAIT"));
        openPanel(p);
        if (scanCache != null) return;
        final Context app = getApplicationContext();
        try {
            work.execute(() -> {
                ArrayList<AppStore.App> l = null;
                try { l = AppStore.scanAll(app); } catch (Throwable ignored) {}
                final ArrayList<AppStore.App> res = l;
                h.post(() -> {
                    if (destroyed || res == null) return;
                    scanCache = res;
                    if (panel == p && !p.closing) { fillComboApps(p, res, a, b); focusChanged(true); }
                });
            });
        } catch (Throwable ignored) {}
    }

    private void fillComboApps(Panel p, ArrayList<AppStore.App> apps, final long a, final long b) {
        ArrayList<Panel.Row> rows = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (final AppStore.App ap : apps) {
            final String pkg = ap.cn.getPackageName();
            if (!seen.add(pkg)) continue;
            rows.add(new Panel.Row(ap.label).ok(() -> applyComboAction(a, b, RemapAction.APP, pkg)));
        }
        if (rows.isEmpty()) rows.add(new Panel.Row("NO LAUNCHABLE APPS FOUND"));
        p.setRows(0, rows);
    }

    // ------------------------------------------------------------------ 2.7 wallpapers

    /**
     * Applies the chosen wallpaper. The built-in skyline is the panorama as before. OFF is a plain dark
     * background (the skyline bitmaps are freed). A pack is decoded on the worker thread, with the
     * panorama plain underneath, and replaces the one decoded wallpaper Deck keeps. A bad pack ends in
     * the status line and the skyline.
     */
    private void applyWallpaper() {
        if (root == null || wall == null || pano == null) return;
        wallGen++;
        final int my = wallGen;
        wallPending = false;   // 2.33: set again below when a pack is decoded
        wall.release();
        wall.setVisibility(View.GONE);
        wallSpec = null;
        wallOpts = null;
        wallReleased = false;
        String sel = Wallpapers.normalize(wallSel);
        if (sel.equals(Wallpapers.SKYLINE)) {
            pano.setPlain(false);
            setWallStatus("BUILT-IN SKYLINE");
            return;
        }
        if (sel.equals(Wallpapers.OFF)) {
            pano.setPlain(true);
            setWallStatus("OFF: PLAIN DARK BACKGROUND");
            return;
        }
        final String name = Wallpapers.packName(sel);
        final File dir = wallDir;
        pano.setPlain(true);   // cheap while the pack decodes and while it sits on top
        setWallStatus("LOADING " + name.toUpperCase(Locale.ROOT));
        wallPending = true;   // 2.33
        if (work == null) { wallFail(name, "NO WORKER", my); return; }
        final boolean rd = reduce;
        final int viewW = Ui.W;
        try {
            work.execute(() -> {
                if (my != wallGen) return;
                WallpaperSpec spec = null;
                AnimSpec opts = null;
                WallpaperScene sc = null;
                String err;
                try {
                    File pd = Wallpapers.packDir(dir, name);
                    spec = Wallpapers.read(pd);
                    err = spec.error;
                    if (err == null) {
                        opts = WallpaperOptions.build(name, spec);
                        opts.load(wallStore);
                        if (my == wallGen) sc = WallpaperLoader.load(pd, spec, opts, viewW, rd);
                    }
                } catch (WallpaperLoader.Fail f) {
                    err = f.getMessage();
                } catch (Throwable t) {
                    err = "COULD NOT LOAD THE PACK";
                }
                final WallpaperScene scene = sc;
                final WallpaperSpec fs = spec;
                final AnimSpec fo = opts;
                final String fe = err == null ? "COULD NOT LOAD THE PACK" : err;
                h.post(() -> {
                    if (destroyed || my != wallGen || wall == null) { if (scene != null) scene.release(); return; }
                    if (scene == null) { wallFail(name, fe, my); return; }
                    wallSettled();   // 2.33
                    wallSpec = fs;
                    wallOpts = fo;
                    wall.setReduce(reduce);
                    wall.setScene(scene);
                    wall.setLook(fo, Ui.T.a);
                    wall.setVisibility(View.VISIBLE);
                    if (!reduce && !shotRun.active()) {   // 2.33: under the screensaver's picture the wallpaper is simply there, the picture is the fade
                        wall.setAlpha(0f);
                        wall.animate().alpha(1f).setDuration(300).start();
                    } else {
                        wall.setAlpha(1f);
                    }
                    wall.setRunning(resumed);
                    setWallStatus(WallpaperLoader.describe(scene));
                    if (panel != null && "settings".equals(panel.kind) && !panel.closing) panel.invalidate();
                });
            });
        } catch (Throwable t) {
            wallFail(name, "COULD NOT START THE LOADER", my);
        }
    }

    private void wallFail(String name, String why, int my) {
        if (my != wallGen || pano == null) return;
        wallSettled();   // 2.33
        pano.setPlain(false);
        wallSpec = null;
        wallOpts = null;
        setWallStatus("BAD PACK " + name.toUpperCase(Locale.ROOT) + ": " + why + "  //  USING THE BUILT-IN SKYLINE");
        if (resumed) toast("Wallpaper " + name + " failed: " + why);
    }

    private void setWallStatus(String st) {
        wallStatus = st;
        if (wallStatRow != null && wallStatPanel != null && panel == wallStatPanel && !wallStatPanel.closing) {
            wallStatRow.info = st;
            wallStatPanel.invalidate();
        }
    }

    /** Deck left the screen: free the decoded wallpaper. onStart decodes it again. */
    private void releaseWallpaper() {
        wallGen++;
        if (wall == null) return;
        boolean had = wall.hasScene() || Wallpapers.isPack(wallSel);
        wall.release();
        wall.setVisibility(View.GONE);
        if (had && Wallpapers.isPack(Wallpapers.normalize(wallSel))) wallReleased = true;
    }

    private void applyWallLook() {
        if (wall != null && wallOpts != null) wall.setLook(wallOpts, Ui.T.a);
    }

    private void prepareWallpaperFolder() {
        final File dir = wallDir;
        if (dir == null || work == null) return;
        try {
            work.execute(() -> {
                try {
                    if (!dir.isDirectory() && !dir.mkdirs()) return;
                    File readme = new File(dir, "README.txt");
                    if (readme.exists()) return;
                    try (FileOutputStream o = new FileOutputStream(readme)) {
                        o.write(("Wallpaper packs for Visor.\n"
                                + "A pack is a folder (or a .zip of one) with a wallpaper.json and its images:\n"
                                + ".png .jpg .jpeg .webp .gif, 8 MB each, 24 MB and 16 files per pack.\n"
                                + "Then pick Setup > SYSTEM > LOOK > ADVANCED > RELOAD WALLPAPERS and choose it in WALLPAPER.\n"
                                + "See docs/wallpapers.md in the Visor repository.\n").getBytes(StandardCharsets.UTF_8));
                    }
                } catch (Throwable ignored) {}
            });
        } catch (Throwable ignored) {}
    }

    /**
     * Unpacks new wallpaper pack zips on the worker thread. pick = true (deck_cmd reload_wallpapers): if
     * exactly one new pack came in, choose it. reload = true also decodes the wallpaper again.
     */
    private void installWallpaperZips(boolean pick) { installWallpaperZips(pick, pick, null); }

    private void installWallpaperZips(final boolean pick, final boolean reload, final Runnable after) {
        final File dir = wallDir;
        if (work == null || dir == null) { if (reload) applyWallpaper(); if (after != null) after.run(); return; }
        try {
            work.execute(() -> {
                ArrayList<PackZip.Result> rs = null;
                try {
                    if (!dir.isDirectory()) dir.mkdirs();
                    rs = Wallpapers.installZips(dir);
                } catch (Throwable ignored) {}
                final ArrayList<PackZip.Result> res = rs == null ? new ArrayList<PackZip.Result>() : rs;
                h.post(() -> {
                    if (destroyed) return;
                    int okN = 0;
                    String only = null;
                    StringBuilder st = new StringBuilder();
                    for (PackZip.Result r : res) {
                        if (st.length() > 0) st.append("  //  ");
                        if (r.ok) { okN++; only = r.name; st.append("INSTALLED ").append(r.name.toUpperCase(Locale.ROOT)).append(" (").append(r.files).append(" FILES)"); }
                        else st.append(r.zip.toUpperCase(Locale.ROOT)).append(": ").append(r.error);
                    }
                    if (st.length() > 0) wallZipStatus = st.toString();
                    boolean chose = false;
                    if (pick && okN == 1 && only != null && !Wallpapers.sel(only).equals(wallSel)) {
                        wallSel = Wallpapers.sel(only);
                        prefs.edit().putString("wallpaper", wallSel).apply();
                        toast("Wallpaper pack " + only + " installed and selected");
                        chose = true;
                    } else if (okN > 0) {
                        toast(okN == 1 ? "Wallpaper pack " + only + " installed" : okN + " wallpaper packs installed");
                    } else if (!res.isEmpty()) {
                        toast("Wallpaper zip failed: " + res.get(0).error);
                    }
                    if (reload || chose || okN > 0) applyWallpaper();
                    if (after != null) after.run();
                });
            });
        } catch (Throwable t) {
            if (reload) applyWallpaper();
            if (after != null) after.run();
        }
    }

    private String packInfo() {
        WallpaperSpec sp = wallSpec;
        if (sp == null) return "";
        StringBuilder b = new StringBuilder();
        b.append(sp.name.isEmpty() ? "UNNAMED" : sp.name.toUpperCase(Locale.ROOT));
        if (!sp.author.isEmpty()) b.append("  BY ").append(sp.author.toUpperCase(Locale.ROOT));
        if (!sp.version.isEmpty()) b.append("  V").append(sp.version.toUpperCase(Locale.ROOT));
        b.append("  //  ").append(WallpaperSpec.TYPE_NAMES[sp.type].toUpperCase(Locale.ROOT));
        if (!sp.notes.isEmpty()) b.append("  //  ").append(sp.notes.get(0).toUpperCase(Locale.ROOT));
        return b.toString();
    }

    /** Setup, LOOK, WALLPAPER OPTIONS: Deck's common options and the pack's own, each a live row. */
    private void openWallpaperOptions(String row) {
        if (wallOpts == null || wallSpec == null || !Wallpapers.isPack(wallSel)) {
            fx(SoundMap.ERROR);
            toast(Wallpapers.isPack(wallSel) ? "This pack did not load. See WALLPAPER STATUS" : "Pick a wallpaper pack first. The built-in skyline has no options");
            return;
        }
        final Panel p = new Panel(this, "wpopts", "Wallpaper options");
        p.onBack = () -> openSetup(SetupMap.LOOK_ADV, "WALLPAPER OPTIONS");
        p.add(new Panel.Row("PACK").two(packInfo()));
        for (AnimOption o : wallOpts.options) p.add(wallRow(o));
        p.add(new Panel.Row("RESET OPTIONS").danger().confirm("PRESS OK AGAIN TO RESET THEM").ok(() -> {
            wallOpts.resetAll(wallStore);
            applyWallLook();
            openWallpaperOptions("RESET OPTIONS");
            toast("Wallpaper options reset");
        }));
        p.selectLabel(0, row == null ? "PACK" : row);
        openPanel(p);
    }

    /** One row for one wallpaper option: a slider for numbers in whole steps, a value row for the rest. Changes show at once. */
    private Panel.Row wallRow(final AnimOption o) {
        final Panel.Row r;
        String id = WallpaperOptions.isCommon(o.key) ? "wp." + o.key : "wp.custom";
        if (o.type == AnimOption.INT_RANGE) {
            r = new Panel.Row(o.unit.isEmpty() ? o.label : o.label + " (" + o.unit + ")").slider((int) o.min, (int) o.max, (int) Math.max(1, o.step), o.i()).id(id);
            r.change(() -> {
                o.parse(String.valueOf(r.val));
                wallOpts.save(wallStore, o);
                applyWallLook();
            });
        } else {
            String[] v = new String[o.steps()];
            for (int k = 0; k < v.length; k++) v[k] = o.stepText(k);
            r = new Panel.Row(o.label).values(o.stepIndex(), v).id(id);
            r.change(() -> {
                o.setStep(r.sel);
                wallOpts.save(wallStore, o);
                applyWallLook();
            });
        }
        return r;
    }

    // ------------------------------------------------------------------ 2.7 screensaver

    private String saverSummary() {
        return DreamRules.STYLE_NAMES[DreamRules.clampStyle(saverStyle)];
    }

    /** What Android has set, read from the secure settings. If the box refuses the read, says so. */
    private String saverStatus() {
        try {
            android.content.ContentResolver cr = getContentResolver();
            String comps = Settings.Secure.getString(cr, ScreensaverCmd.COMPONENTS);
            String en = Settings.Secure.getString(cr, ScreensaverCmd.ENABLED);
            String sl = Settings.Secure.getString(cr, ScreensaverCmd.ON_SLEEP);
            long to = Settings.System.getLong(cr, Settings.System.SCREEN_OFF_TIMEOUT, -1L);
            return ScreensaverCmd.describe(comps, en, sl, to);
        } catch (Throwable t) {
            return "THIS BOX WOULD NOT LET VISOR READ THE SCREENSAVER SETTINGS. USE THE ADB STATUS COMMAND";
        }
    }

    /** Setup, LOOK, SCREENSAVER. */
    private void openSaver(String row) {
        final Panel p = new Panel(this, "saver", "Screensaver");
        p.onBack = () -> openSetup(SetupMap.LOOK, "SCREENSAVER");
        final Panel.Row sty = p.add(new Panel.Row("SCREENSAVER STYLE").values(DreamRules.clampStyle(saverStyle), DreamRules.STYLE_NAMES));
        sty.change(() -> { saverStyle = sty.sel; prefs.edit().putInt("saverStyle", saverStyle).apply(); });
        final Panel.Row sdim = p.add(new Panel.Row("SCREENSAVER DIM").slider(DreamRules.DIM_MIN, DreamRules.DIM_MAX, DreamRules.DIM_STEP, DreamRules.clampDim(saverDim)));
        sdim.change(() -> { saverDim = sdim.val; prefs.edit().putInt("saverDim", saverDim).apply(); });
        final Panel.Row smo = p.add(new Panel.Row("SCREENSAVER MOTION").values(saverMotion ? 1 : 0, "OFF", "ON"));
        smo.change(() -> { saverMotion = smo.sel == 1; prefs.edit().putBoolean("saverMotion", saverMotion).apply(); });
        final Panel.Row sst = p.add(new Panel.Row("SCREENSAVER STATS").values(saverStats ? 1 : 0, "OFF", "ON"));
        sst.change(() -> { saverStats = sst.sel == 1; prefs.edit().putBoolean("saverStats", saverStats).apply(); });
        final Panel.Row sex = p.add(new Panel.Row("SCREENSAVER EXIT").values(DreamExitMode.clamp(prefs.getInt(DreamExitMode.PREF, DreamExitMode.CROSS)), DreamExitMode.NAMES));
        sex.change(() -> prefs.edit().putInt(DreamExitMode.PREF, sex.sel).apply());
        p.add(new Panel.Row("PREVIEW SCREENSAVER").ok(this::startPreview));
        if (MusicHub.available(this)) {   // 2.49: the public build has no listener, so no music screen and no rows for it
            final Panel.Row mus = p.add(new Panel.Row("MUSIC SCREEN").values(prefs.getBoolean(MusicGate.P_ON, true) ? 1 : 0, "OFF", "ON"));
            mus.change(() -> {
                prefs.edit().putBoolean(MusicGate.P_ON, mus.sel == 1).apply();
                MusicDoor door = MusicDoors.get();
                if (door != null) door.changed(this);
            });
            final Panel.Row phm = p.add(new Panel.Row("PHONE MUSIC").values(prefs.getBoolean("phoneMusic", true) ? 1 : 0, "OFF", "ON"));
            phm.change(() -> {
                prefs.edit().putBoolean("phoneMusic", phm.sel == 1).apply();
                MusicDoor door = MusicDoors.get();
                if (door != null) door.changed(this);
            });
            p.add(new Panel.Row("ADVANCED").sub().ok(() -> openMusic(null)));
        }
        final Panel.Row stat = p.add(new Panel.Row("SCREENSAVER STATUS").two(saverStatus()));
        stat.ok(() -> { stat.info = saverStatus(); p.invalidate(); });
        p.add(new Panel.Row("OPEN ANDROID SCREENSAVER SETTINGS").disabled(saverPageMissing).info(saverPageMissing ? "NOT ON THIS TV" : "").ok(() -> {
            // Settings' own page (DREAM_SETTINGS), then the AOSP TV settings screensaver page. Resolving them first
            // would need a manifest <queries> entry, so Deck just tries and reports.
            boolean ok = startFirst(new Intent(Settings.ACTION_DREAM_SETTINGS),
                    new Intent().setClassName("com.android.tv.settings", "com.android.tv.settings.device.display.daydream.DaydreamActivity"));
            if (!ok) { saverPageMissing = true; openSaver("OPEN ANDROID SCREENSAVER SETTINGS"); }
        }));
        p.add(new Panel.Row("SET AS SYSTEM SCREENSAVER").sub().ok(this::openSaverCommands));
        p.selectLabel(0, row == null ? "SCREENSAVER STYLE" : row);
        openPanel(p);
    }

    // ------------------------------------------------------------------ 2.49 the music screen

    /** Setup, LOOK, SCREENSAVER, ADVANCED. */
    private void openMusic(String row) {
        final Panel p = new Panel(this, "saver", "Music screen");
        p.onBack = () -> openSaver("ADVANCED");
        final Panel.Row sty = p.add(new Panel.Row("MUSIC SCREEN STYLE").values(MusicLook.clampStyle(prefs.getInt(MusicGate.P_STYLE, MusicLook.NEON)), MusicLook.STYLE_NAMES));
        sty.change(() -> prefs.edit().putInt(MusicGate.P_STYLE, sty.sel).apply());
        final Panel.Row aft = p.add(new Panel.Row("MUSIC SCREEN AFTER").values(MusicGate.clampAfter(prefs.getInt(MusicGate.P_AFTER, MusicGate.AFTER_DEFAULT)), MusicGate.AFTER_NAMES));
        aft.change(() -> prefs.edit().putInt(MusicGate.P_AFTER, aft.sel).apply());
        final int bars = MusicLook.clampBars(prefs.getInt(MusicGate.P_BARS, MusicLook.BARS_REAL));
        String said = prefs.getString("musicBarsSaid", MusicBars.NOT_TRIED);
        if (MusicBars.said.equals(MusicBars.NOT_TRIED)) MusicBars.said = said;
        // REAL says in its own name when it fell back the last time
        String real = !MusicBars.permitted(this) ? "REAL (CALM, NOT ALLOWED)" : MusicBars.said.equals(MusicBars.REFUSED) ? "REAL (CALM, REFUSED)"
                : MusicBars.said.equals(MusicBars.SILENT) ? "REAL (CALM, SILENT)" : "REAL";
        final Panel.Row mb = p.add(new Panel.Row("MUSIC BARS").values(bars, real, MusicLook.BARS_NAMES[MusicLook.BARS_CALM], MusicLook.BARS_NAMES[MusicLook.BARS_OFF]));
        mb.change(() -> prefs.edit().putInt(MusicGate.P_BARS, mb.sel).apply());
        if (!MusicBars.permitted(this)) p.add(new Panel.Row("MUSIC BARS ACCESS").two(MIC_ADB).ok(() -> {
            try { requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, ASK_BARS); } catch (Throwable t) { toast("Use: " + MIC_ADB); }
        }));
        p.add(new Panel.Row("PREVIEW MUSIC SCREEN").ok(() -> startPreview(true, PREVIEW_MUSIC)));
        final Panel.Row src = p.add(new Panel.Row("MUSIC SOURCE").two(MusicHub.get(this).status()));
        src.ok(() -> { src.info = MusicHub.get(this).status(); p.invalidate(); });
        p.selectLabel(0, row == null ? "MUSIC SCREEN STYLE" : row);
        openPanel(p);
    }

    private static final int ASK_BARS = 249;
    private static final int PREVIEW_SAVER = 0, PREVIEW_MUSIC = 1, PREVIEW_IDLE = 2;
    private int previewKind;
    /** MUSIC SCREEN AFTER with the overlay service off: when someone last used Deck. */
    private long musicIdle;

    private final Runnable musicAfter = new Runnable() {
        @Override public void run() {
            try { musicAfterTick(); } catch (Throwable ignored) {}
            h.postDelayed(this, 5000);
        }
    };

    /** With the overlay service on, the service does this, over Deck too. Off, only Deck's own home can. */
    /** 2.49: something of Deck's own is open, so the music screen stays away. */
    boolean musicBlocked() {
        return panel != null || test != null || ccUp() || nameBox != null || safeMode || preview != null || keepView != null;
    }

    private void musicAfterTick() {
        if (PsService.live != null || !resumed || destroyed || root == null || preview != null || !MusicHub.available(this)) return;
        MusicGate.Over o = new MusicGate.Over();
        o.after = prefs.getInt(MusicGate.P_AFTER, MusicGate.AFTER_DEFAULT);
        o.enabled = prefs.getBoolean(MusicGate.P_ON, true);
        o.idleMs = SystemClock.uptimeMillis() - musicIdle;
        if (!o.enabled || MusicGate.afterMs(o.after) == 0 || o.idleMs < MusicGate.afterMs(o.after)) return;
        MusicHub hub = MusicHub.get(this);
        hub.refresh();
        NoteHub nh = NoteHub.peek();
        o.screenOn = hasWindowFocus();
        o.playing = hub.playing();
        o.prompt = musicBlocked();
        o.noteScene = nh != null && nh.sceneUp;
        o.noteCards = nh != null && nh.showing();
        o.codeCard = CodeBoard.showing();
        o.castPicture = CastState.NOW.on && !hub.airPlaying();
        o.video = hub.videoPlaying();
        if (MusicGate.open(o)) startPreview(false, PREVIEW_IDLE);
    }

    // ---- 2.31 software dim: brightness, idle dim and night light

    private String brightSummary() {
        DimHub dh = DimHub.get(this);
        return dh.level() + " PERCENT" + (dh.nightOn() ? ", NIGHT LIGHT ON" : "");
    }

    /** The exact adb commands that make Deck's screensaver the system one (the same as tools/enable-screensaver.sh). */
    private void openSaverCommands() {
        final Panel p = new Panel(this, "savercmds", "Screensaver: adb commands");
        p.onBack = () -> openSaver("SET AS SYSTEM SCREENSAVER");
        p.add(new Panel.Row("NOW").two(saverStatus()));
        String[] on = ScreensaverCmd.on(0);
        p.add(new Panel.Row("1. CHOOSE VISOR AS THE SCREENSAVER").two("adb shell " + on[0]));
        p.add(new Panel.Row("2. TURN SCREENSAVERS ON").two("adb shell " + on[1]));
        p.add(new Panel.Row("3. START IT WHEN THE TV IS IDLE").two("adb shell " + on[2]));
        String[] t15 = ScreensaverCmd.on(15);
        p.add(new Panel.Row("OPTIONAL: START AFTER 15 MINUTES").two("adb shell " + t15[3]));
        p.add(new Panel.Row("FROM A PHONE (TERMUX)").two("bash enable-screensaver.sh TVIP:PORT on 15"));
        p.add(new Panel.Row("UNDO").two("adb shell " + ScreensaverCmd.off()));
        p.add(new Panel.Row("TRY IT NOW").two("adb shell am start -n " + getPackageName() + "/.HomeActivity --es deck_cmd preview_screensaver"));
        openPanel(p);
    }

    /**
     * PREVIEW SCREENSAVER: the real screensaver screen inside Deck. Any key, pointer move, touch or gamepad
     * push ends it (after a 600 ms grace, so the OK that started it cannot). Deck's own wallpaper is
     * released first, so only one decoded wallpaper exists.
     */
    private void startPreview() { startPreview(false, PREVIEW_SAVER); }

    /** @param demo a made up song when nothing plays */
    private void startPreview(boolean demo, int kind) {
        if (root == null || preview != null || destroyed) return;
        previewKind = kind;
        if (test != null) removeTest();
        if (quick != null) closeQuick(false);
        if (panel != null) { panel.onBack = null; panel.afterClose = null; closePanel(); }
        wallGen++;
        if (wall != null) { wall.release(); wall.setVisibility(View.GONE); }
        if (pano != null) pano.setPlain(true);
        wallReleased = true;
        final DreamRoot dr = new DreamRoot(this, prefs, () -> h.post(() -> { if (preview != null) stopPreview(true); }));
        dr.preview = true;
        dr.musicDemo = demo;
        dr.withNotes = true;   // 2.32: a note shows as the scene in the preview too (before, only a toast), so DREAM NOTE TEST can try the handoff
        preview = dr;
        root.putPx(dr, 0, 0, root.getWidth() > 0 ? root.getWidth() : Ui.W, root.getHeight() > 0 ? root.getHeight() : Ui.H);
        dr.setTranslationZ(Ui.px(400));   // 2.21: the focus frame and the wheel tiles sit above plain views by translationZ, so lift the preview over them
        frame.setVisibility(View.INVISIBLE);
        try {
            dr.start();
        } catch (Throwable t) {
            stopPreview(false);
            toast("The screensaver preview failed");
        }
    }

    /** Ends the preview and brings Deck's wallpaper back. reopen = go back to the SCREENSAVER screen in Setup. */
    private void stopPreview(boolean reopen) {
        DreamRoot dr = preview;
        if (dr == null) return;
        preview = null;
        try { dr.stop(); } catch (Throwable ignored) {}
        if (root != null) root.removeView(dr);
        frameSnap = true;
        wallReleased = false;
        applyWallpaper();
        if (engine != null) engine.kick();
        boolean fromTests = previewFromTests;
        previewFromTests = false;
        int was = previewKind;
        previewKind = PREVIEW_SAVER;
        musicIdle = SystemClock.uptimeMillis();
        // the music screen that opened by itself goes back to where Deck was, not to Setup
        if (reopen && !destroyed && resumed && was != PREVIEW_IDLE) { if (fromTests) openSetup(SetupMap.TESTS, "DREAM NOTE TEST"); else if (was == PREVIEW_MUSIC) openMusic("PREVIEW MUSIC SCREEN"); else openSaver("PREVIEW SCREENSAVER"); }
        if (reopen && !destroyed && resumed && !beginShot(DreamShot.claim(SystemClock.uptimeMillis()))) beginHomeFade();   // 2.33: the preview's last picture fades away over Setup. 2.32: the preview left to black, Deck comes back from black
    }

    // ------------------------------------------------------------------ 2.32 Deck fades in after the screensaver

    private final HomeFadeRun homeFade = new HomeFadeRun();
    private final Runnable homeFadeTick = new Runnable() {
        @Override public void run() {
            if (!homeFade.active() || root == null) return;
            float a = homeFade.alpha(SystemClock.uptimeMillis());
            root.setAlpha(a);
            if (homeFade.active()) { if (homeFade.waiting()) h.postDelayed(this, 40); else root.postOnAnimation(this); }
            else endHomeFade();
        }
    };

    /**
     * The screensaver left (its exit ended in black) and Deck is coming back. Deck starts black and fades in. Reduce effects does
     * nothing. It starts at the window focus, or after a short wait, and ends by time whatever happens.
     */
    private void beginHomeFade() {
        try {
            if (root == null || destroyed) return;
            if (!homeFade.begin(SystemClock.uptimeMillis(), prefs.getBoolean("reduce", false))) return;
            try { getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xFF000000)); } catch (Throwable ignored) {}
            root.setAlpha(0f);
            h.removeCallbacks(homeFadeTick);
            h.postDelayed(homeFadeTick, 40);
        } catch (Throwable t) {
            finishHomeFade();
        }
    }

    /** Home is fully there at once. */
    private void finishHomeFade() {
        if (!homeFade.active()) return;
        homeFade.finish();
        h.removeCallbacks(homeFadeTick);
        endHomeFade();
    }

    private void endHomeFade() {
        try { if (root != null) root.setAlpha(1f); } catch (Throwable ignored) {}
        try { getWindow().setBackgroundDrawable(null); } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ 2.33 the screensaver's last picture fades away over Deck

    private final ShotRun shotRun = new ShotRun();
    private ShotView shotView;
    /** 2.33: the pack wallpaper is being decoded, so the picture waits for it (at most the 700 ms fallback). */
    private boolean wallPending;
    private long shotBegan;
    private final Runnable shotTick = new Runnable() {
        @Override public void run() {
            ShotView v = shotView;
            if (v == null || !shotRun.active()) { endShot(); return; }
            long now = SystemClock.uptimeMillis();
            boolean wasWaiting = shotRun.waiting();
            float pr = shotRun.progress(now);
            if (wasWaiting && !shotRun.waiting()) logShot("STARTED " + shotRun.why() + " AFTER " + (now - shotBegan) + " MS");
            if (!shotRun.active()) { endShot(); return; }
            v.update(now, pr, shotRun.running());
            if (shotRun.waiting()) h.postDelayed(this, 40); else v.postOnAnimation(this);
        }
    };

    private void logShot(String what) {
        try { LinkLog.get(this).add(LinkLogFmt.K_NOTE, "HOME PICTURE " + what); } catch (Throwable ignored) {}
    }

    /**
     * CROSS FADE: the screensaver's last picture (one bitmap) goes over Deck's whole screen on its first frame. Deck draws under it. When
     * Deck has drawn a frame, has the window focus and its wallpaper, or after 700 ms, the picture leaves in the chosen style and Deck's
     * own screen shows through. It ends by time (2.5 s at the latest), a fresh key finishes it, Reduce effects never starts it.
     * @return true when the picture is on screen. False frees it and the caller uses the black fade in.
     */
    private boolean beginShot(DreamShot.Shot s) {
        if (s == null) return false;
        try {
            if (root == null || destroyed || shotView != null) { s.release(); return false; }
            long now = SystemClock.uptimeMillis();
            if (!shotRun.begin(now, s.durMs, prefs.getBoolean("reduce", false), wallPending, hasWindowFocus())) { s.release(); return false; }
            shotBegan = now;
            ShotView v = new ShotView(this, s, shotRun);
            shotView = v;
            root.putPx(v, 0, 0, root.getWidth() > 0 ? root.getWidth() : Ui.W, root.getHeight() > 0 ? root.getHeight() : Ui.H);
            v.setTranslationZ(Ui.px(500));   // above the wheel tiles and the focus frame, like the preview (2.21)
            logShot("COVERS VISOR " + TransitionStyle.NAMES[s.style] + " " + s.durMs + " MS");
            h.removeCallbacks(shotTick);
            h.postDelayed(shotTick, 40);
            return true;
        } catch (Throwable t) {
            finishShot();
            s.release();
            return false;
        }
    }

    /** The picture is gone at once and freed. */
    private void finishShot() {
        if (shotView == null && !shotRun.active()) return;
        shotRun.finish();
        h.removeCallbacks(shotTick);
        endShot();
    }

    private void endShot() {
        h.removeCallbacks(shotTick);
        ShotView v = shotView;
        shotView = null;
        shotRun.finish();
        if (v == null) return;
        try { if (root != null) root.removeView(v); } catch (Throwable ignored) {}
        v.release();
    }

    /** The wallpaper decode ended (loaded or failed): the picture need not wait for it any more. */
    private void wallSettled() {
        wallPending = false;
        shotRun.wallReady();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && shotRun.waiting()) { shotRun.focus(); h.removeCallbacks(shotTick); h.post(shotTick); }   // 2.33
        if (hasFocus && homeFade.waiting()) {
            homeFade.focus(SystemClock.uptimeMillis());
            h.removeCallbacks(homeFadeTick);
            h.post(homeFadeTick);
        }
    }

    // ------------------------------------------------------------------ 2.3 animations

    private String animSummary() {
        AnimOption t = anim.get("text"), sp = anim.get("speed");
        return (t == null ? "" : t.choice()) + "  //  " + (sp == null ? "" : sp.display()) + (AnimConfig.glass(anim) ? "  //  GLASS" : "");
    }

    /** One Setup row from one schema option: sliders for INT_RANGE, value rows for the rest. */
    private Panel.Row animRow(final Panel p, final AnimOption o) {
        final Panel.Row r;
        if (o.type == AnimOption.INT_RANGE) {
            r = new Panel.Row(o.unit.isEmpty() ? o.label : o.label + " (" + o.unit + ")").slider((int) o.min, (int) o.max, (int) Math.max(1, o.step), o.i()).id("anim." + o.key);
            r.change(() -> {
                o.parse(String.valueOf(r.val));
                anim.save(animStore, o);
            });
        } else {
            String[] v = new String[o.steps()];
            for (int k = 0; k < v.length; k++) v[k] = o.stepText(k);
            r = new Panel.Row(o.label).values(o.stepIndex(), v).id("anim." + o.key);
            r.change(() -> {
                o.setStep(r.sel);
                anim.save(animStore, o);
                // look changes show on this screen right away
                if ("style".equals(o.key) || "dir".equals(o.key)) p.style(AnimConfig.glass(anim), AnimConfig.rtl(anim));
            });
        }
        return r;
    }

    /** Setup > ANIMATIONS > OPTIONS FLYOUT: rows generated from the schema, a PREVIEW and per screen switches. */
    private void openAnimOptions(String row) {
        final Panel p = new Panel(this, "anim", "Options flyout");
        p.onBack = () -> openSetup(SetupMap.LOOK_ADV, "OPTIONS FLYOUT");
        p.add(new Panel.Row("PREVIEW").info("PLAYS IT ON A SAMPLE APP").sub().ok(this::openAnimPreview));
        p.add(new Panel.Row("HOW IT WORKS").two("EACH ANIMATION HAS ITS OWN OPTIONS. OPTIONS FLYOUT DRIVES EVERY MENU, THE PS MENU AND TOASTS. ANY KEY FINISHES AN ANIMATION AT ONCE."));
        for (AnimOption o : anim.options) if (!o.key.startsWith("screen.")) p.add(animRow(p, o));
        p.add(new Panel.Row("SCREENS").two("TURN ONE OFF TO SHOW IT WITHOUT ANIMATION. REDUCE EFFECTS STILL WINS."));
        for (AnimOption o : anim.options) if (o.key.startsWith("screen.")) p.add(animRow(p, o));
        p.add(new Panel.Row("RESET TO DEFAULTS").danger().confirm("PRESS OK AGAIN TO RESET THEM").ok(() -> {
            anim.resetAll(animStore);
            openAnimOptions("RESET TO DEFAULTS");
            toast("Animation options reset");
        }));
        p.add(new Panel.Row("SAVED AS").two("SHAREDPREFERENCES anim.flyout.KEY  (SAME KEYS A THEME FILE WILL USE)"));
        p.selectLabel(0, row == null ? "PREVIEW" : row);
        openPanel(p);
    }

    /** PREVIEW: the real flyout on the focused (or first) app, with sample rows. Any row or Back returns. */
    private void openAnimPreview() {
        AppStore.App a = focusedApp();
        if (a == null && !list.isEmpty()) a = list.get(0);
        final Panel p = new Panel(this, "preview", a == null ? "Sample app" : a.label);
        final Runnable back = () -> closePanelThen(() -> openAnimOptions("PREVIEW"));
        p.onBack = back;
        String[] sample = {"MOVE LEFT", "MOVE RIGHT", "PIN TO DOCK", "HIDE", "CHANGE ICON", "APP INFO"};
        for (String sname : sample) p.add(new Panel.Row(sname).ok(back));
        p.add(new Panel.Row("THIS IS A PREVIEW").two("OK OR BACK RETURNS TO THE OPTIONS. NOTHING HERE CHANGES THE APP."));
        // glide from where the app sits on the home screen, as the real menu would
        int z = zone;
        zone = Z_MAIN;
        openFlyout(p, a);
        zone = z;
    }

    // ------------------------------------------------------------------ 2.1 setup screens

    /** True only when a controller is attached and Android exposes an RGB light on it. */
    private boolean lightExposed() { return pad != null && pad.deviceId >= 0 && pad.hasLight(); }

    private String usageStatus() {
        if (!recentsSystem) return "NOT USED (SOURCE IS VISOR LAUNCHES). NO PERMISSION NEEDED.";
        usageGranted = SysUsage.granted(this);
        return usageGranted ? "GRANTED. USING ANDROID USAGE HISTORY." : "NOT GRANTED. RUN: " + SysUsage.GRANT + "  (UNTIL THEN VISOR LAUNCHES ARE USED)";
    }

    private void prepareIconFolder() {
        final File dir = iconsDir;
        if (dir == null || work == null) return;
        try {
            work.execute(() -> {
                try {
                    if (!dir.isDirectory() && !dir.mkdirs()) return;
                    File readme = new File(dir, "README.txt");
                    if (readme.exists()) return;
                    try (FileOutputStream o = new FileOutputStream(readme)) {
                        o.write(("Custom app icons for Visor.\n"
                                + "Name a PNG or WebP after the app's package, for example com.netflix.ninja.png.\n"
                                + "Wide images (16:9) fill the tile like a TV banner. Square ones sit on the icon plate.\n"
                                + "Then pick Setup > APPS > Reload icons. Files over 4 MB are ignored.\n"
                                + "Icon packs: drop a .zip of <package>.png or .webp files here, then choose it in Setup > APPS > Icon pack.\n"
                                + "A single file here always wins over the chosen pack.\n").getBytes(StandardCharsets.UTF_8));
                    }
                } catch (Throwable ignored) {}
            });
        } catch (Throwable ignored) {}
    }

    private String iconPackStatus() {
        String chosen;
        if (iconPack.isEmpty()) chosen = "NONE CHOSEN";
        else {
            File d = IconPacks.packDir(iconsDir, iconPack);
            chosen = d == null ? iconPack.toUpperCase(Locale.ROOT) + " IS MISSING, USING APP ICONS" : iconPack.toUpperCase(Locale.ROOT) + "  " + IconPacks.count(d) + " ICONS";
        }
        return chosen + "  //  SINGLE FILES IN THE ICONS FOLDER WIN  //  " + iconZipStatus;
    }

    void reloadIcons() {
        if (icons == null) return;
        icons.overrideOff = new HashSet<>(OrderList.splitSet(prefs.getString("iconOff", "")));
        icons.evictAll();
        if (root == null) return;
        for (TileView t : slots) t.setIcon(null);
        for (TileView t : gridTiles) t.setIcon(null);
        for (Chip c : dock) if (c.app != null) c.setIcon(null);
        rebindIcons();
    }

    /** Who answers the Home button: RoleManager on Android 10+, plus what HOME resolves to. */
    private String homeStatus() {
        boolean held = false, roleKnown = false;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager rm = getSystemService(RoleManager.class);
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) { roleKnown = true; held = rm.isRoleHeld(RoleManager.ROLE_HOME); }
            }
        } catch (Throwable ignored) {}
        String who = "UNKNOWN";
        try {
            ResolveInfo ri = getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY);
            String pkg = ri == null || ri.activityInfo == null ? null : ri.activityInfo.packageName;
            if (pkg == null) who = "NONE";
            else if (pkg.equals(getPackageName())) who = "VISOR";
            else if (pkg.equals("android")) who = "NOT SET (ANDROID ASKS)";
            else {
                CharSequence l = ri.loadLabel(getPackageManager());
                who = "OTHER APP: " + (l == null ? pkg : l.toString()).toUpperCase(Locale.ROOT);
            }
        } catch (Throwable ignored) {}
        if (roleKnown && held && !"VISOR".equals(who)) return "VISOR HAS THE ROLE, HOME OPENS " + who;
        return who;
    }

    private void openHomeCommands() {
        final Panel p = new Panel(this, "homecmds", "Default home: adb commands");
        p.onBack = () -> openAdbLab(0, "HOME ADB COMMANDS");
        p.add(new Panel.Row("NOW").two("DEFAULT HOME: " + homeStatus()));
        p.add(new Panel.Row("1. MAKE VISOR THE HOME ROLE").two("adb shell cmd role add-role-holder --user 0 android.app.role.HOME " + getPackageName()));
        p.add(new Panel.Row("2. SET THE HOME ACTIVITY").two("adb shell cmd package set-home-activity " + getPackageName() + "/.HomeActivity"));
        p.add(new Panel.Row("3. ONLY AFTER A DAY WITHOUT TROUBLE AND A REBOOT TEST").two("adb shell pm disable-user --user 0 " + STOCK_HOME));
        p.add(new Panel.Row("UNDO STEP 3").two("adb shell pm enable " + STOCK_HOME));
        p.add(new Panel.Row("WHY HOME STILL OPENS GOOGLE TV").two("WHILE GOOGLE TV'S LAUNCHER IS ENABLED IT WINS THE HOME BUTTON. NOT A VISOR BUG."));
        openPanel(p);
    }

    private void openInstallPack() {
        final Panel p = new Panel(this, "install", "Install sound pack");
        p.onBack = () -> openSetup(SetupMap.SOUND_ADV, "INSTALL PACK");
        final File dir = sounds.packsDir();
        if (dir == null) {
            p.add(new Panel.Row("STORAGE NOT AVAILABLE").info("TRY AGAIN LATER"));
            openPanel(p);
            return;
        }
        File[] zs = PackZip.zips(dir);
        for (final File z : zs) {
            String as = PackZip.installedAs(z, dir);
            p.add(new Panel.Row("ZIP  " + z.getName()).info(as != null ? "INSTALLED AS " + as.toUpperCase(Locale.ROOT) : "NEW, OK TO INSTALL").ok(() -> {
                final Context app = getApplicationContext();
                work.execute(() -> {
                    final PackZip.Result r = PackZip.extract(z, dir);
                    h.post(() -> {
                        if (destroyed) return;
                        zipStatus = r.ok ? "INSTALLED " + r.name.toUpperCase(Locale.ROOT) + " (" + r.files + " FILES)" : z.getName().toUpperCase(Locale.ROOT) + ": " + r.error;
                        if (r.ok) {
                            packName = r.name;
                            prefs.edit().putString("soundPack", packName).apply();
                            sounds.loadPack(packName, true);
                            toast("Installed " + r.name);
                            if (needsMatch(r.name) && panel == p && !p.closing) { openSoundMatch(r.name); return; }
                        } else {
                            fx(SoundMap.ERROR);
                            toast("Install failed: " + r.error);
                        }
                        if (app != null && panel == p && !p.closing) openInstallPack();
                    });
                });
            }));
        }
        p.add(new Panel.Row("BUILT-IN").info(packName.isEmpty() ? "ACTIVE" : "OK TO USE").ok(() -> usePack("")));
        for (final String pk : sounds.listPacks()) {
            final File folder = new File(dir, pk);
            if (needsMatch(pk)) {
                p.add(new Panel.Row("PACK  " + pk).info("OK TO MATCH SOUNDS").sub().ok(() -> openSoundMatch(pk)));
                continue;
            }
            p.add(new Panel.Row("PACK  " + pk).info(pk.equals(packName) ? "ACTIVE  " + sounds.status : "OK TO USE").ok(() -> usePack(pk)));
            if (SmartReview.saved(SmartPacks.json(folder))) p.add(new Panel.Row("MATCH  " + pk).info("OK TO CHANGE ITS SOUNDS").sub().ok(() -> openSoundMatch(pk)));
        }
        if (zs.length == 0) p.add(new Panel.Row("NO ZIPS YET").two("PUT A .ZIP IN Android/data/" + getPackageName() + "/files/soundpacks"));
        p.add(new Panel.Row("FROM A PHONE (TERMUX)").two("bash install-soundpack.sh TVIP:PORT mypack.zip"));
        p.add(new Panel.Row("LAST RESULT").two(zipStatus));
        openPanel(p);
    }

    private boolean needsMatch(String pack) {
        File d = sounds == null || pack == null || pack.isEmpty() ? null : sounds.packsDir();
        try { return d != null && SmartPacks.needs(new File(d, pack)); } catch (Throwable t) { return false; }
    }

    /** 2.42: the review of a smart import. Left and Right pick a file, OK plays it, SAVE writes pack.json. */
    private void openSoundMatch(final String pack) {
        final File dir = sounds == null || sounds.packsDir() == null ? null : new File(sounds.packsDir(), pack);
        if (dir == null || !dir.isDirectory()) { toast("Sound pack not found"); return; }
        SmartPacks.offered(dir);
        final SmartReview review = SmartPacks.review(dir);
        final Panel p = new Panel(this, "sndmatch", "Match sounds  " + pack);
        p.onBack = () -> {
            toast("Nothing saved");
            openInstallPack();
        };
        final ArrayList<Panel.Row> rows = new ArrayList<>();
        final ArrayList<Integer> events = new ArrayList<>();
        for (int t = 0; t < SmartReview.TABS.length; t++) {
            p.tab(SmartReview.TABS[t]);
            for (final int ev : SmartReview.TAB_EVENTS[t]) {
                final Panel.Row r = new Panel.Row(SmartReview.label(ev)).id("MATCH SOUND").values(review.selected(ev), review.choices(ev));
                r.change(() -> review.select(ev, r.sel));
                r.preview(() -> {
                    String f = review.file(ev);
                    sounds.preview(f == null ? null : new File(dir, f), ev);
                });
                p.add(r);
                rows.add(r);
                events.add(ev);
            }
            p.add(new Panel.Row("SAVE").info(t == 0 ? "OK TO KEEP THESE" : "OK TO KEEP ALL TABS").ok(() -> {
                if (!SmartPacks.save(dir, review)) {
                    fx(SoundMap.ERROR);
                    toast("Could not save the pack");
                    return;
                }
                usePack(pack);
                toast("Saved. " + review.found() + " sounds from " + pack);
                openInstallPack();
            }));
            p.add(new Panel.Row("PUT IT BACK").info("UNDO YOUR CHANGES").ok(() -> {
                review.reset();
                for (int i = 0; i < rows.size(); i++) rows.get(i).sel = review.selected(events.get(i));
                p.invalidate();
            }));
        }
        p.select(0, 0);
        openPanel(p);
    }

    private void usePack(String name) {
        packName = name;
        prefs.edit().putString("soundPack", packName).apply();
        sounds.loadPack(packName, true);
        if (panel != null && "install".equals(panel.kind)) openInstallPack();
    }

    private void openControllerReport() {
        final Panel p = new Panel(this, "report", "Controller report");
        p.onBack = () -> {
            if (report != null) { report.close(); report = null; }
            applyLight();
            openSetup(SetupMap.TESTS, "CONTROLLER REPORT");
        };
        if (Build.VERSION.SDK_INT < 31) {
            p.add(new Panel.Row("NEEDS ANDROID 12").info("THIS BOX IS OLDER"));
            openPanel(p);
            return;
        }
        if (padId >= 0 && pad != null && pad.deviceId < 0) {
            try { pad.attach(InputDevice.getDevice(padId)); } catch (Throwable ignored) {}
        }
        if (report != null) report.close();
        final PadReport r = PadReport.build(padId, psSeen, appVersion());
        report = r;
        final Panel.Row saved = new Panel.Row("SAVED TO").two("WRITING...");
        p.add(saved);
        boolean rgb = r.rgb != null;
        final Panel.Row result = new Panel.Row("LAST TEST").two(rgb ? "PICK A TEST COLOR" : "LIGHT BAR: NOT EXPOSED BY THIS BOX (COMING SOON)");
        String[] names = {"TEST RED", "TEST GREEN", "TEST BLUE", "TEST OFF"};
        int[] colors = {0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0};
        for (int i = 0; i < 4; i++) {
            final int col = colors[i];
            p.add(new Panel.Row(names[i]).disabled(!rgb).ok(() -> {
                if (pad != null) pad.releaseLight();
                result.info = r.testLight(col);
                p.invalidate();
            }));
        }
        p.add(result);
        for (PadReport.Line l : r.lines) p.add(new Panel.Row(l.title).two(l.body));
        p.add(new Panel.Row("WRITE REPORT AGAIN").ok(this::openControllerReport));
        openPanel(p);
        final String text = r.text();
        final Context app = getApplicationContext();
        try {
            work.execute(() -> {
                final String where = PadReport.write(app, text);
                h.post(() -> { saved.info = where + "  (adb pull it)"; p.invalidate(); });
            });
        } catch (Throwable ignored) {}
    }

    private void openChangeIcon(final AppStore.App a, final Runnable back) {
        final String pkg = a.cn.getPackageName();
        final Panel p = new Panel(this, "icon", "Change icon: " + a.label);
        p.onBack = back;
        File f = IconPacks.pick(iconsDir, iconPack, pkg);
        String where = "Android/data/" + getPackageName() + "/files/icons/";
        p.add(new Panel.Row("PACKAGE").two(pkg + "  (NAME YOUR FILE " + pkg + ".png)"));
        if (f != null && iconsDir != null && !iconsDir.equals(f.getParentFile())) where = where + f.getParentFile().getName() + "/";
        if (f == null) {
            p.add(new Panel.Row("MATCHING FILE").two("NONE FOUND. LOOKED FOR " + pkg + ".png AND .webp" + (iconPack.isEmpty() ? "" : " IN THE ICONS FOLDER AND PACK " + iconPack.toUpperCase(Locale.ROOT))));
            p.add(new Panel.Row("HOW TO ADD ONE").two("adb push myicon.png /sdcard/" + where + pkg + ".png"));
        } else {
            String dims = "";
            try {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeFile(f.getPath(), o);
                dims = "  " + o.outWidth + "x" + o.outHeight + (IconPick.wide(o.outWidth, o.outHeight) ? "  WIDE, SHOWN AS BANNER" : "  SHOWN ON THE ICON PLATE");
            } catch (Throwable ignored) {}
            p.add(new Panel.Row("MATCHING FILE").two(where + f.getName() + dims));
            final HashSet<String> off = new HashSet<>(OrderList.splitSet(prefs.getString("iconOff", "")));
            final Panel.Row use = p.add(new Panel.Row("USE CUSTOM ICON").values(off.contains(pkg) ? 0 : 1, "OFF", "ON"));
            use.change(() -> {
                if (use.sel == 1) off.remove(pkg); else off.add(pkg);
                prefs.edit().putString("iconOff", OrderList.join(off)).apply();
                reloadIcons();
            });
        }
        IconCache.Icon cur = icons.get(a.key);
        p.add(new Panel.Row("NOW SHOWING").info(cur == null ? "NOT LOADED" : cur.source));
        p.add(new Panel.Row("RELOAD ICONS").ok(() -> { reloadIcons(); openChangeIcon(a, back); }));
        openFlyout(p, a);
    }

    private String appVersion() {
        try { return "VISOR " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Throwable t) { return "VISOR"; }
    }

    private void openCustomColors() {
        final Panel p = new Panel(this, "custom", "Custom colors");
        p.onBack = () -> openSetup(SetupMap.LOOK, "CUSTOM COLORS");
        if (themeIdx != Ui.CUSTOM) {
            themeIdx = Ui.CUSTOM;
            prefs.edit().putInt("theme", themeIdx).apply();
            applyTheme();
        }
        final String[] labels = {"PRIMARY HUE", "PRIMARY SATURATION", "PRIMARY BRIGHTNESS",
                "SECONDARY HUE", "SECONDARY SATURATION", "SECONDARY BRIGHTNESS"};
        final Panel.Row[] rows = new Panel.Row[6];
        for (int i = 0; i < 6; i++) {
            boolean hue = i % 3 == 0;
            rows[i] = p.add(new Panel.Row(labels[i]).slider(hue ? 0 : (i % 3 == 2 ? 30 : 0), hue ? 350 : 100, hue ? 10 : 5, custom[i]));
        }
        final Runnable sync = () -> {
            for (int i = 0; i < 6; i++) custom[i] = rows[i].val;
            int a = Ui.hsv(custom[0], custom[1] / 100f, custom[2] / 100f), b = Ui.hsv(custom[3], custom[4] / 100f, custom[5] / 100f);
            rows[0].swatchColor = a;
            rows[3].swatchColor = b;
            saveCustom();
            prefs.edit().remove(PREF_CTHM).apply();   // the two colour mixer takes over again
            rebuildCustomTheme();
            applyTheme();
        };
        for (int i = 0; i < 6; i++) rows[i].change(sync);
        rows[0].swatchColor = Ui.THEMES[Ui.CUSTOM].a;
        rows[3].swatchColor = Ui.THEMES[Ui.CUSTOM].b;
        final Panel.Row pr = p.add(new Panel.Row("PRESET").values(0, PRESET_NAMES));
        pr.change(() -> {
            int[] v = PRESETS[pr.sel];
            if (v == null) return;
            for (int i = 0; i < 6; i++) rows[i].val = Math.max(rows[i].min, Math.min(rows[i].max, v[i]));
            sync.run();
            p.invalidate();
        });
        p.add(new Panel.Row("DONE").ok(() -> openSetup(SetupMap.LOOK, "THEME")));
        openPanel(p);
    }

    // ------------------------------------------------------------------ 2.17 theme editor

    private File themesDir() {
        try {
            File ext = getExternalFilesDir(null);
            return ext == null ? null : new File(ext, "themes");
        } catch (Throwable t) {
            return null;
        }
    }

    /** The CUSTOM theme as data: the editor's saved one, or the colours the CUSTOM theme has now (migration). */
    private ThemeSpec currentCustomSpec() {
        ThemeSpec spec = ThemeSpec.parse(prefs.getString(PREF_CTHM, ""));
        if (spec != null) return spec;
        Ui.Theme c = Ui.THEMES[Ui.CUSTOM];
        return ThemeSpec.full("CUSTOM", c.a, c.b, c.bg0, c.bg1, c.panel, c.text, c.dim);
    }

    private static int specColor(ThemeSpec s, int which) {
        switch (which) {
            case 0: return s.a;
            case 1: return s.b;
            case 2: return s.bg0;
            case 3: return s.panel;
            default: return s.text;
        }
    }

    private static ThemeSpec withColor(ThemeSpec s, int which, int col) {
        int a = s.a, b = s.b, bg = s.bg0, pn = s.panel, tx = s.text;
        switch (which) {
            case 0: a = col; break;
            case 1: b = col; break;
            case 2: bg = col; break;
            case 3: pn = col; break;
            default: tx = col; break;
        }
        return ThemeSpec.of(s.name, a, b, bg, pn, tx);
    }

    private void saveSpec(ThemeSpec spec) {
        prefs.edit().putString(PREF_CTHM, spec.toJson()).putInt("theme", Ui.CUSTOM).apply();
        themeIdx = Ui.CUSTOM;
        Ui.THEMES[Ui.CUSTOM] = themeOf(spec);
        applyTheme();
    }

    /** Setup, LOOK, THEME EDITOR: five colours with hue, saturation and brightness, a readability check, and theme files. */
    private void openThemeEditor(String row) {
        final Panel p = new Panel(this, "themeed", "Theme editor");
        p.onBack = () -> openSetup(SetupMap.LOOK_ADV, "THEME EDITOR");
        final ThemeSpec[] cur = {currentCustomSpec()};
        if (themeIdx != Ui.CUSTOM) saveSpec(cur[0]);
        final Panel.Row which = p.add(new Panel.Row("COLOR").values(0, "ACCENT", "SECOND ACCENT", "BACKGROUND", "PANEL", "TEXT").swatch());
        final float[] hs = new float[3];
        android.graphics.Color.colorToHSV(specColor(cur[0], 0), hs);
        final Panel.Row hue = p.add(new Panel.Row("HUE").slider(0, 350, 10, Math.round(hs[0] / 10f) * 10 % 360));
        final Panel.Row sat = p.add(new Panel.Row("SATURATION").slider(0, 100, 5, Math.round(hs[1] * 100)));
        final Panel.Row val = p.add(new Panel.Row("BRIGHTNESS").slider(0, 100, 5, Math.round(hs[2] * 100)));
        final Panel.Row hex = p.add(new Panel.Row("HEX").info(ThemeSpec.hex(specColor(cur[0], 0))));
        final Panel.Row read = p.add(new Panel.Row("READABILITY").two("READABLE"));
        final Runnable refresh = () -> {
            int c = specColor(cur[0], which.sel);
            hex.info = ThemeSpec.hex(c);
            hex.swatchColor = c;
            which.swatchColor = c;
            String w = cur[0].warning();
            read.info = w == null ? "READABLE: THE TEXT, ACCENT AND PANELS HAVE ENOUGH CONTRAST." : "WARNING: " + w + ". YOU CAN KEEP IT, BUT IT MAY BE HARD TO READ.";
            p.invalidate();
        };
        which.change(() -> {
            float[] h2 = new float[3];
            android.graphics.Color.colorToHSV(specColor(cur[0], which.sel), h2);
            hue.val = Math.round(h2[0] / 10f) * 10 % 360;
            sat.val = Math.round(h2[1] * 100);
            val.val = Math.round(h2[2] * 100);
            refresh.run();
        });
        Runnable edit = () -> {
            int col = Ui.hsv(hue.val, sat.val / 100f, val.val / 100f);
            cur[0] = withColor(cur[0], which.sel, col);
            saveSpec(cur[0]);
            refresh.run();
        };
        hue.change(edit);
        sat.change(edit);
        val.change(edit);
        refresh.run();
        final File dir = themesDir();
        final java.util.List<ThemeSpec> saved = ThemeStore.list(dir);
        String[] names = saved.isEmpty() ? new String[]{"NONE FOUND"} : new String[saved.size()];
        for (int i = 0; i < saved.size(); i++) names[i] = saved.get(i).name;
        final Panel.Row pick = p.add(new Panel.Row("SAVED THEMES").values(0, names));
        p.add(new Panel.Row("LOAD THEME").ok(() -> {
            if (saved.isEmpty()) { toast("No theme files yet. Use SAVE THEME FILE, or install one."); return; }
            ThemeSpec t = saved.get(Math.min(pick.sel, saved.size() - 1));
            saveSpec(t);
            toast("Theme " + t.name + " loaded");
            openThemeEditor("LOAD THEME");
        }));
        final String free = ThemeStore.freeName(dir);
        final Panel.Row nm = p.add(new Panel.Row("THEME NAME").values(0, free, "MY THEME", "NEON", "MIDNIGHT", "SUNSET", "FOREST", "MONO"));
        p.add(new Panel.Row("SAVE THEME FILE").ok(() -> {
            ThemeSpec out = cur[0].copy();
            out.name = ThemeSpec.safeName(nm.values[nm.sel]);
            String err = ThemeStore.export(dir, out);
            toast(err == null ? "Saved " + out.name + ".json in the themes folder" : err);
            openThemeEditor("SAVE THEME FILE");
        }));
        p.add(new Panel.Row("RELOAD THEMES").ok(() -> {
            toast(ThemeStore.list(dir).size() + " theme files found");
            openThemeEditor("RELOAD THEMES");
        }));
        p.add(new Panel.Row("THEMES FOLDER").two("Android/data/" + getPackageName() + "/files/themes  (NAME.JSON, SEE docs/themes.md)"));
        p.add(new Panel.Row("RESET THEME EDITOR").danger().confirm("PRESS OK AGAIN TO GO BACK TO THE TWO COLOR MIXER").ok(() -> {
            prefs.edit().remove(PREF_CTHM).apply();
            rebuildCustomTheme();
            applyTheme();
            toast("The CUSTOM theme is back to CUSTOM COLORS");
            openThemeEditor("RESET THEME EDITOR");
        }));
        p.selectLabel(0, row);
        openPanel(p);
    }

    private void openLightColor() {
        final Panel p = new Panel(this, "light", "Light bar color");
        p.onBack = () -> openSetup(SetupMap.SOUND, "LIGHT COLOR");
        if (lightMode != 2) {
            lightMode = 2;
            prefs.edit().putInt("lightMode", 2).apply();
        }
        final String[] labels = {"HUE", "SATURATION", "BRIGHTNESS"};
        final Panel.Row[] rows = new Panel.Row[3];
        for (int i = 0; i < 3; i++) rows[i] = p.add(new Panel.Row(labels[i]).slider(0, i == 0 ? 350 : 100, i == 0 ? 10 : 5, lightHsv[i]));
        final Runnable sync = () -> {
            for (int i = 0; i < 3; i++) lightHsv[i] = rows[i].val;
            rows[0].swatchColor = Ui.hsv(lightHsv[0], lightHsv[1] / 100f, lightHsv[2] / 100f);
            prefs.edit().putInt("lH", lightHsv[0]).putInt("lS", lightHsv[1]).putInt("lV", lightHsv[2]).apply();
            applyLight();
        };
        for (Panel.Row r : rows) r.change(sync);
        rows[0].swatchColor = Ui.hsv(lightHsv[0], lightHsv[1] / 100f, lightHsv[2] / 100f);
        final Panel.Row pr = p.add(new Panel.Row("PRESET").values(0, PRESET_NAMES));
        pr.change(() -> {
            int[] v = PRESETS[pr.sel];
            if (v == null) return;
            rows[0].val = v[0]; rows[1].val = v[1]; rows[2].val = v[2];
            sync.run();
            p.invalidate();
        });
        p.add(new Panel.Row("USE THEME CUSTOM PRIMARY").ok(() -> {
            rows[0].val = custom[0]; rows[1].val = custom[1]; rows[2].val = custom[2];
            sync.run();
            p.invalidate();
        }));
        p.add(new Panel.Row("LIGHT STATUS").info(padStatus(true)));
        applyLight();
        openPanel(p);
    }

    private void openTests(int tab) {
        final Panel p = new Panel(this, "test", "Test sounds and haptics");
        p.onBack = () -> openSetup(SetupMap.TESTS, tab == 0 ? "TEST SOUNDS" : "TEST HAPTICS");
        p.tab("SOUNDS");
        for (int i = 0; i < SoundMap.EVENTS.length; i++) {
            final int ev = i;
            p.add(new Panel.Row(SoundMap.EVENTS[i]).info(sounds.fileFor(i)).ok(() -> {
                boolean m = sounds.mute;
                sounds.mute = false;
                sounds.play(ev);
                sounds.mute = m;
            }));
        }
        p.tab("HAPTICS");
        final Panel.Row st = new Panel.Row("STATUS").info(padStatus(false));
        p.add(st);
        for (int i = 0; i < HapticPatterns.NAMES.length; i++) {
            final int pat = i;
            p.add(new Panel.Row(HapticPatterns.NAMES[i]).ok(() -> testHaptic(pat, st, p)));
        }
        p.add(new Panel.Row("wheel_hum (1.5 s demo)").ok(() -> {
            if (testHaptic(-1, st, p)) humDemo(0);
        }));
        p.select(tab, -1);
        openPanel(p);
    }

    /** Plays one pattern on demand, even in remote mode, if a controller is known. */
    private boolean testHaptic(int pat, Panel.Row st, Panel p) {
        st.info = padStatus(false);
        p.invalidate();
        if (pad == null || !pad.hasVibrators()) return false;
        if (rumble <= 0) { st.info = "RUMBLE STRENGTH IS OFF"; p.invalidate(); return false; }
        if (pat >= 0) pad.play(pat, feel, rumble, 0);
        return true;
    }

    private void humDemo(final int step) {
        if (step > 22 || destroyed || pad == null) return;
        long now = SystemClock.uptimeMillis();
        if (step < 18) {
            hum.onTick(now);
            pad.play(step % 5 == 0 ? HapticPatterns.DETENT_HEAVY : HapticPatterns.TICK, feel, rumble, hum.current() * rumble / 100);
        }
        engine.kick();
        h.postDelayed(() -> humDemo(step + 1), 75);
    }

    private String appStatus(AppStore.App a) {
        boolean onWheel = store.find(a.key) != null, hidden = store.hidden.contains(a.key), pinned = store.pinned.contains(a.key);
        String s = !onWheel ? "NOT ON WHEEL" : (hidden ? "HIDDEN" : "ON WHEEL");
        return pinned ? s + " + DOCK" : s;
    }

    private void openAddApp() {
        final Panel p = new Panel(this, "addapp", "Add app");
        p.onBack = () -> openSettings(T_APPS, "ADD APP");
        if (scanCache != null) fillAddApp(p, scanCache);
        else p.add(new Panel.Row("SCANNING INSTALLED APPS").info("PLEASE WAIT"));
        openPanel(p);
        final Context app = getApplicationContext();
        try {
            work.execute(() -> {
                ArrayList<AppStore.App> l = null;
                try { l = AppStore.scanAll(app); } catch (Throwable ignored) {}
                final ArrayList<AppStore.App> res = l;
                h.post(() -> {
                    if (destroyed || res == null) return;
                    scanCache = res;
                    if (panel == p && !p.closing) {
                        fillAddApp(p, res);
                        focusChanged(true);
                    }
                });
            });
        } catch (Throwable ignored) {}
    }

    private void fillAddApp(Panel p, ArrayList<AppStore.App> apps) {
        ArrayList<Panel.Row> rows = new ArrayList<>();
        for (final AppStore.App a : apps) rows.add(new Panel.Row(a.label).info(appStatus(a)).sub().ok(() -> openAppActions(a)));
        if (rows.isEmpty()) rows.add(new Panel.Row("NO LAUNCHABLE APPS FOUND"));
        p.setRows(0, rows);
        engine.kick();   // 2.4.1: the new rows type in, so the frame loop must be awake
    }

    private void openAppActions(final AppStore.App a) {
        final Panel p = new Panel(this, "appact", a.label);
        p.onBack = this::openAddApp;
        final String pkg = a.cn.getPackageName();
        AppStore.App known = store.find(a.key);
        if (known == null) {
            p.add(new Panel.Row("ADD TO WHEEL").ok(() -> {
                store.addExtra(a);
                rebuildLists(focusedKey());
                toast(a.label + " added");
                openAppActions(a);
            }));
        } else {
            p.add(new Panel.Row("ON THE WHEEL").info(store.hidden.contains(a.key) ? "HIDDEN" : "VISIBLE"));
            if (store.hidden.contains(a.key)) {
                p.add(new Panel.Row("UNHIDE").ok(() -> {
                    store.setHidden(a.key, false);
                    rebuildLists(focusedKey());
                    openAppActions(a);
                }));
            }
        }
        boolean pinned = store.pinned.contains(a.key);
        p.add(new Panel.Row(pinned ? "REMOVE FROM DOCK" : "PIN TO DOCK").ok(() -> {
            if (store.pinned.contains(a.key)) {
                store.setPinned(a.key, false);
            } else {
                if (store.find(a.key) == null) store.addExtra(a);
                if (!store.setPinned(a.key, true)) { fx(SoundMap.ERROR); toast("Dock is full (" + AppStore.MAX_DOCK_APPS + " apps)"); return; }
            }
            rebuildLists(focusedKey());
            openAppActions(a);
        }));
        if (store.extras.contains(pkg)) {
            p.add(new Panel.Row("REMOVE FROM WHEEL").ok(() -> {
                store.removeExtra(pkg);
                store.setPinned(a.key, false);
                refresh(true);
                openAppActions(a);
            }));
        }
        p.add(new Panel.Row("OPEN NOW").ok(() -> launch(a, null)));
        openPanel(p);
    }

    private String focusedKey() {
        AppStore.App f = mainIdx < list.size() ? list.get(mainIdx) : null;
        return f == null ? null : f.key;
    }

    private void openTileMenu(final AppStore.App a) {
        final Panel p = new Panel(this, "tile", a.label);
        p.add(new Panel.Row("MOVE LEFT").ok(() -> moveApp(a, -1)));
        p.add(new Panel.Row("MOVE RIGHT").ok(() -> moveApp(a, 1)));
        final Panel.Row pin = new Panel.Row(store.pinned.contains(a.key) ? "REMOVE FROM DOCK" : "PIN TO DOCK");
        pin.ok(() -> {
            boolean now = !store.pinned.contains(a.key);
            if (!store.setPinned(a.key, now)) { fx(SoundMap.ERROR); toast("Dock is full (" + AppStore.MAX_DOCK_APPS + " apps)"); return; }
            pin.label = now ? "REMOVE FROM DOCK" : "PIN TO DOCK";
            p.invalidate();
            rebuildLists(a.key);
        });
        p.add(pin);
        final Panel.Row hide = new Panel.Row(store.hidden.contains(a.key) ? "UNHIDE" : "HIDE");
        hide.ok(() -> {
            boolean now = !store.hidden.contains(a.key);
            store.setHidden(a.key, now);
            if (now && !showHidden) {
                closePanel();
                rebuildLists(null);
                toast("Hidden. Turn on Show hidden apps in setup to bring it back.");
            } else {
                hide.label = now ? "UNHIDE" : "HIDE";
                p.invalidate();
                rebuildLists(a.key);
            }
        });
        p.add(hide);
        final String pkg = a.cn.getPackageName();
        addPsRow(p, pkg);
        if (store.extras.contains(pkg)) {
            p.add(new Panel.Row("REMOVE FROM WHEEL").ok(() -> {
                store.removeExtra(pkg);
                closePanel();
                refresh(true);
            }));
        }
        p.add(new Panel.Row("CHANGE ICON").sub().ok(() -> openChangeIcon(a, () -> openTileMenu(a))));
        p.add(new Panel.Row("APP INFO").ok(() -> startFirst(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", pkg, null)))));
        if (!a.system) {
            p.add(new Panel.Row("UNINSTALL").danger().ok(() -> {
                closePanel();
                startFirst(new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null)),
                        new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)));
            }));
        }
        openFlyout(p, a);
    }

    private void openDockMenu(final AppStore.App a) {
        final Panel p = new Panel(this, "dock", a.label);
        Chip cur = dockIdx < dock.size() ? dock.get(dockIdx) : null;
        if (cur != null && cur.compact && cur.id.startsWith("recent:")) {
            p.add(new Panel.Row("PIN TO DOCK").ok(() -> {
                if (!store.setPinned(a.key, true)) { fx(SoundMap.ERROR); toast("Dock is full (" + AppStore.MAX_DOCK_APPS + " apps)"); return; }
                closePanel();
                rebuildLists(focusedKey());
            }));
            p.add(new Panel.Row("REMOVE FROM RECENTS").ok(() -> {
                recents.remove(a.key);
                prefs.edit().putString("recents", recents.save()).apply();
                closePanel();
                refreshDock();
            }));
            addPsRow(p, a.cn.getPackageName());
            p.add(new Panel.Row("CHANGE ICON").sub().ok(() -> openChangeIcon(a, () -> openDockMenu(a))));
            p.add(new Panel.Row("APP INFO").ok(() -> startFirst(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", a.cn.getPackageName(), null)))));
            openFlyout(p, a);
            return;
        }
        p.add(new Panel.Row("MOVE LEFT").ok(() -> moveDock(a, -1)));
        p.add(new Panel.Row("MOVE RIGHT").ok(() -> moveDock(a, 1)));
        p.add(new Panel.Row("REMOVE FROM DOCK").ok(() -> {
            store.setPinned(a.key, false);
            closePanel();
            dockIdx = Math.max(0, dockIdx - 1);
            rebuildLists(focusedKey());
        }));
        addPsRow(p, a.cn.getPackageName());
        p.add(new Panel.Row("CHANGE ICON").sub().ok(() -> openChangeIcon(a, () -> openDockMenu(a))));
        p.add(new Panel.Row("APP INFO").ok(() -> startFirst(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", a.cn.getPackageName(), null)))));
        openFlyout(p, a);
    }

    // ------------------------------------------------------------------ 2.4 PS overlay

    private PsRules psRules() {
        return PsRules.load(prefs.getString(PsRules.KEY_PASS, ""), prefs.getString(PsRules.KEY_DECK, ""), prefs.getBoolean(PsRules.KEY_GAMES, true));
    }

    private void savePsRules(PsRules r) {
        prefs.edit().putString(PsRules.KEY_PASS, r.passText()).putString(PsRules.KEY_DECK, r.deckText()).apply();
    }

    /** App options: who gets the PS button while this app is in front. */
    private void addPsRow(Panel p, final String pkg) {
        final boolean game = PsService.isGame(getPackageManager(), pkg);
        final Panel.Row ps = p.add(new Panel.Row("PS BUTTON").values(psRules().keeps(pkg, game) ? 1 : 0, "VISOR", "THE APP"));
        ps.change(() -> {
            PsRules r = psRules();
            r.set(pkg, game, ps.sel == 1);
            savePsRules(r);
            toast(ps.sel == 1 ? "This app keeps the PS button" : "The PS button opens Visor's menu over this app");
        });
    }

    private String a11yList() {
        try { return Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES); } catch (Throwable t) { return null; }
    }

    private boolean a11yOn() {
        try { return Settings.Secure.getInt(getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1; } catch (Throwable t) { return false; }
    }

    private int psStatus() { return PsSetup.status(PsSetup.listed(a11yList()), a11yOn(), PsService.live != null); }

    /** Setup, PAD: status, evidence, switches and the two sub screens. */
    private void openPsCommands() {
        final Panel p = new Panel(this, "pscmds", "PS overlay: adb commands");
        p.onBack = () -> openSetup(SetupMap.CONTROLS_ADV, "SHOW ENABLE COMMANDS");
        String list = a11yList();
        int st = psStatus();
        p.add(new Panel.Row("NOW").two("PS OVERLAY: " + PsSetup.statusLine(st, PsSetup.listed(list), a11yOn())));
        int others = PsSetup.parse(PsSetup.withoutDeck(list)).size();
        p.add(new Panel.Row("OTHER ACCESSIBILITY SERVICES ON").info(list == null ? "UNKNOWN" : String.valueOf(others)));
        p.add(new Panel.Row("EASIEST: FROM TERMUX ON YOUR PHONE").two("bash enable-ps-overlay.sh TVIP:PORT on"));
        p.add(new Panel.Row("IF IT SWITCHES ITSELF OFF AGAIN").two("adb shell appops set com.nokoding.deck ACCESS_RESTRICTED_SETTINGS allow   (THE SCRIPT ABOVE DOES THIS TOO)"));
        if (others == 0) {
            p.add(new Panel.Row("OR 1. ADD VISOR'S SERVICE").two("adb shell settings put secure enabled_accessibility_services " + PsSetup.SHORT));
            p.add(new Panel.Row("2. TURN ACCESSIBILITY ON").two("adb shell settings put secure accessibility_enabled 1"));
            p.add(new Panel.Row("TURN IT OFF").two("bash enable-ps-overlay.sh TVIP:PORT off"));
            p.add(new Panel.Row("OR BY HAND (VISOR WAS THE ONLY ONE)").two("adb shell settings delete secure enabled_accessibility_services"));
        } else {
            p.add(new Panel.Row("BY HAND: OTHER SERVICES ARE ON, KEEP THEM").two("adb shell settings get secure enabled_accessibility_services"));
            p.add(new Panel.Row("THEN PUT THAT LIST BACK WITH THIS ADDED AT THE END").two(":" + PsSetup.SHORT));
            p.add(new Panel.Row("AND").two("adb shell settings put secure accessibility_enabled 1"));
            p.add(new Panel.Row("TURN IT OFF (KEEPS THE OTHERS)").two("bash enable-ps-overlay.sh TVIP:PORT off"));
        }
        p.add(new Panel.Row("WHY ADB").two("ANDROID 13 AND NEWER BLOCK SIDELOADED ACCESSIBILITY SERVICES IN SETTINGS. ADB IS ALLOWED."));
        p.add(new Panel.Row("STUCK IN AN APP").two("HOLD PS FOR 4 SECONDS: VISOR LETS GO UNTIL YOU LEAVE THAT APP. OR SET OVERLAY CAPTURE OFF."));
        p.add(new Panel.Row("IF THE PS BUTTON NEVER ARRIVES").two("THE BOX EATS IT BEFORE ANY APP. THEN THE OVERLAY CANNOT WORK HERE. TURN IT OFF."));
        p.add(new Panel.Row("AFTER A GOOGLE TV UPDATE").two("IF THE MENU STOPS OPENING, RUN THE ENABLE COMMAND AGAIN."));
        openPanel(p);
    }

    // ------------------------------------------------------------------ 2.27 GRANT MYSELF and ADB LAB

    private java.util.ArrayList<String> grantLines = new java.util.ArrayList<>();
    private String grantSummary = "NOT RUN YET";

    private String selfGrantStatus() {
        return SelfGrant.status(SelfGrantRunner.holds(this), SelfGrantRunner.listenerListed(this), NoteHub.get(this).listenerUp,
                SelfGrantRunner.serviceListed(this), PsService.live != null);
    }

    private String listenerWord() {
        if (!SelfGrantRunner.listenerInBuild(this)) return "NOT IN THIS BUILD";
        if (NoteHub.get(this).listenerUp) return "RUNNING";
        return SelfGrantRunner.listenerListed(this) ? "LISTED, NOT RUNNING" : "NOT LISTED";
    }

    private String serviceWord() {
        if (PsService.live != null) return "RUNNING";
        return SelfGrantRunner.serviceListed(this) ? "LISTED, NOT RUNNING" : "NOT LISTED";
    }

    /** Setup, SYSTEM, GRANT MYSELF: Deck writes its own notification listener and overlay service into the secure settings. */
    private void openGrantMyself(String row) {
        final Panel p = new Panel(this, "adblab", "Grant myself");
        p.onBack = () -> openAdbLab(0, "GRANT MYSELF");
        p.add(new Panel.Row("SECURE SETTINGS PERMISSION").info(SelfGrantRunner.holds(this) ? "HELD" : "NOT HELD, ONE ADB GRANT NEEDED"));
        p.add(new Panel.Row("NOTIFICATION LISTENER").info(listenerWord()));
        p.add(new Panel.Row("ACCESSIBILITY SERVICE").info(serviceWord()));
        p.add(new Panel.Row("GRANT NOW").ok(() -> {
            SelfGrant.Report r = SelfGrantRunner.grant(this, true, true);
            grantLines = new java.util.ArrayList<>(r.lines);
            grantSummary = r.summary;
            toast(r.summary);
            openGrantMyself("GRANT NOW");
            // a written setting is not a running service: look again a moment later and say what Android did
            h.postDelayed(() -> {
                if (r.needsPermission || r.refused) return;
                if (SelfGrantRunner.listenerInBuild(this)) grantLines.add(SelfGrant.live("NOTIFICATION ACCESS", SelfGrantRunner.listenerListed(this), NoteHub.get(this).listenerUp));
                grantLines.add(SelfGrant.live("OVERLAY SERVICE", SelfGrantRunner.serviceListed(this), PsService.live != null));
                if (panel != null && !panel.closing && "adblab".equals(panel.kind) && "Grant myself".equals(panel.title)) openGrantMyself("GRANT NOW");
            }, 2500);
        }));
        p.add(new Panel.Row("TAKE BACK").danger().confirm("PRESS OK AGAIN TO TAKE VISOR'S TWO ENTRIES OUT").ok(() -> {
            SelfGrant.Report r = SelfGrantRunner.revoke(this);
            grantLines = new java.util.ArrayList<>(r.lines);
            grantSummary = r.summary;
            toast(r.summary);
            openGrantMyself("TAKE BACK");
        }));
        p.add(new Panel.Row("LAST RESULT").two(grantSummary));
        int n = 1;
        for (String line : grantLines) { String name = "RESULT " + (n++); p.add(new Panel.Row(name).two(line)); }
        p.add(new Panel.Row("STILL NEEDS ADB").two(String.join(", ", SelfGrant.stillNeedsAdb())));
        p.add(new Panel.Row("ABOUT GRANT MYSELF").two("VISOR WRITES ITS OWN ENTRIES INTO THE TWO SECURE SETTING LISTS AND KEEPS EVERY OTHER APP'S ENTRY. IT HAS NOT BEEN TRIED ON A TV: ANDROID MAY STILL REFUSE TO START A SIDELOADED SERVICE, AND THEN THE RESULT SAYS SO."));
        p.selectLabel(0, row == null ? "GRANT NOW" : row);
        openPanel(p);
    }

    // ------------------------------------------------------------------ 2.30 SETUP MYSELF

    private int shellPick;   // 2.30: the preset chosen in the ADB LAB shell box

    /** Setup, SYSTEM, ADB LAB, SETUP MYSELF: after a connect, runs the user's setup list on this TV, each line with its result. */
    private void openSetupMyself(String row) {
        AdbLabRunner.ensureBridge(this);
        final Panel p = new Panel(this, "adbclient", "Setup myself");
        p.onBack = () -> { AdbSetupRunner.onChange = null; openAdbLab(0, "SETUP STEPS"); };
        final AdbBridge bridge = AdbBridges.get();
        p.add(new Panel.Row("ADB CONNECTION").info(AdbSetupRunner.connection(bridge)));
        p.add(new Panel.Row("RUN SETUP").ok(() -> {
            String why = AdbSetupRunner.start(this);
            if (why != null) toast(why);
            openSetupMyself("RUN SETUP");
        }));
        p.add(new Panel.Row("SETUP RESULT").two(bridge.available() ? AdbSetupRunner.run.summary() : AdbResult.NEEDS_CLIENT));
        int n = 0;
        for (String line : AdbSetupRunner.run.lines()) { String name = "SETUP STEP " + (++n); p.add(new Panel.Row(name).two(line)); }
        p.add(new Panel.Row("TAKE BACK").danger().confirm("PRESS OK AGAIN TO DELETE VISOR'S ADB KEY AND THE SAVED CONNECTION").ok(() -> {
            toast(AdbSetupRunner.takeBack(this));
            openSetupMyself("TAKE BACK");
        }));
        p.add(new Panel.Row("ABOUT SETUP MYSELF").two("RUNS ELEVEN LINES ON THIS TV THROUGH VISOR'S OWN ADB CLIENT, EACH READ FIRST, SET ONLY IF NEEDED, THEN READ AGAIN. NOTHING OUTSIDE THE LIST RUNS. IT HAS NOT BEEN TRIED ON A TV."));
        p.selectLabel(0, row == null ? "RUN SETUP" : row);
        AdbSetupRunner.onChange = () -> {
            if (destroyed || panel != p || p.closing) return;
            String keep = null;
            try { keep = p.rows().get(p.focus).label; } catch (Throwable ignored) {}
            openSetupMyself(keep);
        };
        openPanel(p);
    }

    private void adbRefresh(final Panel p, final int tab, final String row, long ms) {
        h.postDelayed(() -> { if (panel == p && !p.closing) openAdbLab(tab, p.focus < 0 ? null : row); }, ms);   // 2.37: the strip keeps the focus
    }

    // ------------------------------------------------------------------ 2.47 ADB LAB, the short screen

    private boolean labConnecting;
    private String labLast = "NOTHING YET";
    private int labLastFrom;   // 0: labLast, 1: the pairing flow, 2: the setup run

    private String labStatus(AdbBridge b) {
        boolean connected = b.connected();
        return AdbLabPlan.status(b.available(), connected, connected ? b.where() : "", AdbPairRunner.flow.phase(), AdbPairRunner.tail.active(),
                labConnecting || AdbLabRunner.connectState == AdbPairTail.RUNNING, AdbAutoConnect.paired(this));
    }

    private String labResult() {
        if (labLastFrom == 1) return AdbPairRunner.summary();
        if (labLastFrom == 2) {
            String g = AdbSetupRunner.grantNote;
            return AdbSetupRunner.run.summary() + (g.isEmpty() ? "" : ". " + g);
        }
        return labLast;
    }

    private void labSay(String text) {
        labLast = text;
        labLastFrom = 0;
    }

    private boolean onAdbHome() { return panel != null && !panel.closing && "adblab".equals(panel.kind) && "ADB lab".equals(panel.title); }

    private void labRedraw() {
        if (destroyed || !onAdbHome()) return;
        String keep = null;
        try { keep = panel.rows().get(panel.focus).label; } catch (Throwable ignored) {}
        openAdbHome(keep);
    }

    /** CONNECT: reconnects when Deck has paired before, else starts pairing. A reconnect that fails goes on to pairing. */
    private void labConnect() {
        final AdbBridge b = AdbBridges.get();
        boolean busy = labConnecting || AdbPairRunner.flow.active() || AdbPairRunner.tail.active() || AdbLabRunner.connectState == AdbPairTail.RUNNING;
        int what = AdbLabPlan.connect(b.available(), b.connected(), busy, b.hasKey(), AdbAutoConnect.paired(this),
                AdbDialogParse.validPort(AdbLabRunner.connectPortNow()));
        if (what == AdbLabPlan.NO_CLIENT) labSay(AdbResult.NEEDS_CLIENT);
        else if (what == AdbLabPlan.ALREADY) toast("Already connected");
        else if (what == AdbLabPlan.BUSY) toast("Already working on it");
        else if (what == AdbLabPlan.PAIR) labPair();
        else {
            labConnecting = true;
            labSay(AdbLabPlan.CONNECTING);
            final Context app = getApplicationContext();
            final boolean port = what == AdbLabPlan.USE_PORT;
            if (port) AdbLabRunner.runConnect();
            Thread t = new Thread(() -> {
                // a port read off the screen is connecting already: wait for its answer
                for (int i = 0; port && i < 60 && AdbLabRunner.connectState == AdbPairTail.RUNNING; i++) android.os.SystemClock.sleep(500);
                final boolean ok = port ? AdbBridges.get().connected() : AdbAutoConnect.retry(app);
                h.post(() -> {
                    labConnecting = false;
                    if (destroyed) return;
                    labSay(ok ? "CONNECTED" : "COULD NOT CONNECT");
                    if (!ok && resumed && onAdbHome()) labPair();
                    labRedraw();
                });
            }, "deck-adb-connect");
            t.setDaemon(true);
            t.start();
        }
    }

    private void labPair() {
        AdbPairRunner.start(this);
        labLastFrom = 1;
    }

    /** SETUP MYSELF and GRANT MYSELF in one press. */
    private void labSetup() {
        final AdbBridge b = AdbBridges.get();
        int what = AdbLabPlan.setup(b.available(), b.connected(), SelfGrantRunner.holds(this), AdbSetupRunner.run.running());
        if (what == AdbLabPlan.RUNNING) toast("Setup is already running");
        else if (what == AdbLabPlan.NEED_CONNECT) { labSay("PRESS CONNECT FIRST"); toast("Press CONNECT first"); }
        else if (what == AdbLabPlan.GRANT_ONLY) {
            SelfGrant.Report r = SelfGrantRunner.grant(this, true, true);
            grantLines = new java.util.ArrayList<>(r.lines);
            grantSummary = r.summary;
            labSay(r.summary + ". CONNECT FOR THE OTHER SETUP LINES");
            toast(r.summary);
        } else {
            String why = AdbSetupRunner.start(this, true);
            if (why != null) labSay(why);
            else labLastFrom = 2;
        }
    }

    /** 2.53: ADB LAB, ALLOWED PHONES: the phones that may run commands. OK twice forgets one. */
    private void openAllowedPhones() {
        final PhoneAdbDoor door = PhoneAdbDoors.get();
        if (door == null) return;
        final Panel p = new Panel(this, "adbphones", "Allowed phones");
        p.onBack = () -> openAdbHome("ALLOWED PHONES");
        java.util.ArrayList<String[]> phones = door.phones(this);
        p.add(new Panel.Row("ALLOWED PHONES").two(phones.isEmpty() ? "NO PHONE YET. TAP CONNECT IN VISOR LINK, ADB TERMINAL."
                : "OK ON A PHONE TWICE FORGETS IT."));
        for (String[] ph : phones) {
            final String print = ph[0];
            p.add(new Panel.Row(ph[1].toUpperCase(Locale.ROOT)).info("CODE " + ph[2]).danger().confirm("PRESS OK AGAIN TO FORGET THIS PHONE")
                    .ok(() -> door.forget(this, print, said -> { toast(said); if (panel == p && !p.closing) openAllowedPhones(); })));
        }
        openPanel(p);
    }

    /** Setup, SYSTEM, ADB LAB: one status line, the two buttons, and everything else behind ADVANCED. */
    private void openAdbHome(String row) {
        AdbLabRunner.ensureBridge(this);
        final Panel p = new Panel(this, "adblab", "ADB lab");
        p.onBack = () -> { AdbSetupRunner.onChange = null; AdbPairRunner.onChange = null; openSettings(T_SYSTEM, "ADB LAB"); };
        p.add(new Panel.Row("STATUS").two(labStatus(AdbBridges.get())));
        p.add(new Panel.Row("CONNECT").ok(() -> { labConnect(); labRedraw(); h.postDelayed(this::labRedraw, 900); }));
        p.add(new Panel.Row("SETUP MYSELF").ok(() -> { labSetup(); labRedraw(); }));
        if (canResolve(new Intent(Settings.ACTION_HOME_SETTINGS)))
            p.add(new Panel.Row("DEFAULT HOME APP").ok(() -> startFirst(new Intent(Settings.ACTION_HOME_SETTINGS))));
        if (PhoneAdbDoors.get() != null && AdbBridges.get().available())   // 2.53
            p.add(new Panel.Row("ALLOWED PHONES").sub().ok(this::openAllowedPhones));
        p.add(new Panel.Row("LAST RESULT").two(labResult()));
        p.add(new Panel.Row("ADVANCED").sub().ok(() -> openAdbLab(0, null)));
        p.selectLabel(0, row == null ? "CONNECT" : row);
        AdbPairRunner.onChange = () -> h.postDelayed(this::labRedraw, 100);
        AdbSetupRunner.onChange = this::labRedraw;
        openPanel(p);
    }

    /** ADB LAB, ADVANCED: the pairing tests, the log, the guide and the shell box. */
    private void openAdbLab(int tab, String row) {
        final Panel p = new Panel(this, "adblab", "ADB lab advanced");
        p.onBack = () -> openAdbHome("ADVANCED");
        AdbLabRunner.ensureBridge(this);   // 2.30: plugs the real adb client in when this build has one
        final AdbBridge bridge = AdbBridges.get();

        p.tab("TEST");
        // 2.28 START PAIRING: the whole chain behind one button, with each step reported below it
        p.add(new Panel.Row("START PAIRING").info(AdbPairRunner.summary()).ok(() -> {
            AdbPairRunner.start(this);
            adbRefresh(p, 0, "START PAIRING", 300);
        }));
        java.util.List<String> pairLines = AdbPairRunner.lines();
        if (AdbPairRunner.flow.phase() == AdbPairFlow.IDLE) {
            p.add(new Panel.Row("PAIRING STEPS").two("PRESS START PAIRING. IT TURNS THE OVERLAY SERVICE ON, TURNS AUTO READ ON, OPENS WIRELESS DEBUGGING AND TELLS YOU THE ONE THING TO PRESS BY HAND." + (bridge.available() ? " THEN IT PAIRS AND CONNECTS BY ITSELF." : "")));
        } else {
            int pn = 0;
            for (String line : pairLines) { String name = "PAIRING STEP " + (++pn); p.add(new Panel.Row(name).two(line)); }
        }
        p.add(new Panel.Row("GRANT MYSELF").info(selfGrantStatus()).sub().ok(() -> openGrantMyself(null)));
        p.add(new Panel.Row("SETUP STEPS").info(AdbSetupRunner.summary(AdbBridges.get())).sub().ok(() -> openSetupMyself(null)));
        if (stockHomeEnabled()) p.add(new Panel.Row("OPEN GOOGLE TV HOME").ok(() -> startFirst(stockHomeIntent())));
        p.add(new Panel.Row("HOME ADB COMMANDS").sub().ok(this::openHomeCommands));
        p.add(new Panel.Row("ADB CLIENT").info(bridge.available() ? bridge.name() + (bridge.connected() ? ", CONNECTED TO " + bridge.where() : ", NOT CONNECTED") : "NEEDS ADB CLIENT"));
        p.add(new Panel.Row("OPEN WIRELESS DEBUGGING").ok(() -> {
            String opened = AdbLabRunner.openWirelessDebugging(this);
            toast(opened == null ? "Nothing opened. Settings → System → Developer options → Wireless debugging." : "Opened: " + opened);
        }));
        final Panel.Row auto = p.add(new Panel.Row("AUTO READ").values(AdbLabRunner.autoRead && AdbLabRunner.watching() ? 1 : 0, "OFF", "ON"));
        auto.change(() -> {
            if (auto.sel == 1) {
                if (!AdbLabRunner.arm(this, true, AdbLabRunner.keypadMode)) toast("The overlay service is not running. Press SETUP MYSELF in ADB lab.");
                else toast("Watching Settings for 3 minutes. Open the pairing dialog now.");
            } else {
                AdbLabRunner.autoRead = false;
                if (!AdbLabRunner.keypadMode) AdbLabRunner.disarm("TURNED OFF");
            }
            adbRefresh(p, 0, "AUTO READ", 300);
        });
        p.add(new Panel.Row("AUTO READ STATE").two(AdbLabRunner.stateText()));
        AdbDialogParse.Merge m = AdbLabRunner.seen;
        p.add(new Panel.Row("PORT AND CODE READ").info(m.pairPort > 0 || !m.code.isEmpty() ? "PORT " + (m.pairPort > 0 ? m.pairPort : "NOT READ") + ", CODE " + (m.code.isEmpty() ? "NOT READ" : m.code) : "NOTHING READ YET"));
        p.add(new Panel.Row("CONNECT PORT READ").info(m.connectPort > 0 ? String.valueOf(m.connectPort) : "NOT READ"));
        final Panel.Row pad = p.add(new Panel.Row("OVERLAY KEYPAD").values(AdbLabRunner.keypadMode && AdbLabRunner.watching() ? 1 : 0, "OFF", "ON"));
        pad.change(() -> {
            if (pad.sel == 1) {
                if (!AdbLabRunner.arm(this, AdbLabRunner.autoRead, true)) toast("The overlay service is not running. Press SETUP MYSELF in ADB lab.");
                else toast("Keypad ready for 3 minutes. It shows when the pairing dialog is read, or press Menu to show it.");
            } else {
                AdbLabRunner.keypadMode = false;
                AdbLabRunner.hideKeypad("TURNED OFF");
                if (!AdbLabRunner.autoRead) AdbLabRunner.disarm("TURNED OFF");
            }
            adbRefresh(p, 0, "OVERLAY KEYPAD", 300);
        });
        p.add(new Panel.Row("TRY KEYPAD HERE").ok(() -> {
            if (PsService.live == null) { toast("The overlay service is not running. Press SETUP MYSELF in ADB lab."); return; }
            AdbLabRunner.showKeypad("TRY KEYPAD HERE", null, null);
            toast("Keypad is up. Back closes it.");
        }));
        p.add(new Panel.Row("KEYPAD CORNER").info(AdbLabRunner.cornerName() + ". MENU OR CH KEYS MOVE IT"));
        p.add(new Panel.Row("KEYPAD RESULT").info(AdbLabRunner.keypadResult));
        p.add(new Panel.Row("OVERLAY OVER SETTINGS").two(AdbLabRunner.overlayCheck));
        p.add(new Panel.Row("PAIR WITH WHAT WAS READ").ok(() -> {
            if (!m.canPair()) { toast("No port and code read yet"); return; }
            AdbLabRunner.runPair(m.host, m.pairPort, m.code);
            adbRefresh(p, 0, "PAIR RESULT", 900);
        }));
        p.add(new Panel.Row("PAIR RESULT").two(AdbLabRunner.pairResult));
        p.add(new Panel.Row("CONNECT RESULT").two(AdbLabRunner.connectResult));
        p.add(new Panel.Row("SHELL TEST").ok(() -> { AdbLabRunner.runShell("id"); adbRefresh(p, 3, "SHELL RESULT", 900); }));
        p.add(new Panel.Row("ABOUT THE LAB").two("START PAIRING AT THE TOP RUNS THE STEPS IN ORDER. EVERY STEP THAT NEEDS AN ADB CLIENT SAYS NEEDS ADB CLIENT UNTIL ONE IS PLUGGED IN. NOTHING IS FAKED. THE LOG KEEPS THE LAST 80 LINES IN MEMORY ONLY. IT SHOWS WHAT THE SERVICE SAW AND COULD NOT READ."));

        p.tab("LOG");
        p.add(new Panel.Row("REFRESH LOG").ok(() -> openAdbLab(1, "REFRESH LOG")));
        p.add(new Panel.Row("CLEAR LOG").ok(() -> { AdbLabRunner.log.clear(); openAdbLab(1, "CLEAR LOG"); }));
        java.util.ArrayList<String> lines = AdbLabRunner.log.newestFirst();
        if (lines.isEmpty()) p.add(new Panel.Row("LOG IS EMPTY").two("TURN AUTO READ OR THE KEYPAD ON, OR PRESS OPEN WIRELESS DEBUGGING. EVERY STEP IS WRITTEN HERE."));
        int li = 1;
        for (String line : lines) { String name = "LOG " + (li++); p.add(new Panel.Row(name).two(line)); }

        p.tab("GUIDE");
        String ip = NoteNet.address(this);
        p.add(new Panel.Row("TV ADDRESS").info(ip.isEmpty() ? "NOT KNOWN" : ip));
        int si = 0;
        for (String step : AdbGuide.steps(ip, AdbLabRunner.seen.pairPort, AdbLabRunner.seen.connectPort)) { String name = "GUIDE " + (++si); p.add(new Panel.Row(name).two(step)); }
        p.add(new Panel.Row("ABOUT THE PORTS").two(AdbGuide.PORT_NOTE));

        // 2.30 SHELL: one command box with a few preset reads, and the result under it. The commands pass AdbShellGuard.
        p.tab("SHELL");
        p.add(new Panel.Row("ADB STATE").info(AdbSetupRunner.connection(bridge)));
        final Panel.Row cmdRow = p.add(new Panel.Row("SHELL COMMAND").values(shellPick, AdbShellPresets.NAMES));
        cmdRow.change(() -> { shellPick = cmdRow.sel; adbRefresh(p, 3, "SHELL COMMAND", 50); });
        p.add(new Panel.Row("COMMAND LINE").two(AdbShellPresets.command(shellPick)));
        p.add(new Panel.Row("RUN SHELL COMMAND").ok(() -> { AdbLabRunner.runShell(AdbShellPresets.command(shellPick)); adbRefresh(p, 3, "SHELL RESULT", 900); }));
        p.add(new Panel.Row("SHELL RESULT").two(AdbLabRunner.shellResult));
        p.add(new Panel.Row("DISCONNECT").ok(() -> { toast(AdbBridges.disconnect().line()); adbRefresh(p, 3, "ADB STATE", 100); }));
        p.add(new Panel.Row("FORGET ADB KEY").danger().confirm("PRESS OK AGAIN TO DELETE VISOR'S ADB KEY").ok(() -> { toast(AdbSetupRunner.takeBack(this)); openAdbLab(3, "ADB STATE"); }));

        p.selectLabel(tab, row);
        // 2.28: while START PAIRING runs, redraw the TEST tab when a step changes, keeping the focused row
        AdbPairRunner.onChange = () -> h.postDelayed(() -> {
            if (destroyed || panel != p || p.closing || p.tab != 0) return;
            String keep = null;
            try { keep = p.rows().get(p.focus).label; } catch (Throwable ignored) {}
            openAdbLab(0, keep);   // 2.37: no kept row means the strip
        }, 100);
        openPanel(p);
    }

    static final String[] PS_FILTERS = {"ALL", "GAMES", "CHANGED"};

    private static final class PsApp {
        final AppStore.App app;
        final boolean game;
        PsApp(AppStore.App app, boolean game) { this.app = app; this.game = game; }
    }

    private ArrayList<PsApp> psApps;

    /** Setup, PAD, PS BUTTON APPS: every launchable app with its switch, filter ALL, GAMES or CHANGED. */
    private void openPsApps(final int filter) {
        final Panel p = new Panel(this, "psapps", "PS button apps");
        p.onBack = () -> openSetup(SetupMap.APPS_ADV, "PS BUTTON APPS");
        if (psApps != null) fillPsApps(p, filter);
        else p.add(new Panel.Row("SCANNING INSTALLED APPS").info("PLEASE WAIT"));
        openPanel(p);
        if (psApps != null) return;
        final Context app = getApplicationContext();
        try {
            work.execute(() -> {
                ArrayList<PsApp> out = new ArrayList<>();
                try {
                    PackageManager pm = app.getPackageManager();
                    HashSet<String> seen = new HashSet<>();
                    for (AppStore.App a : AppStore.scanAll(app)) {
                        String pkg = a.cn.getPackageName();
                        if (pkg.equals(app.getPackageName()) || !seen.add(pkg)) continue;
                        out.add(new PsApp(a, PsService.isGame(pm, pkg)));
                    }
                } catch (Throwable ignored) {}
                h.post(() -> {
                    if (destroyed) return;
                    psApps = out;
                    if (panel == p && !p.closing) { fillPsApps(p, filter); focusChanged(true); }
                });
            });
        } catch (Throwable ignored) {}
    }

    private void fillPsApps(final Panel p, final int filter) {
        final PsRules r = psRules();
        ArrayList<Panel.Row> rows = new ArrayList<>();
        final Panel.Row f = new Panel.Row("SHOW").values(filter, PS_FILTERS);
        f.change(() -> fillPsApps(p, f.sel));
        rows.add(f);
        int n = 0;
        for (final PsApp pa : psApps) {
            final String pkg = pa.app.cn.getPackageName();
            if (filter == 1 && !pa.game) continue;
            if (filter == 2 && !r.changed(pkg, pa.game)) continue;
            final Panel.Row row = new Panel.Row(psLabel(pa, r)).values(r.keeps(pkg, pa.game) ? 1 : 0, "VISOR", "THE APP");
            row.change(() -> {
                PsRules now = psRules();
                now.set(pkg, pa.game, row.sel == 1);
                savePsRules(now);
                row.label = psLabel(pa, now);
                p.invalidate();
            });
            rows.add(row);
            n++;
        }
        if (n == 0) rows.add(new Panel.Row(filter == 2 ? "NOTHING CHANGED YET" : (filter == 1 ? "NO APP IS MARKED AS A GAME" : "NO LAUNCHABLE APPS FOUND")));
        rows.add(new Panel.Row("DEFAULT").two(prefs.getBoolean(PsRules.KEY_GAMES, true)
                ? "GAMES KEEP THE PS BUTTON, EVERYTHING ELSE OPENS VISOR'S MENU. VISOR ALWAYS TAKES IT ON ITS OWN SCREEN."
                : "EVERY APP OPENS VISOR'S MENU UNLESS YOU SET IT TO THE APP. VISOR ALWAYS TAKES IT ON ITS OWN SCREEN."));
        p.setRows(0, rows);
        engine.kick();   // 2.4.1: same here
    }

    private static String psLabel(PsApp pa, PsRules r) {
        String s = pa.app.label.toUpperCase(Locale.ROOT);
        if (pa.game) s += "  // GAME";
        if (r.changed(pa.app.cn.getPackageName(), pa.game)) s += "  // CHANGED";
        return s;
    }


    // ------------------------------------------------------------------ 2.6 button remap

    private void remapInit() {
        remapGate = new RemapGate(getPackageName());
        comboGate = new ComboGate(getPackageName());
        reloadRemap();
        remapListener = (sp, key) -> { if (RemapPrefs.watches(key)) reloadRemap(); };
        prefs.registerOnSharedPreferenceChangeListener(remapListener);
    }

    private void reloadRemap() {
        RemapGate g = remapGate;
        if (g == null) return;
        g.table = RemapPrefs.liveTable(prefs);
        g.flags = RemapPrefs.flags(prefs);
        ComboGate cg = comboGate;
        if (cg != null) {
            cg.table = RemapPrefs.liveCombos(prefs);
            cg.flags = RemapPrefs.flags(prefs);
        }
    }

    /** reset_remap runs before anything can fail, so it works in safe mode and with a broken D-pad. */
    private boolean earlyCmd(Intent intent) {
        if (intent == null) return false;
        String v;
        try {
            v = intent.getStringExtra(DeckCmd.EXTRA);
        } catch (Throwable t) {
            return false;
        }
        int early = DeckCmd.parse(v);
        if (early == DeckCmd.RESTORE_DISPLAY) {
            // 2.8: puts the display back. Runs before anything can fail, so it works in safe mode too.
            try { intent.removeExtra(DeckCmd.EXTRA); } catch (Throwable ignored) {}
            String r;
            try { r = ProfileRunner.get(this).restoreNow(); } catch (Throwable t) { r = "RUN: " + DisplayState.DOC_RESTORE; }
            toast(r);
            return true;
        }
        if (early != DeckCmd.RESET_REMAP) return false;
        try { intent.removeExtra(DeckCmd.EXTRA); } catch (Throwable ignored) {}
        int n;
        try {
            n = RemapPrefs.resetAll(prefs);
        } catch (Throwable t) {
            return true;
        }
        reloadRemap();
        toast(n == 0 ? "No button remaps were set. The advanced switches are off." : "All button remaps reset (" + n + ")");
        return true;
    }

    /** The decision for one key while Deck is in front. @return 0 pass, 1 taken, 2 swapped (remapSwapped is the key to use). */
    private int remapDeck(KeyEvent e) {
        RemapGate g = remapGate;
        if (g == null) return 0;
        int act = e.getAction();
        if (act != KeyEvent.ACTION_DOWN && act != KeyEvent.ACTION_UP) return 0;
        if (g.table.size() == 0 && !g.busy()) return 0;
        int code = e.getKeyCode();
        long key;
        if (code == 0) {
            InputDevice d = e.getDevice();
            key = RemapKey.pack(0, e.getScanCode(), d == null ? 0 : d.getVendorId(), d == null ? 0 : d.getProductId());
        } else {
            key = RemapKey.pack(code, 0, 0, 0);
        }
        if (!RemapKey.valid(key)) return 0;
        RemapTable.Rule yr = g.table.get(key);
        if (RemoteUi.enabled && RemoteCcKey.ruleYields(RemoteUi.menuKey, RemoteUi.learned, key, yr)) {
            InputWatch.trace(e, "WINDOW", "REMAP RULE (SHORT: OPEN VISOR PS MENU) GIVES WAY TO REMOTE MENU KEY");
            return 0;
        }
        long now = SystemClock.uptimeMillis();
        int r = g.onKey(key, act == KeyEvent.ACTION_DOWN, e.getRepeatCount(), now, getPackageName());
        armRemapTimer(now);
        switch (r) {
            case RemapGate.SWALLOW:
                return 1;
            case RemapGate.ACT: {
                final int a = g.act;
                final String arg = g.arg;
                h.post(() -> runRemapAction(a, arg));
                return 1;
            }
            case RemapGate.SWAP:
                remapSwapped = new KeyEvent(e.getDownTime(), e.getEventTime(), act, g.swapCode, e.getRepeatCount(), e.getMetaState(),
                        e.getDeviceId(), e.getScanCode(), e.getFlags(), e.getSource());
                return 2;
            default:
                return 0;
        }
    }

    /** 2.9: a combo completed by this key (the second of the pair). @return true if the key is taken. */
    private boolean comboDeck(KeyEvent e) {
        ComboGate g = comboGate;
        if (g == null || g.table.size() == 0) return false;
        int act = e.getAction();
        if (act != KeyEvent.ACTION_DOWN && act != KeyEvent.ACTION_UP) return false;
        long key = ComboLearnView.keyOf(e);
        if (!RemapKey.valid(key)) return false;
        int r = g.onKey(key, act == KeyEvent.ACTION_DOWN, e.getRepeatCount(), SystemClock.uptimeMillis(), getPackageName());
        if (r == ComboGate.ACT) {
            final int a = g.act;
            final String arg = g.arg;
            h.post(() -> runRemapAction(a, arg));
            return true;
        }
        return r == ComboGate.SWALLOW;
    }

    private void armRemapTimer(long now) {
        RemapGate g = remapGate;
        h.removeCallbacks(remapTick);
        long d = g == null ? -1 : g.nextDelay(now);
        if (d >= 0) h.postDelayed(remapTick, d + 5);
    }

    /** Long presses and the Back escape wait on this timer. */
    private final Runnable remapTick = new Runnable() {
        @Override public void run() {
            RemapGate g = remapGate;
            if (g == null || destroyed) return;
            try {
                long now = SystemClock.uptimeMillis();
                int r;
                while ((r = g.poll(now, getPackageName())) != RemapGate.NONE) {
                    if (r == RemapGate.ESCAPE) remapEscape(); else runRemapAction(g.act, g.arg);
                }
                armRemapTimer(now);
            } catch (Throwable t) {
                g.reset();
            }
        }
    };

    /** Back held for 6 seconds: the navigation remaps are gone. */
    private void remapEscape() {
        boolean had = RemapPrefs.escape(prefs);
        reloadRemap();
        if (had) { fx(SoundMap.TOGGLE); toast("Navigation remaps cleared"); }
    }

    private boolean hasInputs() { return store != null && !store.inputs.isEmpty(); }

    /** Runs a remap action while Deck is in front. */
    private void runRemapAction(int a, String arg) {
        if (destroyed || root == null) return;
        boolean ok = true;
        try {
            switch (a) {
                case RemapAction.HOME: case RemapAction.DECK_HOME:
                    goTopLevel();
                    break;
                case RemapAction.BACK:
                    back();
                    break;
                case RemapAction.DECK_PS:
                    if (test != null) removeTest();
                    toggleQuick(0);
                    break;
                case RemapAction.DECK_SETUP:
                    if (test != null) removeTest();
                    if (quick != null) closeQuick(false);
                    openSettings(T_CONTROLS, null);
                    break;
                case RemapAction.APP:
                    ok = RemapRunner.launch(this, arg);
                    break;
                case RemapAction.RECENTS: case RemapAction.QUICK: case RemapAction.POWER_MENU: case RemapAction.SCREENSHOT: {
                    PsService s = PsService.live;
                    if (s == null) { fx(SoundMap.ERROR); toast("Needs the overlay service. See Setup → CONTROLS → ADVANCED."); return; }
                    ok = s.runGlobal(a);
                    break;
                }
                case RemapAction.PREV_APP: {
                    String k = RemapAction.previousApp(Recents.pick(recents.list, Recents.MAX_KEEP, null, null), null, getPackageName());
                    if (k == null) { toast("No previous app yet. Visor remembers the apps you open with it."); return; }
                    ok = RemapRunner.launchComponent(this, k);
                    break;
                }
                case RemapAction.TOGGLE_PROFILE:
                    toast("Press it while the game is in front. Visor's profile switch works from the overlay service.");
                    break;
                case RemapAction.EXIT_GAME: {
                    String r = PerfRunner.exitGame(this, prefs, null);
                    toast(r == null ? "No game to exit. Press it while the game is in front, with the overlay service on." : "Closing the game");
                    break;
                }
                case RemapAction.PERF_TOGGLE:
                    PerfRunner.toggle(prefs);
                    toast(PerfRunner.mode(prefs) == PerfMode.OFF ? "Performance mode off" : "Performance mode on");
                    break;
                case RemapAction.BRIGHT_UP: DimHub.get(this).step(1); break;
                case RemapAction.BRIGHT_DOWN: DimHub.get(this).step(-1); break;
                case RemapAction.NIGHT_TOGGLE: DimHub.get(this).toggleNight(true); break;
                case RemapAction.PLAY_PAUSE: case RemapAction.NEXT: case RemapAction.PREV: case RemapAction.STOP:
                    ok = RemapRunner.media(this, a);
                    break;
                case RemapAction.VOL_UP: case RemapAction.VOL_DOWN: case RemapAction.MUTE:
                    ok = RemapRunner.volume(this, a);
                    break;
                case RemapAction.ANDROID_SETTINGS:
                    startFirst(new Intent(Settings.ACTION_SETTINGS));
                    break;
                case RemapAction.INPUT_PICKER:
                    openInputs();
                    break;
                default:
                    break;
            }
        } catch (Throwable t) {
            ok = false;
        }
        if (!ok) { fx(SoundMap.ERROR); toast("Could not run " + RemapAction.name(a)); }
    }

    // ---- Setup, REMAP tab

    private static boolean firstFive(long k) {
        for (int c : RemapKey.STANDARD_FIRST) if (RemapKey.pack(c, 0, 0, 0) == k) return true;
        return false;
    }

    private static String remapRowLabel(long key, RemapTable.Rule r) {
        if (RemapKey.known(key)) return RemapKey.name(key);
        return r != null && !r.label.isEmpty() ? r.label : RemapKey.name(key);
    }

    private void addRemapRow(Panel p, final long key, RemapTable t) {
        RemapTable.Rule r = t.get(key);
        p.add(new Panel.Row(remapRowLabel(key, r)).info(r == null ? "DEFAULT" : r.summary(this::appLabel)).sub().id(RemapKey.helpId(key))
                .ok(() -> openRemapKey(key)));
    }

    private RemapTable.Rule remapRule(long key) {
        RemapTable.Rule r = RemapPrefs.table(prefs).get(key);
        RemapTable.Rule c = r == null ? new RemapTable.Rule() : r.copy();
        if (c.label.isEmpty()) c.label = RemapKey.name(key);
        return c;
    }

    private void saveRemap(long key, RemapTable.Rule r) {
        SharedPreferences.Editor ed = prefs.edit();
        if (!r.active() && (firstFive(key) || RemapKey.cls(key) != RemapKey.STANDARD)) RemapTable.clear(RemapPrefs.sink(ed), key);
        else RemapTable.save(RemapPrefs.sink(ed), key, r);
        ed.apply();
        reloadRemap();
    }

    private String actionText(int a, String arg, boolean isLong, RemapTable.Rule r) {
        if (a == RemapAction.DEFAULT) {
            if (isLong) return RemapAction.SAME_NAME;
            return r.longA != RemapAction.DEFAULT ? "DO NOTHING (A LONG PRESS IS SET)" : "DEFAULT";
        }
        return a == RemapAction.APP ? "LAUNCH " + RemapTable.Rule.shown(a, arg, this::appLabel) : RemapAction.name(a);
    }

    /** An app's name for the remap lists, or null if it is not installed. */
    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private String whereText(long key) {
        int c = RemapKey.cls(key);
        boolean svc = PsService.live != null;
        String out = svc ? "VISOR AND OTHER APPS (SERVICE ON)" : "INSIDE VISOR ONLY (SERVICE OFF)";
        if (c == RemapKey.NAV) {
            out = prefs.getBoolean(RemapTable.KEY_NAV, false) ? "VISOR, AND OTHER APPS WHILE THE SYSTEM WIDE SWITCH IS ON" : "INSIDE VISOR ONLY (SYSTEM WIDE SWITCH IS OFF)";
        }
        return out + ". THE BOX MAY KEEP THE BUTTON. LEARN A BUTTON SHOWS IT.";
    }

    private void openRemapKey(final long key) {
        final RemapTable.Rule r = remapRule(key);
        final Panel p = new Panel(this, "remapkey", remapRowLabel(key, r));
        final boolean adv = RemapKey.cls(key) != RemapKey.STANDARD;
        p.onBack = () -> {
            if (adv) openRemapAdvanced(remapRowLabel(key, r)); else openSetup(SetupMap.CONTROLS_ADV, remapRowLabel(key, r));
        };
        p.add(new Panel.Row("SHORT PRESS").info(actionText(r.shortA, r.shortArg, false, r)).sub().ok(() -> openRemapActions(key, false)));
        p.add(new Panel.Row("LONG PRESS").info(actionText(r.longA, r.longArg, true, r)).sub().ok(() -> openRemapActions(key, true)));
        p.add(new Panel.Row("CLEAR THIS BUTTON").danger().confirm("PRESS OK AGAIN TO CLEAR IT").ok(() -> {
            RemapTable.Rule c = remapRule(key);
            c.shortA = RemapAction.DEFAULT; c.shortArg = ""; c.longA = RemapAction.DEFAULT; c.longArg = "";
            saveRemap(key, c);
            toast("Button back to default");
            openRemapKey(key);
        }));
        p.add(new Panel.Row("WHERE IT WORKS").two(whereText(key)));
        openPanel(p);
    }

    /** The action list for one press kind of one button. */
    private void openRemapActions(final long key, final boolean isLong) {
        final RemapTable.Rule r = remapRule(key);
        final Panel p = new Panel(this, "remapact", (isLong ? "Long press: " : "Short press: ") + remapRowLabel(key, r));
        p.onBack = () -> openRemapKey(key);
        int cur = isLong ? r.longA : r.shortA;
        String curLabel = null;
        for (final int a : RemapAction.picker(RemapKey.nav(key), hasInputs())) {
            if (isLong && RemapAction.deckKey(a)) continue;   // reading a button as another one is a short press thing
            boolean same = isLong && a == RemapAction.DEFAULT;
            String label = same ? RemapAction.SAME_NAME : RemapAction.name(a);
            Panel.Row row = new Panel.Row(label).id(same ? "remap.act.same" : RemapAction.helpId(a));
            if (a == cur) { row.info("NOW"); curLabel = label; }
            else if (RemapAction.needsService(a) && PsService.live == null) row.info("NEEDS SERVICE");
            row.ok(() -> {
                if (a == RemapAction.APP) openRemapApps(key, isLong); else applyRemapAction(key, isLong, a, "");
            });
            p.add(row);
        }
        p.selectLabel(0, curLabel);
        openPanel(p);
    }

    private void applyRemapAction(long key, boolean isLong, int a, String arg) {
        RemapTable.Rule r = remapRule(key);
        if (isLong) { r.longA = a; r.longArg = arg; } else { r.shortA = a; r.shortArg = arg; }
        r.fix(key);
        saveRemap(key, r);
        fx(SoundMap.SELECT);
        if (isLong && a != RemapAction.DEFAULT && r.shortA == RemapAction.DEFAULT) {
            toast("A short press now does nothing. Android cannot hand a held button back to the system.");
        } else if (!isLong && RemapAction.deckKey(a)) {
            toast("Works inside Visor only. In other apps this button stays as it is.");
        }
        openRemapKey(key);
    }

    /** Picks the app for LAUNCH APP. Lists every launchable app, sideloaded ones included. */
    private void openRemapApps(final long key, final boolean isLong) {
        final Panel p = new Panel(this, "remapapp", "Launch app");
        p.onBack = () -> openRemapActions(key, isLong);
        if (scanCache != null) fillRemapApps(p, scanCache, key, isLong);
        else p.add(new Panel.Row("SCANNING INSTALLED APPS").info("PLEASE WAIT"));
        openPanel(p);
        if (scanCache != null) return;
        final Context app = getApplicationContext();
        try {
            work.execute(() -> {
                ArrayList<AppStore.App> l = null;
                try { l = AppStore.scanAll(app); } catch (Throwable ignored) {}
                final ArrayList<AppStore.App> res = l;
                h.post(() -> {
                    if (destroyed || res == null) return;
                    scanCache = res;
                    if (panel == p && !p.closing) { fillRemapApps(p, res, key, isLong); focusChanged(true); }
                });
            });
        } catch (Throwable ignored) {}
    }

    private void fillRemapApps(Panel p, ArrayList<AppStore.App> apps, final long key, final boolean isLong) {
        ArrayList<Panel.Row> rows = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (final AppStore.App a : apps) {
            final String pkg = a.cn.getPackageName();
            if (!seen.add(pkg)) continue;
            rows.add(new Panel.Row(a.label).ok(() -> applyRemapAction(key, isLong, RemapAction.APP, pkg)));
        }
        if (rows.isEmpty()) rows.add(new Panel.Row("NO LAUNCHABLE APPS FOUND"));
        p.setRows(0, rows);
        engine.kick();
    }

    // ---- LEARN A BUTTON and the warnings

    private void showRemapLearn() {
        final boolean adv = prefs.getBoolean(RemapTable.KEY_ADV, false);
        showTest(new RemapLearnView(this, this, reduce, adv, (key, label) -> assignLearned(key, label)), "LEARN A BUTTON");
        testBack = () -> openSettings(T_CONTROLS, "LEARN A BUTTON");
    }

    /** ASSIGN AN ACTION on the learn screen: remember the button (with its name) and open its page. */
    private void assignLearned(final long key, String label) {
        RemapTable.Rule r = remapRule(key);
        if (!RemapKey.known(key)) r.label = label;
        if (RemapPrefs.table(prefs).get(key) == null && !firstFive(key) && RemapKey.cls(key) == RemapKey.STANDARD) {
            SharedPreferences.Editor ed = prefs.edit();
            RemapTable.save(RemapPrefs.sink(ed), key, r);
            ed.apply();
            reloadRemap();
        }
        testBack = () -> openRemapKey(key);
        if (test != null) test.exit(null);
    }

    private static final String[] ADV_WARNING = {
            "THIS SCREEN CHANGES THE BOX'S NORMAL BUTTONS: THE D-PAD, OK, BACK, MENU,",
            "THE ASSISTANT, THE MEDIA KEYS AND THE VOLUME KEYS.",
            "",
            "WHAT CAN GO WRONG",
            "TURN THE D-PAD, OK OR BACK INTO SOMETHING ELSE AND YOU CAN LOSE THE WAY TO MOVE AROUND.",
            "ANDROID CANNOT PRESS ANOTHER BUTTON FOR YOU. A REMAP CAN ONLY RUN AN ACTION, SO THE",
            "BUTTON STOPS DOING ITS OLD JOB. INSIDE VISOR YOU CAN SWAP BUTTONS, FOR EXAMPLE OK AND BACK.",
            "IN OTHER APPS THE D-PAD, OK AND BACK STAY NORMAL UNTIL YOU TURN ON A SECOND SWITCH.",
            "",
            "HOW TO GET OUT",
            "HOLD BACK FOR 6 SECONDS, ANYWHERE. THAT CLEARS THE D-PAD, OK AND BACK REMAPS.",
            "IN SETUP → CONTROLS → ADVANCED → RESET ALL REMAPS CLEARS EVERYTHING.",
            "FROM A PHONE: adb shell am start -n com.nokoding.deck/.HomeActivity --es deck_cmd reset_remap"};

    private static final String[] NAV_WARNING = {
            "THIS LETS THE D-PAD, OK AND BACK RUN ACTIONS IN EVERY APP, NOT JUST IN VISOR.",
            "",
            "A BUTTON THAT RUNS AN ACTION IS NO LONGER A D-PAD KEY. THE APP IN FRONT NEVER GETS IT.",
            "A WRONG REMAP CAN LEAVE YOU UNABLE TO MOVE OR GO BACK IN A STREAMING APP.",
            "",
            "THE ESCAPE: HOLD BACK FOR 6 SECONDS. IT WORKS EVEN WHEN BACK IS REMAPPED, AND IT TURNS",
            "THIS SWITCH OFF AND CLEARS THE D-PAD, OK AND BACK REMAPS.",
            "IF BACK DOES NOT WORK AT ALL, USE A PHONE:",
            "adb shell am start -n com.nokoding.deck/.HomeActivity --es deck_cmd reset_remap"};

    /** The full screen warning in front of ADVANCED REMAP (strong = the second one, for the system wide navigation switch). */
    private void showRemapWarning(final boolean strong) {
        final String back = strong ? "SYSTEM WIDE NAVIGATION REMAP" : "ADVANCED REMAP";
        RemapWarnView v = new RemapWarnView(this, this, reduce, strong ? "SYSTEM WIDE NAVIGATION REMAP: LAST WARNING" : "ADVANCED REMAP: READ THIS",
                strong ? NAV_WARNING : ADV_WARNING, strong ? 5000 : 3000, () -> {
            SharedPreferences.Editor ed = prefs.edit().putBoolean(RemapTable.KEY_ADV, true);
            if (strong) ed.putBoolean(RemapTable.KEY_NAV, true);
            ed.apply();
            reloadRemap();
            testBack = () -> openRemapAdvanced(strong ? back : null);
            if (test != null) test.exit(null);
        });
        showTest(v, back);
        testBack = () -> { if (strong) openRemapAdvanced(back); else openSetup(SetupMap.CONTROLS_ADV, "ADVANCED REMAP"); };
    }

    private static final String[] HOME_WARNING = {
            "THIS LETS THE HOME BUTTON RUN AN ACTION INSTEAD OF GOING HOME. IT IS EXPERIMENTAL.",
            "",
            "IT ONLY WORKS WHILE VISOR'S OVERLAY SERVICE IS ON, AND ONLY IF THIS BOX LETS THE SERVICE SEE HOME.",
            "NOBODY HAS TESTED THAT YET, SO CHECK WITH INPUT LAB FIRST. A WRONG REMAP CAN LEAVE YOU",
            "WITHOUT A WORKING HOME BUTTON.",
            "",
            "HOW TO GET OUT",
            "PRESS HOME FIVE TIMES QUICKLY. THE LAST PRESS GOES HOME AND THE HOME REMAP SWITCHES OFF.",
            "OR HOLD BACK FOR 6 SECONDS, OR USE RESET ALL REMAPS.",
            "FROM A PHONE: adb shell am start -n com.nokoding.deck/.HomeActivity --es deck_cmd reset_remap"};

    private void showHomeWarning() {
        RemapWarnView v = new RemapWarnView(this, this, reduce, "REMAP HOME: LAST WARNING", HOME_WARNING, 5000, () -> {
            prefs.edit().putBoolean(RemapTable.KEY_HOME, true).apply();
            reloadRemap();
            testBack = () -> openRemapAdvanced("REMAP HOME");
            if (test != null) test.exit(null);
        });
        showTest(v, "REMAP HOME");
        testBack = () -> openRemapAdvanced("REMAP HOME");
    }

    private void swapPair(int codeA, int actA, int codeB, int actB) {
        long ka = RemapKey.pack(codeA, 0, 0, 0), kb = RemapKey.pack(codeB, 0, 0, 0);
        RemapTable.Rule a = remapRule(ka), b = remapRule(kb);
        a.shortA = actA; a.shortArg = ""; a.longA = RemapAction.DEFAULT; a.longArg = "";
        b.shortA = actB; b.shortArg = ""; b.longA = RemapAction.DEFAULT; b.longArg = "";
        saveRemap(ka, a.fix(ka));
        saveRemap(kb, b.fix(kb));
    }

    /** Setup, CONTROLS, ADVANCED, ADVANCED REMAP: the switches, two swap presets and every system button. */
    private void openRemapAdvanced(String row) {
        final Panel p = new Panel(this, "remapadv", "Advanced remap");
        p.onBack = () -> openSetup(SetupMap.CONTROLS_ADV, "ADVANCED REMAP");
        p.add(new Panel.Row("IF NAVIGATION BREAKS").two("HOLD BACK FOR 6 SECONDS. OR SETUP → CONTROLS → ADVANCED → RESET ALL REMAPS. OR ON A PHONE: DECK_CMD RESET_REMAP."));
        final Panel.Row nav = p.add(new Panel.Row("SYSTEM WIDE NAVIGATION REMAP").values(prefs.getBoolean(RemapTable.KEY_NAV, false) ? 1 : 0, "OFF", "ON"));
        nav.change(() -> {
            if (nav.sel == 1) {
                nav.sel = 0;
                p.invalidate();
                showRemapWarning(true);
            } else {
                prefs.edit().putBoolean(RemapTable.KEY_NAV, false).apply();
                reloadRemap();
            }
        });
        final Panel.Row hm = p.add(new Panel.Row("REMAP HOME").values(prefs.getBoolean(RemapTable.KEY_HOME, false) ? 1 : 0, "OFF", "ON"));
        hm.change(() -> {
            if (hm.sel == 1) {
                hm.sel = 0;
                p.invalidate();
                if (prefs.getInt(PsService.PREF_HOME_N, 0) <= 0) { toast("The service has not seen Home yet. Open INPUT LAB to check."); return; }
                showHomeWarning();
            } else {
                SharedPreferences.Editor ed = prefs.edit();
                RemapTable.clearHome(RemapPrefs.sink(ed), prefs.getAll());
                ed.apply();
                reloadRemap();
                openRemapAdvanced("REMAP HOME");
            }
        });
        p.add(new Panel.Row("SWAP OK AND BACK IN VISOR").ok(() -> {
            swapPair(RemapKey.KC_DPAD_CENTER, RemapAction.KEY_BACK, RemapKey.KC_BACK, RemapAction.KEY_OK);
            toast("OK and Back are swapped inside Visor. Hold Back for 6 seconds to undo.");
            openRemapAdvanced("SWAP OK AND BACK IN VISOR");
        }));
        p.add(new Panel.Row("SWAP LEFT AND RIGHT IN VISOR").ok(() -> {
            swapPair(RemapKey.KC_DPAD_LEFT, RemapAction.KEY_RIGHT, RemapKey.KC_DPAD_RIGHT, RemapAction.KEY_LEFT);
            toast("Left and right are swapped inside Visor. Hold Back for 6 seconds to undo.");
            openRemapAdvanced("SWAP LEFT AND RIGHT IN VISOR");
        }));
        RemapTable t = RemapPrefs.table(prefs);
        if (prefs.getBoolean(RemapTable.KEY_HOME, false)) addRemapRow(p, RemapKey.pack(RemapKey.KC_HOME, 0, 0, 0), t);
        for (int code : RemapKey.ADVANCED_LIST) addRemapRow(p, RemapKey.pack(code, 0, 0, 0), t);
        p.add(new Panel.Row("TURN OFF ADVANCED REMAP").danger().confirm("PRESS OK AGAIN TO TURN IT OFF").ok(() -> {
            SharedPreferences.Editor ed = prefs.edit();
            RemapTable.clearAdvanced(RemapPrefs.sink(ed), prefs.getAll());
            ed.apply();
            reloadRemap();
            toast("Advanced remap is off and its buttons are back to default");
            openSetup(SetupMap.CONTROLS_ADV, "ADVANCED REMAP");
        }));
        p.selectLabel(0, row);
        openPanel(p);
    }

    private void openInputs() {
        if (store.inputs.isEmpty()) { toast("No inputs found"); return; }
        Panel p = new Panel(this, "inputs", "Inputs");
        for (final AppStore.Input in : store.inputs) {
            p.add(new Panel.Row(in.label).ok(() -> {
                closePanel();
                try {
                    startFirst(new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(in.id)));
                } catch (Throwable t) {
                    toast("Not available on this device");
                }
            }));
        }
        openPanel(p);
    }

    private void moveApp(AppStore.App a, int d) {
        if (store.move(list, a.key, d)) {
            rebuildLists(a.key);
            moved(d, 0);
        } else {
            bump(d, 0);
        }
    }

    private void moveDock(AppStore.App a, int d) {
        if (store.movePinned(a.key, d)) {
            rebuildLists(focusedKey());
            int fixed = dock.size() - store.dockApps().size();
            int i = -1;
            ArrayList<AppStore.App> da = store.dockApps();
            for (int k = 0; k < da.size(); k++) if (da.get(k).key.equals(a.key)) i = k;
            if (i >= 0) dockIdx = fixed + i;
            moved(d, 0);
        } else {
            bump(d, 0);
        }
    }

    private final Runnable panoTheme = () -> { if (pano != null) pano.themeChanged(); };

    private void applyTheme() {
        Ui.T = Ui.THEMES[themeIdx];
        // The panorama repaints two bitmaps, so debounce it while a slider is held.
        h.removeCallbacks(panoTheme);
        h.postDelayed(panoTheme, 250);
        hud.themeChanged();
        stats.themeChanged();
        focusLabel.themeChanged(); status.themeChanged(); clock.themeChanged(); date.themeChanged();
        title.themeChanged(); sub.themeChanged(); empty.themeChanged();
        netBtn.themeChanged(); sysBtn.themeChanged(); notesBtn.themeChanged();
        for (Chip c : dock) c.themeChanged();
        for (TileView t : slots) t.themeChanged();
        for (TileView t : gridTiles) t.themeChanged();
        frame.themeChanged();
        glow.themeChanged();
        if (hudToast != null) hudToast.themeChanged();
        if (panel != null) panel.themeChanged();
        if (quick != null) quick.themeChanged();
        if (dockRule != null) dockRule.themeChanged();
        if (wall != null && wallOpts != null) wall.setLook(wallOpts, Ui.T.a);
        clock2v.themeChanged();
        CursorIcon.invalidate();
        applyCursorIcon();
        applyLight();
    }

    /** 2.50: a pack landed from the phone. */
    void linkToast(String s) {
        if (!destroyed) toast(s);
    }

    /** 2.3: Deck's own HUD toast, animated like the menus. A system toast while Deck is not in front. */
    private void toast(String s) {
        if (hudToast != null && resumed && !destroyed && root != null) {
            AnimConfig.reveal(anim, AnimConfig.TOAST, reduce, scratchText);
            hudToast.show(s, engine, typeTicks, typeFx, scratchText, AnimConfig.glass(anim), reduce);
            engine.kick();
            return;
        }
        try { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ clock, status, stats

    private void refreshFormats() {
        fmtDate = new SimpleDateFormat("EEE dd MMM", Locale.getDefault());
        tz = TimeZone.getDefault();
        fmtDate.setTimeZone(tz);
        dateMinute = -1;
    }

    /** The time as HH:MM[:SS] or H:MM[:SS] AM, the same length all day (ClockFmt), the date and the second clock line. */
    private void updateClock() {
        if (clock == null || fmtDate == null) return;
        long now = System.currentTimeMillis();
        long off = tz.getOffset(now);
        int n = ClockFmt.format(clockBuf, ClockFmt.hour(now, off), ClockFmt.minute(now, off), ClockFmt.second(now, off), clock24, clockSec);
        clock.set(new String(clockBuf, 0, n));
        long minute = Math.floorDiv(now + off, ClockFmt.MINUTE_MS);
        if (minute != dateMinute) {
            dateMinute = minute;
            date.set(fmtDate.format(new Date(now)).toUpperCase(Locale.ROOT).replace(".", ""));
        }
        if (!clock2.isEmpty()) clock2v.set(ClockFmt.zoneLine(clock2, now, clock24, clockSec));
    }

    /** Shows or hides the second clock line. With it on, the main clock moves up 4 px to make room inside the bar. */
    private void applyClockZone() {
        if (clock == null || clock2v == null) return;
        boolean on = !clock2.isEmpty();
        clock2v.setVisibility(on ? View.VISIBLE : View.GONE);
        root.put(clock, 1604, on ? 52 : 56, 200, 62);
        if (!on) clock2v.set("");
    }

    /** One delayed post per tick: the next second boundary with CLOCK SECONDS on, the next minute boundary off. Nothing per frame. */
    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            updateClock();
            long now = System.currentTimeMillis();
            h.postDelayed(this, ClockFmt.nextDelay(now, tz.getOffset(now), clockSec));
        }
    };

    private void restartClock() {
        h.removeCallbacks(clockTick);
        dateMinute = -1;
        if (resumed) clockTick.run(); else updateClock();
    }

    private final Runnable statusTick = new Runnable() {
        @Override public void run() {
            updateStatus();
            updateNoteBadge();
            if (playerLedMode == PlayerLeds.BATTERY) updatePlayerLeds();
            h.postDelayed(this, 15000);
        }
    };

    private final Runnable statsTick = new Runnable() {
        @Override public void run() {
            if (!statsOn || stats == null || !resumed) return;
            try { stats.sample(am, engine.stats); } catch (Throwable ignored) {}
            h.postDelayed(this, 1000);
        }
    };

    private void updateStatus() {
        if (status == null) return;
        link = "OFF";
        int glyph = Chip.G_OFF;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc != null) {
                if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) { link = "ETH"; glyph = Chip.G_ETH; }
                else if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) { link = "WIFI"; glyph = Chip.G_WIFI; }
                else { link = "NET"; glyph = Chip.G_WIFI; }
            }
        } catch (Throwable ignored) {}
        netBtn.setGlyph(glyph);
        status.set("LINK " + link + "  //  INPUT " + (mode == InputMode.GAMEPAD ? "GAMEPAD" : (mode == InputMode.POINTER ? "POINTER" : "REMOTE")));
    }

    // ------------------------------------------------------------------ crash guard and safe mode

    private static long homeMadeAt;

    private void installCrashGuard(final SharedPreferences p) {
        homeMadeAt = SystemClock.elapsedRealtime();
        if (guardInstalled) return;
        guardInstalled = true;
        final long code = UpdateService.get(this).installedCode();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                int n = CrashGuard.current(p.getInt("crashN", 0), p.getLong("crashCode", 0), code);
                p.edit().putInt("crashN", CrashGuard.afterCrash(n, SystemClock.elapsedRealtime() - homeMadeAt)).putLong("crashCode", code).commit();
            } catch (Throwable ignored) {}
            if (prev != null) prev.uncaughtException(t, e);
            else { Process.killProcess(Process.myPid()); System.exit(10); }
        });
    }

    /** 2.40: two crashes at start in a row. */
    private boolean shouldSafeMode() {
        return CrashGuard.safe(CrashGuard.current(prefs.getInt("crashN", 0), prefs.getLong("crashCode", 0), UpdateService.get(this).installedCode()));
    }

    private SafeMenu safeMenu;

    private void showSafeMode() {
        safeMode = true;
        safeMenu = new SafeMenu(this, () -> restartDeck(true));
        safeMenu.main();
    }

    private void restartDeck(boolean reset) {
        if (reset) prefs.edit().clear().commit();
        else prefs.edit().putInt("crashN", 0).commit();
        recreate();
    }

}
