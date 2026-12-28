package com.nokoding.deck;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 2.8: what the control center's tiles do, shared by Deck's own window (HomeActivity) and the PS overlay
 * (PsService). Each of them gives this class an Env for the few things that differ: whether the overlay
 * service is running (global actions need it), how to close the menu, and the things only a live Deck
 * window can change (input mode, rumble test, player LEDs, sound pack, the screensaver).
 *
 * Prefs written here are read by Deck when it comes back to the front (HomeActivity.syncFromPrefs).
 */
final class CcHost implements QuickMenu.Host {

    interface Env {
        Context ctx();
        SharedPreferences prefs();
        AppStore store();
        IconCache.Icon icon(AppStore.App a);
        /** The app in front, or null when it is Deck itself or not known. */
        String foreground();
        /** Global actions (home, back, recents, screenshot, power dialog) are available. */
        boolean service();
        boolean global(int action);
        /** Experimental Force stop through App Info (service only). */
        boolean forceStop(String pkg);
        /** Closes the menu, then runs r after ms milliseconds (for actions that need the menu gone, like a screenshot). */
        void closeThen(Runnable r, long ms);
        /** Runs r (which starts an activity) and closes the menu. The overlay starts first: a visible window lets it. */
        void startThenClose(Runnable r);
        void setup();
        void close();
        /** 2.47: asks for a network's password on Deck's own screen, which has the keyboard. */
        void wifiPassword(String ssid, String type);
        /** Inside a live Deck window, where Deck's own state can be changed. */
        boolean live();
        boolean liveOn(String id);
        String liveText(String id);
        String liveAct(String id);
        /** Opens the game profile screen for an app (inside Deck) or shows the command (overlay). */
        String profile(String pkg);
        /** The profile quick switch for the app in front. */
        String profileQuick();
        String restoreDisplay();
        /** Text for the game profile tile: "75 PERCENT", "NONE"... */
        String profileText();
        String restartDeck();
        /** Short text for the toast and the top right label. */
        void toast(String s);
    }

    static final String PREF_TILES = "ccTiles";
    static final String PREF_PROTECT = "ccProtect";

    private final Env env;
    private CcPrefs cc;
    private String ccRaw;

    CcHost(Env env) { this.env = env; }

    private SharedPreferences p() { return env.prefs(); }

    // ---------------------------------------------------------------- settings

    @Override public CcPrefs ccPrefs() {
        String raw = p().getString(PREF_TILES, "");
        if (cc == null || !(raw == null ? "" : raw).equals(ccRaw == null ? "" : ccRaw)) {
            ccRaw = raw;
            cc = CcPrefs.parse(raw);
        }
        return cc;
    }

    static void saveTiles(SharedPreferences p, CcPrefs c) {
        p.edit().putString(PREF_TILES, c.save()).apply();
    }

    Set<String> protectUser() { return TaskList.parseProtect(p().getString(PREF_PROTECT, "")); }

    void saveProtect(Set<String> s) { p().edit().putString(PREF_PROTECT, TaskList.saveProtect(s)).apply(); }

    private String homePkg() { return Closer.homePkg(env.ctx()); }

    // ---------------------------------------------------------------- Host

    @Override public IconCache.Icon quickIcon(String appKey) {
        AppStore s = env.store();
        if (s == null || appKey == null) return null;
        AppStore.App a = s.find(appKey);
        return a == null ? null : env.icon(a);
    }

    @Override public void quickSetup() { env.setup(); }

    @Override public void quickClose() { env.close(); }

    @Override public List<TaskList.Entry> ccTasks() {
        String fg = env.foreground();
        Set<String> protect = TaskList.withDefaults(protectUser(), env.ctx().getPackageName(), homePkg(), fg);
        return TaskSource.recent(env.ctx(), env.store(), fg, protect, 8);
    }

    @Override public CastState ccCast() { return CastState.NOW.on ? CastState.NOW : null; }

    private static String overKey(String id) {
        return CcModel.CAST_WIDTH.equals(id) ? AirConfig.P_OVER_W : CcModel.CAST_HEIGHT.equals(id) ? AirConfig.P_OVER_H : AirConfig.P_OVER;
    }

    @Override public int ccRange(String id) { return AirMath.clampOver(p().getInt(overKey(id), AirMath.OVER_NORMAL)); }

