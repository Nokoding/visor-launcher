package com.nokoding.visorlink;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.animation.ValueAnimator;

/**
 * The home screen (short since 1.15, docs/specs/menus.md): the TV's status, then the things done with it. Cards for an
 * update, a zip or something wrong are there only while they matter.
 */
final class HomeScreen extends Screen {
    private static final int A_NONE = 0, A_ACCESS = 1, A_PAIR = 2;

    private final SharedPreferences sp;
    private Chip accessChip, pairedChip, tvChip;
    private TextView tvLine, wrongLine;
    private GlowButton fix;
    private CutCard updatesCard, zipCard, playCard, controlCard, packsCard, spotifyCard, noteCard, settingsCard, wrongCard;
    private CyberSwitch forward;
    private ToggleRow musicRow;
    private CutCard offer;
    private int action = A_NONE;
    private boolean pinging;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener = new SharedPreferences.OnSharedPreferenceChangeListener() {
        @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
            refresh();
        }
    };
    private final Runnable playListener = new Runnable() {
        @Override public void run() { refresh(); }
    };

    HomeScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
    }

    @Override
    protected View build() {
        LinearLayout col = newColumn();

        CutCard hero = new CutCard(host, Ui.PINK);
        LinearLayout chips = Ui.row(host);
        accessChip = new Chip(host);
        pairedChip = new Chip(host);
        tvChip = new Chip(host);
        chips.addView(accessChip);
        chips.addView(pairedChip);
        chips.addView(tvChip);
        hero.addView(chips);
        tvLine = Ui.oneLine(Ui.text(host, "", 13, Ui.TEXT, true));
        tvLine.setPadding(0, Ui.dp(host, 10), 0, 0);
        hero.addView(tvLine);
        hero.setClickable(true);
        hero.setContentDescription("Your TV");
        hero.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { host.openDetail(Prefs.token(sp) == null ? "pair" : "yourtv"); }
        });
        hero.setLayoutParams(Ui.matchWrap(host, 4));
        col.addView(hero);

        // only while something is wrong: one line, and the button to what fixes it
        wrongCard = new CutCard(host, Ui.BAD);
        wrongLine = Ui.text(host, "", 13, Ui.TEXT, true);
        wrongCard.addView(wrongLine);
        fix = Ui.button(host, "", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { runFix(); }
        });
        wrongCard.addView(fix);
        col.addView(wrongCard);

        updatesCard = row(MsIcon.UPDATE, "UPDATES", "", "updates");
        col.addView(updatesCard);
        zipCard = CutCard.row(host, MsIcon.INVENTORY_2, "IMPORT ZIP", "", new Runnable() {
            @Override public void run() { host.openDetail("sendzip"); }
        });
        col.addView(zipCard);
        musicRow = new ToggleRow(host, "PHONE MUSIC", "", Prefs.phoneMusic(sp), new CyberSwitch.Listener() {
            @Override public void onChanged(boolean on) {
                sp.edit().putBoolean(Prefs.K_PHONE_MUSIC, on).putBoolean(Prefs.K_MUSIC_OFFERED, true).apply();
                dismissOffer();
            }
        });
        // offered once, when there is a TV to show it on
        if (!sp.getBoolean(Prefs.K_MUSIC_OFFERED, false) && !Prefs.phoneMusic(sp) && Prefs.token(sp) != null && accessGranted()) {
            offer = new CutCard(host, Ui.PINK);
            offer.addView(Ui.label(host, "NEW: PHONE MUSIC", 14, Ui.TEXT));
            offer.addView(Ui.help(host, "WHILE MUSIC PLAYS HERE, THE TV'S MUSIC SCREEN CAN SHOW IT. NEEDS VISOR 2.67 ON THE TV."), Ui.matchWrap(host, 6));
            offer.addView(Ui.button(host, "TURN ON", GlowButton.PRIMARY, new View.OnClickListener() {
                @Override public void onClick(View v) { if (!Prefs.phoneMusic(sp)) musicRow.toggle().toggle(); }
            }), Ui.matchWrap(host, 10));
            offer.addView(Ui.button(host, "NOT NOW", GlowButton.PRIMARY, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    sp.edit().putBoolean(Prefs.K_MUSIC_OFFERED, true).apply();
                    dismissOffer();
                }
            }), Ui.matchWrap(host, 8));
            col.addView(offer);
        }

        controlCard = row(MsIcon.MOUSE, "MOUSE AND KEYBOARD", "", "control");
        col.addView(controlCard);
        playCard = row(MsIcon.PLAY_CIRCLE, "PLAY ON TV", "", "play");
        col.addView(playCard);
        packsCard = row(MsIcon.INVENTORY_2, "PACKS", "", "packs");
        col.addView(packsCard);
        spotifyCard = row(MsIcon.MUSIC_NOTE, "SPOTIFY", "", "spotify");
        col.addView(spotifyCard);
        noteCard = row(MsIcon.NOTIFICATIONS, "NOTIFICATIONS", "", "notifications");
        forward = new CyberSwitch(host);
        forward.setOn(Prefs.forward(sp));
        forward.setContentDescription("Forward notifications");
        forward.setListener(new CyberSwitch.Listener() {
            @Override public void onChanged(boolean on) { sp.edit().putBoolean(Prefs.K_FORWARD, on).apply(); }
        });
        LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        side.rightMargin = Ui.dp(host, 24);
        noteCard.addView(forward, side);
        col.addView(noteCard);
        settingsCard = row(MsIcon.SETTINGS, "SETTINGS", "", "advanced");
        col.addView(settingsCard);
        refresh();
        return page(col);
    }

    /** The offer fades out, then its space closes. */
    private void dismissOffer() {
        final View v = offer;
        if (v == null) return;
        offer = null;
        final ViewGroup parent = (ViewGroup) v.getParent();
        if (parent == null) return;
        long ms = Anim.dur(host, 180);
        if (ms <= 0) {
            parent.removeView(v);
            return;
        }
        v.animate().alpha(0f).setDuration(ms).withEndAction(new Runnable() {
            @Override public void run() {
                final LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) v.getLayoutParams();
                final int h = v.getHeight(), top = p.topMargin, bottom = p.bottomMargin;
                ValueAnimator a = ValueAnimator.ofFloat(1f, 0f);
                a.setDuration(Math.max(1, Anim.dur(host, 220)));
                a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(ValueAnimator va) {
                        float f = (Float) va.getAnimatedValue();
                        p.height = Math.round(h * f);
                        p.topMargin = Math.round(top * f);
                        p.bottomMargin = Math.round(bottom * f);
                        v.requestLayout();
                        if (f <= 0f) parent.removeView(v);
                    }
                });
                a.start();
            }
        }).start();
    }

    @Override
    void onResume() {
        sp.registerOnSharedPreferenceChangeListener(prefListener);
        PlaySession.APP.listen(playListener);
        // the switch may have been changed on the NOTIFICATIONS page
        if (forward != null) forward.setOn(Prefs.forward(sp));
        refresh();
        checkTv();
    }

    @Override
    void onPause() {
        sp.unregisterOnSharedPreferenceChangeListener(prefListener);
        PlaySession.APP.forget(playListener);
    }

    // ------------------------------------------------------------------ state

    private boolean accessGranted() {
        NotificationManager nm = (NotificationManager) host.getSystemService(Context.NOTIFICATION_SERVICE);
        return nm != null && nm.isNotificationListenerAccessGranted(new ComponentName(host, LinkService.class));
    }

    private void refresh() {
        if (settingsCard == null) return;
        boolean access = accessGranted();
        boolean paired = Prefs.token(sp) != null;
        String r = sp.getString(Prefs.K_RESULT, "");

        accessChip.set(access ? "ACCESS ON" : "ACCESS OFF", access ? Ui.GOOD : Ui.BAD);
        if (LinkResult.UNPAIRED.equals(r) && !paired) pairedChip.set("UNPAIRED", Ui.BAD);
        else pairedChip.set(paired ? "PAIRED" : "NOT PAIRED", paired ? Ui.CYAN : Ui.BAD);
        if (!paired) tvChip.set("NO TV", Ui.DIM);
        else if (pinging || LinkResult.PAIRING.equals(r)) tvChip.set("CHECKING", Ui.DIM);
        else if (LinkResult.good(r)) tvChip.set("TV ONLINE", Ui.GOOD);
        else if (LinkResult.unreachable(r)) tvChip.set("TV OFFLINE", Ui.BAD);
        else tvChip.set(r.isEmpty() ? "TV UNKNOWN" : "TV ERROR", r.isEmpty() ? Ui.DIM : Ui.BAD);

        String name = Prefs.tvName(sp);
        if (paired) {
            Anim.swap(tvLine, name.isEmpty() ? Prefs.tvHost(sp) + ":" + Prefs.tvPort(sp) : name);
            tvLine.setTextColor(Ui.TEXT);
        } else {
            Anim.swap(tvLine, "NO TV PAIRED");
            tvLine.setTextColor(Ui.DIM);
        }

        boolean bad = paired && !pinging && !r.isEmpty() && !LinkResult.good(r) && !LinkResult.PAIRING.equals(r);
        action = !paired ? A_PAIR : !access ? A_ACCESS : A_NONE;
        wrongCard.setVisibility(action != A_NONE || bad ? View.VISIBLE : View.GONE);
        if (action == A_PAIR) {
            wrongLine.setText("NO TV IS PAIRED WITH THIS PHONE.");
            fix.setText("PAIR WITH YOUR TV");
        } else if (action == A_ACCESS) {
            wrongLine.setText("THE TV GETS NO NOTIFICATIONS UNTIL YOU ALLOW ACCESS.");
            fix.setText("ALLOW NOTIFICATION ACCESS");
        } else if (bad) {
            wrongLine.setText(r);
            fix.setText("OPEN YOUR TV");
        }

        controlCard.sub().setText(!paired ? "PAIR A TV FIRST" : LinkResult.unreachable(r) ? "TV NOT CONNECTED" : "READY");
        PlayJob job = PlaySession.APP.active();
        boolean on = job != null && (job.state == PlayJob.PLAYING || job.serving());
        playCard.sub().setText(on ? "NOW: " + job.title : "BROWSER, A VIDEO FILE OR A LINK");
        packsCard.sub().setText(SettingsRows.packs(host));
        spotifyCard.sub().setText(SpotifyScreen.state(sp));
        noteCard.sub().setText(SettingsRows.notifications(host, sp));
        settingsCard.sub().setText("VISOR LINK " + Updater.installedName(host));
        int zips = 0;
        for (ZipBox.Item it : ZipBox.APP.items()) if (!it.finished()) zips++;
        zipCard.sub().setText(ZipBox.APP.sending() ? "SENDING TO THE TV" : zips + (zips == 1 ? " ZIP WAITS" : " ZIPS WAIT") + " TO BE SENT");
        zipCard.setVisibility(ZipBox.APP.sending() || zips > 0 ? View.VISIBLE : View.GONE);
        UpdateLines up = Updater.lines(host);
        updatesCard.badge("UPDATES", up.waiting() ? "UPDATE" : "");
        updatesCard.sub().setText(up.home());
        updatesCard.setVisibility(up.waiting() ? View.VISIBLE : View.GONE);
    }

    private void runFix() {
        if (action == A_ACCESS) {
            try {
                host.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (RuntimeException e) {
                wrongLine.setText("COULD NOT OPEN. GO TO SETTINGS → NOTIFICATIONS → DEVICE AND APP NOTIFICATIONS");
            }
        } else {
            host.openDetail(action == A_PAIR ? "pair" : "yourtv");
        }
    }

    /** GET /ping each time the screen opens. 401 clears the token. */
    private void checkTv() {
        if (Prefs.token(sp) == null || pinging) return;
        pinging = true;
        refresh();
        new Thread(new Runnable() {
            @Override public void run() {
                final String r = Sender.ping(host);
                Prefs.setResult(sp, r);
                host.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        pinging = false;
                        refresh();
                    }
                });
            }
        }, "visorlink-ping").start();
    }
}
