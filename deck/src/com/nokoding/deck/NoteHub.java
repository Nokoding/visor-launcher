package com.nokoding.deck;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;

import java.security.SecureRandom;
import java.util.ArrayList;

/**
 * 2.23: the notification system's one brain, on the main thread of Deck's process. The TV listener
 * (DeckNoteService), the LAN receiver (NoteServer) and the test rows hand a note to submit(). The hub applies the
 * pure rules (NoteModel, NoteRules), keeps the list, and tells the surface that is showing cards (the overlay
 * window of PsService, or the screensaver) to redraw. It also owns the card state (which card, expanded, the per app
 * menu), the card timers, the wake lock and the sleep afterwards.
 *
 * Three situations (docs/notifications.md): the screensaver is showing (never wake, the scene shows the cards),
 * the screen is off (wake it only when the app's rule allows, show the NOTE SCENE, sleep again when it ends if
 * nobody pressed a key), the screen is on (a toast card at the corner).
 */
final class NoteHub {
    static final String P_ON = "noteOn", P_LINK = "linkOn", P_PORT = "linkPort", P_TOAST = "noteToastS", P_SCENE = "noteSceneS",
            P_EXPAND = "noteExpandKey", P_POS = "notePos", P_DND = "noteDnd", P_SOUND = "noteSound", P_RUMBLE = "noteRumble",
            P_RULES = "noteRules", P_MUTES = "noteMutes", P_PAIRS = "linkPairs", P_ACTION = "noteAction", P_ARROWS = "noteArrows";
    static final int GLOBAL_LOCK_SCREEN = 8;   // AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, API 28
    static final int LAB_MAX = 20;
    private static final long WAKE_TEST_DELAY_MS = 10_000, SLEEP_TEST_DELAY_MS = 5_000, SLEEP_CHECK_MS = 3_000;

    /** Something that draws the cards: the overlay window of PsService, or the screensaver. */
    interface Surface {
        void refresh();
        void hide();
        /** The NOTE SCENE (full screen, clock on the left) is wanted or not. The screensaver always shows it while it has cards. */
        void scene(boolean on);
        /** 2.23.1: the wake scene starts black and fades in (the layer is already up when this is called). */
        default void sceneFadeIn() {}
        /** 2.23.1: fade the scene to black, then run done. Without a window done runs at once. */
        default void sceneFadeOut(Runnable done) { done.run(); }
        /** 2.23.1: drop a running fade at once and forget its callback. */
        default void sceneFadeCancel() {}
        /** 2.28: the scene leaves for the system with the chosen transition, then run done. Without a window done runs at once. */
        default void sceneLeave(Runnable done) { done.run(); }
        /** 2.31: a key was pressed while the wake scene waits for the TV panel: the transition starts now. */
        default void sceneSkipDelay() {}
        /** 2.29: the stronger wake try asks the window to carry FLAG_TURN_SCREEN_ON for a moment (on) and to drop it again (off). */
        default void wakeFlag(boolean on) {}
    }

    /** Holds only the application context, which lives as long as the process anyway. */
    @android.annotation.SuppressLint("StaticFieldLeak")
    private static NoteHub inst;

    static synchronized NoteHub get(Context c) {
        if (inst == null) inst = new NoteHub(c.getApplicationContext());
        return inst;
    }

    static synchronized NoteHub peek() { return inst; }

    final Context app;
    final SharedPreferences prefs;
    final Handler h = new Handler(Looper.getMainLooper());
    final NoteModel.Store store = new NoteModel.Store();
    final NoteGate gate = new NoteGate();
    /** 2.64: the same alert from the iPhone or iPad and from another source is shown once. */
    private final NoteTwin twin = new NoteTwin();
    final PairBook pairs;
    private final SecureRandom rnd = new SecureRandom();
    private final PowerManager pm;

    // ---- what the views read
    volatile int version;
    /** 2.31 CLEAR ANIMATION: the timeline of cards that were just dismissed, and which ones they are. */
    final NoteClear clear = new NoteClear();
    final ArrayList<String> clearIds = new ArrayList<>();
    private boolean clearPending;
    static final String P_CLEAR = "noteClear";
    boolean expanded, menuOpen;
    /** 2.53: a question only the remote may answer is on the screen. Cards wait in the list, silently. */
    volatile boolean asking;
    final NoteFlyout fly = new NoteFlyout();
    String selId = "";
    // ---- 2.38 voice reply
    static final String P_STYLE = "noteStyle", P_REPLY = "noteReply", P_REPLY_KEY = "noteReplyKey", P_BEEP = "noteMuteBeep",
            P_LANG = "noteReplyLang", P_NOREVIEW = "noteReplyNoReview";
    /** replyHandle of the REPLY TEST NOTE: nothing is sent anywhere. */
    private static final String TEST_REPLY = "test";
    final VoiceReply voice = new VoiceReply();
    final ReplyOutbox outbox = new ReplyOutbox();
    private VoiceRunner runner;
    private String sentId = "";
    /** The microphone level the listening mic pulses with, 0 to 1. */
    volatile float voiceLevel;
    private final java.util.HashSet<Integer> voiceEaten = new java.util.HashSet<>();
    private boolean micDeclared;
    /** 2.43: tap or hold of OK. */
    private final OkHold okHold = new OkHold();
    /** 2.43.2: the ON PHONE or ON TV choice over the card, and the apps phones have sent. */
    final TugChoice tug = new TugChoice();
    private final OpenPlan.Seen phoneApps = new OpenPlan.Seen();
    int menuSel;
    // ---- 2.47: the flyout opened on a note of the control center's NOTIFICATIONS list
    /** What the list does for its flyout. */
    interface ListHost {
        /** Moves the list's focus one note up or down and returns that note, or null when there is none that way. */
        NoteModel.Note listStep(int d);
        /** The note is dismissed: the list takes its row away, closes up and focuses the next one. */
        void listRemove(NoteModel.Note n);
        /** An app was opened: the control center closes. */
        void listClose();
        /** Something of the flyout changed: draw again. */
        void listRedraw();
        /** The flyout left. noteId is the note it was on. */
        void listDone(String noteId);
    }

    private String listId;
    private ListHost listHost;
    private final java.util.HashSet<Integer> listKeys = new java.util.HashSet<>();
    String hint = "";
    long hintUntil;
    boolean sceneUp, dreamUp, suppressed, fadingOut;
    /** 2.32: which screensaver is up when dreamUp is true (NoteDecision.DREAM_REAL or DREAM_PREVIEW). */
    int dreamKind = NoteDecision.DREAM_NONE;
    /** 2.28: the scene is playing its leave transition (Back, or the cards ran out) */
    boolean leaving;
    private boolean leaveClear;
    Surface overlay, dream;
    long expandedAt;

    // ---- status for Setup
    volatile boolean listenerUp;
    volatile String linkStatus = "OFF";
    String wakeResult = "NOT RUN YET", sleepResult = "NOT RUN YET";
    /** 2.29: what the last real wake found (a note woke the TV and the result was checked), for LINK LOG. */
    volatile String wakeLine = "NO WAKE SINCE THIS START";
    final ArrayList<String> lab = new ArrayList<>();
    volatile String pairedJust = "";
    // 2.23.1: every key the scene sees, newest first, for NOTIFICATION LAB. Memory only.
    static final int KEYLOG_MAX = 30;
    private final ArrayList<String> keyLog = new ArrayList<>();
    private long keyLogTime = -1;

    private NoteRules rulesObj;
    private String rulesRaw = "", mutesRaw = "";
    private PowerManager.WakeLock cpuLock;
    /** 2.29: the wake of a note, with a check and a retry (WakeVerifyRun). It owns the screen wake locks. */
    private final WakeVerifyRun wakeRun;
    private boolean wokeByDeck, keySinceWake;
    /** 2.31: uptime of the last wake request that found the screen off (0 for none). A card of that wake gets the panel delay as extra scene time. */
    private long wakeStartedAt;
    /** 2.31: SLEEP TEST is between its scene and its lock (a key cancels it and says so on the row). */
    private boolean sleepTesting;
    private long lastPairSave;
    /** 2.29: only touched on the sound thread. */
    private volatile Sounds sounds;
    private Pad pad;

    private NoteHub(Context c) {
        app = c;
        prefs = c.getSharedPreferences("deck", Context.MODE_PRIVATE);
        pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        // 2.40: FLYOUT is the only action style. A saved CLASSIC becomes FLYOUT, also for a rolled back Deck
        if (prefs.getInt(P_ACTION, 0) != 1) prefs.edit().putInt(P_ACTION, 1).apply();
        pairs = PairBook.load(prefs.getString(P_PAIRS, ""));
        PadBattery.watch(app, h);   // 2.35 LOW BATTERY NOTE
        micDeclared = VoiceRunner.declared(app);
        VoiceRunner.restoreSound(app, prefs);   // 2.38: never leave the TV muted after a kill
        wakeRun = new WakeVerifyRun(c, h, new WakeVerifyRun.Host() {
            @Override public void pokeOverlay(boolean on) { Surface o = overlay; if (o != null) o.wakeFlag(on); }
            @Override public void settled(String outcome, boolean awake) { wakeLine = outcome; changed(); }
        });
    }

    // ------------------------------------------------------------------ settings

    boolean enabled() { return prefs.getBoolean(P_ON, true); }

    int toastSeconds() { return NoteModel.clampToast(prefs.getInt(P_TOAST, NoteModel.DEFAULT_TOAST_S)); }

    int sceneSeconds() { return NoteModel.clampScene(prefs.getInt(P_SCENE, NoteModel.DEFAULT_SCENE_S)); }

    boolean bottom() { return prefs.getInt(P_POS, 0) == 1; }

    /** 2.28: the saved EXPAND KEY: ExpandKey.PS_MENU (the default, follow the PS menu key) or a fixed key code. */
    int expandPref() { return ExpandKey.clampPref(prefs.getInt(P_EXPAND, ExpandKey.PS_MENU)); }

    private final ExpandKey expandKeys = new ExpandKey();
    private RemapTable expandTable;

    /** The keys that open the PS menu from the live REMAP rules, refreshed only when the rule table object changed. */
    private ExpandKey expandKeys() {
        PsService s = PsService.live;
        RemapTable t = s == null ? RemapTable.EMPTY : s.remapTable();
        if (t != expandTable) { expandTable = t; expandKeys.scan(t); }
        return expandKeys;
    }

    /** The word on the toast's glyph for a remote. */
    String expandLabel() { return expandKeys().label(expandPref(), RemoteUi.menuKey); }

