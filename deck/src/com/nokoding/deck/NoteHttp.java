package com.nokoding.deck;

import java.util.HashMap;
import java.util.Locale;

/**
 * 2.23: the plain HTTP parts of the receiver, pure Java: read a request head, pick the route, check the body
 * length, and name a status. The socket code (NoteServer) only moves bytes.
 *
 * Routes: POST /pair (no token, only while the pairing window is open), POST /note and GET /ping (need the
 * token in X-Visor-Token). Anything else is 404, a
 * known path with the wrong method is 405.
 */
final class NoteHttp {
    private NoteHttp() {}

    static final int HEAD_MAX = 4096, MAX_HEADERS = 40;
    static final int R_NONE = 0, R_PAIR = 1, R_NOTE = 2, R_PING = 3, R_REPLIES = 6, R_REPLY_ACK = 7;

    static final class Head {
        String method = "", path = "";
        /** 2.57: what stood after the ? of the path, "" when nothing. */
        String query = "";
        final HashMap<String, String> headers = new HashMap<>();
        long contentLength = -1;

        String header(String name) { return headers.get(name.toLowerCase(Locale.ROOT)); }
    }

    /** Reads the request line and headers (the text before the blank line). Null when it is not a usable HTTP request. */
    static Head parseHead(String text) {
        if (text == null || text.length() > HEAD_MAX) return null;
        String[] lines = text.split("\r\n", -1);
        if (lines.length < 1 || lines.length > MAX_HEADERS + 2) return null;
        String[] rl = lines[0].split(" ");
        if (rl.length != 3 || !rl[2].startsWith("HTTP/1.")) return null;
        Head h = new Head();
        h.method = rl[0];
        String p = rl[1];
        int q = p.indexOf('?');
        h.path = q >= 0 ? p.substring(0, q) : p;
        h.query = q >= 0 ? p.substring(q + 1) : "";
        if (h.method.isEmpty() || !h.path.startsWith("/")) return null;
        for (int i = 1; i < lines.length; i++) {
            String l = lines[i];
            if (l.isEmpty()) continue;
            int c = l.indexOf(':');
            if (c <= 0) return null;
            h.headers.put(l.substring(0, c).trim().toLowerCase(Locale.ROOT), l.substring(c + 1).trim());
        }
        String cl = h.headers.get("content-length");
        if (cl != null) {
            if (cl.isEmpty() || cl.length() > 9) return null;
            for (int i = 0; i < cl.length(); i++) if (cl.charAt(i) < '0' || cl.charAt(i) > '9') return null;
            h.contentLength = Long.parseLong(cl);
        }
        return h;
    }

    /** Result of route(): the route, or a status to answer with. */
    static final class Route {
        int route = R_NONE, status;
    }

    static Route route(String method, String path) {
        Route r = new Route();
        int want;
        String m;
        if ("/pair".equals(path)) { want = R_PAIR; m = "POST"; }
        else if ("/note".equals(path)) { want = R_NOTE; m = "POST"; }
        else if ("/ping".equals(path)) { want = R_PING; m = "GET"; }
        else if ("/replies".equals(path)) { want = R_REPLIES; m = "GET"; }
        else if ("/replies/ack".equals(path)) { want = R_REPLY_ACK; m = "POST"; }
        else { r.status = 404; return r; }
        if (!m.equals(method)) { r.status = 405; return r; }
        r.route = want;
        return r;
    }

    /** 0 when a body of this declared length may be read, else the status: 411 no length, 413 too big. */
    static int bodyStatus(long contentLength) { return bodyStatus(contentLength, NoteLink.BODY_MAX); }

    /** Same, with the largest body the caller takes. */
    static int bodyStatus(long contentLength, int max) {
        if (contentLength < 0) return 411;
        return contentLength > max ? 413 : 0;
    }

    static String reason(int status) {
        switch (status) {
            case 200: return "OK";
            case 202: return "Accepted";
            case 503: return "Service Unavailable";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 409: return "Conflict";
            case 411: return "Length Required";
            case 413: return "Payload Too Large";
            case 415: return "Unsupported Media Type";
            case 500: return "Internal Server Error";
            case 507: return "Insufficient Storage";
            case 422: return "Unprocessable Content";
            case 429: return "Too Many Requests";
            default: return "Error";
        }
    }

    /** A whole response. The body is JSON text, or empty. */
    static String response(int status, String json) {
        String b = json == null ? "" : json;
        return "HTTP/1.1 " + status + " " + reason(status) + "\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: "
                + b.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + "\r\nConnection: close\r\n\r\n" + b;
    }
}
