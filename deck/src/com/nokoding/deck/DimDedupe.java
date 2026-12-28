package com.nokoding.deck;

/**
 * 2.31: the same key or stick event can reach both the overlay service and Deck's own window. This keeps the second
 * copy from counting twice, by event time. Pure Java.
 */
final class DimDedupe {
    private long last = -1;

    /** @return true the first time an event time is seen (events older than the last one are repeats too). */
    boolean first(long eventTime) {
        if (eventTime <= last && eventTime > last - 5000) return false;
        last = eventTime;
        return true;
    }

    void reset() { last = -1; }
}