    @Override public void ccRange(String id, int value) {
        p().edit().putInt(overKey(id), AirMath.clampOver(value)).apply();
        AirControl.picture(env.ctx(), p());
    }

    /** 2.46: the buttons of the cast section. */
    private String castAct(String id) {
        SharedPreferences p = p();
        if (CcModel.CAST_FIT.equals(id)) {
            int next = (AirControl.fit(p) + 1) % AirConfig.FIT_NAMES.length;
            p.edit().putInt(AirConfig.P_FIT, next).apply();
            AirControl.picture(env.ctx(), p);
            return "PICTURE FIT " + AirConfig.FIT_NAMES[next];
        }
        if (CcModel.CAST_RESET.equals(id)) {
            p.edit().remove(AirConfig.P_OVER).remove(AirConfig.P_OVER_W).remove(AirConfig.P_OVER_H).apply();
            AirControl.picture(env.ctx(), p);
            return "OVERSCAN RESET";
        }
        if (CcModel.CAST_END.equals(id)) {
            AirControl.event(env.ctx(), AirControl.EVENT_END, null);
            return "DISCONNECTING";
        }
        return null;
    }

    @Override public boolean ccOn(String id) {
        SharedPreferences p = p();
        switch (id) {
            case "d.perf": return PerfRunner.mode(p) != PerfMode.OFF;
            case "d.airplay": return AirControl.tileOn(p);
            case "q.nightlight": return DimHub.get(env.ctx()).nightOn();
            case "n.dnd": return hub().dndOn();
            case "q.wifi": return radioState(env.ctx(), RadioPlan.WIFI) == RadioPlan.ON;
            case "q.bt": return radioState(env.ctx(), RadioPlan.BLUETOOTH) == RadioPlan.ON;
            default: return false;
        }
    }

    @Override public String ccText(String id) {
        switch (id) {
            case "q.battery": return batteryCached();
            case CcModel.CAST_WHO: return CastState.NOW.size();
            case CcModel.CAST_FIT: return CastState.NOW.fitText(AirControl.fit(p()));
            case "y.launcher": return launcherText();
            case "q.nightlight": { DimHub h = DimHub.get(env.ctx()); return h.nightOn() ? h.cfg.warmK + "K" : null; }
            case "d.profile": return env.profileText();
            case "n.header": {
                int u = hub().store.unread(), n = hub().store.list.size();
                return n == 0 ? "NONE" : (u > 0 ? u + " NEW" : n + (n == 1 ? " NOTE" : " NOTES"));
            }
            case "a.header": {
                return SysUsage.granted(env.ctx()) ? "" : "NEEDS USAGE ACCESS, SEE DOCS";
            }
            case "q.wifi": return wifiText();
            case "q.bt": return btText();
            default: return null;
        }
    }

    @Override public boolean ccEnabled(String id) {
        switch (id) {
            case "d.saver":
                return env.live();
            case "q.bright": case "q.nightlight":
                return DimHub.get(env.ctx()).canDraw();
            case "n.clear":
                return !hub().store.list.isEmpty();
            case "q.exitgame":
                return PerfRunner.exitTarget(env.ctx(), p(), env.foreground()) != null;
            default:
                return true;
        }
    }

    @Override public boolean ccService() { return env.service(); }

    @Override public boolean ccShows(String id) {
        // 2.44, CAST since 2.45: only there when a receiver is set to CONTROL CENTER TOGGLE (never in the public build)
        if ("d.airplay".equals(id)) return AirConfig.tileShown(AirControl.mode(p()), AirControl.miraMode(p())) && AirControl.available(env.ctx());
        return !"q.deck".equals(id) || CcModel.showDeckHome(homePkg(), env.ctx().getPackageName());
    }

    @Override public int ccStyle(String id) {
        String key = QuickMenu.isBright(id) ? KnobMath.K_BRIGHT_STYLE : KnobMath.K_VOL_STYLE;
        return KnobMath.style(p().getInt(key, KnobMath.KNOB));
    }

    @Override public boolean ccKnobCcw() { return p().getInt(KnobMath.K_KNOB_DIR, 0) == 1; }

