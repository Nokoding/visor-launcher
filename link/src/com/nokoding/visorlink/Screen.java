package com.nokoding.visorlink;

import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * One screen inside the shell (MainActivity): a section root or a detail screen. The view is built once, in build(). The shell
 * calls onResume when the screen becomes visible (or the app comes back), onPause when it stops being visible, onDestroy when a
 * detail screen is closed or the app is destroyed. onBack lets a screen use Back for an inner step before the shell goes up a level.
 */
abstract class Screen {
    final MainActivity host;
    private View view;
    private LinearLayout column;

    Screen(MainActivity host) {
        this.host = host;
    }

    /** The screen's view, built on first use. */
    final View view() {
        if (view == null) view = build();
        return view;
    }

    protected abstract View build();

    /** The title shown in the header when this is a detail screen. */
    String title() {
        return "";
    }

    void onResume() { }

    void onPause() { }

    void onDestroy() { }

    /** Return true when the screen used Back itself. */
    boolean onBack() {
        return false;
    }

    void onActivityResult(int req, int result, Intent data) { }

    /** The column whose children slide in one after another. Null when there is none. */
    final ViewGroup column() {
        return column;
    }

    /** A scrolling page with the standard column, ready to add cards to. */
    final ScrollView page(LinearLayout col) {
        column = col;
        ScrollView sv = new ScrollView(host);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    /** 1.15: a menu row that opens a page. */
    final CutCard row(int icon, String title, String state, final String id) {
        return CutCard.row(host, icon, title, state, new Runnable() {
            @Override public void run() { host.openDetail(id); }
        });
    }

    final LinearLayout newColumn() {
        return Ui.column(host);
    }
}
