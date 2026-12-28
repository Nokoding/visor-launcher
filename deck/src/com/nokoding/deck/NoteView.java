package com.nokoding.deck;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.TextPaint;
import android.view.View;

import java.util.HashMap;
import java.util.TimeZone;

/**
 * 2.23: draws the notification cards. One class, three looks:
 * a toast stack in a corner over any app (transparent window), the expanded card, and the NOTE SCENE, which is
 * the stack on the right half and the filled clock on the left half (full screen, solid or over the screensaver).
 *
 * Built for a box with 1.4 GB of RAM: text is measured and wrapped only when the hub's version changes, paints
 * and paths are made once, the clock is drawn into one cached bitmap once a minute, and a frame allocates nothing.
 * Reduce effects: cards fade in and nothing slides, and the progress slivers update four times a second.
 */
@SuppressLint("ViewConstructor")
final class NoteView extends View {
    private static final int MAX_SLOTS = NoteModel.MAX_STACK;
    private static final long APPEAR_MS = 220;

    private final NoteHub hub;
    private boolean scene, solid, reduce;
    // 2.47: the same card and flyout drawn inside the control center, over the row of one note of its list
    private boolean listMode;
    private float anchorX, anchorY, seenX, seenY;
    private final float[] placed = new float[2];
    private int seenVersion = -1;

    private static final class Slot {
        NoteModel.Note note;
        String id = "";
        String app = "", sender = "", time = "", tag = "", subText = "";
        Bitmap avatar;
        final String[] lines = new String[6];
        int lineCount;
        Bitmap icon;
        long born;
        final Path shape = new Path();
        float sx = -1, sy, sw, sh;
        /** 2.31: where the card was before the others left, for closing up. NaN when it did not move. */
        float fromY = Float.NaN;
        /** 2.43: what the timer fill showed last, so a leaving card keeps it while it fades. */
        float frac = -1f;
    }

    private final Slot[] slots = new Slot[MAX_SLOTS];
    private int count, selIndex;
    private final float[] rects = new float[MAX_SLOTS * 4], exp = new float[4];
    private final HashMap<String, Bitmap> icons = new HashMap<>();

    // 2.31 CLEAR ANIMATION: the cards that just left are drawn again as ghosts while they fade, rise and type their text away
    private final Slot[] ghosts = new Slot[MAX_SLOTS];
    private final float[] gRects = new float[MAX_SLOTS * 4];
    private int ghostCount;
    private final String[] prevIds = new String[MAX_SLOTS];
    private final float[] prevYs = new float[MAX_SLOTS];
    private int prevCount;
    private final int[] vis = new int[2];
    /** What drawCard shows of the title and the two body lines while a ghost is typed away. -1 means all of it. */
    private int limTitle = -1, limLine0 = -1, limLine1 = -1;
    private boolean caretOn;

