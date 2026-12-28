package com.nokoding.visorlink;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 1.12 mouse and keyboard: POST /control/open, asked again while the TV asks its owner, with plain words for every answer.
 * Pure Java: the request and the wait come in from outside.
 */
final class CtlAsk {
    private CtlAsk() {}

    static final String PATH = "/control/open", BODY = "{\"v\":1,\"focus\":true}";
    static final int MOST_ASKS = 60;

    static final int OK = 0, WAIT = 1, UNPAIRED = 2, OLD = 3, REFUSED = 4, BUSY = 5, NO_ADB = 6, NOT_ALLOWED = 7,
            NOT_FOUND = 8, NO_ANSWER = 9, ERROR = 10, CANCELLED = 11;

    /** What the TV answered. The connection parts are set only for OK. */
    static final class Answer {
        final int what;
        final String title, help;
        int port;
        byte[] session, salt;
        boolean mouse, keyboard, text;
        /** 1.17 the TV will say when a text field gets focus. */
        boolean focus;

        Answer(int what, String title, String help) {
            this.what = what;
            this.title = title;
            this.help = help;
        }
    }

    interface Ask {
        Http.Reply post();
    }

    interface Waiter {
        /** Waits a second. False when nobody wants the answer any more. */
        boolean second();
        /** The TV is still asking: show it. */
        void asking();
    }

    private static Answer of(int what, String title, String help) { return new Answer(what, title, help); }

    static Answer read(int status, String body) {
        switch (status) {
            case 200: {
                Answer a = of(OK, "CONNECTING", "");
                try {
                    JSONObject o = new JSONObject(body);
                    a.port = o.getInt("port");
                    a.session = CtlWire.unhex(o.getString("session"), 8);
                    a.salt = CtlWire.unhex(o.getString("salt"), 16);
                    a.mouse = o.optBoolean("mouse", true);
                    a.keyboard = o.optBoolean("keyboard", true);
                    a.text = o.optBoolean("text", true);
                    a.focus = o.optBoolean("focus", false);
                } catch (JSONException e) {
                    a.session = null;
                }
                if (a.session == null || a.salt == null || a.port < 1 || a.port > 65535) return of(ERROR, "THE TV SENT A BAD ANSWER", "UPDATE VISOR AND VISOR LINK, THEN TRY AGAIN.");
                return a;
            }
            case 202:
                return of(WAIT, "ASKING THE TV", "IF THE TV SHOWS A QUESTION, PRESS OK ON ITS REMOTE.");
            case 401:
                return of(UNPAIRED, "NOT PAIRED ANY MORE", "THE TV REMOVED THIS PHONE. PAIR AGAIN.");
            case 403:
                if (body != null && body.contains("could not show")) return of(REFUSED, "THE TV COULD NOT ASK", "OPEN VISOR ON THE TV, WAIT 30 SECONDS, THEN TRY AGAIN.");
                return of(REFUSED, "THE TV SAID NO", "WAIT 30 SECONDS, THEN TRY AGAIN AND PRESS OK ON THE TV.");
            case 404:
                return of(OLD, "VISOR IS TOO OLD", "THE TV NEEDS VISOR 2.67 OR NEWER.");
            case 409:
                return of(BUSY, "THE TV IS BUSY", "ANOTHER PHONE IS IN CONTROL OF IT.");
            case 503:
                if (body != null && body.contains("noadb")) return of(NO_ADB, "ADB IS NOT SET UP", "SET UP ADB LAB IN VISOR ON THE TV, THEN TRY AGAIN.");
                return of(NOT_ALLOWED, "THE TV DOES NOT ALLOW IT", "THIS TV DOES NOT LET VISOR MAKE A MOUSE AND KEYBOARD.");
            default:
                if (status < 0) return of(NOT_FOUND, "TV NOT FOUND", "CHECK THAT THE TV IS ON AND ON THE SAME WIFI.");
                return of(ERROR, "TV ERROR " + status, "TRY AGAIN.");
        }
    }

    /** Asks until the TV gives a final answer, at most 60 times. */
    static Answer run(Ask ask, Waiter waiter) {
        int silent = 0;
        for (int i = 0; i < MOST_ASKS; i++) {
            Http.Reply r = ask.post();
            Answer a = read(r.status, r.body);
            if (a.what == NOT_FOUND && i > 0 && ++silent < 3) a = read(202, "");   // one lost request is not the end
            else if (r.status >= 0) silent = 0;
            if (a.what != WAIT) return a;
            waiter.asking();
            if (!waiter.second()) return of(CANCELLED, "", "");
        }
        return of(NO_ANSWER, "NO ANSWER ON THE TV", "NOBODY PRESSED OK. TRY AGAIN.");
    }
}