    /** 2.34 FLYOUT ARROWS: the flyout draws arrows outside the card (default ON) instead of the four pills inside it. */
    boolean arrowsOn() { return prefs.getBoolean(P_ARROWS, true); }

    /** 2.37: the Setup choice for a flyout direction. */
    int flyChoice(int dir) { return FlyoutMap.choice(dir, prefs.getInt(FlyoutMap.KEYS[dir], FlyoutMap.def(dir))); }

    /** 2.38 NOTE STYLE: DISCORD (true) or VISOR, the default. */
    boolean discordStyle() { return prefs.getInt(P_STYLE, 0) == 1; }

    /** 2.38: VOICE REPLY is on and this build may ask for the microphone. */
    boolean replyEnabled() { return micDeclared && prefs.getBoolean(P_REPLY, true); }

    boolean micBuild() { return micDeclared; }

    /** True when the flyout on this note offers a voice reply. */
    boolean replyHint(NoteModel.Note n) { return n != null && n.canReply && replyEnabled(); }

    int replyKey() { return prefs.getInt(P_REPLY_KEY, 0); }

    /** The name of the OK button of the last input device. */
    static String okName() {
        if (!InputTrack.gamepad()) return "OK";
        return InputTrack.padStyle() == InputMode.STYLE_SONY ? "CROSS" : "A";
    }

    /** The words of the hint before and after the mic icon. A gamepad always holds its A button. */
    String replyHintText() {
        return VoiceHint.line(replyKey() > 0 && !InputTrack.gamepad() ? ExpandKey.keyName(replyKey()) : null, okName());
    }


    /** The learned REPLY KEY as the panel's key lines see it: 0 means hold OK. */
    int panelReplyKey() { return InputTrack.gamepad() ? 0 : replyKey(); }

    int port() { return NoteModel.clampPort(prefs.getInt(P_PORT, NoteModel.DEFAULT_PORT)); }

    boolean dndOn() { return NoteModel.dndActive(prefs.getLong(P_DND, 0), System.currentTimeMillis()); }

    int dndMode() { return NoteModel.dndMode(prefs.getLong(P_DND, 0), System.currentTimeMillis()); }

    void setDnd(int mode) {
        prefs.edit().putLong(P_DND, NoteModel.dndUntil(mode, System.currentTimeMillis())).apply();
        if (mode != NoteModel.DND_OFF) { beginClear(new ArrayList<>(store.toasts())); store.clearToasts(); collapse(); }
        changed();
    }

    NoteRules rules() {
        String a = prefs.getString(P_RULES, ""), b = prefs.getString(P_MUTES, "");
        if (rulesObj == null || !a.equals(rulesRaw) || !b.equals(mutesRaw)) {
            rulesObj = NoteRules.load(a, b);
            rulesRaw = a == null ? "" : a;
            mutesRaw = b == null ? "" : b;
        }
        return rulesObj;
    }

    void saveRules() {
        NoteRules r = rules();
        rulesRaw = r.saveRules();
        mutesRaw = r.saveMutes(System.currentTimeMillis());
        prefs.edit().putString(P_RULES, rulesRaw).putString(P_MUTES, mutesRaw).apply();
    }

    /** 2.28: the real style (FADE to MATRIX) for one transition, from TRANSITION and TRANSITION OUT. RANDOM picks anew. */
    int transitionStyle(int kind, boolean reduce) {
        int choice = TransitionStyle.choiceFor(kind, prefs.getInt(TransitionStyle.PREF_IN, TransitionStyle.FADE), prefs.getInt(TransitionStyle.PREF_OUT, 0));
        return TransitionStyle.PICKER.next(choice, reduce);
    }

    /** 2.32: the real style for the scene coming in over the screensaver (TRANSITION) or leaving back to it (TRANSITION OUT). RANDOM picks anew. */
    int handoffStyle(boolean in, boolean reduce) {
        int inPref = prefs.getInt(TransitionStyle.PREF_IN, TransitionStyle.FADE), outPref = prefs.getInt(TransitionStyle.PREF_OUT, 0);
        int choice = in ? SceneHandoffPlan.choiceIn(inPref) : SceneHandoffPlan.choiceOut(inPref, outPref);
        return TransitionStyle.PICKER.next(choice, reduce);
    }

    /** 2.31: WAKE PANEL DELAY, the saved index (0 to 4 seconds, default 2). */
    int wakeDelayIdx() { return TransitionTiming.clampWake(prefs.getInt(TransitionTiming.PREF_WAKE, TransitionTiming.WAKE_DEFAULT)); }

    /** 2.31: SLEEP SETTLE, the saved index (default 400 ms). */
    int sleepSettleIdx() { return TransitionTiming.clampSettle(prefs.getInt(TransitionTiming.PREF_SETTLE, TransitionTiming.SETTLE_DEFAULT)); }

    boolean screenOn() {
        try { return pm == null || pm.isInteractive(); } catch (Throwable t) { return true; }
    }

    // ------------------------------------------------------------------ lab

    /** One raw entry for NOTIFICATION LAB, newest first. Memory only, never saved. */
    void addLab(String entry) {
        synchronized (lab) {
            lab.add(0, entry);
            while (lab.size() > LAB_MAX) lab.remove(lab.size() - 1);
        }
    }

    ArrayList<String> labCopy() {
        synchronized (lab) { return new ArrayList<>(lab); }
    }

    /**
     * 2.23.1: one key the NOTE SCENE (or the screensaver scene) sees. Called from the overlay service's key filter
     * first, so a key that never reaches the card gate still shows up. Only the first press of a key is logged.
     */
    void logKey(KeyEvent e, String where) {
        try {
            if (e == null || e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() != 0) return;
            String d = e.getDevice() == null ? "NO DEVICE" : "DEVICE " + e.getDeviceId();
            String head = "KEY " + InputEvidence.keyName(e.getKeyCode()) + " (" + e.getKeyCode() + ")  " + d + "  SEEN BY " + where
                    + (sceneUp ? "  SCENE UP" : (dreamUp ? "  SCREENSAVER" : "")) + (expanded ? "  CARD EXPANDED" : "");
            synchronized (keyLog) {
                keyLog.add(0, head + "  CARD GATE: NOT REACHED");
                while (keyLog.size() > KEYLOG_MAX) keyLog.remove(keyLog.size() - 1);
                keyLogTime = e.getEventTime();
            }
        } catch (Throwable ignored) {}
    }