    private final TextPaint appP, nameP, textP, timeP, hintP, chipP, bigP;
    private final Paint fill = Ui.fill(), edge = Ui.stroke(2), accent = Ui.fill(), bar = Ui.fill(), bracket = Ui.stroke(3), scrim = Ui.fill(), bmpP = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), chipFill = Ui.fill();
        private final String[] wrapOut = new String[6];

    // the filled clock, cached
    private Bitmap clockBmp;
    private Canvas clockCanvas;
    private int clockKey = -1;
    private final float[] clockBox = new float[4];
    private final NoteClock clock = new NoteClock();

    // 2.23.1 the FLYOUT. 2.37: the card itself tilts on two springs toward the previewed direction, like a home
    // tile, and moves inward when the arrows need room. One line of text in the middle names the action.
    private static final float TILT_X_DEG = 14f, TILT_Y_DEG = 9f;
    private final Spring tiltX = new Spring(null, 260f, 0.48f, 0.002f), tiltY = new Spring(null, 260f, 0.48f, 0.002f);
    private final Spring nudgeX = new Spring(null, 240f, 1f, 0.2f), nudgeY = new Spring(null, 240f, 1f, 0.2f);
    private final Spring tugX = new Spring(null, 200f, 0.8f, 0.002f);
    private final Camera tiltCam = new Camera();
    private final Matrix flyMatrix = new Matrix();
    private final Path flyPath = new Path();
    private final float[] flyTarget = new float[2], flySide = new float[2], flyLay = new float[10], flyNudge = new float[2];
    private final CrossText flyText = new CrossText();
    private final Paint flyP = Ui.text(Ui.COND_B, 44);
    private String flyId = "";
    private long flyFrame, flyOpenedAt;
    private float arrowFit = 1f;
    private boolean flyShown, flyMoving;
    // 2.34 flyout arrows: outside the card edge, a bar and a chevron per direction, on their own clock
    private final FlyoutArrowTiming arrowT = new FlyoutArrowTiming();
    private final Paint arrowP = Ui.fill();
    private final float[] arrowPt = new float[2], arrowEdge = new float[2], arrowCard = new float[4];
    private boolean flyWasActive, arrowCardKnown;

    // 2.38 NOTE STYLE DISCORD: its own paints, the look is fixed and does not follow the theme
    private boolean discord;
    private final TextPaint dName, dSub, dText;
    private final Paint dFill = Ui.fill(), dEdge = Ui.stroke(1);
    private final Path dCircle = new Path();
    private final float[] dPt = new float[3];
    // 2.38 voice reply: the hint swap on the flyout and the listening panel inside the card
    private long hintWaitMs = -1;
    private boolean draining;
    private final CrossText voiceTitle = new CrossText();
    private final Paint micP = Ui.fill();
    private final TextPaint voiceP, voiceSmall;
    private final String[] voiceLines = new String[8];
    private int voiceLineCount, voiceState;
    private String voiceId = "", voiceText = "", voiceWrapped;
    private float voiceWrapWidth;
    private long voiceSince;

    // 2.23.1: the black layer of the wake scene (fade in on wake, fade to black before the sleep)
    private final SceneFade fade = new SceneFade();
    private Runnable fadeDone;
    // 2.28: the other transition styles, and the leave transition (scene out to the system)
    private final TransitionRun trans = new TransitionRun();
    // 2.31: the gate in front of the wake transition (waits for the screen, then WAKE PANEL DELAY for the TV panel)
    private final TransitionTimingGate gate = new TransitionTimingGate();
    private final TransitionDraw tdraw = new TransitionDraw();
    private int tw, th;
    private long tnow;
    private boolean bodyMore;
    private final TransitionDraw.Content bodyDrawer = c -> bodyMore |= drawBody(c, tw, th, tnow);
    private final Runnable alphaTick = new Runnable() {
        @Override public void run() {
            if (!trans.active() || !trans.fadeView()) { setAlpha(1f); return; }
            float p = trans.progress(SystemClock.uptimeMillis(), true);
            float e = TransitionMath.ease(p);
            setAlpha(trans.in() ? e : 1f - e);
            if (p < 1f) postOnAnimation(this); else if (trans.in()) setAlpha(1f);
        }
    };
    /** 2.32: the style the last handoff chose (for the LINK LOG line). */
    int lastHandoffStyle = TransitionStyle.FADE;
    private final Runnable fireDone = () -> {
        Runnable d = fadeDone;
        fadeDone = null;
        if (d != null) d.run();
    };

    NoteView(Context c, NoteHub hub) {
        super(c);
        this.hub = hub;
        appP = tp(Ui.MONO, 19);
        nameP = tp(Ui.HEAD_M, 30);
        textP = tp(Ui.COND, 25);
        timeP = tp(Ui.MONO, 19);
        hintP = tp(Ui.MONO, 18);
        chipP = tp(Ui.MONO_B, 18);
        bigP = tp(Ui.COND, 31);
        dName = tp(Ui.HEAD_M, DiscordLayout.NAME_SIZE);
        dSub = tp(Ui.COND, DiscordLayout.SUB_SIZE);
        dText = tp(Ui.COND, DiscordLayout.TEXT_SIZE);
        dName.setFakeBoldText(true);
        dName.setColor(DiscordLayout.NAME);
        dSub.setColor(DiscordLayout.SUB);
        dText.setColor(DiscordLayout.TEXT);
        voiceP = tp(Ui.COND, 29);
        voiceSmall = tp(Ui.MONO, 18);
        for (int i = 0; i < MAX_SLOTS; i++) { slots[i] = new Slot(); ghosts[i] = new Slot(); }
        setWillNotDraw(false);
        themeChanged();
    }

    private static TextPaint tp(android.graphics.Typeface tf, float design) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(tf);
        p.setTextSize(Ui.px(design));
        return p;
    }

    @Override public boolean hasOverlappingRendering() { return false; }

    void themeChanged() {
        Ui.Theme t = Ui.T;
        appP.setColor(t.dim);
        timeP.setColor(t.dim);
        hintP.setColor(t.dim);
        nameP.setColor(t.text);
        textP.setColor(Ui.alpha(t.text, 0.88f));
        bigP.setColor(Ui.alpha(t.text, 0.92f));
        chipP.setColor(t.bg0);
        accent.setColor(t.a);
        bar.setColor(t.a);
        edge.setColor(Ui.alpha(t.a, 0.85f));
        edge.setStrokeWidth(Math.max(1f, Ui.px(2)));
        bracket.setColor(Ui.alpha(t.a, 0.8f));
        bracket.setStrokeWidth(Math.max(2f, Ui.px(3)));
        bracket.setStrokeCap(Paint.Cap.SQUARE);
        chipFill.setColor(t.a);
        scrim.setColor(0x99000000);
        clockKey = -1;
        invalidate();
    }

    /** scene: the NOTE SCENE look. solid: its own background (the wake scene); false lets the screensaver show through. */
    void setScene(boolean scene, boolean solid) {
        if (this.scene == scene && this.solid == solid) return;
        this.scene = scene;
        this.solid = solid;
        seenVersion = -1;
        if (!scene) { freeClock(); fade.cancel(); trans.cancel(); gate.cancel(); setAlpha(1f); }
        invalidate();
    }

    void refresh() {
        seenVersion = -1;
        invalidate();
    }

    private boolean reduceNow() { return hub.prefs.getBoolean("reduce", false); }

    /** The wake scene starts black. The layer fades away when the screen is on (instant with Reduce effects). */
    void fadeIn() {
        if (gate.holding() && (fade.hold() || trans.hold())) return;   // 2.31: a second wake request keeps the first delay
        boolean r = reduceNow();
        long now = SystemClock.uptimeMillis();
        long delay = TransitionTiming.wakeDelayMs(hub.wakeDelayIdx(), r);
        long ceil = TransitionTiming.holdCeilingMs(delay);
        int st = hub.transitionStyle(TransitionStyle.WAKE, r);
        long ms = TransitionStyle.durationMs(st, TransitionStyle.WAKE, r);
        if (r) gate.cancel(); else gate.begin(now, delay);
        if (st == TransitionStyle.FADE || ms <= 0) {
            trans.cancel();
            fade.startIn(now, r, ceil);
        } else {
            fade.cancel();
            trans.startIn(now, st, ms, TransitionStyle.PICKER.seed(), ceil);
        }
        invalidate();
    }

    /** 2.31: a key arrived while the scene waits for the TV panel: the user sees a picture, so the transition starts now. */
    void skipDelay() {
        gate.skip(SystemClock.uptimeMillis());
        postInvalidate();
    }

    /** Fades to black, then runs done (at once with Reduce effects). The wait is by time, so it never depends on frames. */
    void fadeOut(Runnable done) {
        boolean r = reduceNow();
        int st = hub.transitionStyle(TransitionStyle.SLEEP, r);
        long ms = TransitionStyle.durationMs(st, TransitionStyle.SLEEP, r);
        fadeDone = done;
        gate.cancel();
        long wait;
        if (st == TransitionStyle.FADE || ms <= 0) {
            trans.cancel();
            fade.startOut(SystemClock.uptimeMillis(), r);
            wait = SceneFade.outWaitMs(r);
        } else {
            fade.cancel();
            trans.startOut(SystemClock.uptimeMillis(), st, TransitionStyle.SLEEP, ms, TransitionStyle.PICKER.seed());
            wait = ms;
        }
        removeCallbacks(fireDone);
        // 2.31: the transition plays out fully, the scene sits black for SLEEP SETTLE, then the lock action runs
        postDelayed(fireDone, TransitionTiming.lockAfterMs(wait, TransitionTiming.settleMs(hub.sleepSettleIdx(), r)));
        invalidate();
    }

    /** 2.28: the scene leaves for the system with the chosen style, then runs done. Without motion done runs at once. */
    void leave(Runnable done) {
        boolean r = reduceNow();
        int st = hub.transitionStyle(TransitionStyle.LEAVE, r);
        long ms = TransitionStyle.durationMs(st, TransitionStyle.LEAVE, r);
        fadeDone = done;
        gate.cancel();
        if (ms <= 0) { post(fireDone); return; }
        fade.cancel();
        trans.startOut(SystemClock.uptimeMillis(), st, TransitionStyle.LEAVE, ms, TransitionStyle.PICKER.seed());
        removeCallbacks(fireDone);
        postDelayed(fireDone, ms + 40);
        if (trans.fadeLeave()) postOnAnimation(alphaTick);
        invalidate();
    }

    /**
     * 2.32: the scene comes in over the running screensaver, in the TRANSITION style. The view must already be visible with setScene(true, false).
     * @return how long it takes in ms, 0 when it is instant (Reduce effects)
     */
    long handoffIn() {
        boolean r = reduceNow();
        int st = hub.handoffStyle(true, r);
        long ms = SceneHandoffPlan.inMs(st, r);
        lastHandoffStyle = st;
        fade.cancel();
        gate.cancel();
        if (ms <= 0) { trans.cancel(); setAlpha(1f); invalidate(); return 0; }
        trans.startInOver(SystemClock.uptimeMillis(), st, ms, TransitionStyle.PICKER.seed());
        if (trans.fadeView()) { setAlpha(0f); postOnAnimation(alphaTick); }
        invalidate();
        return ms;
    }

    /**
     * 2.32: the scene leaves back to the screensaver, in the TRANSITION OUT style (the clear surround, so the screensaver shows through),
     * then runs done. @return how long it takes in ms, 0 when done runs at once.
     */
    long handoffOut(Runnable done) {
        boolean r = reduceNow();
        int st = hub.handoffStyle(false, r);
        long ms = SceneHandoffPlan.outMs(st, r);
        lastHandoffStyle = st;
        fadeDone = done;
        gate.cancel();
        if (ms <= 0) { post(fireDone); return 0; }
        fade.cancel();
        trans.startOut(SystemClock.uptimeMillis(), st, TransitionStyle.LEAVE, ms, TransitionStyle.PICKER.seed());
        removeCallbacks(fireDone);
        postDelayed(fireDone, ms + 40);
        if (trans.fadeView()) postOnAnimation(alphaTick);
        invalidate();
        return ms;
    }

    void fadeCancel() {
        fade.cancel();
        trans.cancel();
        gate.cancel();
        setAlpha(1f);
        fadeDone = null;
        removeCallbacks(fireDone);
        invalidate();
    }

    /** Frees the clock bitmap and the icons. */
    void release() {
        removeCallbacks(fireDone);
        fadeDone = null;
        freeClock();
        for (Bitmap b : icons.values()) if (b != null) b.recycle();
        icons.clear();
        for (Slot s : slots) { s.icon = null; s.note = null; s.id = ""; }
        count = 0;
    }

    private void freeClock() {
        Bitmap b = clockBmp;
        clockBmp = null;
        clockCanvas = null;
        clockKey = -1;
        if (b != null) b.recycle();
    }

    // ------------------------------------------------------------------ preparing (only when something changed)

    private void rebuild(int w, int h) {
        reduce = hub.prefs.getBoolean("reduce", false);
        discord = hub.discordStyle();
        boolean is24 = hub.prefs.getBoolean("clock24", false);
        long off = TimeZone.getDefault().getOffset(System.currentTimeMillis());
        java.util.ArrayList<NoteModel.Note> list;
        if (listMode) {
            list = new java.util.ArrayList<>(1);
            NoteModel.Note one = hub.listNote();
            if (one != null) list.add(one);
        } else list = hub.store.toasts();
        int n = Math.min(MAX_SLOTS, list.size());
        collectGhosts(list);
        // keep the birth time of a card that was already there
        Slot[] old = new Slot[MAX_SLOTS];
        System.arraycopy(slots, 0, old, 0, MAX_SLOTS);
        Slot[] next = new Slot[MAX_SLOTS];
        boolean[] used = new boolean[MAX_SLOTS];
        long now = SystemClock.uptimeMillis();
        int[] pickOf = new int[n];
        for (int i = 0; i < n; i++) {
            pickOf[i] = -1;
            for (int k = 0; k < MAX_SLOTS; k++) if (!used[k] && old[k].id.equals(list.get(i).id)) { pickOf[i] = k; used[k] = true; break; }
        }
        for (int i = 0; i < n; i++) {
            if (pickOf[i] >= 0) continue;
            for (int k = 0; k < MAX_SLOTS; k++) if (!used[k]) { pickOf[i] = k; used[k] = true; break; }
        }
        for (int i = 0; i < n; i++) {
            NoteModel.Note note = list.get(i);
            Slot s = old[pickOf[i]];
            next[i] = s;
            if (!s.id.equals(note.id)) { s.born = now; s.sx = -1; }
            s.id = note.id;
            s.note = note;
            s.app = (note.app.isEmpty() ? note.pkg : note.app).toUpperCase(java.util.Locale.ROOT);
            s.sender = note.sender;
            s.time = NoteModel.timeText(note.whenMs, off, is24);
            s.tag = note.call ? "CALL" : (note.kind() == NoteModel.MENTION ? "MENTION" : (note.kind() == NoteModel.DM ? "DM" : (note.persistent ? "PINNED" : "")));
            s.icon = icon(note.pkg);
            s.avatar = note.avatar instanceof Bitmap ? (Bitmap) note.avatar : null;
            s.subText = DiscordLayout.subLine(note.sub, note.conv, note.sender);
        }
        int j = n;
        for (int k = 0; k < MAX_SLOTS; k++) if (!used[k]) next[j++] = old[k];
        System.arraycopy(next, 0, slots, 0, MAX_SLOTS);
        count = n;
        selIndex = Math.max(0, hub.store.indexOfToast(hub.selId));
        if (selIndex >= n) selIndex = 0;
        float u = Ui.u;
        if (discord) {
            if (scene) DiscordLayout.sceneCards(w, h, u, n, rects); else DiscordLayout.toastCards(h, u, hub.bottom(), n, rects);
        } else if (scene) NoteScene.sceneCards(w, h, u, n, rects);
        else NoteScene.toastCards(w, h, u, hub.bottom(), n, rects);
        // 2.46: the AirPlay code card has the corner while it is up, the toasts move past it
        float room = scene || listMode ? 0 : CodeBoard.cardRoom() * u;
        if (room > 0) for (int i = 0; i < n; i++) rects[i * 4 + 1] += hub.bottom() ? -room : room;
        NoteScene.expandedCard(w, h, u, hub.bottom(), scene, exp);
        if (discord && !scene) exp[0] = DiscordLayout.MARGIN * u;
        if (listMode && n > 0) {
            NoteListPlan.place(w, h, rects[2], rects[3], anchorX, anchorY, NoteScene.TOAST_MARGIN * u, placed);
            rects[0] = placed[0];
            rects[1] = placed[1];
            NoteListPlan.place(w, h, exp[2], exp[3], anchorX, anchorY, NoteScene.TOAST_MARGIN * u, placed);
            exp[0] = placed[0];
            exp[1] = placed[1];
            seenX = anchorX;
            seenY = anchorY;
        }
        for (int i = 0; i < n; i++) {
            Slot s = slots[i];
            float cw = rects[i * 4 + 2];
            s.lineCount = discord ? wrap(s.note.text, dText, DiscordLayout.textWidth(cw, u), 2, s.lines)
                    : wrap(s.note.text, textP, cw - Ui.px(18 + 72 + 18 + 18), 2, s.lines);
            s.sx = -1;
        }
        // the expanded card wraps the selected note wider
        if (n > 0 && hub.expanded) {
            Slot s = slots[selIndex];
            s.lineCount = wrap(s.note.text, bigP, exp[2] - Ui.px(48), 6, s.lines);
        }
        // 2.31: the cards that stay start from where they were, and close up while the others leave
        for (int i = 0; i < n; i++) {
            Slot s = slots[i];
            s.fromY = Float.NaN;
            if (hub.clear.active(now)) for (int k = 0; k < prevCount; k++) if (prevIds[k] != null && prevIds[k].equals(s.id)) { s.fromY = prevYs[k]; break; }
        }
        seenVersion = hub.version;
    }

    /** Copies the cards that left through a dismiss into ghosts, and remembers where the others were. Runs before the slots change. */
    private void collectGhosts(java.util.ArrayList<NoteModel.Note> list) {
        long now = SystemClock.uptimeMillis();
        if (listMode || !hub.clear.active(now)) { ghostCount = 0; prevCount = 0; return; }
        prevCount = 0;
        for (int k = 0; k < count; k++) {
            Slot o = slots[k];
            boolean still = false;
            for (NoteModel.Note nn : list) if (nn.id.equals(o.id)) { still = true; break; }
            if (still) { prevIds[prevCount] = o.id; prevYs[prevCount] = rects[k * 4 + 1]; prevCount++; continue; }
            if (!hub.clearHas(o.id) || ghostCount >= MAX_SLOTS) continue;
            boolean have = false;
            for (int g = 0; g < ghostCount; g++) if (ghosts[g].id.equals(o.id)) { have = true; break; }
            if (have) continue;
            Slot g = ghosts[ghostCount];
            g.subText = o.subText; g.avatar = o.avatar;
            g.note = o.note; g.id = o.id; g.app = o.app; g.sender = o.sender; g.time = o.time; g.tag = o.tag; g.icon = o.icon;
            g.lineCount = o.lineCount;
            g.frac = o.frac;
            System.arraycopy(o.lines, 0, g.lines, 0, o.lines.length);
            g.sx = -1;
            System.arraycopy(rects, k * 4, gRects, ghostCount * 4, 4);
            ghostCount++;
        }
    }

    /** Greedy word wrap into at most max lines; the last line gets an ellipsis when text is left over. @return lines written */
    private int wrap(String s, TextPaint p, float width, int max, String[] out) {
        int n = 0, i = 0, len = s.length();
        while (i < len && n < max) {
            while (i < len && s.charAt(i) == ' ') i++;
            if (i >= len) break;
            int fitN = p.breakText(s, i, len, true, width, null);
            if (fitN <= 0) fitN = 1;
            int end = i + fitN;
            if (end < len && s.charAt(end) != ' ') {
                int sp = s.lastIndexOf(' ', end - 1);
                if (sp > i) end = sp;
            }
            if (n == max - 1 && end < len) {
                out[n++] = ellipsize(s.substring(i), p, width);
                return n;
            }
            out[n++] = s.substring(i, end).trim();
            i = end;
        }
        return n;
    }

    private String ellipsize(String s, TextPaint p, float width) {
        float dots = p.measureText("...");
        int fitN = p.breakText(s, 0, s.length(), true, Math.max(1, width - dots), null);
        return fitN >= s.length() ? s : s.substring(0, Math.max(0, fitN)).trim() + "...";
    }

    private String cut(String s, TextPaint p, float width) {
        if (p.measureText(s) <= width) return s;
        return ellipsize(s, p, width);
    }

    @SuppressWarnings("deprecation")
    private Bitmap icon(String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        if (icons.containsKey(pkg)) return icons.get(pkg);
        if (icons.size() > 14) { for (Bitmap b : icons.values()) if (b != null) b.recycle(); icons.clear(); }
        Bitmap out = null;
        try {
            PackageManager pm = getContext().getPackageManager();
            Drawable d = pm.getApplicationIcon(pkg);
            int sz = Math.max(32, Math.round(Ui.px(72)));
            out = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            d.setBounds(0, 0, sz, sz);
            d.draw(c);
        } catch (Throwable t) {
            out = null;
        }
        icons.put(pkg, out);
        return out;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (seenVersion != hub.version) {
            rebuild(w, h);
            for (int i = 0; i < count; i++) hub.drawn(slots[i].id);   // 2.29: the LATENCY line ends when a card is drawn
        }
        long now = SystemClock.uptimeMillis();
        boolean more;
        hintWaitMs = -1;
        if (scene && !gate.holding()) {   // 2.31: not while it holds, each hold frame would leave a one minute timer behind
            long wall = System.currentTimeMillis();
            postInvalidateDelayed(Math.max(250, 60000 - wall % 60000 + 60));
        }
        if (trans.active()) {
            // 2.28: a transition draws the scene through its own mask
            float p = trans.progress(now, gate.ready(now, hub.screenOn()));
            tw = w; th = h; tnow = now; bodyMore = false;
            tdraw.draw(c, w, h, now, trans, p, false, bodyDrawer);
            more = bodyMore;
            // 2.31: while it holds (black, waiting for the screen and the TV panel) nothing animates, so it looks again by time only
            if (trans.hold()) { postInvalidateDelayed(Math.max(16, gate.nextCheckMs(now))); return; }
            if (trans.running()) { postInvalidateOnAnimation(); return; }
        } else {
            float ba = fade.alpha(now, gate.ready(now, hub.screenOn()));
            if (fade.hold()) {   // 2.31: black only, drawn every 100 ms to 1 s while it waits for the screen and the TV panel
                c.drawColor(0xFF000000);
                postInvalidateDelayed(Math.max(16, gate.nextCheckMs(now)));
                return;
            }
            more = drawBody(c, w, h, now);
            if (ba > 0f) c.drawColor(Math.min(255, Math.round(ba * 255f)) << 24);
            if (fade.running()) { postInvalidateOnAnimation(); return; }
        }
        if (hub.clear.active(now)) postInvalidateOnAnimation();   // 2.31: the clear animation runs at the frame rate
        else if (flyMoving && !reduce) postInvalidateOnAnimation();
        else if (hintWaitMs == 0) postInvalidateOnAnimation();   // 2.38: the pulsing mic
        else if (draining) postInvalidateDelayed(reduce ? NoteDrain.FRAME_REDUCED_MS : NoteDrain.FRAME_MS);   // 2.43: the drain
        else if (hintWaitMs > 0 && (!more || hintWaitMs < 66)) postInvalidateDelayed(hintWaitMs);
        else if (more) postInvalidateDelayed(reduce ? 250 : 66);
    }

    /**
     * 2.47: draws the list's flyout into the control center's canvas. The view is never attached, it only draws. The card
     * sits with its middle at cx, cy. With live false (the flyout is leaving) it keeps what it drew last.
     * @return ms until the next frame it needs: 0 for the next one, -1 for none
     */
    long paintList(Canvas c, int w, int h, float cx, float cy, boolean live) {
        listMode = true;
        if (getWidth() != w || getHeight() != h) { layout(0, 0, w, h); seenVersion = -1; }
        if (live) {
            anchorX = cx;
            anchorY = cy;
            if (seenVersion != hub.version || seenX != cx || seenY != cy) rebuild(w, h);
        }
        long now = SystemClock.uptimeMillis();
        hintWaitMs = -1;
        boolean more = drawBody(c, w, h, now);
        if ((flyMoving && !reduce) || hintWaitMs == 0) return 0;
        if (hintWaitMs > 0 && (!more || hintWaitMs < 66)) return hintWaitMs;
        for (int i = 0; i < count; i++) if (appear(slots[i], now) < 1f) return 0;
        return more ? (reduce ? 250 : 66) : -1;
    }

    /** The card's box as last drawn: left, top, width, height. For the fade layer of the list's flyout. */
    void cardBounds(float[] out) {
        boolean big = hub.expanded;
        out[0] = big ? exp[0] : rects[0];
        out[1] = big ? exp[1] : rects[1];
        out[2] = big ? exp[2] : rects[2];
        out[3] = big ? exp[3] : rects[3];
    }

    /** The scene or the toast stack, without any transition. @return true when something still moves or counts down */
    private boolean drawBody(Canvas c, int w, int h, long now) {
        boolean more = false;
        draining = false;
        if (scene) {
            if (solid) c.drawColor(Ui.T.bg0); else c.drawRect(0, 0, w, h, scrim);
            drawClock(c, w, h);
        }
        flyMoving = false;
        if (count > 0 && hub.expanded) more = drawExpanded(c, now, w, h);
        else if (count > 0 || ghostCount > 0 || arrowT.isOn()) more = drawStack(c, now);   // 2.37: arrows fade out even when their card was the last
        return more;
    }

    private float appear(Slot s, long now) {
        float t = (now - s.born) / (float) APPEAR_MS;
        return t >= 1f ? 1f : (t < 0f ? 0f : 1f - (1f - t) * (1f - t));
    }

    /** The collapsed stack. @return true when something still moves or counts down */
    private boolean drawStack(Canvas c, long now) {
        boolean more = false;
        boolean padLast = InputTrack.gamepad();
        boolean cardMoving = stepFly(now);
        boolean clearOn = hub.clear.active(now);
        if (clearOn) {
            more = true;
            for (int g = 0; g < ghostCount; g++) drawGhost(c, g, now);
        } else if (ghostCount > 0 || prevCount > 0) {
            ghostCount = 0;
            prevCount = 0;
            hub.clearEnded();
        }
        for (int i = 0; i < count; i++) {
            Slot s = slots[i];
            float x = rects[i * 4], y = rects[i * 4 + 1], w = rects[i * 4 + 2], hh = rects[i * 4 + 3];
            if (clearOn && s.fromY == s.fromY) y = hub.clear.closeY(now, s.fromY, y);
            float a = appear(s, now);
            if (a < 1f) more = true;
            float slide = reduce ? 0f : (discord && !scene ? DiscordLayout.slide(a, x, w) : (1f - a) * Ui.px(70));
            boolean sel = i == selIndex && (padLast && count > 1);
            boolean moved = pushFly(c, s.id, x + slide, y, w, hh);
            s.frac = listMode ? 0f : NoteDrain.fraction(s.note.shownUntil, s.note.shownFrom, s.note.pausedFrac, now);
            drawCard(c, s, x + slide, y, w, hh, a, sel, !listMode && (i == 0 || sel) && !(hub.fly.active && i == selIndex), now, false);
            if (i == selIndex) drawFlyCard(c, s, x + slide, y, w, hh, now);
            if (moved) c.restore();
            if (!listMode && s.note.shownUntil > 0) more = draining = true;
        }
        if (count > 0 && !hub.hint.isEmpty()) drawHintLine(c, rects[0], rects[1] + rects[3] + Ui.px(8), rects[2]);
        boolean arrowsMoving = drawFlyArrows(c, now);
        flyMoving = cardMoving || arrowsMoving || flyText.running(now) || (!hub.fly.active && hub.fly.closing(now));
        if (flyMoving) more = true;
        return more;
    }

    private void drawHintLine(Canvas c, float x, float y, float w) {
        hintP.setColor(Ui.T.a);
        c.drawText(cut(hub.hint, hintP, w), x, y + Ui.px(20), hintP);
        hintP.setColor(Ui.T.dim);
    }

    /** One collapsed card. */
    private void drawCard(Canvas c, Slot s, float x, float y, float w, float hh, float a, boolean selected, boolean keyChip, long now, boolean big) {
        if (s.sx != x || s.sy != y || s.sw != w || s.sh != hh) {
            if (discord) {
                s.shape.rewind();
                rf.set(x, y, x + w, y + hh);
                s.shape.addRoundRect(rf, Ui.px(DiscordLayout.RADIUS), Ui.px(DiscordLayout.RADIUS), Path.Direction.CW);
            } else Ui.cut(s.shape, x, y, x + w, y + hh, Ui.px(22), Ui.px(8));
            s.sx = x; s.sy = y; s.sw = w; s.sh = hh;
        }
        Ui.Theme t = Ui.T;
        if (discord) { drawDiscord(c, s, x, y, w, hh, a, selected, keyChip); return; }
        fill.setColor(Ui.alpha(t.panel, 0.96f * a));
        c.drawPath(s.shape, fill);
        drawDrain(c, s, x, y, w, hh, a);
        edge.setColor(Ui.alpha(selected ? t.b : t.a, (selected ? 1f : 0.85f) * a));
        edge.setStrokeWidth(Math.max(1f, Ui.px(selected ? 3 : 2)));
        c.drawPath(s.shape, edge);
        float pad = Ui.px(18), isz = Ui.px(72);
        drawIcon(c, s, x + pad, y + pad + Ui.px(6), isz, a);
        float tx = x + pad + isz + Ui.px(18), right = x + w - pad;
        appP.setAlpha(Math.round(255 * a));
        timeP.setAlpha(Math.round(255 * a));
        nameP.setAlpha(Math.round(255 * a));
        textP.setAlpha(Math.round(255 * a * 0.88f));
        // app label, then the tag
        String head = s.tag.isEmpty() ? s.app : s.app + "  " + s.tag;
        float tw = timeP.measureText(s.time);
        c.drawText(cut(head, appP, right - tx - tw - Ui.px(12)), tx, y + Ui.px(34), appP);
        c.drawText(s.time, right - tw, y + Ui.px(34), timeP);
        if (limTitle >= 0) {
            int e = Math.min(limTitle, s.sender.length());
            c.drawText(s.sender, 0, e, tx, y + Ui.px(70), nameP);
            if (caretOn && limLine0 <= 0) drawCaret(c, tx + nameP.measureText(s.sender, 0, e), y + Ui.px(70), nameP, a);
        } else {
            c.drawText(cut(s.sender, nameP, right - tx), tx, y + Ui.px(70), nameP);
        }
        for (int i = 0; i < s.lineCount && i < 2; i++) {
            if (limTitle >= 0) {
                int lim = i == 0 ? limLine0 : limLine1, e = Math.min(Math.max(0, lim), s.lines[i].length());
                c.drawText(s.lines[i], 0, e, tx, y + Ui.px(102 + i * 28), textP);
                if (caretOn && e > 0 && e == lim && (i == 1 || limLine1 <= 0)) drawCaret(c, tx + textP.measureText(s.lines[i], 0, e), y + Ui.px(102 + i * 28), textP, a);
            } else {
                c.drawText(s.lines[i], tx, y + Ui.px(102 + i * 28), textP);
            }
        }
        appP.setAlpha(255); timeP.setAlpha(255); nameP.setAlpha(255); textP.setAlpha(224);
        if (keyChip) drawKeyChip(c, x + w - pad, y + hh - Ui.px(16), a, s.note);
    }

    /** 2.43: the time left, as a faint fill of the card itself, under everything else, emptying toward the left. */
    private void drawDrain(Canvas c, Slot s, float x, float y, float w, float hh, float a) {
        if (s.frac <= 0f) return;
        bar.setColor(Ui.alpha(Ui.T.a, NoteDrain.ALPHA * a));
        c.save();
        c.clipPath(s.shape);
        c.drawRect(x, y, NoteDrain.right(x, w, s.frac), y + hh, bar);
        c.restore();
    }

    /** 2.38: one card that looks like the Discord overlay notification: dark, round avatar, app badge in the corner. */
    private void drawDiscord(Canvas c, Slot s, float x, float y, float w, float hh, float a, boolean selected, boolean keyChip) {
        float u = Ui.u;
        dFill.setColor(DiscordLayout.BG);
        dFill.setAlpha(Math.round((DiscordLayout.BG >>> 24) * a));
        c.drawPath(s.shape, dFill);
        drawDrain(c, s, x, y, w, hh, a);
        dEdge.setStrokeWidth(Math.max(1f, Ui.px(selected ? 3 : 1)));
        dEdge.setColor(selected ? DiscordLayout.BLURPLE : DiscordLayout.BORDER);
        dEdge.setAlpha(Math.round((selected ? 255 : DiscordLayout.BORDER >>> 24) * a));
        c.drawPath(s.shape, dEdge);
        DiscordLayout.avatar(x, y, hh, u, dPt);
        drawRound(c, s, s.avatar != null ? s.avatar : s.icon, dPt[0], dPt[1], dPt[2], a);
        float tx = DiscordLayout.textLeft(x, u), right = DiscordLayout.textRight(x, w, u);
        DiscordLayout.badge(x, y, w, u, dPt);
        float bx = dPt[0], by = dPt[1], bs = dPt[2];
        if (s.icon != null) {
            bmpP.setAlpha(Math.round(255 * a));
            rf.set(bx, by, bx + bs, by + bs);
            c.drawBitmap(s.icon, null, rf, bmpP);
        } else {
            dFill.setColor(DiscordLayout.BLURPLE);
            dFill.setAlpha(Math.round(255 * a));
            rect(c, bx, by, bx + bs, by + bs, dFill);
        }
        float nameRight = DiscordLayout.nameRight(x, w, u);
        if (keyChip) {
            float chipRight = bx - Ui.px(12);
            drawKeyChip(c, chipRight, y + Ui.px(40), a, s.note);
            String k = InputTrack.gamepad() ? "PS" : hub.expandLabel();
            nameRight = chipRight - chipP.measureText(k) - hintP.measureText("ACTIONS") - Ui.px(40);
            if (hub.replyHint(s.note)) nameRight -= Ui.px(30);
        }
        int alpha = Math.round(255 * a);
        dName.setAlpha(alpha);
        dSub.setAlpha(alpha);
        dText.setAlpha(alpha);
        boolean hasSub = !s.subText.isEmpty();
        float nameY = y + Ui.px(DiscordLayout.nameBase(hasSub));
        if (limTitle >= 0) {
            int e = Math.min(limTitle, s.sender.length());
            c.drawText(s.sender, 0, e, tx, nameY, dName);
            if (caretOn && limLine0 <= 0) drawCaret(c, tx + dName.measureText(s.sender, 0, e), nameY, dName, a);
        } else {
            c.drawText(cut(s.sender, dName, nameRight - tx), tx, nameY, dName);
        }
        if (hasSub) c.drawText(cut(s.subText, dSub, right - tx), tx, y + Ui.px(DiscordLayout.subBase()), dSub);
        for (int i = 0; i < s.lineCount && i < 2; i++) {
            float ly = y + Ui.px(DiscordLayout.textBase(hasSub, i));
            if (limTitle >= 0) {
                int lim = i == 0 ? limLine0 : limLine1, e = Math.min(Math.max(0, lim), s.lines[i].length());
                c.drawText(s.lines[i], 0, e, tx, ly, dText);
                if (caretOn && e > 0 && e == lim && (i == 1 || limLine1 <= 0)) drawCaret(c, tx + dText.measureText(s.lines[i], 0, e), ly, dText, a);
            } else {
                c.drawText(s.lines[i], tx, ly, dText);
            }
        }
    }

    /** A picture cut to a circle, or a letter on a blurple circle. */
    private void drawRound(Canvas c, Slot s, Bitmap b, float cx, float cy, float r, float a) {
        if (b != null && !b.isRecycled()) {
            dCircle.rewind();
            dCircle.addCircle(cx, cy, r, Path.Direction.CW);
            c.save();
            c.clipPath(dCircle);
            bmpP.setAlpha(Math.round(255 * a));
            rf.set(cx - r, cy - r, cx + r, cy + r);
            c.drawBitmap(b, null, rf, bmpP);
            c.restore();
            return;
        }
        dFill.setColor(DiscordLayout.BLURPLE);
        dFill.setAlpha(Math.round(255 * a));
        c.drawCircle(cx, cy, r, dFill);
        String l = s.sender.isEmpty() ? "?" : s.sender.substring(0, s.sender.offsetByCodePoints(0, 1));
        dName.setAlpha(Math.round(255 * a));
        c.drawText(l, cx - dName.measureText(l) / 2f, cy - (dName.ascent() + dName.descent()) / 2f, dName);
    }

    /** The caret of the backspace typing: a small block at the end of the text that is left. */
    private void drawCaret(Canvas c, float x, float baseline, TextPaint p, float a) {
        accent.setColor(Ui.alpha(Ui.T.a, a));
        c.drawRect(x + Ui.px(2), baseline + p.ascent() * 0.9f, x + Ui.px(2) + Math.max(2f, p.getTextSize() * 0.45f), baseline + p.descent() * 0.5f, accent);
        accent.setColor(Ui.T.a);
    }

    /** One leaving card: it fades, rises and has its text typed away from the end. */
    private void drawGhost(Canvas c, int g, long now) {
        NoteClear cl = hub.clear;
        Slot s = ghosts[g];
        float x = gRects[g * 4], y = gRects[g * 4 + 1], w = gRects[g * 4 + 2], hh = gRects[g * 4 + 3];
        float a = cl.alpha(now, g);
        if (a <= 0.003f) return;
        y -= cl.rise(now, g) * hh;
        int bodyLen = 0;
        for (int i = 0; i < s.lineCount && i < 2; i++) bodyLen += s.lines[i].length();
        cl.visible(now, g, s.sender.length(), bodyLen, vis);
        boolean full = cl.mode() == NoteClear.FULL;
        if (full) {
            limTitle = vis[0];
            int body = vis[1];
            limLine0 = Math.min(body, s.lineCount > 0 ? s.lines[0].length() : 0);
            limLine1 = Math.max(0, body - limLine0);
            caretOn = cl.typing(now, g);
        }
        boolean moved = pushFly(c, s.id, x, y, w, hh);
        drawCard(c, s, x, y, w, hh, a, false, false, now, false);
        // 2.38: a card that leaves after its reply was sent keeps the SENT panel on it while it goes
        if (voiceState != VoiceReply.IDLE && s.id.equals(voiceId)) paintVoice(c, s, x, y, w, hh, now, voiceTitle.now, "", a);
        if (moved) c.restore();
        limTitle = limLine0 = limLine1 = -1;
        caretOn = false;
    }

    /** The small glyph that says which button expands the toast. */
    private void drawKeyChip(Canvas c, float right, float baseline, float a, NoteModel.Note note) {
        boolean pad = InputTrack.gamepad();
        String k = pad ? "PS" : hub.expandLabel();
        float tw = chipP.measureText(k), px = Ui.px(10), hgt = Ui.px(26);
        float l = right - tw - 2 * px;
        chipFill.setColor(Ui.alpha(Ui.T.a, 0.95f * a));
        rect(c, l, baseline - hgt + Ui.px(4), right, baseline + Ui.px(4), chipFill);
        chipP.setAlpha(Math.round(255 * a));
        c.drawText(k, l + px, baseline - Ui.px(3), chipP);
        chipP.setAlpha(255);
        hintP.setAlpha(Math.round(255 * a));
        String word = "ACTIONS";
        float wordLeft = l - Ui.px(8) - hintP.measureText(word);
        c.drawText(word, wordLeft, baseline - Ui.px(3), hintP);
        hintP.setAlpha(255);
        // 2.43: a card that can take a voice reply says so before it is opened
        if (hub.replyHint(note)) drawMic(c, wordLeft - Ui.px(20), baseline - Ui.px(9), Ui.px(22), Ui.alpha(Ui.T.a, a));
    }

    private final android.graphics.RectF rf = new android.graphics.RectF();

    private void rect(Canvas c, float l, float t, float r, float b, Paint p) {
        rf.set(l, t, r, b);
        c.drawRoundRect(rf, Ui.px(5), Ui.px(5), p);
    }

    private void drawIcon(Canvas c, Slot s, float x, float y, float size, float a) {
        if (s.icon != null) {
            bmpP.setAlpha(Math.round(255 * a));
            rf.set(x, y, x + size, y + size);
            c.drawBitmap(s.icon, null, rf, bmpP);
            return;
        }
        // not installed on the TV: a letter badge
        chipFill.setColor(Ui.alpha(Ui.T.b, 0.9f * a));
        rect(c, x, y, x + size, y + size, chipFill);
        String l = s.app.isEmpty() ? "?" : s.app.substring(0, 1);
        nameP.setAlpha(Math.round(255 * a));
        c.drawText(l, x + size / 2f - nameP.measureText(l) / 2f, y + size * 0.68f, nameP);
        nameP.setAlpha(255);
    }

    // ------------------------------------------------------------------ the expanded card

    private boolean drawExpanded(Canvas c, long now, int w, int h) {
        Slot s = slots[selIndex];
        float x = exp[0], y = exp[1], cw = exp[2], ch = exp[3];
        Ui.Theme t = Ui.T;
        if (s.sx != x || s.sy != y || s.sw != cw || s.sh != ch) {
            Ui.cut(s.shape, x, y, x + cw, y + ch, Ui.px(30), Ui.px(10));
            s.sx = x; s.sy = y; s.sw = cw; s.sh = ch;
        }
        fill.setColor(discord ? DiscordLayout.BG : Ui.alpha(t.panel, 0.98f));
        c.drawPath(s.shape, fill);
        edge.setColor(discord ? DiscordLayout.BORDER : t.a);
        edge.setStrokeWidth(Math.max(2f, Ui.px(3)));
        c.drawPath(s.shape, edge);
        float pad = Ui.px(24);
        drawIcon(c, s, x + pad, y + pad, Ui.px(72), 1f);
        float tx = x + pad + Ui.px(72) + Ui.px(20), right = x + cw - pad;
        String head = s.tag.isEmpty() ? s.app : s.app + "  " + s.tag;
        float tw = timeP.measureText(s.time);
        c.drawText(cut(head, appP, right - tx - tw - Ui.px(12)), tx, y + pad + Ui.px(22), appP);
        c.drawText(s.time, right - tw, y + pad + Ui.px(22), timeP);
        c.drawText(cut(s.sender, nameP, right - tx), tx, y + pad + Ui.px(62), nameP);
        String pos = (selIndex + 1) + " OF " + count;
        if (count > 1) c.drawText(pos, right - hintP.measureText(pos), y + ch - pad - Ui.px(60), hintP);
        float ty = y + pad + Ui.px(120);
        if (hub.menuOpen) {
            drawMenu(c, s, x + pad, ty - Ui.px(18), cw - 2 * pad);
        } else {
            for (int i = 0; i < s.lineCount; i++) c.drawText(s.lines[i], x + pad, ty + i * Ui.px(38), bigP);
        }
        hintP.setColor(t.dim);
        String[] hs = hints();
        c.drawText(cut(hs[0], hintP, cw - 2 * pad), x + pad, y + ch - pad - Ui.px(30), hintP);
        c.drawText(cut(hs[1], hintP, cw - 2 * pad), x + pad, y + ch - pad - Ui.px(6), hintP);
        if (!hub.hint.isEmpty()) {
            hintP.setColor(t.a);
            c.drawText(cut(hub.hint, hintP, cw - 2 * pad), x + pad, y + ch - pad - Ui.px(86), hintP);
            hintP.setColor(t.dim);
        }
        return !hub.hint.isEmpty();
    }

    private void drawMenu(Canvas c, Slot s, float x, float y, float w) {
        NoteRules r = hub.rules();
        int rule = r.rule(s.note.pkg);
        for (int i = 0; i < NoteHub.MENU_ITEMS.length; i++) {
            float ry = y + i * Ui.px(46);
            boolean sel = i == hub.menuSel;
            if (sel) {
                chipFill.setColor(Ui.alpha(Ui.T.a, 0.22f));
                rect(c, x - Ui.px(8), ry, x + w, ry + Ui.px(40), chipFill);
            }
            String mark;
            if (i < 3) mark = rule == (i == 0 ? NoteModel.WAKE_ALWAYS : (i == 1 ? NoteModel.WAKE_DM : NoteModel.WAKE_NEVER)) ? "  (NOW)" : "";
            else if (i == 3) mark = r.muted(s.note.pkg, System.currentTimeMillis()) ? "  (NOW)" : "";
            else mark = r.keep(s.note.pkg) ? "  ON" : "  OFF";
            bigP.setColor(sel ? Ui.T.a : Ui.alpha(Ui.T.text, 0.92f));
            c.drawText((sel ? "> " : "  ") + NoteHub.MENU_ITEMS[i] + mark, x, ry + Ui.px(30), bigP);
        }
        bigP.setColor(Ui.alpha(Ui.T.text, 0.92f));
    }

    // ------------------------------------------------------------------ the action flyout (the FLYOUT)

    /**
     * 2.37: moves the springs of the flyout's card: the tilt toward the previewed direction and the nudge inward that gives
     * the arrows room. Both go back to flat and home when the flyout closes. @return true while the card still moves
     */
    private boolean stepFly(long now) {
        NoteFlyout f = hub.fly;
        boolean open = f.active && count > 0 && selIndex < count;
        float tx = 0f, ty = 0f;
        flyNudge[0] = flyNudge[1] = 0f;
        if (open) {
            Slot s = slots[selIndex];
            if (!s.id.equals(flyId)) {
                flyId = s.id;
                tiltX.snap(0f); tiltY.snap(0f); nudgeX.snap(0f); nudgeY.snap(0f);
            }
            if (f.openedAt != flyOpenedAt) { flyOpenedAt = f.openedAt; flyText.clear(); }
            flyShown = true;
            NoteFlyout.tiltTarget(f.armed, reduce, flyTarget);
            tx = flyTarget[0];
            ty = flyTarget[1];
            if (hub.arrowsOn()) {
                int o = selIndex * 4;
                FlyoutArrowPlan.nudge(rects[o], rects[o + 1], rects[o + 2], rects[o + 3], getWidth(), getHeight(), flyNudge);
            }
        }
        float dt = flyFrame == 0 ? 0.016f : Math.max(0.001f, Math.min(0.05f, (now - flyFrame) / 1000f));
        flyFrame = now;
        // tiltTarget: tx is the horizontal lean, ty the vertical one
        tiltY.to(tx);
        tiltX.to(ty);
        nudgeX.to(flyNudge[0]);
        nudgeY.to(flyNudge[1]);
        if (reduce) {
            tiltX.snap(tiltX.target); tiltY.snap(tiltY.target); nudgeX.snap(nudgeX.target); nudgeY.snap(nudgeY.target);
            tugX.to(hub.choosing() ? hub.tug.position() / (float) TugChoice.END : 0f);
            tugX.snap(tugX.target);
            return false;
        }
        // 2.43.2: the tug marker slides toward the side it leans to (reduce effects took the branch above)
        tugX.to(hub.choosing() ? hub.tug.position() / (float) TugChoice.END : 0f);
        boolean a = tiltX.step(dt), b = tiltY.step(dt), c = nudgeX.step(dt), d = nudgeY.step(dt), e = tugX.step(dt);
        return !(a && b && c && d && e);
    }

    /** Applies the flyout's nudge and tilt for the card with this id. @return true when the caller must restore the canvas */
    private boolean pushFly(Canvas c, String id, float x, float y, float w, float h) {
        if (!id.equals(flyId) || (tiltX.value == 0f && tiltY.value == 0f && nudgeX.value == 0f && nudgeY.value == 0f)) return false;
        float cx = x + w / 2f, cy = y + h / 2f;
        c.save();
        c.translate(nudgeX.value, nudgeY.value);
        tiltCam.save();
        tiltCam.setLocation(0f, 0f, -18f);
        // UP sends the top edge away and DOWN the bottom one (the sign is set in NoteFlyout.tiltTarget); positive
        // rotationY sends the right edge away
        tiltCam.rotateX(tiltX.value * TILT_X_DEG);
        tiltCam.rotateY(tiltY.value * TILT_Y_DEG);
        tiltCam.getMatrix(flyMatrix);
        tiltCam.restore();
        flyMatrix.preTranslate(-cx, -cy);
        flyMatrix.postTranslate(cx, cy);
        c.concat(flyMatrix);
        return true;
    }

    /**
     * 2.37: the veil over the flyout's card, with the name of the previewed action in the middle (FLYOUT ARROWS on), or the
     * four hints of 2.28 sliding in from the card's edges (off).
     */
    private void drawFlyCard(Canvas c, Slot s, float cardX, float cardY, float cardW, float cardH, long now) {
        NoteFlyout f = hub.fly;
        boolean closing = !f.active && f.closing(now);
        if ((!f.active && !closing) || !flyShown || !s.id.equals(flyId)) return;
        VoiceReply voice = hub.voice;
        if (closing && voiceState != VoiceReply.IDLE && s.id.equals(voiceId)) {
            paintVoice(c, s, cardX, cardY, cardW, cardH, now, voiceTitle.now, "", reduce ? 0f : 1f - f.closeProgress(now));
            return;
        }
        if (f.active && !voice.is(s.id)) voiceState = VoiceReply.IDLE;
        if (voice.is(s.id)) {
            drawVoice(c, s, cardX, cardY, cardW, cardH, now);
            return;
        }
        if (f.active && hub.choosing() && hub.tug.isFor(s.id)) {
            drawTug(c, s, cardX, cardY, cardW, cardH);
            return;
        }
        boolean useArrows = hub.arrowsOn();
        NoteFlyout.layout(cardX, cardY, cardW, cardH, flyLay);
        float fade = f.active ? 1f : 1f - f.closeProgress(now);
        int armed = f.active ? f.armed : f.closedArmed;
        Ui.Theme t = Ui.T;
        float sc = flyLay[9], cx = flyLay[0], cy = flyLay[1], pillH = flyLay[4];
        // 2.43: a repliable note shows the mic hint the whole time. It stands in the middle, and moves under the
        // action's name once a direction is previewed.
        boolean mic = f.active && hub.replyHint(s.note);
        c.save();
        c.clipPath(s.shape);   // everything below stays inside the card
        // a dark veil; with the arrows the note stays readable underneath
        float in = reduce || !f.active ? 1f : Math.min(1f, (now - f.openedAt) / (float) CrossText.FADE_MS);
        fill.setColor(Ui.alpha(useArrows ? t.bg0 : t.panel, (useArrows ? 0.66f : 0.80f) * fade * in));
        c.drawRect(cardX, cardY, cardX + cardW, cardY + cardH, fill);
        if (useArrows) {
            flyText.set(mic && armed == NoteFlyout.NONE ? "" : f.centerText(armed), now, reduce);
            float a = flyText.in(now);
            drawCenter(c, padWords(flyText.before), cx, cy, cardW, sc, (1f - a) * fade);
            drawCenter(c, padWords(flyText.now), cx, cy, cardW, sc, a * fade);
        } else {
            hintP.setTextSize(Ui.px(18) * sc);
            float pillPad = Ui.px(14) * sc;
            for (int d = NoteFlyout.UP; d <= NoteFlyout.RIGHT; d++) {
                String label = f.nameOf(d);
                if (f.choice[d] == FlyoutMap.NOTHING) continue;
                float p = NoteFlyout.slide(d, now, f.openedAt, reduce);
                if (!f.active) p = 1f;
                if (p <= 0f) continue;
                NoteFlyout.side(d, flySide);
                float pillW = hintP.measureText(label) + 2 * pillPad + (d == NoteFlyout.LEFT || d == NoteFlyout.RIGHT ? Ui.px(14) * sc : 0f);
                float px = NoteFlyout.hintLeft(d, pillW, flyLay), py = NoteFlyout.hintTop(d, flyLay);
                float travel = NoteFlyout.travel(d, pillW, flyLay, cardX, cardY, cardW, cardH);
                float off = (1f - p) * travel;
                // the hint comes from its own edge: UP starts above the top edge and moves down, LEFT starts left of the left edge
                px += flySide[0] * off;
                py += flySide[1] * off;
                float a = p * fade;
                boolean lit = d == armed;
                chipFill.setColor(lit ? Ui.alpha(t.a, 0.95f * a) : Ui.alpha(t.dim, 0.26f * a));
                rect(c, px, py, px + pillW, py + pillH, chipFill);
                hintP.setColor(lit ? t.bg0 : Ui.alpha(t.text, 0.92f));
                hintP.setAlpha(Math.round(255 * a));
                float ax = px + pillPad;
                if (d == NoteFlyout.LEFT || d == NoteFlyout.RIGHT) ax += Ui.px(7) * sc;
                c.drawText(label, ax, py + pillH / 2f + Ui.px(6) * sc, hintP);
                // a small arrow at the pill's inner end, pointing to its direction
                float arrowX = d == NoteFlyout.LEFT ? px + pillPad * 0.6f : (d == NoteFlyout.RIGHT ? px + pillW - pillPad * 0.6f : px + pillW - pillPad * 0.7f);
                float arrowY = py + pillH / 2f;
                if (d == NoteFlyout.UP || d == NoteFlyout.DOWN) arrowX = px + pillPad * 0.6f;
                drawArrow(c, arrowX, arrowY, d, lit ? t.bg0 : t.dim, a, sc);
                hintP.setColor(t.dim);
                hintP.setAlpha(255);
            }
            // what the next press does, in the two lower corners of the card
            if (f.active) {
                float base = cardY + cardH - Ui.px(14) * sc;
                float room = Math.max(0f, cx - hintP.measureText(f.nameOf(NoteFlyout.DOWN)) / 2f - Ui.px(44) * sc - cardX - Ui.px(22) * sc);
                hintP.setColor(t.a);
                c.drawText(cut(padWords(f.shortStatus(f.armed)), hintP, room), cardX + Ui.px(14) * sc, base, hintP);
                hintP.setColor(t.dim);
                String bh = padWords(NoteFlyout.BACK_HINT);
                c.drawText(cut(bh, hintP, room), cardX + cardW - Ui.px(14) * sc - Math.min(room, hintP.measureText(bh)), base, hintP);
            }
            hintP.setTextSize(Ui.px(18));
            hintP.setColor(t.dim);
        }
        if (mic) {
            float room = cardW - Ui.px(40) * sc;
            if (!useArrows) {   // between the LEFT and RIGHT hints
                hintP.setTextSize(Ui.px(18) * sc);
                float side = Math.max(hintP.measureText(f.nameOf(NoteFlyout.LEFT)), hintP.measureText(f.nameOf(NoteFlyout.RIGHT)));
                room = Math.max(cardW * 0.3f, cardW - 2 * (side + Ui.px(70) * sc));
                hintP.setTextSize(Ui.px(18));
            }
            if (useArrows && armed != NoteFlyout.NONE) drawReplyHint(c, cx, cardY + cardH - Ui.px(26) * sc, room, sc * 0.6f, fade);
            else drawReplyHint(c, cx, cy, room, sc, fade);
        }
        c.restore();
    }

    /** 2.43.2: ON PHONE on the left, ON TV on the right, the marker on the rope between them. */
    private void drawTug(Canvas c, Slot s, float x, float y, float w, float hh) {
        Ui.Theme t = Ui.T;
        float sc = hh / 150f, cx = x + w / 2f, cy = y + hh / 2f;
        c.save();
        c.clipPath(s.shape);
        fill.setColor(Ui.alpha(t.panel, 0.94f));
        c.drawRect(x, y, x + w, y + hh, fill);
        float pad = Ui.px(16) * sc, lean = tugX.value;
        flyP.clearShadowLayer();
        flyP.setTextSize(Ui.px(24) * sc);
        float left = flyP.measureText("ON PHONE"), right = flyP.measureText("ON TV"), side = Math.max(left, right);
        float base = cy - (flyP.ascent() + flyP.descent()) / 2f;
        flyP.setColor(hub.tug.position() < 0 ? t.a : t.text);
        c.drawText("ON PHONE", x + pad, base, flyP);
        flyP.setColor(hub.tug.position() > 0 ? t.a : t.text);
        c.drawText("ON TV", x + w - pad - right, base, flyP);
        float half = Math.max(Ui.px(20) * sc, w / 2f - side - 2 * pad);
        fill.setColor(Ui.alpha(t.dim, 0.7f));
        c.drawRect(cx - half, cy - Ui.px(2) * sc, cx + half, cy + Ui.px(2) * sc, fill);
        micP.setColor(t.dim);
        for (int i = -TugChoice.END; i <= TugChoice.END; i++) c.drawCircle(cx + half * i / TugChoice.END, cy, Ui.px(4) * sc, micP);
        micP.setColor(t.a);
        c.drawCircle(cx + half * lean, cy, Ui.px(13) * sc, micP);
        hintP.setTextSize(Ui.px(18) * sc);
        hintP.setColor(t.dim);
        String keys = padWords("LEFT OR RIGHT TWICE   BACK CANCELS");
        String line = cut(keys, hintP, w - 2 * pad);
        c.drawText(line, cx - hintP.measureText(line) / 2f, y + hh - Ui.px(14) * sc, hintP);
        hintP.setTextSize(Ui.px(18));
        c.restore();
    }

    /** 2.40: the flyout's words name the gamepad's buttons when a gamepad is in use. */
    private static String padWords(String s) {
        if (s == null || !InputTrack.gamepad()) return s;
        boolean sony = InputTrack.padStyle() == InputMode.STYLE_SONY;
        return s.replace("OK OPENS", (sony ? "CROSS" : "A") + " OPENS").replace("BACK CANCELS", (sony ? "CIRCLE" : "B") + " CANCELS");
    }

    /** 2.43.2: HOLD OK TO REPLY as plain text, centred in room. */
    private void drawReplyHint(Canvas c, float cx, float cy, float room, float sc, float a) {
        String line = hub.replyHintText();
        float size = Ui.px(36) * sc;
        flyP.setTextSize(size);
        float wide = flyP.measureText(line);
        if (wide > room && wide > 0f) {
            flyP.setTextSize(size * room / wide);
            wide = room;
        }
        flyP.setColor(Ui.alpha(Ui.T.text, a));
        flyP.setShadowLayer(Ui.px(8), 0f, 0f, Ui.alpha(0xFF000000, a));
        c.drawText(line, cx - wide / 2f, cy - (flyP.ascent() + flyP.descent()) / 2f, flyP);
    }

    /** A microphone drawn with a few shapes, size tall, centred on (x, y). */
    private void drawMic(Canvas c, float x, float y, float size, int color) {
        micP.setColor(color);
        // Material's mic-fill is 760 of its 960 box high and its middle sits 20 units above the box's
        float box = size * 960f / 760f;
        MsIconDraw.draw(c, MsIcon.MIC, x, y + box * 20f / 960f, box, micP);
    }

    /** 2.38: the listening panel inside the card: the pulsing mic, the words as they arrive, and what the keys do. */
    private void drawVoice(Canvas c, Slot s, float x, float y, float w, float hh, long now) {
        VoiceReply v = hub.voice;
        if (!s.id.equals(voiceId) || voiceState == VoiceReply.IDLE) { voiceId = s.id; voiceSince = now; voiceTitle.clear(); }
        voiceState = v.state;
        voiceText = v.state == VoiceReply.FAILED && v.text.isEmpty() ? v.message : v.text;
        float in = reduce ? 1f : Math.min(1f, (now - voiceSince) / (float) CrossText.FADE_MS);
        String title, keys;
        switch (v.state) {
            case VoiceReply.LISTENING: title = v.held ? "LISTENING" : "ONE MOMENT"; keys = v.held ? "RELEASE WHEN DONE   BACK CANCELS" : "BACK CANCELS"; break;
            case VoiceReply.REVIEW: title = "SEND THIS REPLY"; keys = VoiceHint.reviewKeys(hub.panelReplyKey(), NoteHub.okName()); break;
            case VoiceReply.SENDING: title = "SENDING"; keys = "BACK CLOSES"; break;
            case VoiceReply.DONE: title = v.message.isEmpty() ? "SENT" : v.message; keys = ""; break;
            default:
                title = v.text.isEmpty() ? "NOT SENT" : v.message;
                keys = v.text.isEmpty() ? VoiceHint.retryKeys(hub.panelReplyKey(), NoteHub.okName()) : NoteHub.okName() + " SENDS AGAIN   BACK CLOSES";
                break;
        }
        paintVoice(c, s, x, y, w, hh, now, title, keys, in);
        if (in < 1f) hintWaitMs = 0;
        else if (v.state == VoiceReply.LISTENING && !reduce) hintWaitMs = 0;
    }

    private void paintVoice(Canvas c, Slot s, float x, float y, float w, float hh, long now, String title, String keys, float a) {
        Ui.Theme t = Ui.T;
        c.save();
        c.clipPath(s.shape);
        fill.setColor(Ui.alpha(discord ? DiscordLayout.BG | 0xFF000000 : t.panel, 0.97f * a));
        c.drawRect(x, y, x + w, y + hh, fill);
        float pad = Ui.px(18), mx = x + pad + Ui.px(36), my = y + hh / 2f;
        boolean listening = voiceState == VoiceReply.LISTENING;
        if (listening) {
            // the ring breathes on its own and grows with the voice
            float pulse = reduce ? 0f : (float) (0.5 + 0.5 * Math.sin(now / 220.0));
            micP.setColor(Ui.alpha(t.a, (0.18f + 0.12f * pulse) * a));
            c.drawCircle(mx, my, Ui.px(30) + Ui.px(6) * pulse + (reduce ? 0f : Ui.px(14) * hub.voiceLevel), micP);
        }
        drawMic(c, mx, my, Ui.px(46), Ui.alpha(listening ? t.a : t.dim, a));
        float tx = x + pad + Ui.px(90), room = x + w - pad - tx;
        voiceTitle.set(title, now, reduce);
        float ta = voiceTitle.in(now);
        voiceSmall.setColor(Ui.alpha(t.a, (1f - ta) * a));
        c.drawText(cut(voiceTitle.before, voiceSmall, room), tx, y + Ui.px(32), voiceSmall);
        voiceSmall.setColor(Ui.alpha(t.a, ta * a));
        c.drawText(cut(voiceTitle.now, voiceSmall, room), tx, y + Ui.px(32), voiceSmall);
        if (voiceTitle.running(now)) hintWaitMs = 0;
        // the words: the last two lines, so the newest ones stay in sight
        if (!voiceText.equals(voiceWrapped) || room != voiceWrapWidth) {
            voiceWrapped = voiceText;
            voiceWrapWidth = room;
            voiceLineCount = wrap(voiceText, voiceP, room, voiceLines.length, voiceLines);
        }
        voiceP.setColor(Ui.alpha(discord ? DiscordLayout.TEXT : t.text, a));
        int from = Math.max(0, voiceLineCount - 2);
        for (int i = from; i < voiceLineCount; i++) c.drawText(voiceLines[i], tx, y + Ui.px(72 + (i - from) * 34), voiceP);
        voiceSmall.setColor(Ui.alpha(t.dim, a));
        drawKeys(c, keys, tx, y + hh - Ui.px(14), room);
        c.restore();
    }

    /** The listening panel's key line, with the mic icon where the line says so. A line too wide is made smaller. */
    private void drawKeys(Canvas c, String keys, float x, float base, float room) {
        int at = keys.indexOf(VoiceHint.ICON);
        if (at < 0) { c.drawText(cut(keys, voiceSmall, room), x, base, voiceSmall); return; }
        String before = keys.substring(0, at), after = keys.substring(at + 1);
        float size = voiceSmall.getTextSize();
        float wide = voiceSmall.measureText(before) + voiceSmall.measureText(after) + size;
        if (wide > room && wide > 0f) voiceSmall.setTextSize(size * room / wide);
        float icon = voiceSmall.getTextSize(), bw = voiceSmall.measureText(before);
        c.drawText(before, x, base, voiceSmall);
        drawMic(c, x + bw + icon / 2f, base - icon * 0.35f, icon, voiceSmall.getColor());
        c.drawText(after, x + bw + icon, base, voiceSmall);
        voiceSmall.setTextSize(size);
    }

    /** One centred line of the flyout, as big as the card allows. */
    private void drawCenter(Canvas c, String text, float cx, float cy, float cardW, float sc, float a) {
        if (a <= 0.004f || text.isEmpty()) return;
        float size = Ui.px(46) * sc;
        flyP.setTextSize(size);
        float tw = flyP.measureText(text), room = cardW - Ui.px(40) * sc;
        if (tw > room && tw > 0f) { flyP.setTextSize(size * room / tw); tw = room; }
        flyP.setColor(Ui.alpha(Ui.T.text, a));
        flyP.setShadowLayer(Ui.px(8), 0f, 0f, Ui.alpha(0xFF000000, a));
        c.drawText(text, cx - tw / 2f, cy - (flyP.ascent() + flyP.descent()) / 2f, flyP);
    }

    /** The arrows follow the state machine: they start when it opens and fade out when it closes. @return true while they move */
    private boolean drawFlyArrows(Canvas c, long now) {
        NoteFlyout f = hub.fly;
        if (!hub.arrowsOn()) {
            arrowT.clear();
            arrowCardKnown = false;
            flyWasActive = f.active;
            return !NoteFlyout.slideDone(now, f.openedAt, reduce) && f.active;
        }
        boolean wanted = f.active && !hub.voice.active() && !hub.choosing();   // 2.38: the listening panel replaces the arrows
        if (wanted && !flyWasActive) arrowT.begin(f.openedAt);
        if (!wanted && flyWasActive) arrowT.end(now, reduce);
        flyWasActive = wanted;
        if (!f.active && !f.closing(now)) flyShown = false;
        if (!arrowT.live(now, reduce)) {
            if (arrowT.isEnding()) arrowT.clear();
            return false;
        }
        // the card the arrows belong to; when it is gone they fade out where it last was
        if (count > 0 && selIndex < count && slots[selIndex].id.equals(flyId)) {
            int o = selIndex * 4;
            arrowCard[0] = rects[o] + nudgeX.value; arrowCard[1] = rects[o + 1] + nudgeY.value;
            arrowCard[2] = rects[o + 2]; arrowCard[3] = rects[o + 3];
            arrowCardKnown = true;
        }
        if (!arrowCardKnown) return false;
        return drawArrows(c, now, f.active ? f.armed : f.closedArmed, wanted);
    }

    /**
     * The four arrows outside the card edge, in the card's own units (card height over 150): a flat bar and a chevron beyond
     * it with a gap, all the same size. A direction set to NOTHING has none. @return true while the fade in or out moves
     */
    private boolean drawArrows(Canvas c, long now, int armed, boolean active) {
        float cardX = arrowCard[0], cardY = arrowCard[1], cardW = arrowCard[2], cardH = arrowCard[3];
        float barP = arrowT.bar(now, reduce), chevP = arrowT.chev(now, reduce);
        if (barP <= 0f && chevP <= 0f) return arrowT.animating(now, reduce);
        float unit = FlyoutArrowPlan.unit(cardH);
        float sw = getWidth(), sh = getHeight();
        // one size for all four, judged where the card will end up, and kept while they fade out
        if (active) arrowFit = FlyoutArrowPlan.commonFit(cardX - nudgeX.value + nudgeX.target, cardY - nudgeY.value + nudgeY.target, cardW, cardH, sw, sh);
        float k = arrowFit;
        int light = FlyoutArrowPlan.lightColor(Ui.T.a);
        for (int d = NoteFlyout.UP; d <= NoteFlyout.RIGHT; d++) {
            if (hub.fly.choice[d] == FlyoutMap.NOTHING) continue;
            boolean lit = active && d == armed;
            float barA = FlyoutArrowTiming.alpha(barP, lit), chevA = FlyoutArrowTiming.alpha(chevP, lit);
            FlyoutArrowPlan.edgeMid(d, cardX, cardY, cardW, cardH, arrowEdge);
            float ex = arrowEdge[0], ey = arrowEdge[1];
            float offB = FlyoutArrowPlan.offset(barP, reduce), offC = FlyoutArrowPlan.offset(chevP, reduce);
            if (barA > 0.004f) {
                arrowP.setColor(Ui.alpha(light, barA));
                float x0 = -FlyoutArrowPlan.BAR_HALF, x1 = FlyoutArrowPlan.BAR_HALF, y0 = FlyoutArrowPlan.BAR_Y, y1 = FlyoutArrowPlan.BAR_Y + FlyoutArrowPlan.BAR_H;
                flyPath.reset();
                FlyoutArrowPlan.toScreen(d, x0, y0, offB, k, unit, ex, ey, arrowPt); flyPath.moveTo(arrowPt[0], arrowPt[1]);
                FlyoutArrowPlan.toScreen(d, x1, y0, offB, k, unit, ex, ey, arrowPt); flyPath.lineTo(arrowPt[0], arrowPt[1]);
                FlyoutArrowPlan.toScreen(d, x1, y1, offB, k, unit, ex, ey, arrowPt); flyPath.lineTo(arrowPt[0], arrowPt[1]);
                FlyoutArrowPlan.toScreen(d, x0, y1, offB, k, unit, ex, ey, arrowPt); flyPath.lineTo(arrowPt[0], arrowPt[1]);
                flyPath.close();
                c.drawPath(flyPath, arrowP);
            }
            if (chevA > 0.004f) {
                arrowP.setColor(Ui.alpha(light, chevA));
                flyPath.reset();
                float[] ch = FlyoutArrowPlan.CHEVRON;
                for (int i = 0; i < ch.length; i += 2) {
                    FlyoutArrowPlan.toScreen(d, ch[i], ch[i + 1], offC, k, unit, ex, ey, arrowPt);
                    if (i == 0) flyPath.moveTo(arrowPt[0], arrowPt[1]); else flyPath.lineTo(arrowPt[0], arrowPt[1]);
                }
                flyPath.close();
                c.drawPath(flyPath, arrowP);
            }
        }
        return arrowT.animating(now, reduce);
    }

    private void drawArrow(Canvas c, float x, float y, int dir, int color, float a, float sc) {
        float r = Ui.px(6) * sc;
        flyPath.reset();
        if (dir == NoteFlyout.UP) { flyPath.moveTo(x, y - r); flyPath.lineTo(x - r, y + r); flyPath.lineTo(x + r, y + r); }
        else if (dir == NoteFlyout.DOWN) { flyPath.moveTo(x, y + r); flyPath.lineTo(x - r, y - r); flyPath.lineTo(x + r, y - r); }
        else if (dir == NoteFlyout.LEFT) { flyPath.moveTo(x - r, y); flyPath.lineTo(x + r, y - r); flyPath.lineTo(x + r, y + r); }
        else { flyPath.moveTo(x + r, y); flyPath.lineTo(x - r, y - r); flyPath.lineTo(x - r, y + r); }
        flyPath.close();
        fill.setColor(Ui.alpha(color, 0.9f * a));
        c.drawPath(flyPath, fill);
    }

    // ------------------------------------------------------------------ key names

    static String keyName(int code) { return ExpandKey.keyName(code); }

    /** The two hint lines under the APP MENU card, in the words of the last input device. */
    static String[] hints() {
        if (InputTrack.gamepad()) {
            boolean sony = InputTrack.padStyle() == InputMode.STYLE_SONY;
            return new String[]{(sony ? "CROSS" : "A") + " CHOOSE   " + (sony ? "CIRCLE" : "B") + " BACK", "UP DOWN MOVE"};
        }
        return new String[]{"OK CHOOSE   BACK CLOSE", "UP DOWN MOVE"};
    }

    // ------------------------------------------------------------------ the filled clock (NOTE SCENE)

    private void drawClock(Canvas c, int w, int h) {
        float u = Ui.u;
        NoteScene.clockBox(w, h, u, clockBox);
        int bw = Math.round(clockBox[2]), bh = Math.round(clockBox[3]);
        if (bw < 40 || bh < 40) return;
        long now = System.currentTimeMillis();
        long off = TimeZone.getDefault().getOffset(now);
        int hour = ClockFmt.hour(now, off), minute = ClockFmt.minute(now, off);
        boolean is24 = hub.prefs.getBoolean("clock24", false);
        int font = ClockFont.clamp(hub.prefs.getInt(ClockFont.PREF, ClockFont.DEFAULT));
        int key = (((hour * 60 + minute) * 2 + (is24 ? 1 : 0)) * 8 + Math.max(0, Math.min(7, Ui.themeIndex(Ui.T.name)))) * 4 + font;
        key = key * 31 + bw * 17 + bh;
        if (clockBmp == null || clockBmp.getWidth() != bw || clockBmp.getHeight() != bh) {
            freeClock();
            try {
                clockBmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                clockCanvas = new Canvas(clockBmp);
            } catch (Throwable t) {
                clockBmp = null;
                return;
            }
            clockKey = -1;
        }
        if (key != clockKey) {
            clockKey = key;
            clockBmp.eraseColor(0);
            clock.load(getContext().getAssets(), font);
            // final pixel size, vector digits fitted to their cells, one bitmap a minute
            clock.render(clockCanvas, bw, bh, u, hour, minute, is24, Ui.T.text, Ui.T.a, Math.max(6f, Ui.px(16)));
        }
        c.drawBitmap(clockBmp, clockBox[0], clockBox[1], bmpP);
        // the HUD frame around the clock
        float l = clockBox[0] - Ui.px(18), t = clockBox[1] - Ui.px(18), r = clockBox[0] + bw + Ui.px(18), b = clockBox[1] + bh + Ui.px(18), k = Ui.px(40);
        c.drawLine(l, t, l + k, t, bracket); c.drawLine(l, t, l, t + k, bracket);
        c.drawLine(r, t, r - k, t, bracket); c.drawLine(r, t, r, t + k, bracket);
        c.drawLine(l, b, l + k, b, bracket); c.drawLine(l, b, l, b - k, bracket);
        c.drawLine(r, b, r - k, b, bracket); c.drawLine(r, b, r, b - k, bracket);
    }
}
