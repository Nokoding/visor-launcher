package com.nokoding.visorlink;

import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 1.14 guided setup (design rules 16 to 21): one step, one sentence, one big button that makes the TV do it. The phone asks
 * Deck every 1.5 seconds and moves on by itself. At the end the step that was tapped first runs, which is the real try.
 */
final class StepGuideScreen extends Screen {
    private static final int ASK_MS = 1500, ALLOW_MS = 1000, END_MS = 1100;

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView place, name, say, code, why, doneName;
    private LinearLayout doneRow;
    private TvMock tv;
    private GlowButton button;
    private Steps.Guide guide;
    private String shownId = "";
    private String allowId = "", allowCode = "", allowWords = "";
    private boolean front, asking, allowAsking, finished;

    private final Runnable tick = new Runnable() {
        @Override public void run() { ask(); }
    };
    private final Runnable allowTick = new Runnable() {
        @Override public void run() { askAllow(); }
    };
    private final Runnable end = new Runnable() {
        @Override public void run() { finishAndRun(); }
    };

    StepGuideScreen(MainActivity host) {
        super(host);
    }

    @Override
    String title() {
        return "SET UP";
    }

    @Override
    protected View build() {
        LinearLayout col = newColumn();
        doneRow = Ui.row(host);
        doneRow.setGravity(Gravity.CENTER_VERTICAL);
        doneRow.addView(new StepIcon(host, MsIcon.CHECK_CIRCLE, Ui.GOOD), new LinearLayout.LayoutParams(Ui.dp(host, 22), Ui.dp(host, 22)));
        doneName = Ui.label(host, "", 13, Ui.GOOD);
        doneName.setPadding(Ui.dp(host, 8), 0, 0, 0);
        doneRow.addView(doneName);
        doneRow.setVisibility(View.INVISIBLE);
        col.addView(doneRow, Ui.matchWrap(host, 4));

        CutCard card = new CutCard(host, Ui.PINK);
        place = Ui.label(host, "", 12, Ui.PURPLE);
        card.addView(place);
        name = Ui.label(host, "ASKING THE TV", 20, Ui.TEXT);
        card.addView(name, Ui.matchWrap(host, 8));
        say = Ui.text(host, "", 16, Ui.TEXT, false);
        card.addView(say, Ui.matchWrap(host, 10));
        tv = new TvMock(host);
        card.addView(tv, Ui.lp(host, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(host, 170), 14));
        code = Ui.text(host, "", 28, Ui.CYAN, true);
        code.setGravity(Gravity.CENTER);
        card.addView(code, Ui.matchWrap(host, 12));
        why = Ui.text(host, "", 13, Ui.BAD, false);
        card.addView(why, Ui.matchWrap(host, 10));
        button = Ui.button(host, "", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { press(); }
        });
        button.setTextSize(19);
        card.addView(button, Ui.lp(host, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(host, 68), 14));
        col.addView(card);
        Anim.visible(tv, false);
        Anim.visible(code, false);
        Anim.visible(why, false);
        Anim.visible(button, false);
        return page(col);
    }

    @Override
    void onResume() {
        front = true;
        finished = false;
        main.removeCallbacks(tick);
        main.post(tick);
        if (!allowId.isEmpty()) main.post(allowTick);
    }

    @Override
    void onPause() {
        front = false;
        main.removeCallbacks(tick);
        main.removeCallbacks(allowTick);
        main.removeCallbacks(end);
    }

    private void next() {
        main.removeCallbacks(tick);
        if (front && !finished) main.postDelayed(tick, ASK_MS);
    }

    private void ask() {
        if (asking || !front || finished) return;
        asking = true;
        new Thread(new Runnable() {
            @Override public void run() {
                Steps.Guide got = null;
                Steps.Board board = null;
                String words = "";
                try {
                    StepClient c = StepHub.client(host.getApplicationContext());
                    got = c.guide();
                    Steps.Card now = got.now();
                    // the list says whether the tapped step needs the adb at all
                    if (!StepHub.pending.isEmpty() && (got.ready || now == null || !"allow".equals(now.id))) board = c.board();
                } catch (StepClient.Fail f) {
                    words = f.getMessage();
                }
                final Steps.Guide g = got;
                final Steps.Board b = board;
                final String w = words;
                main.post(new Runnable() {
                    @Override public void run() {
                        asking = false;
                        if (!front || finished) return;
                        if (b != null) StepHub.board = b;
                        if (g == null) trouble(w);
                        else {
                            guide = g;
                            draw(b);
                        }
                        next();
                    }
                });
            }
        }, "visorlink-guide").start();
    }

    private void trouble(String words) {
        guide = null;
        shownId = "";
        place.setText("");
        Anim.swap(name, "NO ANSWER");
        say.setText(words);
        Anim.visible(tv, false);
        Anim.visible(code, false);
        Anim.visible(why, false);
        Anim.visible(button, true);
        button.setEnabled(true);
        button.setText("TRY AGAIN");
    }

    private void draw(Steps.Board b) {
        Steps.Step tapped = b == null ? null : b.find(StepHub.pending);
        // a step that only needed the phone to be allowed must not ask for the adb
        boolean enough = tapped != null && !tapped.shell && tapped.why.isEmpty();
        Steps.Card c = guide.now();
        if (guide.ready || enough || c == null) {
            if (guide.ready || enough) allSet();
            return;
        }
        if (!c.id.equals(shownId)) {
            if (!shownId.isEmpty()) done(shownId);
            shownId = c.id;
            Anim.swap(name, c.title);
        }
        place.setText("STEP " + guide.place() + " OF " + guide.cards.size());
        boolean allowing = "allow".equals(c.act) && !allowId.isEmpty();
        say.setText(allowing ? "Press OK on the TV if it shows this code." : c.say);
        Anim.visible(tv, !c.page.isEmpty());
        tv.show(c.page, c.row);
        Anim.visible(code, allowing);
        code.setText(allowCode);
        String bad = "failed".equals(c.state) ? c.why + (c.code.isEmpty() ? "" : " (" + c.code + ")") : allowWords;
        Anim.visible(why, !bad.isEmpty());
        why.setText(bad);
        boolean press = !c.button.isEmpty() && !allowing;
        Anim.visible(button, press);
        button.setText(c.button);
        button.setEnabled(true);
    }

    /** The check mark for the step that just passed. */
    private void done(String id) {
        if (guide == null) return;
        for (Steps.Card c : guide.cards) {
            if (c.id.equals(id) && "done".equals(c.state)) {
                doneName.setText(c.title);
                Anim.visible(doneRow, true, View.INVISIBLE);
            }
        }
    }

    private void allSet() {
        if (finished) return;
        finished = true;
        if (!shownId.isEmpty()) done(shownId);
        place.setText("");
        Anim.swap(name, "ALL SET");
        say.setText(StepHub.pending.isEmpty() ? "Every step is done." : "Running your step now.");
        Anim.visible(tv, false);
        Anim.visible(code, false);
        Anim.visible(why, false);
        Anim.visible(button, false);
        main.postDelayed(end, END_MS);
    }

    private void finishAndRun() {
        if (!front) return;
        String id = StepHub.pending;
        StepHub.pending = "";
        host.popDetail();
        // the result lands under the step on the list. A second failure stays there and opens nothing by itself
        if (!id.isEmpty()) StepHub.start(host, id, null);
    }

    private void press() {
        if (guide == null) {
            main.removeCallbacks(tick);
            ask();
            return;
        }
        final Steps.Card c = guide.now();
        if (c == null) return;
        button.setEnabled(false);
        allowWords = "";
        final boolean allow = "allow".equals(c.act);
        new Thread(new Runnable() {
            @Override public void run() {
                Steps.Allow a = null;
                String words = "";
                try {
                    StepClient tvc = StepHub.client(host.getApplicationContext());
                    if (allow) a = tvc.allow();
                    else tvc.guideDo(c.act);
                } catch (StepClient.Fail f) {
                    words = f.getMessage();
                }
                final Steps.Allow got = a;
                final String w = words;
                main.post(new Runnable() {
                    @Override public void run() {
                        allowWords = w;
                        if (got != null && "waiting".equals(got.state)) {
                            allowId = got.id;
                            allowCode = got.code;
                            main.removeCallbacks(allowTick);
                            if (front) main.postDelayed(allowTick, ALLOW_MS);
                        }
                        if (front) {
                            main.removeCallbacks(tick);
                            ask();
                        }
                    }
                });
            }
        }, "visorlink-guide-do").start();
    }

    private void askAllow() {
        if (!front || allowId.isEmpty() || allowAsking) return;
        allowAsking = true;
        final String id = allowId;
        new Thread(new Runnable() {
            @Override public void run() {
                Steps.Allow a = null;
                String words = "";
                try {
                    a = StepHub.client(host.getApplicationContext()).allowState(id);
                } catch (StepClient.Fail f) {
                    words = StepClient.OFFLINE.equals(f.kind) ? "" : f.getMessage();
                    if (!words.isEmpty()) a = new Steps.Allow();
                }
                final Steps.Allow got = a;
                final String w = words;
                main.post(new Runnable() {
                    @Override public void run() {
                        allowAsking = false;
                        if (got != null && !"waiting".equals(got.state)) {
                            allowId = "";
                            allowWords = "allowed".equals(got.state) ? ""
                                    : "refused".equals(got.state) ? "THE TV SAID NO. ASK AGAIN IF THAT WAS A SLIP."
                                    : !got.why.isEmpty() ? got.why : w.isEmpty() ? "THE CARD ON THE TV RAN OUT" : w;
                        }
                        if (front && !allowId.isEmpty()) main.postDelayed(allowTick, ALLOW_MS);
                    }
                });
            }
        }, "visorlink-allow").start();
    }
}
