package com.nokoding.deck;

/**
 * 2.33: one place where the screensaver leaves its last picture for Deck. At most one item. put returns the item it replaced (the
 * caller frees it), take gives the item to one claimant and empties the slot, takeIf frees an item nobody claimed. Pure Java,
 * generic so the tests use a string where the app holds a bitmap.
 */
final class HandoffSlot<T> {
    private T item;

    synchronized T put(T v) {
        T old = item;
        item = v;
        return old;
    }

    synchronized T take() {
        T v = item;
        item = null;
        return v;
    }

    /** Empties the slot only if it still holds exactly this item. @return the item, or null when the slot holds something else. */
    synchronized T takeIf(T v) {
        if (v == null || item != v) return null;
        item = null;
        return v;
    }

    synchronized boolean has() { return item != null; }
}
