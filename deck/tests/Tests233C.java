package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;

/**
 * 2.33 stage 3: source guards for the cross fade wiring (DreamRoot, DreamShot, ShotView, HomeActivity, the Setup row). They pin the order
 * and the fallbacks. They do not prove how it looks or how Android 14 times the dream window, that needs the TV.
 */
final class Tests233C {
    private Tests233C() {}

    static void run() throws Exception {
        section("2.33 guard: the dream side");
        File d = new File(System.getProperty("deck.src", "deck/src/com/nokoding/deck"));
        String root = Tests232A.rd(new File(d, "DreamRoot.java"));
        String shot = Tests232A.rd(new File(d, "DreamShot.java"));
        String view = Tests232A.rd(new File(d, "ShotView.java"));
        String home = Tests232A.rd(new File(d, "HomeActivity.java"));
        String help = Tests232A.rd(new File(d, "RowHelp.java"));

        String rw = Tests232A.body(root, "void requestWake(boolean fresh)");
        check(rw.contains("DreamExitMode.plan(mode, r, false)") && rw.contains("crossWake(now)") && rw.contains("DreamExitMode.plan(mode, r, true)"), "requestWake: the mode picks the path and a failed picture falls back");
        check(rw.contains("DreamExitMode.PREF") && rw.contains("DreamExitMode.A_CUT") && rw.contains("exit.begin(now, st, dur"), "the CUT path and the 2.32 exit are both still there");
        check(rw.indexOf("if (waking) return;") > 0 && rw.indexOf("if (waking) return;") < rw.indexOf("exit.running()"), "a second wake event while the picture is on its way does nothing");
        String cw = Tests232A.body(root, "private boolean crossWake(long now)");
        int cap = cw.indexOf("DreamShot.capture(this, getAlpha()"), pub = cw.indexOf("DreamShot.publish(s)"), wk = cw.indexOf("host.wake()");
        check(cap > 0 && pub > cap && wk > pub, "crossWake: capture, then publish, then wake");
        check(!cw.contains("postDelayed(exit") && !cw.contains("exit.begin") && !cw.contains("xdraw"), "crossWake has no black phase and no wait before the wake");
        check(cw.contains("if (s == null)") && cw.contains("return false") && cw.contains("catch (Throwable t)") && cw.contains("DreamShot.clear()"), "no picture, or any error: nothing stays published and the caller falls back");
        check(Tests232A.body(root, "boolean leaving()").contains("|| waking") || root.contains("boolean leaving() { return exit.active() || waking; }"), "the dream takes no card keys while it wakes");
        check(Tests232A.body(root, "void stop()").contains("waking = false") && Tests232A.body(root, "void start()").contains("waking = false"), "start and stop reset the waking flag");
        check(root.contains("DreamHandoff.mark(now)") && root.contains("if (!preview)"), "the 2.32 mark is kept for the VIA BLACK path");

        section("2.33 guard: the bitmap");
        String cp = Tests232A.body(shot, "static Shot capture(");
        check(cp.contains("Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)") && cp.contains("v.draw(c)") && cp.contains("catch (OutOfMemoryError oom)") && cp.contains("b.recycle()"), "one ARGB_8888 bitmap, drawn from the view tree, out of memory frees it and tries the next size");
        int bm = 0;
        for (int at = cp.indexOf("Bitmap.createBitmap"); at >= 0; at = cp.indexOf("Bitmap.createBitmap", at + 1)) bm++;
        check(bm == 1 && !cp.contains("copy(") && !cp.contains("createScaledBitmap"), "no copy of the bitmap is ever made");
        check(cp.contains("DreamShotPlan.divisors(w, h)") && cp.contains("catch (Throwable t)") && cp.contains("return null"), "sizes come from the plan, any other error gives no picture");
        String pb = Tests232A.body(shot, "static void publish(");
        check(pb.contains("SLOT.put(s)") && pb.contains("old.release()") && pb.contains("DreamShotPlan.RELEASE_MS") && pb.contains("SLOT.takeIf(s)"), "publish frees an older picture and frees this one if nobody claims it");
        check(Tests232A.body(shot, "static Shot claim(").contains("DreamShotPlan.fresh(s.at, now)") && shot.contains("bmp.recycle()"), "claim is once and inside the window, a stale picture is recycled");

        section("2.33 guard: Visor's side");
        String bs = Tests232A.body(home, "private boolean beginShot(");
        check(bs.contains("shotRun.begin(now, s.durMs, prefs.getBoolean(\"reduce\", false), wallPending, hasWindowFocus())") && bs.contains("s.release()"), "begin honours Reduce effects and frees the picture when it does not start");
        check(bs.contains("v.setTranslationZ(") && bs.contains("root.putPx(v, 0, 0,"), "the overlay is full screen and above the tiles");
        check(home.contains("beginShot(DreamShot.claim(nowMs)) && DreamHandoff.claim(nowMs)") || home.contains("!beginShot(DreamShot.claim(nowMs)) && DreamHandoff.claim(nowMs)"), "onStart claims the picture first, the 2.32 black fade in is the fallback");
        check(Tests232A.body(home, "protected void onResume()").contains("DreamShot.pending()") && Tests232A.body(home, "protected void onResume()").contains("beginShot("), "onResume claims it too when Visor was only paused");
        check(Tests232A.body(home, "private void stopPreview(boolean reopen)").contains("beginShot(DreamShot.claim("), "the preview return uses the same overlay");
        check(Tests232A.body(home, "protected void onPause()").contains("finishShot()") && Tests232A.body(home, "protected void onDestroy()").contains("finishShot()"), "a pause or a destroy removes the overlay");
        check(home.contains("if (shotRun.active()) finishShot();"), "a fresh key press finishes it at once");
        check(home.contains("if (hasFocus && shotRun.waiting()) { shotRun.focus();"), "the window focus is a signal");
        check(Tests232A.body(home, "private void endShot()").contains("root.removeView(v)") && Tests232A.body(home, "private void endShot()").contains("v.release()"), "the end removes the view and recycles the bitmap");
        check(home.contains("shotRun.progress(now)") && home.contains("v.update(now, pr, shotRun.running())") && home.contains("h.postDelayed(this, 40)"), "the tick runs by time, so the hard end needs no frames");
        check(home.contains("wallSettled();   // 2.33") && home.contains("wallPending = true;   // 2.33") && home.contains("!shotRun.active()"), "the wallpaper decode gates the start and skips its own fade under the picture");

        section("2.33 guard: the overlay view");
        check(view.contains("TransitionStyle.LEAVE") && view.contains("xdraw.draw(c, w, h,") && view.contains("TransitionMath.ease(p)"), "the picture leaves with a clear surround: FADE by alpha, the others through TransitionDraw");
        check(!view.contains("drawColor(0xFF000000)") && !view.contains("createBitmap"), "no black fill and no new bitmap in the view");
        check(view.contains("run.waiting()") && view.contains("run.frame()"), "a drawn frame is reported to the run");

        section("2.33 guard: the Setup row and the notes");
        check(home.contains("new Panel.Row(\"SCREENSAVER EXIT\").values(DreamExitMode.clamp(prefs.getInt(DreamExitMode.PREF, DreamExitMode.CROSS)), DreamExitMode.NAMES)"), "the SCREENSAVER EXIT row, default CROSS FADE");
        check(help.contains("h(\"SCREENSAVER EXIT\", \""), "the row has a help sentence");
        File repo = d.getParentFile().getParentFile().getParentFile().getParentFile().getParentFile();
        String ss = Tests232A.rd(new File(repo, "docs/screensaver.md")), tr = Tests232A.rd(new File(repo, "docs/transitions.md")), rm = Tests232A.rd(new File(repo, "docs/remote-mode.md"));
        String rd = Tests232A.rd(new File(repo, "README.md"));
        check(ss.contains("## Leaving the screensaver, the cross fade") && ss.contains("| SCREENSAVER EXIT |") && tr.contains("SCREENSAVER EXIT has CROSS FADE") && rm.contains("### Section strips are exempt"), "the docs describe the cross fade, the row and the strip fix");
        check(ss.indexOf('\u2014') < 0 && tr.indexOf('\u2014') < 0 && rm.indexOf('\u2014') < 0 && rd.indexOf('\u2014') < 0, "no em dash in the docs");
        String all = root + shot + view + Tests232A.rd(new File(d, "DreamExitMode.java")) + Tests232A.rd(new File(d, "ShotRun.java")) + Tests232A.rd(new File(d, "DreamShotPlan.java")) + Tests232A.rd(new File(d, "HandoffSlot.java")) + Tests232A.rd(new File(d, "TabWrap.java"));
        check(all.indexOf('\u2014') < 0 && all.indexOf('\u2013') < 0, "no em or en dash in the new classes");
    }
}
