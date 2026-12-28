package com.nokoding.deck;

/**
 * 2.38 voice reply: the whole state machine of one reply, plus the key and error text rules. Pure Java, no Android types,
 * the caller supplies the clock. VoiceRunner does the recording and NoteHub does the sending.
 *
 * IDLE, LISTENING (the key is held, or the recognizer has not answered yet), REVIEW (OK sends), SENDING, DONE, FAILED.
 * Every method that returns an int says what the caller has to do next (ACT_ values).
 */
final class VoiceReply {
    static final int IDLE = 0, LISTENING = 1, REVIEW = 2, SENDING = 3, DONE = 4, FAILED = 5;
    static final int ACT_NONE = 0, ACT_STOP = 1, ACT_SEND = 2, ACT_CANCEL = 3, ACT_CLOSE = 4, ACT_SENT_CLOSE = 5;

    static final long ANSWER_MS = 6000, LISTEN_MAX_MS = 60_000, REVIEW_MS = 30_000, SEND_MS = 20_000, DONE_MS = 1200, FAILED_MS = 15_000;

    static final String NOTHING_HEARD = "DID NOT CATCH THAT", NO_ANSWER = "THE SPEECH SERVICE DID NOT ANSWER",
            NOT_PICKED_UP = "THE PHONE DID NOT ANSWER, THE REPLY IS KEPT", UPDATE_LINK = "UPDATE VISOR LINK TO REPLY",
            NO_MIC = "NO MIC FOUND";

    int state = IDLE;
    String noteId = "";
    /** Live partial text while listening, the final text afterwards. */
    String text = "";
    String message = "";
    /** Counts recordings, so a late answer of an old one is ignored. */
    int session;
    boolean held, withoutReview;
    private boolean finalIn;
    private long since, releasedAt;

    boolean active() { return state != IDLE; }

    boolean is(String id) { return state != IDLE && noteId.equals(id); }

    private void go(int s, long now) { state = s; since = now; }

    /** The reply key went down. @return false when a recording cannot start now. */
    boolean start(String id, boolean skipReview, long now) {
        if (id == null || state == LISTENING || state == SENDING) return false;
        noteId = id;
        text = "";
        message = "";
        session++;
        held = true;
        finalIn = false;
        releasedAt = 0;
        withoutReview = skipReview;
        go(LISTENING, now);
        return true;
    }

    void partial(int s, String t) {
        if (state == LISTENING && s == session && !finalIn && t != null && !t.isEmpty()) text = t;
    }

    private int finish(long now) {
        if (text.trim().isEmpty()) return fail(NOTHING_HEARD, now);
        text = text.trim();
        if (withoutReview) { go(SENDING, now); return ACT_SEND; }
        go(REVIEW, now);
        return ACT_NONE;
    }

    private int fail(String why, long now) {
        message = why;
        held = false;
        go(FAILED, now);
        return ACT_NONE;
    }

    /** The reply key came up: stop listening. When the recognizer already answered, move on. */
    int release(long now) {
        if (state != LISTENING || !held) return ACT_NONE;
        held = false;
        releasedAt = now;
        return finalIn ? finish(now) : ACT_STOP;
    }

    /** The recognizer's final text. While the key is still held it waits for the release. */
    int result(int s, String t, long now) {
        if (state != LISTENING || s != session) return ACT_NONE;
        if (t != null && !t.trim().isEmpty()) text = t;
        finalIn = true;
        return held ? ACT_NONE : finish(now);
    }

    /** The recognizer gave up. Text heard so far is kept for review, but is never sent without a look. */
    int error(int s, String why, long now) {
        if (state != LISTENING || s != session) return ACT_NONE;
        if (!text.trim().isEmpty()) {
            withoutReview = false;
            finalIn = true;
            return held ? ACT_NONE : finish(now);
        }
        return fail(why, now);
    }

    /** OK. */
    int ok(long now) {
        if (state == REVIEW || (state == FAILED && !text.isEmpty())) { message = ""; go(SENDING, now); return ACT_SEND; }
        if (state == FAILED || state == DONE) return close();
        return ACT_NONE;
    }

    /** Back. */
    int back() {
        if (state == IDLE) return ACT_NONE;
        boolean listening = state == LISTENING;
        reset();
        return listening ? ACT_CANCEL : ACT_CLOSE;
    }

