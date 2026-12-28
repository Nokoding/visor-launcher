package com.nokoding.deck;

/**
 * 2.43.2: ON PHONE or ON TV, as a tug of rope. The position starts at 0, Left takes 1 off and Right adds 1. Reaching
 * -{@link #END} picks the phone and +{@link #END} the TV, so changing your mind after one Left takes three Rights. Pure Java.
 */
final class TugChoice {
    static final int PENDING = 0, PHONE = 1, TV = 2;
    static final int END = 2;

    /** The note being asked about, or "" when no choice is shown. */
    private String noteId = "";
    private int pos;

    void start(String id) {
        noteId = id == null ? "" : id;
        pos = 0;
    }

    void cancel() {
        noteId = "";
        pos = 0;
    }

    boolean active() { return !noteId.isEmpty(); }

    boolean isFor(String id) { return active() && noteId.equals(id); }

    /** -END to END, for the marker. */
    int position() { return pos; }

    /** One Left (dir below 0) or Right (above 0). A PHONE or TV answer ends the choice and leaves the marker at that end. */
    int step(int dir) {
        if (!active() || dir == 0) return PENDING;
        pos += dir < 0 ? -1 : 1;
        if (pos > -END && pos < END) return PENDING;
        noteId = "";
        return pos < 0 ? PHONE : TV;
    }
}
