package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.27 ADB LAB, AUTO READ: finds the pairing port and the pairing code in the text of the Wireless debugging screens.
 * Pure Java. The accessibility service hands in the text of one window (every text node, in tree order), and this
 * class says what it is: the pairing dialog (a six digit code and an IP address and port), the main Wireless
 * debugging page (an IP address and port, the connect port, and no code), or nothing useful.
 *
 * The wording differs between Android versions, makers and languages, and nothing here was checked against the real
 * Google TV screen. So the parser does not depend on one wording:
 * - A label such as "pairing code" or "IP address & Port" helps, but is not needed.
 * - The fallback is the shape of the data: a text that is exactly six digits, and a text that holds
 *   a.b.c.d:port. That works in any language.
 * - Non breaking and special hyphens, bidi marks and non ASCII digits (Arabic-Indic and others) are cleaned up first.
 * - Anything unclear is said in notes, and nothing is guessed: two different six digit candidates give no code.
 */
final class AdbDialogParse {
    private AdbDialogParse() {}

    static final int KIND_NONE = 0, KIND_PAIRING = 1, KIND_PAGE = 2;
    static final String[] KIND_NAMES = {"NOTHING USEFUL", "PAIRING DIALOG", "WIRELESS DEBUGGING PAGE"};

    static final int MIN_PORT = 1024, MAX_PORT = 65535;

    /** What one window held. */
    static final class Result {
        int kind = KIND_NONE;
        /** The pairing port from the dialog, or -1. */
        int pairPort = -1;
        /** The connect port from the main page, or -1. */
        int connectPort = -1;
        String host = "";
        /** Six digits, or "" when none was found or it was ambiguous. */
        String code = "";
        final ArrayList<String> notes = new ArrayList<>();

        /** Port and code are both known: enough to pair. */
        boolean complete() { return kind == KIND_PAIRING && pairPort > 0 && code.length() == 6; }

        /** One line for the log. */
        String line() {
            StringBuilder b = new StringBuilder(KIND_NAMES[kind]);
            if (kind == KIND_PAIRING) b.append(": PORT ").append(pairPort > 0 ? String.valueOf(pairPort) : "NOT FOUND")
                    .append(", CODE ").append(code.isEmpty() ? "NOT FOUND" : code);
            if (kind == KIND_PAGE) b.append(": CONNECT PORT ").append(connectPort);
            if (!host.isEmpty()) b.append(", HOST ").append(host);
            return b.toString();
        }
    }

    private static final Pattern ADDR = Pattern.compile("(?<![\\d.])((?:\\d{1,3}\\.){3}\\d{1,3}):(\\d{1,5})(?!\\d)");
    private static final Pattern PORT_LABEL = Pattern.compile("(?i)\\bport\\b\\D{0,4}(\\d{4,5})(?!\\d)");
    private static final Pattern SIX = Pattern.compile("(?<![\\d])(\\d{3})[ -]?(\\d{3})(?![\\d])");
    private static final Pattern ONLY_SIX = Pattern.compile("^(\\d{3})[ -]?(\\d{3})$");
    private static final Pattern CODE_LABEL = Pattern.compile("(?i)pairing code|pair code|pairing pin|pairing passcode");