    private int close() { reset(); return ACT_CLOSE; }

    void reset() {
        state = IDLE;
        held = false;
        finalIn = false;
        text = "";
        message = "";
        noteId = "";
    }

    void sent(boolean ok, String why, long now) {
        if (state != SENDING) return;
        if (ok) { message = ""; go(DONE, now); } else fail(why, now);
    }

    /** The time of the next timeout, or -1. */
    long nextTick() {
        switch (state) {
            case LISTENING: return !held ? releasedAt + ANSWER_MS : since + LISTEN_MAX_MS;
            case REVIEW: return since + REVIEW_MS;
            case SENDING: return since + SEND_MS;
            case DONE: return since + DONE_MS;
            case FAILED: return since + FAILED_MS;
            default: return -1;
        }
    }

    int tick(long now) {
        long at = nextTick();
        if (at < 0 || now < at) return ACT_NONE;
        switch (state) {
            case LISTENING:
                if (held) { held = false; releasedAt = now; return finalIn ? finish(now) : ACT_STOP; }
                if (!text.trim().isEmpty()) { withoutReview = false; return finish(now); }
                return fail(NO_ANSWER, now);
            case SENDING: return fail(NOT_PICKED_UP, now);
            case DONE: reset(); return ACT_SENT_CLOSE;
            default: return close();
        }
    }

    // ------------------------------------------------------------------ keys and words

    /** android.view.KeyEvent values: SEARCH, ASSIST and VOICE_ASSIST, the keys a remote mic button can send. */
    static final int KEY_SEARCH = 84, KEY_ASSIST = 219, KEY_VOICE_ASSIST = 231;

    /** learned 0 (the default) means the mic and search keys, else only the learned key. */
    static boolean isReplyKey(int code, int learned) {
        if (learned > 0) return code == learned;
        return code == KEY_SEARCH || code == KEY_VOICE_ASSIST || code == KEY_ASSIST;
    }

    /** A key REPLY KEY may learn: anything a card may use, except the keys the flyout and the review need. */
    static boolean validReplyKey(int code) {
        if (!NoteGate.validExpandKey(code)) return false;
        return code != NoteGate.CENTER && code != NoteGate.ENTER && code != NoteGate.NUMPAD_ENTER
                && code != NoteGate.UP && code != NoteGate.DOWN && code != NoteGate.LEFT && code != NoteGate.RIGHT;
    }

    /** SpeechRecognizer.ERROR_ codes in plain words. */
    static String errorText(int code) {
        switch (code) {
            case 1: case 2: return "SPEECH NEEDS THE INTERNET AND GOT NO ANSWER";
            case 3: case 9: return NO_MIC;
            case 4: case 11: return "THE SPEECH SERVICE HAD AN ERROR";
            case 6: case 7: return NOTHING_HEARD;
            case 8: case 10: return "THE SPEECH SERVICE IS BUSY, TRY AGAIN";
            case 12: case 13: return "THAT REPLY LANGUAGE IS NOT AVAILABLE";
            default: return "SPEECH FAILED, CODE " + code;
        }
    }

    /** 2.43: a speech timeout (6) from a recognizer that never reported a sound level means it got no audio. */
    static String errorText(int code, boolean heardSound) { return code == 6 && !heardSound ? NO_MIC : errorText(code); }

    static final String[] LANG_NAMES = {"SYSTEM DEFAULT", "ENGLISH (US)", "SPANISH (US)", "FRENCH", "PORTUGUESE (BR)", "GERMAN"};
    static final String[] LANG_TAGS = {"", "en-US", "es-US", "fr-FR", "pt-BR", "de-DE"};

    static int clampLang(int i) { return i >= 0 && i < LANG_TAGS.length ? i : 0; }

    /** 2.57: names what is needed and what is there. has is what the phone sent, null or "" when it sent none. */
    static String updateLink(String has) {
        return has == null || has.isEmpty() || UpdateModel.compareVersions(has, "1.3") < 0
                ? "VISOR LINK NEEDS 1.3, YOU HAVE " + (has == null || has.isEmpty() ? "AN OLDER ONE" : has) : UPDATE_LINK;
    }
}
