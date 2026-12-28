package com.nokoding.visorlink;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 1.13 PLAY ON TV: the one job that was sent last, for the sheet, the home screen and the foreground service. Its methods
 * are called on the main thread. A title or an address is never written to a log. NOT tried on a phone or a TV.
 */
final class PlaySession {
    static final PlaySession APP = new PlaySession();
    static final String K_PLAYER = "play_player";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();
    private PlayJob active;

    private PlaySession() {}

    PlayJob active() { return active; }

    void listen(Runnable r) { listeners.add(r); }

    void forget(Runnable r) { listeners.remove(r); }

    private void tell() {
        for (Runnable r : listeners) r.run();
        PlayService.refresh();
    }

    /** Sends a job that is ready, again for TRY AGAIN, PLAY AGAIN and CHANGE PLAYER. A new one ends the one before. */
    void send(Context c, final PlayJob job) {
        final Context app = c.getApplicationContext();
        if (active != null && active != job) active.release();
        active = job;
        final int turn = ++job.turn;
        job.sent = true;
        job.state = PlayJob.SENDING;
        job.what = -1;
        job.expired = false;
        job.head = "SENDING TO THE TV";
        job.help = "";
        if (job.relay != null) watch(job);
        boolean serve = !job.fromPhone() || PlayService.start(app);
        if (!serve) {
            fail(job, "ANDROID DID NOT LET IT RUN", "OPEN VISOR LINK AND TRY AGAIN.");
            return;
        }
        tell();
        Thread t = new Thread(new Runnable() {
            @Override public void run() { work(app, job, turn); }
        }, "visorlink-play-send");
        t.setDaemon(true);
        t.start();
    }

    /** The phone stops serving and asking, without a word to the TV: its own reasons to end. */
    void stop(PlayJob job, String head, String help) {
        if (job == null) return;
        synchronized (job) { // not while the worker makes a server
            job.turn++;
            job.stopServer();
        }
        job.state = PlayJob.STOPPED;
        job.head = head;
        job.help = help;
        tell();
    }

    void stop() { stop(active, "SENDING STOPPED", "THE TV CAN NO LONGER READ THE VIDEO."); }

    /** STOP: the video stops on the TV (Deck 2.67), then this phone stops serving it. */
    void stopVideo(Context c) {
        PlayJob job = active;
        if (job == null) return;
        if (job.canStop()) takeBack(c.getApplicationContext(), job, true, null);
        // the notification's STOP while the TV still asks about a first video: that is a cancel
        else if (job.sent && (job.state == PlayJob.SENDING || job.state == PlayJob.WAITING)) takeBack(c.getApplicationContext(), job, false, null);
    }

    /** 1.17 told what CANCEL ended with, for the sheet that has closed by then. */
    interface Ended {
        void ended(String words);
    }

    /** CANCEL while the TV reads or asks: its card closes (Deck 2.67). */
    void cancel(Context c, PlayJob job, Ended done) {
        if (job != null && job.sent && job == active) takeBack(c.getApplicationContext(), job, false, done);
    }

    private void takeBack(final Context app, final PlayJob job, final boolean stop, final Ended done) {
        final int turn;
        synchronized (job) {
            job.takenStop = stop;
            job.takenTurn = job.turn;
            turn = ++job.turn;
        }
        job.state = PlayJob.STOPPING;
        job.head = stop ? "STOPPING ON THE TV" : "CANCELLING";
        job.help = "";
        tell();
        AdbRun.daemon("visorlink-play-stop", new Runnable() {
            @Override public void run() {
                PlayAsk.Back tv = back(app);
                PlayHttp.Reply r = stop ? tv.stop() : tv.delete();
                PlayAsk.Answer a = stop ? PlayAsk.stopped(r.status, r.body) : PlayAsk.takenBack(r.status, r.body);
                ended(app, job, turn, a, done);
            }
        });
    }