    /** Text cleaned for matching: ASCII digits, plain hyphen and space, no bidi marks, no control characters. */
    static String normalize(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == 0x200E || cp == 0x200F || cp == 0x061C || (cp >= 0x202A && cp <= 0x202E) || (cp >= 0x2066 && cp <= 0x2069)
                    || cp == 0x200B || cp == 0x200C || cp == 0x200D || cp == 0xFEFF) continue;
            if (cp == 0x00A0 || cp == 0x202F || cp == 0x2007 || cp == 0x2009 || cp == 0x2002 || cp == 0x2003) { b.append(' '); continue; }
            if (cp == 0x2010 || cp == 0x2011 || cp == 0x2012 || cp == 0x2013 || cp == 0x2212) { b.append('-'); continue; }
            if (cp == 0xFF1A) { b.append(':'); continue; }
            if (cp > 127 && Character.isDigit(cp)) {
                int d = Character.digit(cp, 10);
                if (d >= 0) { b.append((char) ('0' + d)); continue; }
            }
            if (cp < 32 && cp != '\n' && cp != '\t') { b.append(' '); continue; }
            b.appendCodePoint(cp);
        }
        return b.toString().replace('\t', ' ').trim();
    }

    static boolean validPort(int p) { return p >= MIN_PORT && p <= MAX_PORT; }

    /** Four dotted numbers, each 0 to 255. */
    static boolean validHost(String h) {
        if (h == null) return false;
        String[] p = h.split("\\.", -1);
        if (p.length != 4) return false;
        for (String x : p) {
            if (x.isEmpty() || x.length() > 3) return false;
            for (int i = 0; i < x.length(); i++) if (x.charAt(i) < '0' || x.charAt(i) > '9') return false;
            if (Integer.parseInt(x) > 255) return false;
        }
        return true;
    }

    /** One address found in the text. */
    private static final class Addr {
        final int index;
        final String host;
        final int port;
        Addr(int index, String host, int port) { this.index = index; this.host = host; this.port = port; }
    }

    private static final class Code {
        final int index;
        final String digits;
        Code(int index, String digits) { this.index = index; this.digits = digits; }
    }

    /**
     * Reads the texts of one window. Each entry is one text node (or one whole text if the window is flat). The same
     * window must not be mixed with another one: a pairing dialog and the page under it are parsed separately.
     */
    static Result parse(List<String> texts) {
        Result r = new Result();
        ArrayList<String> t = new ArrayList<>();
        if (texts != null) for (String s : texts) { String n = normalize(s); if (!n.isEmpty()) t.add(n); }
        if (t.isEmpty()) { r.notes.add("NO TEXT TO READ"); return r; }

        // addresses
        ArrayList<Addr> addrs = new ArrayList<>();
        for (int i = 0; i < t.size(); i++) {
            Matcher m = ADDR.matcher(t.get(i));
            while (m.find()) {
                String host = m.group(1);
                int port = Integer.parseInt(m.group(2));
                if (!validHost(host)) { r.notes.add("IGNORED A BAD ADDRESS " + m.group()); continue; }
                if (!validPort(port)) { r.notes.add("IGNORED A PORT OUT OF RANGE IN " + m.group()); continue; }
                addrs.add(new Addr(i, host, port));
            }
        }

        // the code: a label first, then the shape
        ArrayList<Code> labelled = new ArrayList<>();
        ArrayList<Code> shaped = new ArrayList<>();
        boolean label = false;
        for (int i = 0; i < t.size(); i++) {
            String s = t.get(i);
            Matcher lm = CODE_LABEL.matcher(s);
            if (lm.find()) {
                label = true;
                // in the same text, after the label
                Matcher sm = SIX.matcher(s.substring(lm.end()));
                if (sm.find()) { labelled.add(new Code(i, sm.group(1) + sm.group(2))); continue; }
                // the next one or two texts
                for (int k = i + 1; k <= i + 2 && k < t.size(); k++) {
                    Matcher om = ONLY_SIX.matcher(t.get(k));
                    if (om.matches()) { labelled.add(new Code(k, om.group(1) + om.group(2))); break; }
                }
            }
            Matcher om = ONLY_SIX.matcher(s);
            if (om.matches()) shaped.add(new Code(i, om.group(1) + om.group(2)));
        }
        String code = "";
        int codeAt = -1;
        String distinct = distinctOf(labelled);
        if (!labelled.isEmpty() && distinct != null) { code = distinct; codeAt = labelled.get(0).index; }
        else if (!labelled.isEmpty()) r.notes.add("SEVERAL DIFFERENT CODES AFTER THE LABEL, USED NONE");
        else {
            String d2 = distinctOf(shaped);
            if (!shaped.isEmpty() && d2 != null) { code = d2; codeAt = shaped.get(0).index; if (label) r.notes.add("CODE FOUND BY SHAPE, NOT BY ITS LABEL"); }
            else if (!shaped.isEmpty()) r.notes.add("SEVERAL DIFFERENT SIX DIGIT TEXTS, USED NONE");
        }

        // the address that goes with the code: after it if there is one, otherwise the closest
        Addr pick = null;
        if (!addrs.isEmpty()) {
            pick = addrs.get(0);
            if (codeAt >= 0) {
                int best = Integer.MAX_VALUE;
                for (Addr a : addrs) {
                    int d = a.index >= codeAt ? a.index - codeAt : (codeAt - a.index) + 1000;
                    if (d < best) { best = d; pick = a; }
                }
            }
            for (Addr a : addrs) if (a.port != pick.port) { r.notes.add("TWO DIFFERENT ADDRESSES SEEN, USED THE ONE NEAREST THE CODE"); break; }
        }

        String joined = String.join("\n", t).toLowerCase(Locale.ROOT);
        boolean wd = joined.contains("wireless debugging") || joined.contains("wireless adb");

        if (!code.isEmpty()) {
            r.kind = KIND_PAIRING;
            r.code = code;
            if (pick != null) { r.pairPort = pick.port; r.host = pick.host; }
            else {
                int pl = labelPort(t);
                if (pl > 0) { r.pairPort = pl; r.notes.add("PORT TAKEN FROM A PORT LABEL, NO ADDRESS SEEN"); }
                else r.notes.add("A CODE WAS FOUND BUT NO IP ADDRESS AND PORT");
            }
        } else if (pick != null) {
            // an address and no code: the main page if it looks like it, or a dialog whose code is hidden
            boolean pairWords = joined.contains("pairing code") || joined.contains("pair with device");
            if (pairWords && !joined.contains("pair device with pairing code") && !wd) {
                r.kind = KIND_PAIRING;
                r.pairPort = pick.port;
                r.host = pick.host;
                r.notes.add("THE DIALOG TEXT IS THERE BUT THE SIX DIGIT CODE IS NOT");
            } else {
                r.kind = KIND_PAGE;
                r.connectPort = pick.port;
                r.host = pick.host;
            }
        } else if (wd) {
            r.notes.add("THE WIRELESS DEBUGGING PAGE IS THERE BUT NO IP ADDRESS AND PORT IN ITS TEXT");
        } else {
            int pl = labelPort(t);
            if (pl > 0) r.notes.add("A PORT LABEL WITH " + pl + " WAS SEEN, BUT NO ADDRESS AND NO CODE");
        }
        return r;
    }

    /** The one value all candidates share, or null when they differ. */
    private static String distinctOf(List<Code> list) {
        String d = null;
        for (Code c : list) {
            if (d == null) d = c.digits;
            else if (!d.equals(c.digits)) return null;
        }
        return d;
    }

    private static int labelPort(List<String> t) {
        for (String s : t) {
            Matcher m = PORT_LABEL.matcher(s);
            if (m.find()) {
                int p = Integer.parseInt(m.group(1));
                if (validPort(p)) return p;
            }
        }
        return -1;
    }

    /**
     * Merges what several windows said into one view of the screen: the pairing dialog's port and code, and the
     * main page's connect port. A later complete read replaces an earlier one.
     */
    static final class Merge {
        int pairPort = -1, connectPort = -1;
        String code = "", host = "";

        void add(Result r) {
            if (r == null) return;
            if (r.kind == KIND_PAIRING) {
                if (r.pairPort > 0) pairPort = r.pairPort;
                if (!r.code.isEmpty()) code = r.code;
                if (!r.host.isEmpty()) host = r.host;
            } else if (r.kind == KIND_PAGE) {
                if (r.connectPort > 0) connectPort = r.connectPort;
                if (!r.host.isEmpty()) host = r.host;
            }
        }

        boolean canPair() { return pairPort > 0 && code.length() == 6; }
        boolean canConnect() { return connectPort > 0 && !host.isEmpty(); }
    }
}
