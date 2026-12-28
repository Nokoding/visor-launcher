package com.nokoding.deck;

/**
 * 2.25: the UPDATE READY card. It is a note of the 2.23 notification system that belongs to Deck itself. NoteHub opens it
 * differently from other cards: OK or Cross starts the install instead of launching an app. It never wakes the TV, and it
 * stays until the user deals with it. The text holds only a version name, never a token or an address.
 */
final class UpdateNote {
    private UpdateNote() {}

    static final String ID = "tv:deck-update";

    static NoteModel.Note card(String pkg, String version, String installed, long now) {
        NoteModel.Note n = new NoteModel.Note(NoteModel.SRC_TV, "deck-update");
        n.pkg = pkg == null ? "" : pkg;
        n.app = "VISOR";
        n.sender = "UPDATE READY";
        n.conv = "UPDATE";
        n.text = "VISOR " + NoteModel.clean(version, 20) + " IS READY TO INSTALL. YOU HAVE " + NoteModel.clean(installed, 20) + ". OK INSTALLS IT.";
        n.whenMs = now;
        n.persistent = true;
        return n;
    }

    static boolean isUpdate(NoteModel.Note n) { return n != null && ID.equals(n.id); }

    /** The lab text for the card. It has no token and no address. */
    static String lab(String version) {
        return "SOURCE  VISOR UPDATER\nTITLE  UPDATE READY\nTEXT  VERSION " + NoteModel.clean(version, 20);
    }
}
