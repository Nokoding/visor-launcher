package com.nokoding.deck;

/** 2.64: when a list goes on above or below what shows, and where the MORE hint fits between the rows and the text. Pure. */
final class PanelMore {
    private PanelMore() {}

    static boolean above(int scroll) { return scroll > 0; }

    static boolean below(int scroll, int rows, int visible) { return scroll + visible < rows; }
}