    /** The TV has answered: now the phone's own server goes. From any thread. */
    private void ended(final Context app, final PlayJob job, final int turn, final PlayAsk.Answer a, final Ended done) {
        LinkLog.add(app, "PLAY ON TV: " + a.title);
        main.post(new Runnable() {
            @Override public void run() {
                if (turn != job.turn) return; // sent again since
                synchronized (job) {
                    job.stopServer();
                }
                job.state = PlayJob.STOPPED;
                job.what = a.what;
                job.head = a.title;
                job.help = a.help;
                // an older TV: at least the phone's own part is over
                if (a.what == PlayAsk.OLD && job.fromPhone() && a.title.startsWith("NOT STOPPED")) job.head = "SENDING STOPPED";
                if (done != null) done.ended(a.help.isEmpty() ? a.title : a.title + ". " + a.help);
                tell();
            }
        });
    }

    private static PlayAsk.Back back(Context app) {
        SharedPreferences sp = Prefs.of(app);
        final String token = Prefs.token(sp);
        final AddressCache.Addr at = token == null ? null : Sender.address(sp);
        return new PlayAsk.Back() {
            @Override public PlayHttp.Reply delete() {
                if (at == null) return new PlayHttp.Reply(-1, "", false);
                return PlayHttp.call("DELETE", at.ip, at.port, PlayAsk.PATH, token, null, PlayHttp.ANSWER_MS);
            }

            @Override public PlayHttp.Reply stop() {
                if (at == null) return new PlayHttp.Reply(-1, "", false);
                return PlayHttp.call("POST", at.ip, at.port, PlayAsk.STOP_PATH, token, new PlayHttp.Body() {
                    @Override public String of(InetAddress local) { return PlayAsk.STOP_BODY; }
                }, PlayAsk.STOP_MS);
            }
        };
    }

    /** 1.16 the relay says when the site takes the link back. */
    private void watch(final PlayJob job) {
        job.relay.listener = new WebRelay.Listener() {
            @Override public void expired() {
                main.post(new Runnable() {
                    @Override public void run() {
                        if (job != active || job.expired || job.state == PlayJob.STOPPED || job.state == PlayJob.STOPPING) return;
                        job.expired = true;
                        stop(job, "THE LINK HAS EXPIRED", "RELOAD THE PAGE AND PRESS PLAY AGAIN.");
                    }
                });
            }
        };
    }

    private void fail(PlayJob job, String head, String help) {
        job.state = PlayJob.FAILED;
        job.head = head;
        job.help = help;
        if (!job.played) job.stopServer();
        tell();
    }

    // ------------------------------------------------------------------ the worker

    private void work(final Context app, final PlayJob job, final int turn) {
        SharedPreferences sp = Prefs.of(app);
        final String token = Prefs.token(sp);
        AddressCache.Addr at = token == null ? null : Sender.address(sp);
        String player = job.site ? "" : sp.getString(K_PLAYER, "");
        PlayAsk.Answer a;
        if (token == null) {
            a = new PlayAsk.Answer(PlayAsk.UNPAIRED, "NO TV PAIRED", "PAIR WITH YOUR TV, THEN TRY AGAIN.");
        } else {
            Run run = new Run(app, job, turn, token, at, player);
            a = at == null ? PlayAsk.notFound() : PlayAsk.run(run);
            // the TV may have a new address: search once, only when nothing reached it
            if (a.what == PlayAsk.NOT_FOUND && !run.reached && turn == job.turn) {
                AddressCache.Addr found = new TvResolver(app).refresh(token, SendFlow.REFRESH_MS);
                if (found != null) {
                    Prefs.saveAddress(sp, found.ip, found.port);
                    a = PlayAsk.run(new Run(app, job, turn, token, found, player));
                }
            }
            if (a.what == PlayAsk.BAD_PLAYER && !player.isEmpty()) {
                sp.edit().remove(K_PLAYER).apply();
                a = PlayAsk.run(new Run(app, job, turn, token, Sender.address(sp), ""));
            }
            if (a.what == PlayAsk.UNPAIRED) Prefs.clearTokenIf(sp, token);
        }
        if (a.what != PlayAsk.STOPPED) LinkLog.add(app, "PLAY ON TV: " + a.title);
        final PlayAsk.Answer done = a;
        main.post(new Runnable() {
            @Override public void run() {
                if (turn != job.turn || job != active || done.what == PlayAsk.STOPPED) return;
                job.what = done.what;
                if (done.what != PlayAsk.OPENED) {
                    fail(job, done.title, done.help);
                    return;
                }
                job.state = PlayJob.PLAYING;
                job.played = true;
                job.head = done.title;
                job.help = job.file ? "KEEP THE PHONE ON THE SAME WIFI. YOU CAN LOCK IT."
                        : job.relay != null ? "THE TV GETS THE VIDEO THROUGH THIS PHONE. KEEP IT ON THE SAME WIFI. YOU CAN LOCK IT."
                        : "THE PHONE IS NOT NEEDED WHILE IT PLAYS.";
                tell();
            }
        });
    }