    private void logDecision(KeyEvent e, boolean pad, int action) {
        try {
            if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() != 0) return;
            if (!sceneUp && !dreamUp) return;
            synchronized (keyLog) {
                if (keyLogTime != e.getEventTime() || keyLog.isEmpty()) {
                    logKey(e, "THE CARDS");
                }
                String top = keyLog.get(0);
                int at = top.indexOf("  CARD GATE:");
                if (at > 0) top = top.substring(0, at);
                keyLog.set(0, top + "  PAD " + (pad ? "YES" : "NO") + "  CARD GATE: " + NoteGate.NAMES[action]
                        + (action == NoteGate.PASS ? " (THE KEY GOES ON TO THE APP)" : ""));
            }
        } catch (Throwable ignored) {}
    }

    ArrayList<String> keyLogCopy() {
        synchronized (keyLog) { return new ArrayList<>(keyLog); }
    }

    // ------------------------------------------------------------------ pairing (called from the receiver threads too)

    /** The paired device that owns this token, or null. Updates its last seen time. */
    PairBook.Device auth(String token) {
        synchronized (pairs) {
            long wall = System.currentTimeMillis();
            PairBook.Device d = pairs.auth(token, wall);
            if (d == null) return null;
            if (wall - lastPairSave > 30_000) { lastPairSave = wall; prefs.edit().putString(P_PAIRS, pairs.save()).apply(); }
            return d;
        }
    }

    /** Opens the 2 minute pairing window. @return the 6 digit code. */
    String openPairing() {
        synchronized (pairs) { pairedJust = ""; return pairs.open(SystemClock.elapsedRealtime(), rnd); }
    }

    void closePairing() { synchronized (pairs) { pairs.close(); } }

    boolean pairingOpen() { synchronized (pairs) { return pairs.isOpen(SystemClock.elapsedRealtime()); } }

    long pairingLeftMs() { synchronized (pairs) { return pairs.remainingMs(SystemClock.elapsedRealtime()); } }

    String pairingCode() { synchronized (pairs) { return pairs.code(); } }

    /** One POST /pair from the receiver. */
    PairBook.Result pairTry(String code, String name) {
        synchronized (pairs) {
            PairBook.Result r = pairs.pair(code, name, System.currentTimeMillis(), SystemClock.elapsedRealtime(), rnd);
            if (r.status == PairBook.OK) {
                prefs.edit().putString(P_PAIRS, pairs.save()).apply();
                pairedJust = PairBook.deviceName(name);
            }
            return r;
        }
    }

    void removeDevice(String id) {
        synchronized (pairs) { pairs.remove(id); prefs.edit().putString(P_PAIRS, pairs.save()).apply(); }
    }

    void removeAllDevices() {
        synchronized (pairs) { pairs.removeAll(); prefs.edit().putString(P_PAIRS, pairs.save()).apply(); }
    }

    ArrayList<PairBook.Device> devices() {
        synchronized (pairs) { return new ArrayList<>(pairs.devices); }
    }

    // ------------------------------------------------------------------ a note arrives

    /** From any thread. lab is the raw field text for NOTIFICATION LAB (without the decision line). */
    void submit(final NoteModel.Note n, final String labText) {
        h.post(() -> {
            try { accept(n, labText); } catch (Throwable t) { addLab(labText + "\nRESULT  ERROR " + t.getClass().getSimpleName()); }
        });
    }

    /**
     * 2.29: the receiver's way in. Same as submit, and it also starts the LATENCY clock for the note at the time the connection
     * arrived (arrivalMs is SystemClock.elapsedRealtime from the accept thread).
     */
    void submit(final NoteModel.Note n, final String labText, final long arrivalMs) {
        final LinkLatency lat = LinkLog.get(app).latency;
        lat.begin(n.id, arrivalMs);
        lat.stage(n.id, "PARSE", SystemClock.elapsedRealtime());
        h.post(() -> {
            lat.stage(n.id, "QUEUE", SystemClock.elapsedRealtime());
            try { accept(n, labText); } catch (Throwable t) { lat.drop(n.id); addLab(labText + "\nRESULT  ERROR " + t.getClass().getSimpleName()); }
        });
    }

    /**
     * 2.64: the source took a note back (read or cleared on the iPhone). The card and its history entry go, unless the user
     * has its flyout or the list open on it right now. From any thread.
     */
    void withdraw(final String id) {
        h.post(() -> {
            try {
                NoteModel.Note n = store.find(id);
                if (n == null || id.equals(listId) || (fly.active && id.equals(selId))) return;
                if (n.toast) {
                    ArrayList<NoteModel.Note> one = new ArrayList<>();
                    one.add(n);
                    beginClear(one);
                }
                store.remove(id);
                changed();
            } catch (Throwable ignored) {}
        });
    }

    /** 2.29: NoteView drew a card with this id. Finishes the latency mark of a phone note and writes one NOTE line. */
    void drawn(String id) {
        LinkLog log = LinkLog.get(app);
        if (!log.latency.isPending(id)) return;
        LinkLatency.Sample s = log.latency.finish(id, SystemClock.elapsedRealtime());
        if (s != null) log.add(LinkLogFmt.K_NOTE, "SHOWN ON SCREEN " + LinkLatency.sampleLine(s));
    }

    /** 2.32: one LINK LOG line for a phone note or a Deck test note: the state, the decision, the transition and the return path. */
    private void logDecision(NoteModel.Note n, NoteDecision.In in, NoteDecision.Out o) {
        try {
            if (n.source != NoteModel.SRC_PHONE && !app.getPackageName().equals(n.pkg)) return;
            String fg = null;
            PsService ps = PsService.live;
            if (ps != null) fg = ps.front();
            LinkLog.get(app).add(LinkLogFmt.K_NOTE, NoteDecision.logLine(n.pkg, in, o, "") + "  FRONT " + LinkLogFmt.safePath(fg) + "  SCREEN "
                    + LinkLogFmt.screen(screenOn(), LinkPower.displayState(app)));
        } catch (Throwable ignored) {}
    }

    /** 2.32: a line for the transition a note started (the style is chosen where the transition starts). */
    void logTransition(String text) {
        try { LinkLog.get(app).add(LinkLogFmt.K_NOTE, "TRANSITION " + text); } catch (Throwable ignored) {}
    }

    private int frontState() {
        try {
            PsService ps = PsService.live;
            String fg = ps == null ? null : ps.front();
            if (fg == null) return NoteDecision.FRONT_UNKNOWN;
            return fg.equals(app.getPackageName()) ? NoteDecision.FRONT_DECK : NoteDecision.FRONT_OTHER;
        } catch (Throwable t) {
            return NoteDecision.FRONT_UNKNOWN;
        }
    }

    private void accept(NoteModel.Note n, String labText) {
        if (!enabled()) {
            LinkLog.get(app).latency.drop(n.id);
            NoteDecision.In off = new NoteDecision.In();
            off.enabled = false;
            logDecision(n, off, NoteDecision.decide(off));
            addLab(labText + "\n" + replyLine(n) + "\nRESULT  NOTIFICATIONS ARE OFF IN SETUP");
            return;
        }
        long wall = System.currentTimeMillis(), now = SystemClock.uptimeMillis();
        if (store.find(n.id) == null && twin.drop(n.source, n.app, n.sender, n.text, now)) {
            LinkLog.get(app).latency.drop(n.id);
            addLab(labText + "\n" + replyLine(n) + "\nRESULT  THE SAME CAME FROM ANOTHER SOURCE A MOMENT AGO, DROPPED");
            return;
        }
        NoteRules r = rules();
        if (r.keep(n.pkg)) n.persistent = true;
        boolean dnd = dndOn() || asking, muted = r.muted(n.pkg, wall);
        int rule = r.rule(n.pkg);
        // 2.32: the decision is one pure function (NoteDecision), so every state can be tested and the LINK LOG says what happened and why
        NoteDecision.In in = new NoteDecision.In();
        in.dnd = dnd;
        in.muted = muted;
        in.dream = dreamUp ? (dreamKind == NoteDecision.DREAM_NONE ? NoteDecision.DREAM_REAL : dreamKind) : NoteDecision.DREAM_NONE;
        in.dreamSurface = dream != null;
        in.interactive = screenOn();
        in.mayWake = !n.silent && NoteModel.mayWake(rule, n.dm, n.mention, dnd, muted);
        in.ruleName = NoteModel.WAKE_NAMES[rule];
        in.overlay = overlay0() != null;
        in.sceneUp = sceneUp;
        in.cardsUp = store.toastCount() > 0;
        in.front = frontState();
        in.reduce = prefs.getBoolean("reduce", false);
        NoteDecision.Out dec = NoteDecision.decide(in);
        boolean pop = dec.pop, wake = dec.wake;
        String result = dec.result;
        if (wake) wakeStartedAt = now;
        logDecision(n, in, dec);
        if (!pop) LinkLog.get(app).latency.drop(n.id);
        else if (wake) LinkLog.get(app).latency.markWoke(n.id);
        boolean inScene = wake || sceneUp || dreamUp;
        long limit = NoteModel.toastMs(n.persistent, n.call, toastSeconds());
        if (inScene && limit > 0) limit = sceneSeconds() * 1000L;
        if (inScene && limit > 0) limit += TransitionTiming.cardExtraMs(now, wakeStartedAt, TransitionTiming.wakeDelayMs(wakeDelayIdx(), prefs.getBoolean("reduce", false)));
        if (inScene && n.persistent) limit = 0;
        int res = store.post(n, now, pop, limit);
        addLab(labText + "\n" + replyLine(n) + "\nRESULT  " + result + (res == NoteModel.UPDATED ? "  (UPDATED A CARD)" : ""));
        if (!pop) { changed(); return; }
        try { DimHub.get(app).activity(); } catch (Throwable ignored) {}   // 2.31: a card that shows brings an idle dim back
        if (leaving) cancelLeave();   // 2.28: a new note stops the scene from leaving
        if (n.source == NoteModel.SRC_PHONE && n.phoneOpens) phoneApps.put(n.pkg, n.deviceId, n.id.substring(3));
        if (!expanded && !fly.active) selId = n.id;   // the flyout keeps working on the note it was opened on
        if (wake) wakeForScene();
        else if (!dreamUp) overlayScene(sceneUp);
        // 2.29: the card first. Before 2.29 the sound was prepared here, before changed(), and after a quiet minute that meant building
        // every built in sound on the main thread (about a second on a weak box) before the card could be drawn. The feedback now runs in
        // its own message, which a sync barrier holds back until the frame with the card has been drawn.
        changed();
        final boolean call = n.call;
        if (!n.silent) h.post(() -> newNoteFeedback(call));
    }

    /** 2.43: canReply, where it came from and whether the hint shows, for NOTIFICATION LAB. */
    private String replyLine(NoteModel.Note n) {
        String from = TEST_REPLY.equals(n.replyHandle) ? ReplyInfo.TEST
                : ReplyInfo.source(n.source == NoteModel.SRC_PHONE, n.canReply, n.replySource, n.linkV, n.noReply, n.replyCollects);
        return ReplyInfo.line(n.canReply, from, micDeclared, prefs.getBoolean(P_REPLY, true), micDeclared && VoiceRunner.granted(app));
    }

    private Surface overlay0() { return overlay; }

    private void overlayScene(boolean on) { Surface o = overlay; if (o != null) o.scene(on); }

    // ---- 2.29: the sound work (building the built in tones, loading a pack or a file) runs on its own thread. SoundPool reports back on the
    // thread that made it, so Sounds only ever lives on this one thread and needs no locks.
    private static final long SOUND_IDLE_MS = 3 * 60_000;
    private android.os.HandlerThread soundThread;
    private Handler soundH;

    private synchronized Handler soundHandler() {
        if (soundH == null) {
            soundThread = new android.os.HandlerThread("deck-note-snd");
            soundThread.start();
            soundH = new Handler(soundThread.getLooper());
        }
        return soundH;
    }

    /** 2.26: drops the cached sounds so the next note loads the sound pack the active preset points at. */
    void packChanged() { releaseSounds(); }

    /** 2.29: builds the sounds ahead of the first note (the receiver just came up), so even that one finds them ready. */
    void prewarmSounds() {
        try { soundHandler().post(() -> { try { ensureSoundsNow(); } catch (Throwable ignored) {} }); } catch (Throwable ignored) {}
    }

    private void newNoteFeedback(boolean call) {
        try {
            // 2.26: a call plays the active preset's CALL sound when it has one, instead of the note tone
            java.io.File ring = call && prefs.getBoolean(P_SOUND, true) ? PackHost.get(app).callFile() : null;
            if (ring != null && PackRingtone.play(ring, Math.max(0, Math.min(100, prefs.getInt("volume", 70))) / 100f)) {
                // the ringtone replaces the note tone
            } else if (prefs.getBoolean(P_SOUND, true)) {
                playNoteSound();
            }
            if (prefs.getBoolean(P_RUMBLE, false) && InputTrack.gamepad()) rumble();
        } catch (Throwable ignored) {}
    }

    /** On the sound thread: builds the sounds the first time (the built in tones, the pack, the note file). */
    private void ensureSoundsNow() {
        if (sounds != null) return;
        sounds = new Sounds(app);
        sounds.master = Math.max(0, Math.min(100, prefs.getInt("volume", 70))) / 100f;
        sounds.mute = prefs.getBoolean("mute", false);
        sounds.ensure();
        String pack = prefs.getString("soundPack", "");
        if (pack != null && !pack.isEmpty()) sounds.loadPack(pack, false);
        // The NOTE sound: the active preset's NOTE slot wins (loadPack above already loaded it), else the
        // NOTE SOUND FILE choice (2.23.1), else the default of the sound pack or Deck.
        if (NoteSoundFile.useFile(PackHost.get(app).noteFile() != null)) sounds.loadNoteFile(prefs.getString(NoteSoundFile.PREF, ""));
    }

    private void armIdleSounds() {
        h.post(() -> { h.removeCallbacks(idleSounds); h.postDelayed(idleSounds, SOUND_IDLE_MS); });
    }

    /** 2.38: one Deck sound outside a note (the listen start and stop sounds). */
    private void playSound(int ev) {
        try {
            soundHandler().post(() -> {
                try {
                    ensureSoundsNow();
                    Sounds s = sounds;
                    if (s != null) s.playSoon(ev);
                    armIdleSounds();
                } catch (Throwable ignored) {}
            });
        } catch (Throwable ignored) {}
    }

    private void playNoteSound() {
        try {
            soundHandler().post(() -> {
                try {
                    ensureSoundsNow();
                    Sounds s = sounds;
                    if (s != null) s.playSoon(SoundMap.NOTE);
                    armIdleSounds();
                } catch (Throwable ignored) {}
            });
        } catch (Throwable ignored) {}
    }

    /** 2.23.1: NOTE SOUND FILE changed in Setup. Drops the loaded sounds and plays the new one once. */
    void previewNoteSound() {
        h.removeCallbacks(idleSounds);
        releaseSounds();
        h.postDelayed(this::playNoteSound, 1000);
    }

    private void rumble() {
        try {
            if (pad == null) pad = new Pad();
            int id = InputTrack.padId();
            if (id < 0) return;
            if (pad.deviceId != id) pad.attach(InputDevice.getDevice(id));
            pad.play(HapticPatterns.SELECT, prefs.getInt("feel", 0), prefs.getInt("rumble", 50), 0);
        } catch (Throwable ignored) {}
    }

    private final Runnable idleSounds = this::releaseSounds;

    private void releaseSounds() {
        try {
            final Handler sh = soundHandler();
            sh.post(() -> {
                Sounds s = sounds;
                sounds = null;
                if (s != null) sh.postDelayed(s::release, 800);
            });
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ display state

    /** True while a card or toast is really on a screen. */
    boolean showing() {
        if (listId != null) return true;
        return store.toastCount() > 0 && !suppressed && (dreamUp ? dream != null : overlay != null);
    }

    /** Selected pop up, or the newest one. Null when none. */
    NoteModel.Note selected() {
        if (listId != null) {
            NoteModel.Note n = store.find(listId);
            if (n != null) selId = listId;
            return n;
        }
        ArrayList<NoteModel.Note> t = store.toasts();
        if (t.isEmpty()) return null;
        for (NoteModel.Note n : t) if (n.id.equals(selId)) return n;
        selId = t.get(0).id;
        return t.get(0);
    }

    /** Something changed: redraw the surface, fix the timers, end the scene when it is empty. */
    int clearMode() { return NoteClear.clampMode(prefs.getInt(P_CLEAR, NoteClear.DEFAULT)); }

    boolean clearHas(String id) { return id != null && clearIds.contains(id); }

    /**
     * Call before the cards in gone leave the stack. The view then draws them leaving and closes the others up. Does
     * nothing with CLEAR ANIMATION OFF, Reduce effects, an expanded card, or when no card window can show it.
     */
    void beginClear(java.util.List<NoteModel.Note> gone) {
        try {
            clearIds.clear();
            clear.finish();
            if (gone == null || gone.isEmpty() || expanded) return;
            ArrayList<NoteModel.Note> shown = store.toasts();
            int n = 0;
            for (NoteModel.Note g : gone) {
                for (NoteModel.Note t : shown) if (t.id.equals(g.id)) { clearIds.add(g.id); n++; break; }
            }
            if (n == 0) return;
            long now = SystemClock.uptimeMillis();
            clear.begin(now, n, clearMode(), prefs.getBoolean("reduce", false));
            if (!clear.active(now)) { clearIds.clear(); return; }
            clearPending = true;
        } catch (Throwable ignored) {
            clearIds.clear();
            clear.finish();
        }
    }

    /** The view saw the run end: the window may go now if there are no cards left. */
    void clearEnded() {
        if (!clearPending) return;
        clearPending = false;
        clearIds.clear();
        h.post(this::changed);
    }

    /** 2.40: Deck home's unread badge. */
    Runnable homeBadge;

    int unreadCount() { return store.unread(); }

    /** The list was shown: nothing in it counts as new any more. */
    void markAllRead() {
        store.markAllRead();
        changed();
    }

    void changed() {
        if (homeBadge != null) h.post(() -> { Runnable b = homeBadge; if (b != null) b.run(); });
        if (fadingOut && store.toastCount() > 0) { cancelSleepFade(); holdScreen(sceneSeconds() * 1000L + 8000L); }
        version++;
        if (store.toastCount() == 0 && listId == null) { expanded = false; menuOpen = false; fly.reset(SystemClock.uptimeMillis()); }
        if (voice.active() && (!fly.active || (listId == null ? store.indexOfToast(voice.noteId) < 0 : store.find(voice.noteId) == null))) dropReply();
        if (okHold.pending() && !fly.active) { okHold.cancel(); h.removeCallbacks(okTimer); }
        // 2.43: the one place the timers pause and resume. Nothing times out while a card is held, and nothing stays without a timer after it.
        long nowUp = SystemClock.uptimeMillis();
        boolean held = expanded || menuOpen || fly.active || voice.active() || suppressed;
        if (held) store.freeze(nowUp);
        else store.settle(false, nowUp, (sceneUp || dreamUp ? sceneSeconds() : toastSeconds()) * 1000L);
        PsService fs = PsService.live;
        if (fs != null) fs.noteFly(fly.active && InputTrack.gamepad());
        checkScene();
        Surface o = overlay, d = dream;
        if (dreamUp) { if (d != null) d.refresh(); if (o != null) o.hide(); }
        else if (o != null) o.refresh();
        armTick();
        if (listId != null) { listCheck(); ListHost l = listHost; if (l != null) l.listRedraw(); }
    }

    private final Runnable tick = () -> {
        try {
            long now = SystemClock.uptimeMillis();
            boolean any = false;
            if (expanded && now - expandedAt >= NoteModel.EXPAND_IDLE_MS) { collapse(); store.leaveSoon(now); any = true; }
            if (!voice.active() && !okHold.pending() && fly.idle(now, NoteModel.EXPAND_IDLE_MS)) { fly.reset(now); store.leaveSoon(now); any = true; }
            if (fly.closedAt > 0 && !fly.active && now - fly.closedAt < NoteFlyout.CLOSE_MS + 60) any = true;   // one last redraw after the spring back
            ArrayList<NoteModel.Note> timedOut = store.expiring(now);
            if (!timedOut.isEmpty()) beginClear(timedOut);   // 2.32: a pop up whose time is up leaves with the clear animation, it used to vanish
            if (store.expire(now)) any = true;
            if (hint.length() > 0 && now >= hintUntil) { hint = ""; any = true; }
            if (any) changed(); else armTick();
        } catch (Throwable ignored) {}
    };

    private void armTick() {
        h.removeCallbacks(tick);
        long now = SystemClock.uptimeMillis();
        long next = store.nextExpiry();
        if (expanded) { long e = expandedAt + NoteModel.EXPAND_IDLE_MS; if (next < 0 || e < next) next = e; }
        if (fly.active && !voice.active()) { long e = fly.lastKeyAt + NoteModel.EXPAND_IDLE_MS; if (next < 0 || e < next) next = e; }
        if (hint.length() > 0 && (next < 0 || hintUntil < next)) next = hintUntil;
        if (next < 0) return;
        h.postDelayed(tick, Math.max(30, next - now + 10));
    }

    // ------------------------------------------------------------------ scene, wake and sleep

    private void wakeForScene() {
        boolean wasOff = !screenOn();
        sceneUp = true;
        if (wasOff) { wokeByDeck = true; keySinceWake = false; }
        fadingOut = false;
        overlayScene(true);   // the window goes up first, then the screen
        if (wasOff) {
            Surface o = overlay;
            if (o != null) o.sceneFadeIn();   // 2.23.1: black until the screen is on, then fades in
            acquireScreen(sceneSeconds() * 1000L + 8000L, "NOTE");
        }
    }

    /** Wakes the screen for a note and holds it for ms. The wake is checked and retried once (WakeVerifyRun). */
    private void acquireScreen(long ms, String why) { wakeRun.wake(ms, why); }

    /** Keeps the screen up for ms without a wake request (a note arrived while the scene faded out). */
    private void holdScreen(long ms) { wakeRun.hold(ms); }

    private void releaseScreen() { wakeRun.release(); }

    // 2.46: the AirPlay code wakes a sleeping screen, as its own screen did, and lets go when it is over
    private boolean codeWoke;

    void wakeForCode(long ms) {
        if (screenOn()) return;
        codeWoke = true;
        acquireScreen(ms + 2000, "AIRPLAY CODE");
    }

    void releaseForCode() {
        if (codeWoke && !sceneUp) releaseScreen();
        codeWoke = false;
    }

    /**
     * The scene has no cards left. Let go of the wake lock (the scene window keeps the screen on while it is up). If Deck
     * woke the TV and nobody pressed a key, fade the scene to black and then lock the screen. Otherwise close the scene.
     */
    private void checkScene() {
        if (!sceneUp || store.toastCount() > 0 || fadingOut || leaving) return;
        releaseScreen();
        if (SceneFade.endPlan(wokeByDeck, keySinceWake) == SceneFade.SLEEP_AFTER_FADE) startSleepFade(); else startLeave(false);
    }

    /**
     * 2.28: the scene ends and the system shows. Play the leave transition first (the old build cut to the system).
     * clear: Back was pressed, so the pop ups go to the list when the transition is over. Reduce effects, no window,
     * or a second call end the scene at once.
     */
    private void startLeave(boolean clear) {
        Surface o = overlay;
        if (leaving) return;
        if (o == null || prefs.getBoolean("reduce", false)) { leftScene(clear); return; }
        leaving = true;
        leaveClear = clear;
        o.sceneLeave(() -> { if (leaving) finishLeave(); });
        h.postDelayed(leaveGuard, 3000);   // the view calls back by time, this only catches a view that went away
    }

    private final Runnable leaveGuard = () -> { if (leaving) finishLeave(); };

    private void finishLeave() {
        if (!leaving) return;
        leaving = false;
        h.removeCallbacks(leaveGuard);
        leftScene(leaveClear);
    }

    /** A key or a new note arrived while the scene was leaving: it stays. */
    private void cancelLeave() {
        if (!leaving) return;
        leaving = false;
        h.removeCallbacks(leaveGuard);
        Surface o = overlay;
        if (o != null) o.sceneFadeCancel();
    }

    private void leftScene(boolean clear) {
        if (clear) { store.clearToasts(); collapse(); hint = ""; }
        releaseScreen();
        endScene();
        h.post(this::changed);
    }

    private void endScene() {
        sceneUp = false;
        fadingOut = false;
        wokeByDeck = false;
        overlayScene(false);
    }

    private void startSleepFade() {
        fadingOut = true;
        Surface o = overlay;
        if (o == null) { lockNow(); endScene(); return; }
        o.sceneFadeOut(() -> {
            if (!fadingOut) return;   // cancelled by a key or a new note
            lockNow();
            h.postDelayed(() -> { if (fadingOut) endScene(); }, 1500);   // if the screen stayed on, the app comes back
        });
    }

    /** A key or a new note arrived while the scene faded out: no sleep. */
    private void cancelSleepFade() {
        if (!fadingOut) return;
        fadingOut = false;
        if (sleepTesting) { sleepTesting = false; sleepResult = "CANCELLED BY A KEY OR A NEW NOTE, THE SCREEN WAS NOT LOCKED."; }
        Surface o = overlay;
        if (o != null) o.sceneFadeCancel();
    }

    private void lockNow() {
        try {
            if (keySinceWake || dreamUp) return;
            PsService s = PsService.live;
            if (s != null) s.global(GLOBAL_LOCK_SCREEN);
        } catch (Throwable ignored) {}
    }

    /** Any key anywhere: the user is here, so Deck never puts the TV to sleep after this wake. */
    void userKey() {
        if (sceneUp || wokeByDeck) keySinceWake = true;
        if (sceneUp) { Surface o = overlay; if (o != null) o.sceneSkipDelay(); }   // 2.31: a key during the wake panel delay starts the transition now
        if (fadingOut) { cancelSleepFade(); endScene(); h.post(this::changed); }
    }

    // ------------------------------------------------------------------ the PS menu and the cards share the screen

    // ------------------------------------------------------------------ 2.47 the flyout on a note of the list

    boolean listing() { return listId != null; }

    /** The note the list's flyout is on, or null. */
    NoteModel.Note listNote() { return listId == null ? null : store.find(listId); }

    /** OK on a note in the list: the same flyout the pop up has, over the list. */
    void listOpen(NoteModel.Note n, ListHost host) {
        if (n == null || store.find(n.id) == null) return;
        collapse();
        tug.cancel();
        h.removeCallbacks(listDone);
        listId = n.id;
        listHost = host;
        listKeys.clear();
        selId = n.id;
        hint = "";
        n.unread = false;
        act(NoteGate.FLY_OPEN);
    }

    /** The flyout leaves the list. */
    void listEnd() {
        if (listId == null) return;
        String id = listId;
        ListHost l = listHost;
        listId = null;
        listHost = null;
        h.removeCallbacks(listDone);
        h.removeCallbacks(flyHoldStep);
        flyHeld = -1;
        okHold.cancel();
        h.removeCallbacks(okTimer);
        dropReply();
        collapse();
        tug.cancel();
        hint = "";
        changed();
        if (l != null) l.listDone(id);
    }

    /** A click beside the card: the flyout closes, nothing is done to the note. */
    void listCancel() {
        if (listId == null) return;
        if (expanded) collapse();
        else if (voice.active()) { if (runner != null) runner.cancel(); closeReply(); return; }
        else fly.cancel(SystemClock.uptimeMillis());
        changed();
    }

    private final Runnable listDone = this::listCheck;

    private void listCheck() {
        if (listId == null) return;
        h.removeCallbacks(listDone);
        long now = SystemClock.uptimeMillis();
        long in = NoteListPlan.endIn(store.find(listId) != null, fly.active, voice.active(), expanded, now,
                fly.closedAt, hint.isEmpty() ? 0 : hintUntil);
        if (in == NoteListPlan.KEEP) return;
        if (in == 0) listEnd(); else h.postDelayed(listDone, in + 16);
    }

    /**
     * A key while the control center is open and this flyout is on one of its notes. @return true when the flyout takes
     * it. The rest (volume, the PS button) goes on to the menu.
     */
    boolean listKey(KeyEvent e, boolean pad) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean busy = listId != null && (fly.active || expanded || voice.active());
        if (down) {
            if (e.getRepeatCount() == 0) listKeys.remove(code);
            if (!NoteListPlan.toFlyout(true, busy, listKeys.contains(code))) return false;
            boolean took = onKey(e, pad, true, true);
            if (took) listKeys.add(code);
            return took;
        }
        if (!NoteListPlan.toFlyout(false, busy, listKeys.remove(code))) return false;
        onKey(e, pad, true, true);
        return true;
    }

    void menuOpened() {
        if (leaving) finishLeave();
        suppressed = true;
        collapse();
        Surface o = overlay;
        if (o != null) o.hide();
    }

    void menuClosed() {
        listEnd();
        suppressed = false;
        changed();
    }

    // ------------------------------------------------------------------ keys

    /**
     * One key from the overlay service's filter or from the screensaver. @return true when the card takes it.
     * @param takes Deck home, the screensaver or the scene is in front (a collapsed toast takes pad buttons at once)
     * @param psOk  the app in front does not keep the PS button
     */
    boolean onKey(KeyEvent e, boolean pad, boolean takes, boolean psOk) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (down && e.getRepeatCount() == 0) userKey();
        if (voiceKeys(e, pad, down)) return true;
        if (down && clear.active(SystemClock.uptimeMillis())) { clear.finish(); h.post(this::changed); }   // 2.31: any key finishes the clear animation
        gate.scene = sceneUp;
        flyHold(code, down, e.getRepeatCount());
        gate.flyActive = fly.active;
        boolean show = showing();
        // 2.28: the expand key is the PS menu key. A PRESS key expands at once, a HOLD key expands on a short press.
        int pref = expandPref();
        boolean collapsed = show && !expanded && !fly.active;
        int kind = pad || !show ? ExpandKey.NONE : expandKeys().kind(code, pref, RemoteUi.menuKey);
        gate.holdKey = kind == ExpandKey.HOLD && collapsed ? code : -1;
        gate.expandKey = kind == ExpandKey.PRESS && collapsed ? code : (pref > 0 ? pref : -1);
        if (!down && code == holdCode && !pad) return holdRelease(e, show);
        int a = gate.onKey(code, down, e.getRepeatCount(), pad, show, expanded, takes, psOk);
        if (a == NoteGate.HOLD_TAKE) {
            holdCode = code;
            holdDown = e.getDownTime();
            holdAt = SystemClock.uptimeMillis();
            holdFired = false;
            h.removeCallbacks(holdTimer);
            h.postDelayed(holdTimer, RemoteCcKey.HOLD_MS + 10);
            return true;
        }
        logDecision(e, pad, a);
        if (leaving && down && e.getRepeatCount() == 0 && a != NoteGate.PASS && a != NoteGate.SWALLOW) {
            if (a == NoteGate.LEAVE) { h.post(this::finishLeave); return true; }   // a second Back ends it now
            cancelLeave();
        }
        if (a == NoteGate.PASS) return false;
        if (down && e.getRepeatCount() == 0 && a != NoteGate.SWALLOW) h.post(() -> { try { act(a); } catch (Throwable ignored) {} });
        if (expanded) expandedAt = SystemClock.uptimeMillis();
        return true;
    }

    // ------------------------------------------------------------------ 2.38 voice reply

    /** The keys of a voice reply. @return true when the key is used here */
    private boolean voiceKeys(KeyEvent e, boolean pad, boolean down) {
        int code = e.getKeyCode();
        if (!down && voiceEaten.remove(code)) {
            long now = SystemClock.uptimeMillis();
            if (okHold.holds(code)) {
                int r = okHold.up(code, now);
                h.removeCallbacks(okTimer);
                if (r == OkHold.END_HOLD) voiceDo(voice.release(now));
                else if (r == OkHold.SHORT) okTapped(now);
            } else if (voice.active() && VoiceReply.isReplyKey(code, replyKey())) voiceDo(voice.release(now));
            return true;
        }
        if (down && e.getRepeatCount() > 0) return voiceEaten.contains(code);
        if (!down) return false;
        boolean replyKey = !pad && VoiceReply.isReplyKey(code, replyKey());
        // 2.43: holding OK (A on a gamepad) is the default REPLY KEY
        boolean ok = code == NoteGate.CENTER || code == NoteGate.ENTER || code == NoteGate.NUMPAD_ENTER || (pad && code == NoteGate.A);
        boolean holdable = ok && (pad || replyKey() <= 0);
        long now = SystemClock.uptimeMillis();
        if (!voice.active()) {
            if (!(replyKey || holdable) || !fly.active || !showing() || choosing()) return false;
            NoteModel.Note n = selected();
            if (!replyHint(n)) return false;
            voiceEaten.add(code);
            fly.lastKeyAt = now;
            if (holdable) startHold(code, now); else startReply(n, now);
            return true;
        }
        if (replyKey) {
            voiceEaten.add(code);
            NoteModel.Note n = store.find(voice.noteId);
            if (n != null) startReply(n, now);
            return true;
        }
        int a;
        if (holdable && (voice.state == VoiceReply.REVIEW || voice.state == VoiceReply.FAILED)) {
            // a tap sends (or closes), a hold records again
            voiceEaten.add(code);
            startHold(code, now);
            return true;
        }
        if (ok) a = voice.ok(now);
        else if (code == NoteGate.BACK || code == NoteGate.ESCAPE || (pad && code == NoteGate.B)) a = voice.back();
        else if (code == NoteGate.UP || code == NoteGate.DOWN || code == NoteGate.LEFT || code == NoteGate.RIGHT) a = VoiceReply.ACT_NONE;
        else return false;   // volume, home and the rest go on to the app
        voiceEaten.add(code);
        okHold.cancel();
        h.removeCallbacks(okTimer);
        voiceDo(a);
        return true;
    }

    // ---- 2.43: tap or hold of OK
    private final Runnable okTimer = () -> {
        try {
            long now = SystemClock.uptimeMillis();
            if (!okHold.timer(now)) return;
            NoteModel.Note n = voice.active() ? store.find(voice.noteId) : (fly.active && showing() ? selected() : null);
            if (n != null && replyHint(n)) startReply(n, now);
        } catch (Throwable ignored) {}
    };

    private void startHold(int code, long now) {
        okHold.down(code, now);
        h.removeCallbacks(okTimer);
        h.postDelayed(okTimer, OkHold.HOLD_MS);
    }

    /** OK was let go before the hold time: what OK always did. */
    private void okTapped(long now) {
        if (voice.active()) { voiceDo(voice.ok(now)); return; }
        if (fly.active && showing()) act(NoteGate.OPEN);
    }

    static final String REPLY_GONE = "THE REPLY ACTION IS GONE, OPEN THE APP";
    static final String PHONE_GONE = "THAT PHONE IS NOT PAIRED ANY MORE";

    /** 2.47: why this note can no longer be answered, or null when it still can. */
    private String replyGone(NoteModel.Note n) {
        if (TEST_REPLY.equals(n.replyHandle)) return null;
        if (n.source == NoteModel.SRC_TV) return n.replyHandle instanceof VoiceRunner.Handle ? null : REPLY_GONE;
        for (PairBook.Device d : devices()) if (d.id.equals(n.deviceId)) return null;
        return PHONE_GONE;
    }

    private void startReply(NoteModel.Note n, long now) {
        String gone = replyGone(n);
        if (gone != null) { say(gone); changed(); return; }
        // 2.47: the permission question cannot be answered from behind the control center
        if (listId != null && !VoiceRunner.granted(app)) { say(NO_MIC_ACCESS); changed(); return; }
        // 2.43: no permission yet: ask instead of failing. In the wake scene and the screensaver the panel says what to do.
        if (!VoiceRunner.granted(app) && askMic()) return;
        if (!voice.start(n.id, prefs.getBoolean(P_NOREVIEW, false), now)) return;
        selId = n.id;
        sentId = "";
        voiceLevel = 0f;
        fly.armed = NoteFlyout.NONE;
        store.freeze(now);
        if (runner == null) runner = newRunner();
        runner.start(voice.session, VoiceReply.LANG_TAGS[VoiceReply.clampLang(prefs.getInt(P_LANG, 0))], prefs.getBoolean(P_BEEP, true));
        voiceChanged();
    }

    private VoiceRunner newRunner() {
        return new VoiceRunner(app, h, prefs, new VoiceRunner.Host() {
            @Override public void partial(int s, String text) { voice.partial(s, text); voiceChanged(); }
            @Override public void result(int s, String text) { voiceDo(voice.result(s, text, SystemClock.uptimeMillis())); }
            @Override public void error(int s, String why) { voiceDo(voice.error(s, why, SystemClock.uptimeMillis())); }
            @Override public void sound(boolean start) { playSound(start ? SoundMap.LISTEN_START : SoundMap.LISTEN_STOP); }
            @Override public void level(float rms) { voiceLevel = Math.max(0f, Math.min(1f, (rms + 2f) / 12f)); }
        });
    }

    /** Does what the state machine asked for. */
    private void voiceDo(int action) {
        switch (action) {
            case VoiceReply.ACT_STOP: if (runner != null) runner.stop(); break;
            case VoiceReply.ACT_SEND: sendReply(); break;
            case VoiceReply.ACT_CANCEL: if (runner != null) runner.cancel(); closeReply(); return;
            case VoiceReply.ACT_CLOSE: closeReply(); return;
            case VoiceReply.ACT_SENT_CLOSE: {
                NoteModel.Note n = store.find(sentId);
                if (listId != null) { fly.cancel(SystemClock.uptimeMillis()); changed(); return; }   // the note stays in the list
                fly.reset(SystemClock.uptimeMillis());
                if (n != null) { remove(n, false); collapse(); }
                changed();
                return;
            }
            default: break;
        }
        voiceChanged();
    }

    private void closeReply() {
        long now = SystemClock.uptimeMillis();
        fly.reset(now);
        store.leaveSoon(now);
        changed();
    }

    /** Something in the listening panel changed: redraw and set its timer. */
    private void voiceChanged() {
        changed();
        h.removeCallbacks(voiceTick);
        long at = voice.nextTick();
        if (at >= 0) h.postDelayed(voiceTick, Math.max(30, at - SystemClock.uptimeMillis() + 10));
    }

    private final Runnable voiceTick = () -> {
        try {
            int a = voice.tick(SystemClock.uptimeMillis());
            voiceDo(a);
        } catch (Throwable ignored) {}
    };

    private void sendReply() {
        long now = SystemClock.uptimeMillis();
        NoteModel.Note n = store.find(voice.noteId);
        sentId = voice.noteId;
        pendingReply = "";
        if (n == null) { voice.sent(false, "THE NOTE IS GONE", now); return; }
        if (TEST_REPLY.equals(n.replyHandle)) {
            voice.sent(true, "", now);
            voice.message = "TEST ONLY, NOTHING WAS SENT";
        } else if (n.source == NoteModel.SRC_TV) {
            boolean ok = n.replyHandle instanceof VoiceRunner.Handle && VoiceRunner.send(app, (VoiceRunner.Handle) n.replyHandle, voice.text);
            voice.sent(ok, ok ? "" : REPLY_GONE, now);
        } else {
            // the phone fetches it (GET /replies). It stays in the outbox until the phone acknowledges it
            ReplyOutbox.Entry e = outbox.add(n.deviceId, n.id.substring(3), n.replyKey, voice.text, System.currentTimeMillis());
            pendingReply = e.id;
            knock(n.deviceId);
            if (!n.replyCollects) {
                PhoneKnockDoor door = PhoneKnockDoor.get();
                voice.sent(false, VoiceReply.updateLink(door == null ? null : door.version(n.deviceId)), now);
            }
        }
    }

    private String pendingReply = "";

    /** From a receiver thread: the phone says what became of a reply. */
    void replyAck(String deviceId, String id, boolean ok, boolean tap) {
        if (!outbox.ack(deviceId, id)) return;
        h.post(() -> {
            if (id.equals(pendingOpen)) {   // 2.43
                pendingOpen = "";
                h.removeCallbacks(openSilent);
                say(OpenPlan.answer(ok, tap));
                changed();
                return;
            }
            if (!id.equals(pendingReply)) return;
            pendingReply = "";
            voice.sent(ok, "THE PHONE COULD NOT SEND IT", SystemClock.uptimeMillis());
            voiceChanged();
        });
    }

    // ---- 2.43: the microphone question
    private static final String P_MIC_ASKED = "noteMicAsked";
    static final String NO_MIC_ACCESS = "NO MICROPHONE ACCESS, SEE SETUP";
    private boolean micAsking;
    private final Runnable micAskLost = () -> micAnswered(false);

    /** Opens the permission question over the app in front. The cards step aside so the remote can answer it. */
    private boolean askMic() {
        if (micAsking) return true;
        if (!micDeclared || sceneUp || dreamUp || suppressed) return false;
        try {
            collapse();
            micAsking = true;
            suppressed = true;
            app.startActivity(new Intent(app, MicAskActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            h.postDelayed(micAskLost, 4000);   // the question never came up
            changed();
            return true;
        } catch (Throwable t) {
            micAsking = false;
            suppressed = false;
            return false;
        }
    }

    /** The question is on screen: wait as long as the user needs. */
    void micAskShown() {
        h.removeCallbacks(micAskLost);
        prefs.edit().putBoolean(P_MIC_ASKED, true).apply();
    }

    void micAnswered(boolean granted) {
        if (!micAsking) return;
        micAsking = false;
        h.removeCallbacks(micAskLost);
        suppressed = false;
        if (!granted) { say(NO_MIC_ACCESS); hintUntil += 3000; }
        changed();
    }

    /** Drops a running voice reply (the card or the flyout went away). */
    private void dropReply() {
        if (!voice.active()) return;
        if (runner != null) runner.cancel();
        voice.reset();
        h.removeCallbacks(voiceTick);
    }

    // ---- 2.28: the PS menu key is held or tapped over a collapsed toast
    private int holdCode = -1;
    private long holdAt, holdDown;
    private boolean holdFired;
    private final Runnable holdTimer = () -> {
        if (holdCode < 0 || holdFired) return;
        holdFired = true;
        try { holdOpen(); } catch (Throwable ignored) {}
    };

    /** The hold time is up: the control center opens over the app in front, or in Deck's own window. */
    private void holdOpen() {
        PsService s = PsService.live;
        if (s == null) return;
        s.openMenuForNote(holdDown);   // 2.47: on Deck's home too
    }

    /** The release of the held PS menu key. A short press expands the toast. The key's up is swallowed with its down. */
    private boolean holdRelease(KeyEvent e, boolean show) {
        long held = SystemClock.uptimeMillis() - holdAt;
        boolean fired = holdFired;
        holdCode = -1;
        holdFired = false;
        h.removeCallbacks(holdTimer);
        gate.onKey(e.getKeyCode(), false, 0, false, show, expanded, false, false);   // clears the pair
        final int ex = ExpandKey.releaseAction(fired, held, showing(), expanded, fly.active);
        if (ex != NoteGate.PASS) h.post(() -> { try { act(ex); } catch (Throwable ignored) {} });
        return true;
    }

    void act(int a) {
        NoteModel.Note n = selected();
        if (n == null) return;
        long now = SystemClock.uptimeMillis();
        if (choosing() && tugAct(a, n, now)) return;
        boolean flyKey = (a >= NoteGate.FLY_OPEN && a <= NoteGate.FLY_CANCEL) || a == NoteGate.FLY_A;
        if ((a == NoteGate.PREV || a == NoteGate.NEXT) && fly.active) { fly.armed = NoteFlyout.NONE; fly.lastKeyAt = now; }
        else if (!flyKey && fly.active) fly.reset(now);
        if (expanded) { expandedAt = now; armTick(); }
        if (menuOpen) { menuAct(a, n); return; }
        switch (a) {
            case NoteGate.COLLAPSE:
                collapse();
                store.leaveSoon(now);
                break;
            case NoteGate.OPEN: open(n); break;
            case NoteGate.DISMISS: if (listId != null) { listRemove(n); return; } remove(n, false); break;
            case NoteGate.DELETE: if (listId != null) { listRemove(n); return; } remove(n, true); break;
            case NoteGate.MUTE: {
                NoteRules r = rules();
                r.mute(n.pkg, System.currentTimeMillis());
                saveRules();
                String pkg = n.pkg;
                ArrayList<NoteModel.Note> mg = new ArrayList<>();
                for (NoteModel.Note t : store.toasts()) if (t.pkg.equals(pkg)) mg.add(t);
                beginClear(mg);
                store.removeToastsOf(pkg);
                say("MUTED FOR 1 HOUR");
                pickNeighbour(null);
                break;
            }
            case NoteGate.PREV: move(-1); break;
            case NoteGate.NEXT: move(1); break;
            case NoteGate.DND: setDnd(NoteModel.DND_HOUR); break;
            case NoteGate.CLEAR: beginClear(new ArrayList<>(store.toasts())); store.clear(); collapse(); changed(); break;
            case NoteGate.MENU: menuOpen = true; menuSel = 0; expandIfNeeded(); changed(); break;
            case NoteGate.LIST: if (listId != null) { fly.cancel(now); break; } openList(); break;
            case NoteGate.LEAVE: leaveScene(); break;
            case NoteGate.FLY_OPEN:
                for (int d = NoteFlyout.UP; d <= NoteFlyout.RIGHT; d++) fly.choice[d] = flyChoice(d);
                tug.cancel();
                fly.begin(now);
                store.freeze(now);
                if (replyHint(n)) {
                    prewarmSounds();
                    // 2.43: ask for the microphone the first time a repliable note's flyout opens
                    if (listId == null && !prefs.getBoolean(P_MIC_ASKED, false) && !VoiceRunner.granted(app)) askMic();
                }
                break;
            case NoteGate.FLY_UP: case NoteGate.FLY_DOWN: case NoteGate.FLY_LEFT: case NoteGate.FLY_RIGHT: flyPress(a - NoteGate.FLY_UP + NoteFlyout.UP, now); return;
            case NoteGate.FLY_CANCEL: fly.cancel(now); store.leaveSoon(now); break;
            case NoteGate.FLY_A:
                // the gamepad's A: confirms the previewed direction, else opens the app
                if (fly.armed != NoteFlyout.NONE) { flyPress(fly.armed, now); return; }
                open(n);
                break;
            default: break;
        }
        changed();
    }

    /**
     * 2.23.1: a direction in the flyout. The first press previews it (the view tilts the card and names the action),
     * the same direction again does the action on the selected note, another direction moves the preview.
     */
    private void flyPress(int dir, long now) {
        int r = fly.press(dir, now);
        if (r == NoteFlyout.R_CONFIRM) {
            act(fly.actionFor(fly.confirmed));
            if (!expanded && !menuOpen && !fly.active) store.rearm(now, NoteModel.toastMs(false, false, toastSeconds()));   // the others were frozen while it was open
            return;
        }
        changed();
    }

    /**
     * 2.23.1: Back in the wake scene. The pop ups go to the list, the scene ends, the TV stays on (a key was pressed).
     * 2.28: the scene first transitions out to the system, the pop ups stay on screen until it is over.
     */
    private void leaveScene() {
        if (leaving) { finishLeave(); return; }
        if (overlay != null && !prefs.getBoolean("reduce", false)) { startLeave(true); return; }
        store.clearToasts();
        collapse();
        hint = "";
    }

    // ---- 2.40: holding Up or Down in the flyout moves to the newer or older note
    private int flyHeld = -1;
    private final Runnable flyHoldStep = () -> {
        if (flyHeld < 0 || !fly.active || choosing() || voice.active() || (listId == null && store.toasts().size() < 2)) return;
        fly.armed = NoteFlyout.NONE;
        fly.lastKeyAt = SystemClock.uptimeMillis();
        move(flyHeld == NoteGate.UP ? -1 : 1);
        changed();
    };

    /** The key filter may see no repeats, so this runs on a timer from the down to the up. */
    private void flyHold(int code, boolean down, int repeat) {
        if (code != NoteGate.UP && code != NoteGate.DOWN) return;
        if (down && repeat == 0 && fly.active) {
            flyHeld = code;
            h.removeCallbacks(flyHoldStep);
            h.postDelayed(flyHoldStep, NoteFlyout.HOLD_NEXT_MS);
        } else if (!down) {
            flyHeld = -1;
            h.removeCallbacks(flyHoldStep);
        }
    }

    /** 2.40: a gamepad's left stick or hat while the flyout is open. A new push is one press of that direction. */
    boolean flyStick(float x, float y) {
        if (!fly.active || voice.active() || !showing()) { fly.stick(0f, 0f); return false; }
        final int dir = fly.stick(x, y);
        if (dir != NoteFlyout.NONE) h.post(() -> { try { act(NoteGate.FLY_UP + dir - NoteFlyout.UP); } catch (Throwable ignored) {} });
        return true;
    }

    private void expandIfNeeded() { if (!expanded) expand0(); }

    private void expand0() {
        expanded = true;
        expandedAt = SystemClock.uptimeMillis();
        store.freeze(expandedAt);
    }

    void collapse() {
        dropReply();
        fly.reset(SystemClock.uptimeMillis());
        if (!expanded && !menuOpen) return;
        expanded = false;
        menuOpen = false;
    }

    private void move(int d) {
        if (listId != null) {
            NoteModel.Note next = listHost == null ? null : listHost.listStep(d);
            if (next != null) { listId = next.id; selId = next.id; next.unread = false; hint = ""; }
            return;
        }
        ArrayList<NoteModel.Note> t = store.toasts();
        if (t.isEmpty()) return;
        int i = Math.max(0, store.indexOfToast(selId)) + d;
        i = Math.max(0, Math.min(t.size() - 1, i));
        selId = t.get(i).id;
        if (!expanded) store.rearm(SystemClock.uptimeMillis(), NoteModel.toastMs(false, false, toastSeconds()));
    }

    private void pickNeighbour(String goneId) {
        if (listId != null) return;
        ArrayList<NoteModel.Note> t = store.toasts();
        if (t.isEmpty()) { collapse(); return; }
        for (NoteModel.Note n : t) if (n.id.equals(selId)) return;
        selId = t.get(0).id;
    }

    private void remove(NoteModel.Note n, boolean delete) {
        int i = Math.max(0, store.indexOfToast(n.id));
        ArrayList<NoteModel.Note> one = new ArrayList<>();
        one.add(n);
        beginClear(one);
        if (delete) store.remove(n.id); else store.dismiss(n.id);
        ArrayList<NoteModel.Note> t = store.toasts();
        if (t.isEmpty()) collapse(); else selId = t.get(Math.min(i, t.size() - 1)).id;
        if (!expanded) store.rearm(SystemClock.uptimeMillis(), NoteModel.toastMs(false, false, toastSeconds()));
    }

    /** 2.47: DISMISS from the list: the flyout leaves and the row goes with the list's own clear animation. */
    private void listRemove(NoteModel.Note n) {
        ListHost l = listHost;
        listEnd();
        if (l != null) l.listRemove(n);
    }

    /** 2.47: the list's flyout opened something: the flyout and the control center leave. */
    private void listOpened() {
        ListHost l = listHost;
        listEnd();
        if (l != null) l.listClose();
    }

    private void open(NoteModel.Note n) {
        if (UpdatePing.isPing(n)) {   // 2.36: the new version note opens Deck's UPDATES menu
            if (listId != null) { if (openUpdatesMenu()) listOpened(); else say("VISOR COULD NOT OPEN"); return; }
            if (openUpdatesMenu()) { remove(n, false); collapse(); } else say("VISOR COULD NOT OPEN");
            return;
        }
        if (UpdateNote.isUpdate(n)) {   // 2.25: the UPDATE READY card installs instead of launching an app
            UpdateService.get(app).installNow();
            if (listId != null) { listRemove(n); return; }
            remove(n, false);
            collapse();
            return;
        }
        boolean onTv = installed(n.pkg);
        if (OpenPlan.ask(onTv, phoneSide(n) != null)) {   // 2.43.2: both sides have it
            tug.start(n.id);
            fly.resume(SystemClock.uptimeMillis());
            store.freeze(SystemClock.uptimeMillis());
            return;
        }
        openOn(n, onTv);
    }

    private void openOn(NoteModel.Note n, boolean onTv) {
        n.unread = false;
        if (onTv && launch(n.pkg)) {
            if (listId != null) { store.dismiss(n.id); listOpened(); return; }
            remove(n, false);
            collapse();
            return;
        }
        say(openElsewhere(n, onTv));
    }

    /** 2.43: the app can be started on this box. */
    boolean installed(String pkg) {
        try {
            if (!PsRules.plainPackage(pkg)) return false;
            PackageManager p = app.getPackageManager();
            return p.getLeanbackLaunchIntentForPackage(pkg) != null || p.getLaunchIntentForPackage(pkg) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 2.57: something waits for this phone. If it does not ask by itself soon, it is knocked. */
    private void knock(String deviceId) {
        PhoneKnockDoor door = PhoneKnockDoor.get();
        if (door != null) door.waits(deviceId);
    }

    private String pendingOpen = "";
    private final Runnable openSilent = () -> {
        if (pendingOpen.isEmpty()) return;
        pendingOpen = "";
        say(OpenPlan.SILENT);
        changed();
    };

    /** 2.43: the TV did not open the app. A phone note can ask the phone to. @return what the card says */
    String openElsewhere(NoteModel.Note n, boolean onTv) {
        int where = OpenPlan.choose(onTv, n.source == NoteModel.SRC_PHONE, n.phoneOpens);
        if (where == OpenPlan.ON_TV) return "VISOR COULD NOT OPEN IT";
        if (where == OpenPlan.NOWHERE) return OpenPlan.NOT_ON_TV;
        return askPhone(n.deviceId, n.id.substring(3), n.pkg);
    }

    private String askPhone(String deviceId, String key, String pkg) {
        ReplyOutbox.Entry e = outbox.addOpen(deviceId, key, pkg, System.currentTimeMillis());
        pendingOpen = e.id;
        knock(deviceId);
        h.removeCallbacks(openSilent);
        h.postDelayed(openSilent, OpenPlan.WAIT_MS);
        return OpenPlan.OPENING;
    }

    /** 2.43.2: {device id, note id} to ask a phone with, or null when no phone can open this note's app. */
    private String[] phoneSide(NoteModel.Note n) {
        if (n.source == NoteModel.SRC_PHONE) return n.phoneOpens ? new String[]{n.deviceId, n.id.substring(3)} : null;
        return phoneApps.get(n.pkg);
    }

    /** 2.43.2: the choice is on screen. It goes away with its flyout or when another card is selected. */
    boolean choosing() {
        if (tug.active() && !(fly.active && tug.isFor(selId))) tug.cancel();
        return tug.active();
    }

    /** 2.43.2: a key while the choice is shown. @return false for a key that leaves it and does its usual job */
    private boolean tugAct(int a, NoteModel.Note n, long now) {
        switch (a) {
            case NoteGate.FLY_LEFT: case NoteGate.FLY_RIGHT: {
                fly.lastKeyAt = now;
                int r = tug.step(a == NoteGate.FLY_LEFT ? -1 : 1);
                tugFeedback();
                if (r == TugChoice.PENDING) break;
                String[] phone = phoneSide(n);
                fly.reset(now);
                if (r == TugChoice.PHONE && phone != null) { n.unread = false; say(askPhone(phone[0], phone[1], n.pkg)); }
                else openOn(n, true);
                break;
            }
            case NoteGate.FLY_CANCEL: tug.cancel(); fly.lastKeyAt = now; break;
            case NoteGate.FLY_UP: case NoteGate.FLY_DOWN: case NoteGate.FLY_A: case NoteGate.OPEN:
            case NoteGate.PREV: case NoteGate.NEXT: fly.lastKeyAt = now; break;
            default: tug.cancel(); return false;
        }
        changed();
        return true;
    }

    /** 2.43.2: each step of the tug ticks, and pulses a gamepad when HAPTICS is on. */
    private void tugFeedback() {
        playSound(SoundMap.WHEEL_TICK);
        if (prefs.getBoolean("haptics", true) && InputTrack.gamepad()) rumble();
    }

    /** 2.36: brings Deck forward with Setup, UPDATES open. */
    boolean openUpdatesMenu() {
        return RemapRunner.deck(app, DeckCmd.NAMES[DeckCmd.OPEN_UPDATES]);
    }

    boolean launch(String pkg) {
        try {
            if (!PsRules.plainPackage(pkg)) return false;
            PsService s = PsService.live;
            if (s != null) return s.launchPackage(pkg);
            PackageManager p = app.getPackageManager();
            Intent li = p.getLeanbackLaunchIntentForPackage(pkg);
            if (li == null) li = p.getLaunchIntentForPackage(pkg);
            if (li == null) return false;
            app.startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void openList() {
        PsService s = PsService.live;
        if (s != null) { s.openNotes(); }
        else say("THE LIST IS IN THE PS MENU");
    }

    void say(String text) {
        hint = text;
        hintUntil = SystemClock.uptimeMillis() + 2500;
    }

    // ---- the per app menu on the card

    static final String[] MENU_ITEMS = {"ALWAYS WAKE", "DM AND MENTION ONLY", "NEVER WAKE", "MUTE FOR 1 HOUR", "KEEP"};

    private void menuAct(int a, NoteModel.Note n) {
        switch (a) {
            case NoteGate.PREV: menuSel = Math.max(0, menuSel - 1); break;
            case NoteGate.NEXT: menuSel = Math.min(MENU_ITEMS.length - 1, menuSel + 1); break;
            case NoteGate.OPEN: {
                NoteRules r = rules();
                switch (menuSel) {
                    case 0: r.setRule(n.pkg, NoteModel.WAKE_ALWAYS); break;
                    case 1: r.setRule(n.pkg, NoteModel.WAKE_DM); break;
                    case 2: r.setRule(n.pkg, NoteModel.WAKE_NEVER); break;
                    case 3: r.mute(n.pkg, System.currentTimeMillis()); store.removeToastsOf(n.pkg); break;
                    default: r.setKeep(n.pkg, !r.keep(n.pkg)); break;
                }
                saveRules();
                menuOpen = false;
                say(MENU_ITEMS[menuSel] + (menuSel == 4 ? (r.keep(n.pkg) ? " ON" : " OFF") : "  DONE"));
                pickNeighbour(null);
                break;
            }
            case NoteGate.COLLAPSE: case NoteGate.DISMISS: case NoteGate.MENU: menuOpen = false; break;
            default: break;
        }
        if (!menuOpen) { collapse(); store.leaveSoon(SystemClock.uptimeMillis()); }
        changed();
    }

    // ------------------------------------------------------------------ tests (Setup)

    /** PREVIEW CLEAR: three test notes, and after two seconds all of them are cleared with the chosen animation. */
    void previewClear() {
        testNote("FIRST TEST NOTE, IT WILL BE CLEARED IN A MOMENT.");
        h.postDelayed(() -> testNote("SECOND TEST NOTE WITH A LITTLE MORE TEXT TO TYPE AWAY."), 150);
        h.postDelayed(() -> testNote("THIRD TEST NOTE."), 300);
        h.postDelayed(() -> {
            try {
                beginClear(new ArrayList<>(store.toasts()));
                store.clear();
                collapse();
                changed();
            } catch (Throwable ignored) {}
        }, 2600);
    }

    /**
     * 2.32 DREAM NOTE TEST. Call right after the screensaver preview started. Three seconds later a test note arrives (the screensaver
     * should switch to the scene with the clock), and six seconds after that the cards clear (the scene should leave back to the
     * screensaver). If the screensaver is not running at the three seconds, nothing is posted and the LINK LOG says so.
     */
    void dreamNoteTest() {
        h.postDelayed(() -> {
            if (!dreamUp) { logTransition("DREAM NOTE TEST: THE SCREENSAVER WAS NOT RUNNING, NO NOTE SENT"); return; }
            logTransition("DREAM NOTE TEST: NOTE SENT");
            testNote("DREAM NOTE TEST: THE SCREENSAVER SHOULD SWITCH TO THIS SCENE.");
        }, 3000);
        h.postDelayed(() -> {
            try {
                if (!dreamUp) return;
                beginClear(new ArrayList<>(store.toasts()));
                store.clearToasts();
                collapse();
                changed();
            } catch (Throwable ignored) {}
        }, 9000);
    }

    /** 2.38 REPLY TEST NOTE: a note with a mic that sends nowhere, to try the remote mic and the speech service. */
    void replyTestNote() {
        NoteModel.Note n = testNoteBuild("OPEN THIS NOTE WITH YOUR EXPAND KEY, THEN HOLD OK.");
        n.canReply = true;
        n.replyHandle = TEST_REPLY;
        n.persistent = true;
        submit(n, "SOURCE  VISOR REPLY TEST");
    }

    /** A note made by Deck itself. wake = may wake the TV, whatever the app rules say. */
    void testNote(String text) {
        submit(testNoteBuild(text), "SOURCE  VISOR TEST\nTITLE  TEST NOTE\nTEXT  " + text);
    }

    private NoteModel.Note testNoteBuild(String text) {
        NoteModel.Note n = new NoteModel.Note(NoteModel.SRC_TV, "test|" + System.nanoTime());
        n.pkg = app.getPackageName();
        n.app = "VISOR";
        n.sender = "TEST NOTE";
        n.conv = "TEST";
        n.text = text;
        n.whenMs = System.currentTimeMillis();
        n.dm = true;
        return n;
    }

    /**
     * WAKE TEST. Gives 10 seconds to turn the TV off, then wakes the screen with the same call a note uses and
     * reports whether it came on. The CPU is kept awake for the wait with a partial wake lock.
     */
    @SuppressWarnings("deprecation")
    void wakeTest() {
        wakeResult = "WAITING 10 SECONDS: TURN THE TV OFF NOW";
        try {
            if (cpuLock == null && pm != null) { cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "deck:test"); cpuLock.setReferenceCounted(false); }
            if (cpuLock != null) cpuLock.acquire(WAKE_TEST_DELAY_MS + 12_000);
        } catch (Throwable ignored) {}
        h.postDelayed(() -> {
            try {
                final boolean before = screenOn();
                fadingOut = false;
                // 2.31: the same order as a real wake (the window, then black, then the screen), so WAKE PANEL DELAY shows here too
                if (!before) wakeStartedAt = SystemClock.uptimeMillis();
                if (overlay != null) { overlay.scene(true); if (!before) overlay.sceneFadeIn(); }
                sceneUp = true;
                wokeByDeck = !before;
                keySinceWake = false;
                acquireScreen(9000, "WAKE TEST");
                testNote("WAKE TEST: IF YOU SEE THIS, VISOR CAN WAKE THE TV.");
                h.postDelayed(() -> {
                    boolean after = screenOn();
                    wakeResult = (before ? "THE SCREEN WAS ALREADY ON, SO THIS PROVED NOTHING. TURN THE TV OFF DURING THE WAIT." :
                            (after ? "SCREEN WAS OFF, NOW ON: VISOR CAN WAKE THIS BOX. THE PICTURE STARTS " + (TransitionTiming.wakeDelayMs(wakeDelayIdx(), prefs.getBoolean("reduce", false)) / 1000) + " S AFTER THE SCREEN IS ON (WAKE PANEL DELAY)." :
                                    "SCREEN STAYED OFF. ALLOW IT WITH: adb shell appops set com.nokoding.deck TURN_SCREEN_ON allow"))
                            + (PsService.live == null ? "  (OVERLAY SERVICE IS OFF, SO NO CARD SHOWED)" : "");
                    changed();
                }, 1800);
            } catch (Throwable t) {
                wakeResult = "FAILED: " + t.getClass().getSimpleName();
            }
        }, WAKE_TEST_DELAY_MS);
    }

    /**
     * SLEEP TEST. After 5 seconds Deck plays the same path as a real sleep: the scene comes up, TRANSITION OUT plays, the scene sits
     * black for SLEEP SETTLE, then Deck asks Android to lock the screen (the accessibility LOCK SCREEN action) and reads the screen state
     * again 3 seconds later. The result stays on the row. A key in between cancels it, as it cancels a real sleep. Without the scene
     * window (the overlay is off) the lock is sent after the wait, as before 2.31.
     */
    @SuppressWarnings("deprecation")
    void sleepTest() {
        final PsService s = PsService.live;
        if (s == null) { sleepResult = "THE OVERLAY SERVICE IS OFF, SO VISOR CANNOT LOCK THE SCREEN. SEE CONTROLS, ADVANCED, PS BUTTON STATUS."; return; }
        sleepResult = "WAITING 5 SECONDS, THEN THE SLEEP TRANSITION, THEN LOCKING THE SCREEN";
        try {
            if (cpuLock == null && pm != null) { cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "deck:test"); cpuLock.setReferenceCounted(false); }
            if (cpuLock != null) cpuLock.acquire(SLEEP_TEST_DELAY_MS + SLEEP_CHECK_MS + 14_000);
        } catch (Throwable ignored) {}
        h.postDelayed(() -> {
            try {
                final boolean before = screenOn();
                final Surface o = overlay;
                if (o == null) { sendTestLock(s, before, false); return; }
                // the scene window comes up and fades out like a real sleep. fadingOut lets a key or a new note cancel it.
                sceneUp = true;
                wokeByDeck = true;
                keySinceWake = false;
                fadingOut = true;
                sleepTesting = true;
                o.scene(true);
                o.sceneFadeOut(() -> {
                    if (!fadingOut) return;
                    sleepTesting = false;
                    sendTestLock(s, before, true);
                    h.postDelayed(() -> { if (fadingOut) endScene(); }, 1500);
                });
            } catch (Throwable t) {
                sleepResult = "FAILED: " + t.getClass().getSimpleName();
            }
        }, SLEEP_TEST_DELAY_MS);
    }

    private void sendTestLock(PsService s, final boolean before, final boolean played) {
        final boolean sent = s.global(GLOBAL_LOCK_SCREEN);
        h.postDelayed(() -> {
            boolean after = screenOn();
            sleepResult = "BEFORE: " + (before ? "ON" : "OFF") + ". 3 SECONDS AFTER: " + (after ? "ON" : "OFF") + ". "
                    + (played ? "THE SLEEP TRANSITION PLAYED FIRST. " : "NO SCENE WINDOW, NO TRANSITION. ")
                    + (!sent ? "ANDROID REFUSED THE ACTION." : (after ? "LOCK SCREEN DID NOT SLEEP THIS BOX. THE TV STAYS ON AFTER A NOTE." : "LOCK SCREEN PUT THE SCREEN TO SLEEP."));
            try { if (cpuLock != null && cpuLock.isHeld()) cpuLock.release(); } catch (Throwable ignored) {}
        }, SLEEP_CHECK_MS);
    }

    /** Everything is going away (the service stopped): drop the window state and the locks. */
    void shutdown() {
        h.removeCallbacks(tick);
        wakeRun.shutdown();
        try { if (cpuLock != null && cpuLock.isHeld()) cpuLock.release(); } catch (Throwable ignored) {}
        releaseSounds();
    }
}
