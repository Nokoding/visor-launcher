package com.nokoding.deck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * 2.55: a last, full width row of the control center's SYSTEM page that opens downwards by itself while it has the
 * highlight. The class behind it is found by name, so the public build, which leaves it out, has no such row. One per menu.
 * All calls are on the main thread.
 */
abstract class PageTile {
    /** The row, or null when this build has none. redraw asks the menu for a new frame. */
    static PageTile create(Context c) {
        try {
            return (PageTile) Class.forName("com.nokoding.deck.SpotTile").getDeclaredConstructor(Context.class).newInstance(c);
        } catch (ReflectiveOperationException | RuntimeException notInThisBuild) {
            return null;
        }
    }

    /** 2.56: Setup's SPOTIFY TILE, on unless it was turned off. */
    static final String PREF = "spotTile";

    /** False when the user turned the row off. */
    abstract boolean wanted();
    /** True while a value in the row is grabbed: no arrow may move the highlight off it. */
    abstract boolean holding();
    /** After an arrow: 1 when it turned something up, -1 down, 0 neither. For the slider sounds. */
    abstract int takeTurn();
    /** Setup: whether an account is signed in, and removing it. */
    abstract boolean signedIn();
    abstract void signOut();
    abstract String name();
    abstract String help();
    /** The menu view it draws in, so it can ask for frames. */
    abstract void attach(android.view.View menu);
    /** The row is on screen (true) or gone. Nothing is fetched while it is gone. */
    abstract void shown(boolean on);
    /** The highlight arrived or left. */
    abstract void focus(boolean on, boolean effects);
    /** How far open, 0 to 1. */
    abstract float open();
    /** The bottom edge when drawn under this closed row. */
    abstract float bottom(RectF row);
    abstract void draw(Canvas c, RectF row, int glass, int glassEdge, boolean effects, boolean remote, float alpha);
    /** An arrow. True when the row used it. */
    abstract boolean move(int dx, int dy);
    abstract boolean ok();
    /** True when Back was used here. */
    abstract boolean back();
    /** True while arrows belong to the row. */
    abstract boolean inside();
    /** A pointer at x, y. True when it is on the open row; what it is over gets the highlight inside. */
    abstract boolean point(float x, float y, RectF row);
}
