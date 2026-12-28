package com.nokoding.visorlink;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Collections;
import java.util.List;

/**
 * 1.13 PLAY ON TV: the sheet. A share of a video or a link opens it over the other app. With a TV paired and nothing against
 * it, it sends by itself after a short moment, CANCEL stops that. Opened without a share it shows what was sent last.
 * The activity is exported, so what arrives is treated as untrusted (PlayLink). NOT tried on a phone.
 */
public final class PlayActivity extends Activity {
    private static final long LEAD_MS = 1200;
    private static final String K_ASKED_NOTES = "play_asked_notes";

    private final PlaySession session = PlaySession.APP;
    private SharedPreferences sp;
    private PlayJob job;
    private View scrim, sheet;
    private LinearLayout body;
    private boolean closing, front, picking;
    private PlayAsk.Menu menu;
    private String menuWord = "";
    private String drawn = "";
    private final Runnable changed = new Runnable() {
        @Override public void run() { render(); }
    };
    private final Runnable go = new Runnable() {
        @Override public void run() { send(); }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        sp = Prefs.of(this);
        build();
        Intent i = getIntent();
        boolean shared = Intent.ACTION_SEND.equals(i.getAction()) && (i.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0;
        if (shared && saved == null) take(i);
        else job = session.active();
        if (!shared && job != null && job.fromPhone() && job.serving()) askToNotify(); // sent from the browser
        if (job == null) {
            finish();
            return;
        }
        render();
        rise();
    }

    /** Reads the share on a worker thread. */
    private void take(Intent i) {
        final PlayJob j = new PlayJob();
        job = j;
        final boolean text = i.getType() != null && i.getType().startsWith("text/");
        CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT), s = i.getCharSequenceExtra(Intent.EXTRA_SUBJECT);
        final String words = t == null ? null : t.toString(), subject = s == null ? "" : s.toString();
        String video = null;
        if (!text) {
            Parcelable p = stream(i);
            List<String> one = p instanceof Uri ? Collections.singletonList(p.toString()) : Collections.<String>emptyList();
            video = PlayLink.video(one, getPackageName());
            j.file = true;
            if (video != null) j.uri = Uri.parse(video);
        }
        j.head = text ? "LOOKING AT THE LINK" : "LOOKING AT THE VIDEO";
        final boolean bad = !text && video == null;
        Thread worker = new Thread(new Runnable() {
            @Override public void run() {
                final String[] problem = bad ? new String[] {"CANNOT PLAY THAT", "SHARE ONE VIDEO AT A TIME."}
                        : text ? PlayOpen.link(j, words, subject) : PlayOpen.file(getApplicationContext(), j);
                runOnUiThread(new Runnable() {
                    @Override public void run() { read(j, problem); }
                });
            }
        }, "visorlink-play-read");
        worker.setDaemon(true);
        worker.start();
    }

    @SuppressWarnings("deprecation") // the typed getter needs Android 13, this app starts at 9
    private static Parcelable stream(Intent i) {
        return i.getParcelableExtra(Intent.EXTRA_STREAM);
    }

    private void read(PlayJob j, String[] problem) {
        if (j != job || closing || isDestroyed()) {
            j.release();
            return;
        }
        if (problem != null) {
            j.state = PlayJob.FAILED;
            j.head = problem[0];
            j.help = problem[1];
        } else {
            j.state = PlayJob.READY;
            String tv = Prefs.tvName(sp);
            j.head = "PLAY ON " + (tv.isEmpty() ? "THE TV" : tv.toUpperCase(java.util.Locale.ROOT));
            j.help = "";
        }
        render();
        lead();
    }

    private boolean paired() { return Prefs.token(sp) != null; }

    /** The clear case starts by itself, a moment after it shows. */
    private void lead() {
        body.removeCallbacks(go);
        if (front && job != null && job.state == PlayJob.READY && job.warning.isEmpty() && paired()) body.postDelayed(go, LEAD_MS);
    }

    private void send() {
        body.removeCallbacks(go);
        if (closing || job == null || !paired()) return;
        picking = false;
        session.send(this, job);
        if (job.fromPhone()) askToNotify();
        render();
    }

