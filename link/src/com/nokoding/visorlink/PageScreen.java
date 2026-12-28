package com.nokoding.visorlink;

import android.view.View;
import android.widget.LinearLayout;

/**
 * 1.15: a page of rows that show live state. It is filled again when it comes back on show and when Deck answers, so a row
 * never shows an old value.
 */
abstract class PageScreen extends Screen {
    private LinearLayout col;
    private boolean shown;
    private final Runnable listener = new Runnable() {
        @Override public void run() { refill(); }
    };

    PageScreen(MainActivity host) {
        super(host);
    }

    /** Adds the rows to the empty column. */
    abstract void fill(LinearLayout col);

    /** True when a row needs what Deck says on GET /steps. */
    boolean asksDeck() {
        return false;
    }

    @Override
    protected View build() {
        col = newColumn();
        fill(col);
        return page(col);
    }

    @Override
    void onResume() {
        shown = true;
        StepHub.listen(listener);
        refill();
        if (asksDeck() && Prefs.token(Prefs.of(host)) != null) StepHub.refresh(host);
    }

    @Override
    void onPause() {
        shown = false;
        StepHub.forget(listener);
    }

    final void refill() {
        if (col == null || !shown) return;
        col.removeAllViews();
        fill(col);
    }

    final void heading(LinearLayout into, String words) {
        into.addView(Ui.section(host, words));
    }

    /** A row whose tap runs a Deck step here, with what it last said under the title. */
    final CutCard runs(int icon, String title, final String step) {
        StepHub.Kept k = StepHub.kept(host, step);
        String state = k != null ? Menus.step(k.running, true, k.ok, k.text, "") : before(step);
        return CutCard.row(host, icon, title, state, new Runnable() {
            @Override public void run() {
                if (Prefs.token(Prefs.of(host)) == null) host.openDetail("pair");
                else StepHub.start(host, step, null);
            }
        });
    }

    /** What a tap will do, until there is a result to show. */
    private static String before(String step) {
        if (step.equals("deck.restart")) return "STARTS VISOR'S SCREEN AGAIN";
        if (step.startsWith("open.")) return "SHOWS IT ON THE TV";
        return "TAP TO RUN IT ON THE TV";
    }

    /** The state of a step for a row that opens its page. */
    final String stepState(String id) {
        StepHub.Kept k = StepHub.kept(host, id);
        Steps.Step s = StepHub.board == null ? null : StepHub.board.find(id);
        return Menus.step(k != null && k.running, k != null, k != null && k.ok, k == null ? "" : k.text, s == null ? "" : s.tv);
    }
}