    @Override public String ccAct(String id) {
        Context c = env.ctx();
        SharedPreferences p = p();
        if (id.startsWith("c.")) return castAct(id);
        switch (id) {
            case "q.shot":
                env.closeThen(() -> env.global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT), 450);
                return null;
            case "q.sleep": case "y.power":
                env.closeThen(() -> env.global(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG), 150);
                return null;
            case "q.exitgame": return PerfRunner.exitGame(env.ctx(), p, env.foreground());
            case "d.perf": PerfRunner.toggle(p); return PerfRunner.mode(p) == PerfMode.OFF ? "PERFORMANCE MODE OFF" : "PERFORMANCE MODE ON";
            case "q.deck":
                env.startThenClose(() -> RemapRunner.deck(c, null));
                return null;
            case "y.android":
                env.startThenClose(() -> RemapRunner.androidSettings(c));
                return null;
            case "y.restart": return env.restartDeck();
            case "d.profile": return env.profileQuick();
            case "d.restore": return env.restoreDisplay();
            case "q.wifi": return radio(RadioPlan.WIFI);
            case "q.bt": return radio(RadioPlan.BLUETOOTH);
            case "d.airplay":
                AirControl.toggle(c, p);
                return AirControl.tileOn(p) ? "CASTING ON, PICK " + AirControl.name(p).toUpperCase(java.util.Locale.ROOT) : "CASTING OFF";
            case "q.nightlight": {
                DimHub h = DimHub.get(c);
                h.toggleNight(false);
                return h.nightOn() ? "NIGHT LIGHT ON" : "NIGHT LIGHT OFF";
            }
            case "n.dnd": {
                NoteHub nh = hub();
                nh.setDnd(nh.dndOn() ? NoteModel.DND_OFF : NoteModel.DND_FOREVER);
                return nh.dndOn() ? "DO NOT DISTURB ON" : "DO NOT DISTURB OFF";
            }
            default: return env.live() ? env.liveAct(id) : null;
        }
    }

    @Override public int[] ccAppActions(TaskList.Entry e) {
        ArrayList<Integer> l = new ArrayList<>();
        boolean self = e.pkg.equals(env.ctx().getPackageName());
        l.add(QuickMenu.AA_OPEN);   // first, so OK twice still switches to the app like the old recent apps list did
        if (!e.foreground && !self) l.add(QuickMenu.AA_KILL);
        if (env.service() && !self) l.add(QuickMenu.AA_FORCE);
        l.add(QuickMenu.AA_INFO);
        l.add(QuickMenu.AA_PROFILE);
        if (!self) l.add(QuickMenu.AA_ADB);
        if (!self && !e.foreground) l.add(QuickMenu.AA_PROTECT);
        int[] out = new int[l.size()];
        for (int i = 0; i < out.length; i++) out[i] = l.get(i);
        return out;
    }

    @Override public String ccAppAct(int action, TaskList.Entry e) {
        Context c = env.ctx();
        switch (action) {
            case QuickMenu.AA_KILL: return closeOne(e);
            case QuickMenu.AA_FORCE:
                return env.forceStop(e.pkg) ? "TRYING FORCE STOP" : "COULD NOT START";
            case QuickMenu.AA_OPEN:
                env.startThenClose(() -> RemapRunner.launchComponent(c, e.key));
                return null;
            case QuickMenu.AA_INFO:
                env.startThenClose(() -> TaskSource.appInfo(c, e.pkg));
                return null;
            case QuickMenu.AA_PROFILE: return env.profile(e.pkg);
            case QuickMenu.AA_ADB: {
                String s = KillCmd.forceStopAdb(e.pkg);
                return s == null ? "BAD PACKAGE NAME" : s;
            }
            case QuickMenu.AA_PROTECT: {
                Set<String> u = protectUser();
                if (u.contains(e.pkg)) u.remove(e.pkg); else u.add(e.pkg);
                saveProtect(u);
                return u.contains(e.pkg) ? "PROTECTED" : "NOT PROTECTED";
            }
            default: return null;
        }
    }

    // ---------------------------------------------------------------- 2.35 closing apps and radios

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean switching;
    private QuickMenu.Listener listener;

    @Override public void ccListen(QuickMenu.Listener l) { listener = l; }

    private boolean adbConnected() {
        try {
            AdbLabRunner.ensureBridge(env.ctx());
            return AdbBridges.get().connected();
        } catch (Throwable t) {
            return false;
        }
    }

    private void late(String text) {
        MAIN.post(() -> {
            if (listener == null || !listener.late(text)) env.toast(text);
        });
    }

    @Override public String ccCloseAll() {
        return Closer.all(env.ctx(), p(), env.foreground(), this::late) ? "CLOSING" : "STILL CLOSING";
    }

    /** KILL BACKGROUND on one app. The user picked it, so the protect list (which is about CLOSE ALL) does not apply. */
    private String closeOne(TaskList.Entry e) {
        final Context app = env.ctx().getApplicationContext();
        if (!adbConnected() && !AdbAutoConnect.paired(app)) {
            boolean ok = TaskSource.kill(app, e.pkg);
            MeterPlan.closed();
            return ok ? CloseAll.LIGHT : "ANDROID REFUSED";
        }
        return Closer.one(app, e.pkg, e.label.toUpperCase(Locale.ROOT), this::late) ? "CLOSING" : "STILL CLOSING";
    }

    // ---------------------------------------------------------------- 2.47 the network's name and the list

    private void changed() {
        if (listener != null) listener.changed();
    }

    private String wifiText() {
        int state = radioState(env.ctx(), RadioPlan.WIFI);
        if (state != RadioPlan.ON) return state == RadioPlan.UNKNOWN ? "UNKNOWN" : null;
        WifiHost.refresh(env.ctx(), this::changed);
        return WifiHost.label(env.ctx());
    }

    @Override public boolean ccWifiList() {
        final Context app = env.ctx().getApplicationContext();
        if (!WifiHost.canList(app)) {
            env.startThenClose(() -> radioSettings(app, RadioPlan.WIFI));
            return false;
        }
        WifiHost.scan(app, problem -> {
            changed();
            if (problem != null) late(problem);
        });
        return true;
    }

    @Override public List<WifiPlan.Net> ccWifiNets() {
        List<WifiPlan.Net> l = WifiHost.rows();
        return l == null && !WifiHost.scanning() ? new ArrayList<>() : l;
    }

    @Override public String ccWifiPick(WifiPlan.Net n) {
        final Context app = env.ctx().getApplicationContext();
        int plan = n == null ? WifiPlan.ANDROID_PAGE : WifiPlan.plan(n);
        if (plan == WifiPlan.ANDROID_PAGE) {
            env.startThenClose(() -> radioSettings(app, RadioPlan.WIFI));
            return n != null && n.saved ? "PICK IT HERE, ANDROID HAS THE PASSWORD" : null;
        }
        if (plan == WifiPlan.ASK_PASSWORD) {
            env.wifiPassword(n.ssid, n.type);
            return null;
        }
        if (plan == WifiPlan.JOIN) {
            WifiHost.join(app, n.ssid, n.type, null, this::late, () -> env.startThenClose(() -> radioSettings(app, RadioPlan.WIFI)));
            return "SWITCHING";
        }
        return null;
    }

    // ---------------------------------------------------------------- 2.47 what is connected over Bluetooth

    private final BtHost bt = new BtHost();
    private List<BtPlan.Dev> btNow;

    private List<BtPlan.Dev> btDevices() {
        if (btNow == null) btNow = BtHost.devices(env.ctx());
        return btNow;
    }

    private String btText() {
        int state = radioState(env.ctx(), RadioPlan.BLUETOOTH);
        if (state != RadioPlan.ON) return state == RadioPlan.UNKNOWN ? "UNKNOWN" : null;
        return BtPlan.text(btDevices(), BtHost.mayAsk(env.ctx()));
    }

    @Override public int[] ccBtIcons() {
        return radioState(env.ctx(), RadioPlan.BLUETOOTH) == RadioPlan.ON ? BtPlan.icons(btDevices()) : null;
    }

    @Override public void ccWatch(boolean on) {
        btNow = null;
        if (on) bt.start(env.ctx(), () -> { btNow = null; changed(); });
        else bt.stop();
    }

    @Override public void ccBtHold() {
        final Context app = env.ctx().getApplicationContext();
        if (BtHost.mayAsk(app)) {
            env.startThenClose(() -> {
                try { app.startActivity(new Intent(app, BtAskActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Throwable ignored) {}
            });
        } else env.startThenClose(() -> radioSettings(app, RadioPlan.BLUETOOTH));
    }

    private static int radioState(Context c, int radio) {
        try {
            String key = radio == RadioPlan.WIFI ? Settings.Global.WIFI_ON : Settings.Global.BLUETOOTH_ON;
            return RadioPlan.fromSetting(Settings.Global.getInt(c.getContentResolver(), key, -1));
        } catch (Throwable t) {
            return RadioPlan.UNKNOWN;
        }
    }

    @Override public boolean ccConfirm(String id) {
        int radio = "q.wifi".equals(id) ? RadioPlan.WIFI : ("q.bt".equals(id) ? RadioPlan.BLUETOOTH : -1);
        return radio >= 0 && radioState(env.ctx(), radio) == RadioPlan.ON && (adbConnected() || AdbAutoConnect.paired(env.ctx()));
    }

    private String radio(int radio) {
        final Context app = env.ctx().getApplicationContext();
        int now = radioState(app, radio);
        if (now == RadioPlan.UNKNOWN || (!adbConnected() && !AdbAutoConnect.paired(app))) {
            env.startThenClose(() -> radioSettings(app, radio));
            return null;
        }
        if (switching) return "STILL SWITCHING";
        switching = true;
        final boolean on = now == RadioPlan.OFF;
        Closer.worker("deck-radio", () -> {
            try {
                if (!AdbAutoConnect.ensure(app)) {
                    late("ADB DID NOT RECONNECT, USE THE SETTINGS PAGE");
                    MAIN.post(() -> radioSettings(app, radio));
                    return;
                }
                late(RadioPlan.run(radio, on, AdbBridges::shell, () -> radioState(app, radio), SystemClock::sleep));
            } catch (Throwable t) {
                late("SWITCH FAILED");
            } finally {
                switching = false;
            }
        });
        return "SWITCHING";
    }

    private static void radioSettings(Context c, int radio) {
        String[] actions = {radio == RadioPlan.WIFI ? Settings.ACTION_WIFI_SETTINGS : Settings.ACTION_BLUETOOTH_SETTINGS, Settings.ACTION_SETTINGS};
        for (String a : actions) {
            try {
                c.startActivity(new Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (Throwable ignored) {
                // the next one
            }
        }
    }

    // ---------------------------------------------------------------- 2.23 notes

    private NoteHub hub() { return NoteHub.get(env.ctx()); }

    @Override public List<NoteModel.Note> ccNotes() {
        return new ArrayList<>(hub().store.list);
    }

    @Override public String ccNoteDelete(NoteModel.Note n) {
        NoteHub nh = hub();
        nh.beginClear(java.util.Collections.singletonList(n));   // 2.31
        nh.store.remove(n.id);
        nh.changed();
        return "DELETED";
    }

    @Override public String ccNoteClear() {
        NoteHub nh = hub();
        int c = nh.store.list.size();
        nh.beginClear(new ArrayList<>(nh.store.toasts()));   // 2.31
        nh.store.clear();
        nh.changed();
        return "CLEARED " + c;
    }

    // ---------------------------------------------------------------- status texts

    private String battery;
    private long batteryAt;

    /** Asked for on every drawn frame, so it is read at most every few seconds. */
    private String batteryCached() {
        long now = SystemClock.uptimeMillis();
        if (batteryAt == 0 || now - batteryAt > 5000) {
            battery = batteryText();
            batteryAt = now;
        }
        return battery;
    }

    /** The lowest level of the connected controllers, or null (the readout is then left out). */
    private String batteryText() {
        int low = -1;
        for (PadBattery.Reading r : PadBattery.read(env.ctx())) if (low < 0 || r.percent < low) low = r.percent;
        return low < 0 ? null : low + " PERCENT";
    }

    private String launcherText() {
        try {
            PackageManager pm = env.ctx().getPackageManager();
            String pkg = "com.google.android.apps.tv.launcherx";
            pm.getPackageInfo(pkg, 0);
            int s = pm.getApplicationEnabledSetting(pkg);
            boolean dis = s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED || s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                    || s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED;
            return dis ? "TURNED OFF" : "ON";
        } catch (PackageManager.NameNotFoundException e) {
            return "NOT INSTALLED";
        } catch (Throwable t) {
            return "UNKNOWN";
        }
    }
}
