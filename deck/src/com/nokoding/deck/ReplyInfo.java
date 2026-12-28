package com.nokoding.deck;

/** 2.43: the NOTIFICATION LAB line that says whether a note can take a reply, where that came from, and if the hint shows. Pure Java. */
final class ReplyInfo {
    static final String TV_ACTION = "TV NOTIFICATION ACTION", TV_WEARABLE = "TV WEARABLE ACTION", TV_CAR = "TV ANDROID AUTO REPLY",
            TEST = "VISOR REPLY TEST";

    private ReplyInfo() {}

    static String source(boolean phone, boolean canReply, String tvSource, int linkV, String noReply, boolean fetches) {
        if (!phone) return canReply ? (tvSource == null || tvSource.isEmpty() ? TV_ACTION : tvSource) : "TV, NO ACTION WITH A TEXT BOX";
        if (canReply) return fetches ? "PHONE" : "PHONE, BUT IT DOES NOT COLLECT REPLIES";
        if ("off".equals(noReply)) return "PHONE, VOICE REPLY IS OFF IN VISOR LINK";
        if ("none".equals(noReply)) return "PHONE, THE APP'S NOTIFICATION HAS NO REPLY ACTION";
        if (linkV > 0) return "PHONE, NO REPLY ACTION";
        return "PHONE SENT NO REPLY FIELDS: VISOR LINK IS OLDER THAN 1.3, OR 1.3 FOUND NO REPLY ACTION";
    }

    static String line(boolean canReply, String source, boolean micBuild, boolean replyOn, boolean granted) {
        String hint = !canReply ? "NO" : (!micBuild ? "NO, PUBLIC BUILD" : (!replyOn ? "NO, VOICE REPLY IS OFF" : "YES"));
        return "REPLY  canReply=" + canReply + "  FROM " + source + "  HINT " + hint + "  MICROPHONE ACCESS " + (granted ? "ON" : "OFF");
    }
}
