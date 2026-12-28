package com.nokoding.deck;

/**
 * 2.36: the one note that says a newer Deck exists. Pure Java. Posted when an update check, automatic or CHECK NOW,
 * finds a newer version, once per version (the version said is saved). It waits while do not disturb is on or
 * notifications are off, and is not marked as said then, so it comes on a later check. OK on it opens the UPDATES menu.
 */
final class UpdatePing {
    private UpdatePing() {}

    static final String ID = "tv:deck-new-version";
    static final String PREF_SAID = "updPingSaid";

    /** The words on the note. */
    static String text(String version, String installed) {
        return "VISOR " + NoteModel.clean(version, 20) + " IS OUT. YOU HAVE " + NoteModel.clean(installed, 20) + ". OK OPENS UPDATES";
    }

    /** newer is the caller's verdict (version name or version code), said is the last version a note was posted for. */
    static boolean due(boolean newer, String version, String said, boolean notesOn, boolean dnd) {
        if (!newer || !notesOn || dnd) return false;
        if (version == null || version.trim().isEmpty()) return false;
        return !version.equals(said);
    }

    static NoteModel.Note note(String pkg, String version, String installed, long now) {
        NoteModel.Note n = new NoteModel.Note(NoteModel.SRC_TV, "deck-new-version");
        n.pkg = pkg == null ? "" : pkg;
        n.app = "VISOR";
        n.sender = "NEW VERSION";
        n.conv = "UPDATE";
        n.text = text(version, installed);
        n.whenMs = now;
        return n;
    }

    static boolean isPing(NoteModel.Note n) { return n != null && ID.equals(n.id); }

    static String lab(String version, String installed) {
        return "SOURCE  VISOR UPDATER\nTITLE  NEW VERSION\nTEXT  " + text(version, installed);
    }
}
