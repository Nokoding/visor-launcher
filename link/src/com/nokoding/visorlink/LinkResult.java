package com.nokoding.visorlink;

/** The words shown on the result line, and how an HTTP outcome maps to them. Pure Java. */
final class LinkResult {
    static final String PAIRED = "PAIRED";
    static final String UNPAIRED = "UNPAIRED";
    static final String SENT = "SENT";
    static final String WRONG_OR_EXPIRED = "WRONG OR EXPIRED CODE";
    static final String TOO_MANY = "TOO MANY TRIES";
    static final String TV_NOT_FOUND = "TV NOT FOUND";
    static final String NOT_PAIRED = "NOT PAIRED";
    static final String BAD_ADDRESS = "BAD TV ADDRESS";
    static final String BAD_CODE = "TYPE THE 6 DIGIT CODE";
    static final String BAD_ANSWER = "BAD ANSWER FROM TV";
    static final String PAIRING = "PAIRING...";
    static final String BAD_LINK = "BAD LINK";
    static final String BAD_LINK_HOST = "BAD LINK: TV ADDRESS IS NOT A HOME NETWORK ADDRESS";
    static final String BAD_LINK_PORT = "BAD LINK: PORT MUST BE 1 TO 65535";

    private LinkResult() {}

    /** Answer to POST /pair: 200 PAIRED, 403 WRONG OR EXPIRED CODE, 429 TOO MANY TRIES, else TV ERROR plus the number. */
    static String fromPair(int status) {
        if (status == 200) return PAIRED;
        if (status == 403) return WRONG_OR_EXPIRED;
        if (status == 429) return TOO_MANY;
        return "TV ERROR " + status;
    }

    /** Answer to POST /note: 2xx SENT, 401 UNPAIRED (the TV removed this phone), else TV ERROR plus the number. */
    static String fromNote(int status) {
        if (status >= 200 && status < 300) return SENT;
        if (status == 401) return UNPAIRED;
        return "TV ERROR " + status;
    }

    /** Answer to GET /ping: 2xx PAIRED, 401 UNPAIRED, else TV ERROR plus the number. */
    static String fromPing(int status) {
        if (status >= 200 && status < 300) return PAIRED;
        if (status == 401) return UNPAIRED;
        return "TV ERROR " + status;
    }

    /** What to show for a link the deep link parser could not use. */
    static String fromLink(int problem) {
        if (problem == DeepLink.BAD_HOST) return BAD_LINK_HOST;
        if (problem == DeepLink.BAD_PORT) return BAD_LINK_PORT;
        return BAD_LINK;
    }

    /** True when this result means the TV did not answer at all, so queued sends are pointless. */
    static boolean unreachable(String result) {
        return TV_NOT_FOUND.equals(result);
    }

    /** True for the results that show in green. */
    static boolean good(String result) {
        return PAIRED.equals(result) || SENT.equals(result);
    }
}
