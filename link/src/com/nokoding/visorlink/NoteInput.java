package com.nokoding.visorlink;

/** The plain fields of one phone notification, copied out of Android's objects so the rules stay pure. */
final class NoteInput {
    String pkg = "";
    String appLabel = "";
    /** Notification category string ("msg", "call", "transport" and so on) or null. */
    String category;
    String title = "";
    String text = "";
    /** MessagingStyle conversation title, or null. */
    String conv;
    /** 1.3: the server or channel line of the card (notification subtext or conversation title), or null. */
    String sub;
    boolean isGroup;
    boolean ongoing;
    boolean groupSummary;
    String key = "";
    long whenMs;

    NoteInput() {}

    NoteInput(String pkg, String category, String title, String text) {
        this.pkg = pkg;
        this.category = category;
        this.title = title;
        this.text = text;
    }
}