    /** One try against one address. */
    private final class Run implements PlayAsk.Tv {
        private final Context app;
        private final PlayJob job;
        private final int turn;
        private final String token, player;
        private final AddressCache.Addr at;
        boolean reached;

        Run(Context app, PlayJob job, int turn, String token, AddressCache.Addr at, String player) {
            this.app = app;
            this.job = job;
            this.turn = turn;
            this.token = token;
            this.at = at;
            this.player = player;
        }

        @Override public PlayHttp.Reply post() {
            if (at == null || turn != job.turn) return new PlayHttp.Reply(-1, "", false);
            final PlayServer server = job.fromPhone() ? server() : null;
            if (job.fromPhone() && server == null) return new PlayHttp.Reply(-1, "", false);
            PlayHttp.Reply r = PlayHttp.call(at.ip, at.port, PlayAsk.PATH, token, new PlayHttp.Body() {
                @Override public String of(InetAddress local) {
                    String url = server == null ? job.url : server.url(local);
                    String body = PlayAsk.body(url, job.title, job.type, player);
                    // a very long link with a long title: the title can go
                    return body.getBytes(StandardCharsets.UTF_8).length <= PlayAsk.BODY_MAX ? body : PlayAsk.body(url, "", job.type, player);
                }
            });
            reached |= r.reached;
            // 1.17 CANCEL or STOP came while the TV had not answered yet: say it once more
            boolean taken;
            synchronized (job) {
                taken = job.takenTurn == turn && job.turn == turn + 1;
            }
            if (taken && r.reached) ended(app, job, turn + 1, PlayAsk.again(back(app), job.takenStop, r), null);
            return r;
        }

        /** The file server for this TV, made once. */
        private PlayServer server() {
            synchronized (job) {
                if (turn != job.turn || (job.relay == null && !job.opened())) return null;
                try {
                    InetAddress tv = InetAddress.getByName(at.ip); // a literal address, nothing is looked up
                    PlayServer s = job.server;
                    if (s != null && !s.closed() && s.only().equals(tv)) return s;
                    job.stopServer(); // the TV moved: a new server for its new address
                    Runnable quiet = new Runnable() {
                        @Override public void run() {
                            main.post(new Runnable() {
                                @Override public void run() {
                                    if (job == active) stop(job, "SENDING STOPPED", "NOTHING ASKED FOR THE VIDEO FOR AN HOUR.");
                                }
                            });
                        }
                    };
                    job.server = job.relay != null ? new PlayServer(job.relay, tv, PlayServer.IDLE_MS, quiet)
                            : new PlayServer(job, job.urlName, job.type, tv, PlayServer.IDLE_MS, quiet);
                    return job.server;
                } catch (IOException | RuntimeException e) {
                    return null;
                }
            }
        }

        @Override public PlayHttp.Reply get() {
            return at == null ? new PlayHttp.Reply(-1, "", false) : PlayHttp.call(at.ip, at.port, PlayAsk.PATH, token, null);
        }

        @Override public boolean second() {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return false;
            }
            return turn == job.turn;
        }

        @Override public void waiting(final PlayAsk.Answer a) {
            main.post(new Runnable() {
                @Override public void run() {
                    if (turn != job.turn) return;
                    job.state = PlayJob.WAITING;
                    job.what = a.what;
                    job.head = a.title;
                    job.help = a.help;
                    // 1.17 a YouTube link with two apps for it on the TV: the card asks which app
                    if (job.site && a.what == PlayAsk.CHOOSING) {
                        job.head = "PICK AN APP ON THE TV";
                        job.help = "THE TV SHOWS ITS APPS FOR THIS LINK. PICK ONE WITH ITS REMOTE.";
                    }
                    tell();
                }
            });
        }
    }
}
