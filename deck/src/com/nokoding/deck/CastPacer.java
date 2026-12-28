package com.nokoding.deck;

/**
 * 2.52 PICTURE TIMING SMOOTH: says when each decoded picture should be shown, so pictures that arrive in clumps come
 * out evenly. A picture is due at its own time stamp, plus the quickest trip seen in the last two seconds, plus a
 * short hold. No picture is ever held longer than MOST_NS. Pure Java, nothing is made per picture.
 */
final class CastPacer {
    /** How long a picture that came the quickest way is held, and the sound with it. */
    static final int HOLD_MS = 70;
    static final long HOLD_NS = HOLD_MS * 1_000_000L, MOST_NS = 150_000_000L, SKIP = -1;
    /** A picture this close to its time is not late. */
    private static final long LATE_NS = 4_000_000L;
    /** The screen never stands still longer than this because pictures are late. */
    private static final long STILL_NS = 100_000_000L;
    private static final long BUCKET_NS = 1_000_000_000L, JUMP_NS = 500_000_000L, APART_NS = 1_000_000L;

    private boolean begun;
    private long thisLeast, lastLeast, bucketAt, shownAt, lastDue;
    private int late, skipped;

    /**
     * @param ptsUs the picture's time stamp on the sender's clock
     * @param now   System.nanoTime() as the decoder gave the picture out
     * @return the time to show it, on the same clock as now, or SKIP to leave it off the screen
     */
    long schedule(long ptsUs, long now) {
        long stamp = ptsUs * 1000;
        long trip = now - stamp;
        if (!begun || Math.abs(trip - Math.min(thisLeast, lastLeast)) > JUMP_NS) {
            // the first picture, or the time stamps jumped: start again from this one
            begun = true;
            thisLeast = lastLeast = trip;
            bucketAt = now;
            lastDue = 0;
        } else if (now - bucketAt >= BUCKET_NS) {
            // a clock that drifts is followed, because old quick trips are forgotten
            lastLeast = now - bucketAt >= 2 * BUCKET_NS ? trip : thisLeast;
            thisLeast = trip;
            bucketAt = now;
        } else {
            thisLeast = Math.min(thisLeast, trip);
        }
        long due = stamp + Math.min(thisLeast, lastLeast) + HOLD_NS;
        if (due < now - LATE_NS) {
            late++;
            if (shownAt != 0 && now - shownAt < STILL_NS) {
                skipped++;
                return SKIP;
            }
        }
        due = Math.max(due, now);
        if (due <= lastDue) due = lastDue + APART_NS;   // never back in time
        due = Math.min(due, now + MOST_NS);
        lastDue = due;
        shownAt = due;
        return due;
    }

    /** Pictures that were late since the last call, the skipped ones among them. */
    int takeLate() {
        int n = late;
        late = 0;
        return n;
    }

    /** Pictures left off the screen since the last call. */
    int takeSkipped() {
        int n = skipped;
        skipped = 0;
        return n;
    }
}
