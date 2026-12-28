package com.nokoding.visorlink;

import com.nokoding.visorlink.adb.PairingClient;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.util.Locale;

import javax.net.ssl.SSLException;

/**
 * Every ADB failure as one plain sentence of what is wrong, what to tap next and a short code to read out. The codes are
 * the ones the iPhone app uses. Pure Java. Never holds the pairing code.
 */
final class AdbTrouble {
    final String words, code;

    private AdbTrouble(String words, String code) {
        this.words = words;
        this.code = code;
    }

    String line() {
        return words + " (" + code + ")";
    }

    private static AdbTrouble of(String words, String code) {
        return new AdbTrouble(words, code);
    }

    static final AdbTrouble NO_POPUP = of("THE PHONE DOES NOT SEE THE TV'S CODE POP UP. OPEN PAIR DEVICE WITH PAIRING CODE ON THE TV, LEAVE IT OPEN, THEN TAP PAIR WITH CODE. IF IT SAYS THIS AGAIN, TYPE THE POP UP'S NUMBERS UNDER BY HAND", "A-FIND");
    static final AdbTrouble NO_CONNECT_PORT = of("PAIRED, BUT THE TV'S CONNECT PORT DID NOT SHOW UP. TAP CONNECT", "A-CPORT");
    static final AdbTrouble OLD_PHONE = of("THIS PHONE IS OLDER THAN ANDROID 12 AND CANNOT PAIR. PAIR FROM A COMPUTER WITH ADB PAIR, THEN TAP CONNECT UNDER BY HAND", "A-PHONE");

    /** For an exception while pairing, or while connecting or running a command. */
    static AdbTrouble from(Throwable e, boolean pairing) {
        String m = e.getMessage() == null ? "" : e.getMessage();
        if (e instanceof PairingClient.PairingException) {
            return m.startsWith("WRONG CODE")
                    ? of("THE CODE WAS NOT TAKEN. READ THE CODE THE TV SHOWS NOW, TYPE IT AND TAP PAIR WITH CODE", "A-WRONG")
                    : of(m + ". TAP PAIR WITH CODE AGAIN", "A-ADB");
        }
        // Android says "Read timed out", with a capital
        if ((e instanceof SocketTimeoutException && m.toLowerCase(Locale.ROOT).contains("read")) || m.equals("THE TV STOPPED ANSWERING")) {
            return of("THE TV STOPPED ANSWERING. CHECK THAT IT IS ON, THEN " + (pairing ? "TAP PAIR WITH CODE" : "TAP CONNECT"), "A-QUIET");
        }
        if (e instanceof ConnectException || e instanceof NoRouteToHostException || e instanceof SocketTimeoutException) {
            return pairing
                    ? of("NOTHING ANSWERED ON THE PAIRING PORT. LEAVE THE CODE POP UP OPEN ON THE TV, SAME WI-FI, THEN TAP PAIR WITH CODE", "A-PPORT")
                    : of("NOTHING ANSWERED ON THAT PORT. CHECK THE TV IS ON THIS WI-FI WITH WIRELESS DEBUGGING ON, THEN TAP CONNECT", "A-CPORT");
        }
        if (e instanceof SSLException) {
            return pairing
                    ? of("THAT PORT DID NOT TAKE THE PAIRING. USE THE PORT IN THE CODE POP UP, THEN TAP PAIR WITH CODE", "A-PTLS")
                    : of("THE TV DOES NOT KNOW THIS PHONE YET. OPEN PAIR DEVICE WITH PAIRING CODE ON THE TV, TYPE THE CODE AND TAP PAIR WITH CODE", "A-CTLS");
        }
        if (m.equals("STOPPED")) return of("STOPPED. TAP CONNECT", "A-STOP");
        if (m.equals("THE TV CLOSED THE CONNECTION")) return of("THE TV CLOSED THE CONNECTION. TAP CONNECT", "A-SHUT");
        return of((m.isEmpty() ? e.getClass().getSimpleName() : m) + ". TAP CONNECT", "A-ADB");
    }

    /** For a one tap that did not connect. Every way out that needs nothing from Deck is the TV's code. */
    static AdbTrouble tap(OneTap.Outcome o) {
        String code = " OPEN PAIR DEVICE WITH PAIRING CODE ON THE TV, TYPE THE CODE BELOW AND TAP PAIR WITH CODE";
        switch (o.result) {
            case OneTap.NEEDS_LAB:
                return of("VISOR ON THE TV CANNOT DO THE ONE TAP YET, IT HAS NO ADB OF ITS OWN." + code, "A-LAB");
            case OneTap.NOT_PAIRED:
                return of("THIS PHONE IS NOT PAIRED WITH VISOR." + code, "A-PAIR");
            case OneTap.OLD_DECK:
                return of("VISOR ON THE TV IS TOO OLD FOR THE ONE TAP." + code, "A-OLD");
            case OneTap.NO_TV:
                return of("VISOR ON THE TV DID NOT ANSWER. CHECK THE TV IS ON THIS WI-FI, THEN" + code, "A-TV");
            case OneTap.REFUSED:
                return of("THE TV SAID NO. TAP CONNECT AND PRESS OK ON THE TV'S REMOTE", "A-NO");
            case OneTap.ASK_FIRST:
                return of("TAP CONNECT. THE TV WILL ASK ONCE", "A-TAP");
            case OneTap.CANCELLED:
                return of("STOPPED. TAP CONNECT", "A-STOP");
            default:
                return of(o.words + ". TAP CONNECT, OR USE PAIR WITH CODE BELOW", "A-CARD");
        }
    }
}
