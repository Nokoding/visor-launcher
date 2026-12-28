package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;

/**
 * 2.32 stage 3: the audit fixes. The pure part (which pop ups are about to time out, the screensaver fade in time) and source guards for the
 * places that used to cut: test screens and the tutorial, a pop up whose time is up, the screensaver start. Not run on a TV.
 */
final class Tests232C {
    private Tests232C() {}

    static void run() {
        section("2.32 audit: pop ups that time out");
        NoteModel.Store st = new NoteModel.Store();
        NoteModel.Note a = new NoteModel.Note(NoteModel.SRC_PHONE, "a"), b = new NoteModel.Note(NoteModel.SRC_PHONE, "b"), c = new NoteModel.Note(NoteModel.SRC_PHONE, "c");
        st.post(a, 1000, true, 4000);
        st.post(b, 1000, true, 10000);
        st.post(c, 1000, true, 0);   // no limit: stays
        check(st.expiring(4999).isEmpty(), "nothing is about to expire before the first time is up");
        check(st.expiring(5000).size() == 1 && st.expiring(5000).get(0) == a, "the first pop up is listed at its time");
        check(st.expiring(11000).size() == 2, "both timed pop ups are listed later, the one without a limit never");
        int before = st.toastCount();
        st.expiring(11000);
        check(st.toastCount() == before, "asking does not change the stack");
        check(st.expire(5000) && st.toastCount() == 2, "expire still takes them out after the list was read");
        check(st.expiring(5000).isEmpty(), "and they are not listed again");
        section("2.32 audit: screensaver fade in");
        check(DreamExitPlan.saverInMs(false) == 700 && DreamExitPlan.saverInMs(true) == 0, "the screensaver fades in over 700 ms, instantly with Reduce effects");
        check(DreamExitPlan.SAVER_IN_MS <= 1500, "inside the calm fade limit of the design rules");

        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        try {
            File src = new File(dir);
            String home = Tests232A.rd(new File(src, "HomeActivity.java")), hub = Tests232A.rd(new File(src, "NoteHub.java")), root = Tests232A.rd(new File(src, "DreamRoot.java"));
            section("2.32 guard: the audit fixes");
            String tick = hub.substring(hub.indexOf("private final Runnable tick = () -> {"), hub.indexOf("private void armTick()"));
            check(tick.indexOf("store.expiring(now)") > 0 && tick.indexOf("beginClear(timedOut)") > tick.indexOf("store.expiring(now)") && tick.indexOf("store.expire(now)") > tick.indexOf("beginClear(timedOut)"), "a timed out pop up starts its clear animation before it leaves the stack");
            check(home.contains("private void fadeTestIn(final TestScreen v, final Panel under)") && home.contains("fadeTestIn(v, underPanel);") && !home.contains("if (panel != null) { root.removeView(panel); panel = null; }\n        flySource = null;\n        pushBack(0f);"), "a test screen fades in over the panel, the panel is not cut away");
            check(home.contains("removeTest(true);   // 2.32") && home.contains("private void removeTest() { removeTest(false); }"), "closing a test screen fades it out, every other removal is immediate");
            check(home.contains("if (reduce) { dropUnder(); return; }") && home.contains("if (fade && !reduce && !destroyed)"), "Reduce effects and a closing Visor skip the test fades");
            check(root.contains("animate().alpha(1f).setDuration(inMs).start()") && root.contains("DreamExitPlan.saverInMs(reduce)"), "the screensaver fades in from black");
            section("2.32 guard: docs");
            File repo = src.getParentFile().getParentFile().getParentFile().getParentFile().getParentFile();
            String tr = Tests232A.rd(new File(repo, "docs/transitions.md")), ss = Tests232A.rd(new File(repo, "docs/screensaver.md")), nt = Tests232A.rd(new File(repo, "docs/notifications.md"));
            String rd = Tests232A.rd(new File(repo, "README.md"));
            check(tr.contains("game profile prompt have no transition"), "transitions.md says what has no transition");
            check(ss.contains("## Leaving the screensaver") && nt.contains("DREAM NOTE TEST") && nt.contains("LINK LOG"), "screensaver.md and notifications.md describe the exit, the LINK LOG and the test row");
            check(tr.indexOf('\u2014') < 0 && tr.indexOf('\u2013') < 0 && ss.indexOf('\u2014') < 0 && nt.indexOf('\u2014') < 0, "no dashes in the docs");
        } catch (Exception e) {
            check(false, "2.32 stage 3 guards: " + e);
        }
    }
}