    /** Android 13 and later: without this the notification with STOP stays hidden. Asked once. */
    private void askToNotify() {
        if (Build.VERSION.SDK_INT >= 33 && !sp.getBoolean(K_ASKED_NOTES, false)
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            sp.edit().putBoolean(K_ASKED_NOTES, true).apply();
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        front = true;
        session.listen(changed);
        if (job != null) {
            render();
            lead();
        }
    }

    @Override
    protected void onStop() {
        front = false;
        session.forget(changed);
        body.removeCallbacks(go); // nothing starts while the sheet is out of sight
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        // a job that was never sent lets go of its file
        if (job != null && job != session.active()) job.release();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        render();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (picking) {
            picking = false;
            render();
            return;
        }
        close(); // what was sent goes on, what was not sent is dropped
    }

    // ------------------------------------------------------------------ the players

    private void changePlayer() {
        picking = true;
        menu = null;
        menuWord = "ASKING THE TV";
        render();
        final String token = Prefs.token(sp);
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                AddressCache.Addr a = token == null ? null : Sender.address(sp);
                PlayHttp.Reply r = a == null ? null : PlayHttp.call(a.ip, a.port, PlayAsk.PATH, token, null);
                final PlayAsk.Menu m = r == null ? null : PlayAsk.menu(r.status, r.body);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (!picking || closing) return;
                        menu = m;
                        menuWord = m == null ? "TV NOT FOUND" : m.players.isEmpty() ? "NO VIDEO PLAYER ON THE TV" : "PICK THE PLAYER";
                        render();
                    }
                });
            }
        }, "visorlink-play-menu");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ the sheet

    private void build() {
        FrameLayout root = new FrameLayout(this);
        scrim = new View(this);
        scrim.setBackgroundColor(0xB3000000);
        scrim.setContentDescription("Close");
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { close(); }
        });
        root.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        CutCard card = new CutCard(this, Ui.PINK);
        card.setClickable(true); // a tap on the sheet does not close it
        TextView name = Ui.label(this, "PLAY ON TV", 18, Ui.PINK);
        name.setPadding(0, Ui.dp(this, 6), 0, 0);
        card.addView(name);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        card.addView(body, Ui.matchWrap(this, 4));
        FrameLayout pad = new FrameLayout(this);
        int p = Ui.dp(this, 10);
        pad.setPadding(p, p, p, p);
        pad.addView(card);
        scroll.addView(pad);
        root.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        sheet = scroll;
        // the sheet is as tall as what it says: a new height slides, it does not jump
        sheet.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                long d = Anim.dur(PlayActivity.this, 180);
                if (d <= 0 || closing || ob == 0 || ot == t || v.getAlpha() < 1f) return;
                v.setTranslationY(ot - t);
                v.animate().translationY(0f).setDuration(d).start();
            }
        });
        setContentView(root);
    }

    private void rise() {
        long d = Anim.dur(this, 220);
        if (d <= 0) return;
        scrim.setAlpha(0f);
        sheet.setAlpha(0f);
        sheet.setTranslationY(Ui.dpf(this, 80));
        scrim.animate().alpha(1f).setDuration(d).start();
        sheet.animate().alpha(1f).translationY(0f).setDuration(d).start();
    }

    private void close() {
        if (closing) return;
        closing = true;
        body.removeCallbacks(go);
        long d = Anim.dur(this, 180);
        if (d <= 0) {
            gone();
            return;
        }
        scrim.animate().alpha(0f).setDuration(d).start();
        sheet.animate().alpha(0f).translationY(Ui.dpf(this, 80)).setDuration(d).withEndAction(new Runnable() {
            @Override public void run() { gone(); }
        }).start();
    }

    @SuppressWarnings("deprecation")
    private void gone() {
        finish();
        overridePendingTransition(0, 0);
    }

    /** Draws the job's state. The same state is not drawn twice, a new one fades in. */
    private void render() {
        if (job == null || closing) return;
        // another video was sent since: this sheet follows the one that counts
        if (job.sent && session.active() != job && session.active() != null) job = session.active();
        String now = job.title + "|" + job.state + "|" + job.head + "|" + job.help + "|" + job.warning + "|" + job.serving() + "|" + paired()
                + "|" + picking + "|" + menuWord;
        if (now.equals(drawn)) return;
        boolean first = drawn.isEmpty();
        drawn = now;
        body.removeAllViews();
        if (picking) players();
        else state();
        long d = Anim.dur(this, 160);
        body.animate().cancel();
        body.setAlpha(first || d <= 0 ? 1f : 0f);
        if (!first && d > 0) body.animate().alpha(1f).setDuration(d).start();
    }

    private void line(String s, int size, int color, boolean bold) {
        if (s.isEmpty()) return;
        body.addView(Ui.text(this, s, size, color, bold), Ui.matchWrap(this, 8));
    }

    private void button(String label, int style, final Runnable run) {
        GlowButton b = Ui.button(this, label, style, new View.OnClickListener() {
            @Override public void onClick(View v) { if (!closing) run.run(); }
        });
        b.setMinimumHeight(Ui.dp(this, 52));
        b.setMinHeight(Ui.dp(this, 52));
        b.setLayoutParams(Ui.matchWrap(this, 10)); // grows with large text
        body.addView(b);
    }

    private void players() {
        line(menuWord, 14, Ui.TEXT, true);
        if (menu != null) {
            for (final PlayAsk.Player p : menu.players) {
                button(p.name, p.pkg.equals(menu.chosen) ? GlowButton.CYAN : GlowButton.QUIET, new Runnable() {
                    @Override public void run() {
                        sp.edit().putString(PlaySession.K_PLAYER, p.pkg).apply();
                        send();
                    }
                });
            }
        }
        button("BACK", GlowButton.QUIET, new Runnable() {
            @Override public void run() { onBackPressed(); }
        });
    }

    private void state() {
        line(job.title, 13, Ui.CYAN, false);
        boolean bad = job.state == PlayJob.FAILED;
        line(job.head, 16, bad ? Ui.BAD : job.state == PlayJob.PLAYING ? Ui.GOOD : Ui.TEXT, true);
        line(job.help, 12, Ui.DIM, false);
        boolean ready = job.state == PlayJob.READY;
        if (ready) line(job.warning, 12, Ui.PINK, true);
        if (ready && !paired()) line("NO TV IS PAIRED. PAIR IT ONCE, THEN SHARE AGAIN.", 12, Ui.DIM, false);
        if (bad && job.browsable) {
            button("OPEN IN THE BROWSER", GlowButton.PRIMARY, new Runnable() {
                @Override public void run() {
                    startActivity(BrowserActivity.open(PlayActivity.this, job.url));
                    close();
                }
            });
        }
        Runnable send = new Runnable() {
            @Override public void run() { send(); }
        };
        if (!paired() && (ready || bad)) {
            button("PAIR WITH YOUR TV", GlowButton.PRIMARY, new Runnable() {
                @Override public void run() {
                    startActivity(new Intent(PlayActivity.this, ShellActivity.class).putExtra(Updater.EXTRA_OPEN, "pair")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                    close();
                }
            });
        } else if (ready) {
            button(job.warning.isEmpty() ? "PLAY NOW" : "PLAY ANYWAY", GlowButton.PRIMARY, send);
        } else if (bad && job.what >= 0 && job.what != PlayAsk.OLD && job.what != PlayAsk.REFUSED) {
            button("TRY AGAIN", GlowButton.PRIMARY, send);
        } else if (bad && job.what < 0 && (job.opened() || !job.url.isEmpty()) && !job.type.isEmpty()) {
            button("TRY AGAIN", GlowButton.PRIMARY, send);
        } else if (job.state == PlayJob.STOPPED && !job.expired) {
            button("PLAY AGAIN", GlowButton.PRIMARY, send);
        }
        boolean asking = job.state == PlayJob.SENDING || job.state == PlayJob.WAITING;
        if (job.canStop()) {
            button("STOP", GlowButton.DANGER, new Runnable() {
                @Override public void run() { session.stopVideo(PlayActivity.this); }
            });
        }
        if (job.spare != null && (job.state == PlayJob.PLAYING || (bad && job.what >= 0 && job.what != PlayAsk.OLD))) {
            button("NOT PLAYING? SEND IT THROUGH THE PHONE", GlowButton.QUIET, new Runnable() {
                @Override public void run() {
                    job.relay = job.spare;
                    job.spare = null;
                    send();
                }
            });
        }
        boolean players = job.state == PlayJob.PLAYING || (bad && (job.what == PlayAsk.FAILED || job.what == PlayAsk.BAD_PLAYER));
        if (players && !job.site && paired()) {
            button("CHANGE PLAYER", GlowButton.CYAN, new Runnable() {
                @Override public void run() { changePlayer(); }
            });
        }
        // once it has played, leaving the sheet while the player changes must not end the video
        final boolean early = job.state == PlayJob.READING || ready || (asking && !job.played);
        button(early ? "CANCEL" : "CLOSE", GlowButton.QUIET, new Runnable() {
            @Override public void run() {
                if (early && job.sent && (job.state == PlayJob.SENDING || job.state == PlayJob.WAITING)) {
                    final android.content.Context app = getApplicationContext();
                    session.cancel(app, job, new PlaySession.Ended() {
                        @Override public void ended(String words) { Toast.makeText(app, words, Toast.LENGTH_LONG).show(); }
                    });
                }
                close();
            }
        });
    }
}
