package com.nokoding.visorlink;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.widget.LinearLayout;
import android.provider.Settings;

/** SETTINGS, YOUR TV: the one page about the paired TV. FORGET ALL sits at its bottom. */
final class YourTvScreen extends PageScreen {
    private final SharedPreferences sp;
    private String forgot = "";

    YourTvScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
    }

    @Override
    String title() {
        return "YOUR TV";
    }

    @Override
    boolean asksDeck() {
        return true;
    }

    @Override
    void fill(LinearLayout col) {
        boolean paired = Prefs.token(sp) != null;
        CutCard top = new CutCard(host, Ui.PINK);
        String name = Prefs.tvName(sp);
        top.addView(Ui.label(host, !paired ? "NO TV PAIRED" : name.isEmpty() ? "YOUR TV" : name, 18, Ui.TEXT));
        if (paired) {
            String r = sp.getString(Prefs.K_RESULT, "");
            line(top, "ADDRESS " + Prefs.tvHost(sp) + ":" + Prefs.tvPort(sp));
            Steps.Board b = StepHub.board;
            line(top, "VISOR " + (b != null && !b.deck.isEmpty() ? b.deck : StepClient.OLD_DECK.equals(StepHub.problemKind) ? "OLDER THAN 2.67" : "VERSION NOT READ"));
            line(top, LinkResult.good(r) ? "CONNECTED" : LinkResult.unreachable(r) ? "NOT CONNECTED" : r.isEmpty() ? "NOT CHECKED YET" : r);
        }
        col.addView(top);
        if (paired) {
            col.addView(runs(MsIcon.RESTART_ALT, "RESTART VISOR", "deck.restart"));
            heading(col, "OPEN ON THE TV");
            col.addView(runs(MsIcon.BLUETOOTH, "BLUETOOTH DEVICES", "open.remotes"));
            col.addView(runs(MsIcon.OPEN_IN_NEW, "DEVELOPER OPTIONS", "open.wireless"));
            col.addView(CutCard.row(host, MsIcon.MOBILE, "OPEN FROM TV", Settings.canDrawOverlays(host)
                    ? "THE TV CAN OPEN APPS ON THIS PHONE" : "OFF. A TAP ON A NOTIFICATION OPENS THEM", new Runnable() {
                @Override public void run() { OpenActions.askOverlay(host); }
            }));
        }
        heading(col, "PAIRING");
        col.addView(row(MsIcon.ADD_LINK, paired ? "PAIR ANOTHER TV" : "PAIR WITH YOUR TV", paired ? "REPLACES THIS ONE" : "NOT PAIRED", "pair"));
        if (paired) {
            col.addView(CutCard.row(host, MsIcon.LINK_OFF, "UNPAIR", "THIS PHONE FORGETS THE TV", new Runnable() {
                @Override public void run() { confirmUnpair(); }
            }));
        }
        col.addView(CutCard.row(host, MsIcon.DELETE_FOREVER, "FORGET ALL", forgot.isEmpty() ? "TV, LOG, ALEXA AND ADB HISTORY" : forgot, new Runnable() {
            @Override public void run() { confirmForgetAll(); }
        }));
    }

    private void line(CutCard card, String words) {
        card.addView(Ui.text(host, words, 12, Ui.DIM, false), Ui.matchWrap(host, 4));
    }

    private void confirmUnpair() {
        new AlertDialog.Builder(host).setTitle("UNPAIR?")
                .setMessage("THIS PHONE FORGETS ITS TOKEN. THE TV KEEPS THE PHONE IN ITS LIST UNTIL YOU REMOVE IT THERE.")
                .setPositiveButton("UNPAIR", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        Prefs.clearToken(sp);
                        Sender.forgetAddress();
                        Prefs.setResult(sp, LinkResult.UNPAIRED);
                        refill();
                    }
                }).setNegativeButton("CANCEL", null).show();
    }

    private void confirmForgetAll() {
        new AlertDialog.Builder(host).setTitle("FORGET ALL?")
                .setMessage("THIS PHONE FORGETS THE TV, THE LINK LOG, THE ALEXA SETUP AND THE ADB COMMAND HISTORY. YOU PAIR AGAIN TO USE THE APP.")
                .setPositiveButton("FORGET ALL", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { forgetAll(); }
                }).setNegativeButton("CANCEL", null).show();
    }

    private void forgetAll() {
        host.getSharedPreferences("visorlink_adb", Context.MODE_PRIVATE).edit().remove("history").remove("one_tap").apply();
        ReplyPoller.BOOK.clear();
        AlexaHub.forget(sp);
        LinkLog.clear(host);
        Prefs.clearToken(sp);
        Sender.forgetAddress();
        forgot = "FORGOTTEN.";
        refill();
    }
}
