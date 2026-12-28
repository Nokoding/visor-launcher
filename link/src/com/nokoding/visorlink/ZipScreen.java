package com.nokoding.visorlink;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.List;

/**
 * SEND ZIP (1.5): the zips handed over by the share sheet, "open with" or IMPORT ZIP. Any app can open this screen, so
 * nothing goes to the TV until SEND TO TV is tapped. The state lives in ZipBox. Every line wraps, so nothing is cut on a
 * narrow screen or with large text. NOT tried on a phone.
 */
final class ZipScreen extends Screen {
    private final SharedPreferences sp;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout col;
    private String drawn = "", note = "";
    private ProgressBar bar;
    private TextView barText;
    private ZipBox.Item sendingItem;
    private final Runnable redraw = new Runnable() {
        @Override public void run() { render(); }
    };
    private final Runnable heard = new Runnable() {
        @Override public void run() {
            ui.removeCallbacks(redraw);
            ui.post(redraw);
        }
    };

    ZipScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
    }

    @Override
    String title() {
        return "SEND ZIP";
    }

    @Override
    protected View build() {
        col = newColumn();
        render();
        return page(col);
    }

    @Override
    void onResume() {
        ZipBox.APP.changed = heard;
        render();
    }

    @Override
    void onPause() {
        if (ZipBox.APP.changed == heard) ZipBox.APP.changed = null;
        ui.removeCallbacks(redraw);
    }

    /** Back leaves and drops the zips. While a send runs it only leaves: the send goes on, and CANCEL stops it. */
    @Override
    boolean onBack() {
        ZipBox.APP.clear();
        return false;
    }

    private boolean paired() {
        return Prefs.token(sp) != null && !Prefs.tvHost(sp).isEmpty();
    }

    /** Draws the screen again when something other than the percentage changed. */
    void render() {
        if (col == null) return;
        ZipBox box = ZipBox.APP;
        List<ZipBox.Item> items = box.items();
        StringBuilder now = new StringBuilder().append(paired()).append(box.sending()).append(box.unpaired()).append(note);
        for (ZipBox.Item it : items) {
            now.append('|').append(it.name).append(it.state).append(it.kind).append(it.problem).append(it.size).append(it.state == ZipBox.SENDING && it.percent >= 100);
        }
        if (!now.toString().equals(drawn)) {
            drawn = now.toString();
            draw(box, items);
        }
        if (bar != null && sendingItem != null) {
            bar.setProgress(sendingItem.percent);
            barText.setText(sendingItem.percent >= 100 ? "THE TV IS UNPACKING IT" : "SENDING " + sendingItem.percent + "%");
        }
    }

    private void draw(final ZipBox box, List<ZipBox.Item> items) {
        col.removeAllViews();
        bar = null;
        barText = null;
        sendingItem = null;

        CutCard hero = new CutCard(host, Ui.PINK);
        String tv = Prefs.tvName(sp).isEmpty() ? Prefs.tvHost(sp) : Prefs.tvName(sp);
        hero.addView(Ui.label(host, paired() ? "TO " + tv : "NOT PAIRED", 15, paired() ? Ui.TEXT : Ui.BAD));
        hero.addView(Ui.help(host, items.isEmpty() ? "NO ZIP YET. PICK A SOUND, ICON OR WALLPAPER PACK."
                : "NOTHING IS SENT UNTIL YOU TAP SEND TO TV."), Ui.matchWrap(host, 8));
        if (!note.isEmpty()) hero.addView(Ui.text(host, note, 13, Ui.BAD, true), Ui.matchWrap(host, 8));
        col.addView(hero);

        boolean failed = false, ready = false, open = false;
        for (ZipBox.Item it : items) {
            col.addView(card(box, it));
            failed |= it.state == ZipBox.FAILED;
            ready |= it.state == ZipBox.READY;
            open |= it.state == ZipBox.READY || it.state == ZipBox.FAILED || it.state == ZipBox.COPYING;
        }

        if (box.sending()) {
            col.addView(button("CANCEL", GlowButton.DANGER, new View.OnClickListener() {
                @Override public void onClick(View v) { box.cancel(); }
            }));
            return;
        }
        if (!paired() || box.unpaired()) {
            col.addView(button("PAIR", paired() ? GlowButton.CYAN : GlowButton.PRIMARY, new View.OnClickListener() {
                @Override public void onClick(View v) { host.openDetail("pair"); }
            }));
        }
        if (paired() && open) {
            GlowButton send = button(failed && !ready ? "TRY AGAIN" : "SEND TO TV", GlowButton.PRIMARY, new View.OnClickListener() {
                @Override public void onClick(View v) { send(); }
            });
            send.setEnabled(box.canSend());
            col.addView(send);
        }
        col.addView(button(items.isEmpty() ? "PICK A ZIP" : "ADD ANOTHER ZIP", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { host.pickZip(); }
        }));
        if (!items.isEmpty() && !open) {
            col.addView(button("DONE", GlowButton.CYAN, new View.OnClickListener() {
                @Override public void onClick(View v) { host.onBackPressed(); }
            }));
        }
    }

    /** A full width button that grows with large text instead of cutting it. */
    private GlowButton button(String label, int style, View.OnClickListener l) {
        GlowButton b = Ui.button(host, label, style, l);
        b.setMinimumHeight(Ui.dp(host, 52));
        b.setLayoutParams(Ui.lp(host, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        int p = b.getPaddingLeft();
        b.setPadding(p, Ui.dp(host, 14), p, Ui.dp(host, 14));
        return b;
    }

    private static String word(String kind) {
        return ZipPeek.SOUND.equals(kind) ? "SOUNDS" : ZipPeek.ICON.equals(kind) ? "ICONS" : ZipPeek.WALLPAPER.equals(kind) ? "WALLPAPER" : "";
    }

    private View card(final ZipBox box, final ZipBox.Item it) {
        CutCard card = new CutCard(host, it.state == ZipBox.DONE ? Ui.GOOD : it.state == ZipBox.BAD || it.state == ZipBox.FAILED ? Ui.BAD : Ui.PURPLE);
        card.addView(Ui.label(host, it.name, 15, Ui.TEXT));
        if (it.state == ZipBox.COPYING) {
            line(card, "READING THE FILE", Ui.DIM);
            return card;
        }
        if (it.state == ZipBox.BAD) {
            line(card, it.problem, Ui.BAD);
            return card;
        }
        line(card, PackLimits.size(it.size) + (it.kind.isEmpty() ? "" : ", " + word(it.kind)), Ui.DIM);
        if (it.state == ZipBox.READY || it.state == ZipBox.FAILED) {
            if (!it.problem.isEmpty()) line(card, it.problem, Ui.BAD);
            if (it.found.isEmpty() || it.kind.isEmpty()) {
                line(card, "WHAT IS IN IT? PICK ONE.", Ui.TEXT);
                for (final String k : new String[] {ZipPeek.SOUND, ZipPeek.ICON, ZipPeek.WALLPAPER}) {
                    card.addView(button(word(k), k.equals(it.kind) ? GlowButton.CYAN : GlowButton.QUIET, new View.OnClickListener() {
                        @Override public void onClick(View v) { box.choose(it, k); }
                    }));
                }
            }
            card.addView(new ToggleRow(host, "USE IT RIGHT AWAY", "THE TV SWITCHES TO IT AS SOON AS IT LANDS", it.use, new CyberSwitch.Listener() {
                @Override public void onChanged(boolean on) { it.use = on; }
            }), Ui.matchWrap(host, 6));
        } else if (it.state == ZipBox.WAITING) {
            line(card, "WAITING", Ui.DIM);
        } else if (it.state == ZipBox.SENDING) {
            sendingItem = it;
            bar = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            card.addView(bar, Ui.matchWrap(host, 8));
            barText = Ui.text(host, "", 13, Ui.CYAN, true);
            card.addView(barText);
        } else if (it.state == ZipBox.DONE) {
            line(card, "ON THE TV" + (it.used ? ", IN USE" : ""), Ui.GOOD);
            line(card, "INSTALLED AS " + it.installed + ", " + it.files + (it.files == 1 ? " FILE" : " FILES"), Ui.DIM);
            if (it.review > 0) line(card, "PICK " + it.review + (it.review == 1 ? " SOUND" : " SOUNDS") + " ON THE TV", Ui.CYAN);
        } else if (it.state == ZipBox.CANCELLED) {
            line(card, "CANCELLED", Ui.DIM);
        }
        return card;
    }

    private void line(CutCard card, String s, int color) {
        card.addView(Ui.text(host, s, 13, color, false), Ui.matchWrap(host, 5));
    }

    private void send() {
        String token = Prefs.token(sp);
        String h = Prefs.tvHost(sp);
        if (token == null || h.isEmpty()) return;
        if (!Address.isPrivateHost(h)) {
            note = "THE TV ADDRESS IS NOT A HOME NETWORK ADDRESS";
            render();
            return;
        }
        note = "";
        final ZipBox box = ZipBox.APP;
        if (!box.start()) return;
        final PackClient c = new PackClient(h, Prefs.tvPort(sp), token);
        new Thread(new Runnable() {
            @Override public void run() { box.run(c); }
        }, "visorlink-zip").start();
    }
}
