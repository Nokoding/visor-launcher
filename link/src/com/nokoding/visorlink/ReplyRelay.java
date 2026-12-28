package com.nokoding.visorlink;

/**
 * 1.3: one round of the voice reply relay. GET /replies, fire each new reply through its notification action, then
 * POST /replies/ack. A reply id is handled once: if the TV lists it again (a lost ack), only the ack is sent again. Pure Java.
 */
final class ReplyRelay {
    interface Tv {
        Http.Reply get();
        Http.Reply ack(String json);
    }

    interface Fire {
        /** True when Android accepted the action. */
        boolean fire(Object handle, String text);
    }

    /** 1.4: opens an app on the phone. tap is the note's own tap action, or null when the notification is gone. */
    interface Opener {
        int open(Object tap, String pkg);
    }

    static final int OPEN_FAILED = 0, OPENED = 1, OPEN_TAP = 2;

    static final class Round {
        /** The HTTP status of the GET, -1 when the TV did not answer. */
        int status;
        int sent, failed, repeated, unacked, opened;
        /** 1.9: the TV asks for a Spotify sign in. */
        boolean spotify;
    }

    private final ReplyBook book;

    ReplyRelay(ReplyBook book) {
        this.book = book;
    }

    Round round(Tv tv, Fire fire, long now) {
        return round(tv, fire, null, now);
    }

    Round round(Tv tv, Fire fire, Opener opener, long now) {
        Round out = new Round();
        Http.Reply r = tv.get();
        out.status = r.status;
        if (r.status != 200) return out;
        out.spotify = ReplyModel.asksSpotify(r.body);
        for (ReplyModel.Reply reply : ReplyModel.parse(r.body)) {
            boolean ok;
            Boolean before = book.handled(reply.id);
            if (before != null) {
                ok = before;
                out.repeated++;
            } else if ("open".equals(reply.type)) {
                ReplyBook.Target t = book.target(reply.key);
                if (t != null && !t.pkg.equals(reply.pkg)) t = null;
                int how = OPEN_FAILED;
                try {
                    if (opener != null) how = opener.open(t == null ? null : t.tap, reply.pkg);
                } catch (RuntimeException x) {
                    how = OPEN_FAILED;
                }
                ok = how != OPEN_FAILED;
                if (how == OPEN_TAP) book.markTapped(reply.id);
                book.markHandled(reply.id, ok);
                if (ok) out.opened++; else out.failed++;
            } else if (!"reply".equals(reply.type)) {
                ok = false;
                out.failed++;
            } else {
                ReplyBook.Entry e = book.find(reply.key, reply.action);
                ok = false;
                if (e != null && !reply.text.trim().isEmpty()) {
                    book.sentText(reply.key, reply.text, now); // first: the app may repost before fire returns
                    try {
                        ok = fire.fire(e.handle, reply.text);
                    } catch (RuntimeException x) {
                        ok = false;
                    }
                }
                book.markHandled(reply.id, ok); // before the ack, so a lost ack never sends the text twice
                if (ok) out.sent++; else out.failed++;
            }
            Http.Reply a = tv.ack(ReplyModel.ackBody(reply.id, ok, book.wasTapped(reply.id)));
            if (a.status < 200 || a.status >= 300) out.unacked++;
        }
        return out;
    }
}
