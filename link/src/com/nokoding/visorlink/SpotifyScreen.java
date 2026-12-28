package com.nokoding.visorlink;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.security.SecureRandom;

/**
 * 1.8 Spotify: sign in to Spotify in the browser, then hand the sign in to Deck. The refresh token is only ever held in
 * memory here and is forgotten once the TV has it. Not tried on a phone.
 */
final class SpotifyScreen extends Screen {
    private static final String K_DONE = "spot_done";

    /** 1.15: the home row. This phone only knows of the sign ins it did itself. */
    static String state(SharedPreferences sp) {
        long at = sp.getLong(K_DONE, 0);
        return at == 0 ? "NOT SIGNED IN FROM THIS PHONE" : "TV SIGNED IN " + new java.text.SimpleDateFormat("d MMM", java.util.Locale.US).format(new java.util.Date(at)).toUpperCase(java.util.Locale.US);
    }

    private static final String K_CLIENT = "spot_client", K_VERIFIER = "spot_verifier", K_STATE = "spot_state", K_UNTIL = "spot_until";
    private static final long PENDING_MS = 10 * 60_000L;
    private final SharedPreferences sp;
    private final Handler main = new Handler(Looper.getMainLooper());
    private EditText field;
    private TextView line, codeLine;
    private GlowButton signIn, send, cancel;
    private CutCard how;

    /** Held only between Spotify's answer and the TV taking it. */
    private String refresh = "";
    private SpotLogin.Offer offer;
    private boolean confirmed;
    /** Goes up on cancel, so a background answer for the old try is dropped. */
    private int round;
    private String says = "";

    SpotifyScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
    }

    @Override
    String title() {
        return "SPOTIFY";
    }

    @Override
    protected View build() {
        LinearLayout col = newColumn();
        col.addView(Ui.help(host, "LETS VISOR SHOW AND CONTROL WHAT SPOTIFY PLAYS ON YOUR COMPUTER, PHONE OR ANY OTHER DEVICE. THE MUSIC STAYS WHERE IT IS. NEEDS SPOTIFY PREMIUM."));
        how = Fold.make(host, "YOUR OWN SPOTIFY APP", Ui.PURPLE, own().isEmpty());
        LinearLayout body = Fold.body(how);
        step(body, "VISOR HAS NO SPOTIFY APP OF ITS OWN. YOU MAKE ONE ONCE, IN A FEW MINUTES.");
        step(body, "1. OPEN THE SPOTIFY DEVELOPER DASHBOARD AND SIGN IN WITH YOUR PREMIUM ACCOUNT. IF THE PAGE LOOKS CRAMPED, SWITCH ON DESKTOP SITE IN THE BROWSER'S MENU.");
        body.addView(tall(Ui.button(host, "OPEN SPOTIFY DASHBOARD", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { open("https://developer.spotify.com/dashboard"); }
        })));
        step(body, "2. TAP CREATE APP. ANY NAME AND DESCRIPTION WILL DO. IF YOU ALREADY HAVE AN APP THERE, YOU CAN USE IT.");
        step(body, "3. UNDER REDIRECT URIS ADD THIS ADDRESS: " + SpotPkce.REDIRECT + "  THEN TICK WEB API, ACCEPT THE TERMS AND SAVE.");
        body.addView(tall(Ui.button(host, "COPY REDIRECT ADDRESS", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("redirect", SpotPkce.REDIRECT));
                Toast.makeText(host, "COPIED", Toast.LENGTH_SHORT).show();
            }
        })));
        step(body, "4. OPEN THE APP'S SETTINGS AND COPY THE CLIENT ID. THE CLIENT SECRET IS NOT NEEDED.");
        step(body, "5. COME BACK HERE, TAP PASTE CLIENT ID, THEN SIGN IN TO SPOTIFY.");
        field = Ui.field(host, "CLIENT ID", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setText(own());
        body.addView(field, Ui.matchWrap(host, 8));
        body.addView(tall(Ui.button(host, "PASTE CLIENT ID", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { paste(); }
        })));
        col.addView(how, Ui.matchWrap(host, 8));
        signIn = tall(Ui.button(host, "SIGN IN TO SPOTIFY", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { browse(); }
        }));
        col.addView(signIn);
        col.addView(Ui.help(host, "SIGN IN, COMPARE THE CHECK CODE WITH THE ONE ON THE TV, TAP SEND HERE AND PRESS OK ON THE REMOTE. IF SOMEONE ELSE SIGNS IN WITH YOUR APP, ADD THEM TO ITS USER LIST FIRST."), Ui.matchWrap(host, 8));
        codeLine = Ui.text(host, "", 22, Ui.TEXT, true);
        codeLine.setPadding(0, Ui.dp(host, 10), 0, 0);
        col.addView(codeLine);
        line = Ui.text(host, "", 15, Ui.TEXT, true);
        line.setPadding(0, Ui.dp(host, 6), 0, Ui.dp(host, 6));
        col.addView(line);
        send = tall(Ui.button(host, "CODES MATCH, SEND", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) {
                confirmed = true;
                say("NOW PRESS OK ON THE TV.");
            }
        }));
        col.addView(send);
        cancel = tall(Ui.button(host, "CANCEL", GlowButton.DANGER, new View.OnClickListener() {
            @Override public void onClick(View v) { end("CANCELLED. NOTHING WAS SENT."); }
        }));
        col.addView(cancel);
        col.addView(Ui.help(host, "THE SIGN IN GOES TO THE TV LOCKED TO A KEY THE TV MADE, AND THIS PHONE THEN FORGETS IT. TO REMOVE IT LATER USE SPOTIFY SIGN OUT IN THE TV'S PHONE LINK SETUP, AND REMOVE THE APP ON YOUR SPOTIFY ACCOUNT PAGE."), Ui.matchWrap(host, 12));
        show();
        return page(col);
    }

    /** The saved client id, or "" when there is none. */
    private String own() {
        return SpotPkce.clientId(sp.getString(K_CLIENT, ""));
    }

    private void step(LinearLayout body, String words) {
        TextView t = Ui.text(host, words, 13, Ui.TEXT, false);
        t.setPadding(0, Ui.dp(host, 10), 0, 0);
        body.addView(t);
    }

    /** A button that grows with its words, so nothing is cut on a narrow screen or with large fonts. */
    private GlowButton tall(GlowButton b) {
        b.getLayoutParams().height = LinearLayout.LayoutParams.WRAP_CONTENT;
        b.setMinHeight(Ui.dp(host, 52));
        return b;
    }

    /** The TV asked: with a saved client id straight to the browser, else the setup steps, open. */
    void asked() {
        view();
        String id = SpotApp.pick(own());
        boolean ready = !id.isEmpty() && Prefs.token(sp) != null;
        Fold.set(how, id.isEmpty());
        if (ready && refresh.isEmpty()) {
            field.setText(own());
            browse();
        } else if (!ready) say(id.isEmpty() ? "THE TV ASKS FOR A SPOTIFY SIGN IN. FOLLOW THE STEPS." : "PAIR WITH THE TV FIRST.");
    }

    @Override
    void onResume() {
        show();
    }

    @Override
    void onDestroy() {
        round++;
        refresh = "";
        offer = null;
        main.removeCallbacksAndMessages(null);
    }

    private void say(String s) {
        says = s;
        show();
    }

    private void show() {
        if (line == null) return;
        line.setText(says);
        boolean asking = offer != null;
        codeLine.setText(asking ? "CHECK CODE  " + offer.code : "");
        codeLine.setVisibility(asking ? View.VISIBLE : View.GONE);
        send.setVisibility(asking && !confirmed ? View.VISIBLE : View.GONE);
        cancel.setVisibility(asking || !refresh.isEmpty() ? View.VISIBLE : View.GONE);
        signIn.setVisibility(refresh.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void paste() {
        ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
        CharSequence text = null;
        if (cm != null && cm.hasPrimaryClip()) {
            ClipData d = cm.getPrimaryClip();
            if (d != null && d.getItemCount() > 0) text = d.getItemAt(0).coerceToText(host);
        }
        String id = SpotPkce.clientId(text == null ? "" : text.toString());
        if (id.isEmpty()) say("THAT IS NOT A CLIENT ID. IT IS 32 LETTERS AND DIGITS, FROM THE APP'S SETTINGS.");
        else {
            field.setText(id);
            sp.edit().putString(K_CLIENT, id).apply();
            say("CLIENT ID SAVED. NOW TAP SIGN IN TO SPOTIFY.");
        }
    }

    private void open(String url) {
        try {
            host.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (RuntimeException noBrowser) {
            say("NO BROWSER COULD BE OPENED.");
        }
    }

    private void browse() {
        String id = SpotApp.pick(field.getText().toString());
        if (id.isEmpty()) {
            Fold.set(how, true);
            say(field.getText().toString().trim().isEmpty() ? "ADD YOUR CLIENT ID FIRST. FOLLOW THE STEPS ABOVE."
                    : "THAT IS NOT A CLIENT ID. IT IS 32 LETTERS AND DIGITS, FROM YOUR APP'S SETTINGS.");
            return;
        }
        if (Prefs.token(sp) == null) {
            say("PAIR WITH THE TV FIRST.");
            return;
        }
        SecureRandom r = new SecureRandom();
        String verifier = SpotPkce.random(r, 64), state = SpotPkce.random(r, 16);
        sp.edit().putString(K_CLIENT, id).putString(K_VERIFIER, verifier).putString(K_STATE, state)
                .putLong(K_UNTIL, System.currentTimeMillis() + PENDING_MS).apply();
        say("FINISH IN THE BROWSER.");
        open(SpotPkce.authorizeUrl(id, verifier, state));
    }

    /** The visorlink-spotify link the browser came back with. */
    void applyCallback(String link) {
        view();
        final String verifier = sp.getString(K_VERIFIER, ""), state = sp.getString(K_STATE, "");
        final String client = sp.getString(K_CLIENT, "");
        if (verifier.isEmpty() || System.currentTimeMillis() > sp.getLong(K_UNTIL, 0)) {
            say("THAT SIGN IN IS TOO OLD. TAP SIGN IN TO SPOTIFY AGAIN.");
            return;
        }
        final String code = SpotPkce.code(link, state);
        if (code.isEmpty()) {
            // a link with another state is someone else's, the pending one stays
            say(SpotPkce.why(link, state));
            return;
        }
        sp.edit().remove(K_VERIFIER).remove(K_STATE).remove(K_UNTIL).apply();
        final int mine = ++round;
        final String base = base(), token = Prefs.token(sp);
        if (base == null || token == null) {
            say("PAIR WITH THE TV FIRST.");
            return;
        }
        say("SIGNING IN...");
        new Thread(new Runnable() {
            @Override public void run() {
                final String[] traded = SpotLogin.trade(SpotLogin.TOKEN_URL, client, code, verifier);
                final String got = traded[0];
                final SpotLogin.Offer o = got.isEmpty() ? null : SpotLogin.begin(base, token);
                main.post(new Runnable() {
                    @Override public void run() {
                        if (mine != round) return;
                        if (got.isEmpty()) end("SPOTIFY DID NOT FINISH THE SIGN IN: " + traded[1] + ".");
                        else if (!o.error.isEmpty()) end(o.error);
                        else {
                            refresh = got;
                            offer = o;
                            confirmed = false;
                            say("IS THE SAME CODE ON THE TV? TAP SEND HERE AND PRESS OK ON THE TV.");
                            poll(mine, base, token, client);
                        }
                    }
                });
            }
        }, "visor-spotify").start();
    }

    private String base() {
        String host0 = Prefs.tvHost(sp);
        String url = host0 == null || host0.isEmpty() ? null : Address.url(host0, Prefs.tvPort(sp), "/");
        return url == null ? null : url.substring(0, url.length() - 1);
    }

    private void poll(final int mine, final String base, final String token, final String client) {
        final SpotLogin.Offer o = offer;
        final boolean go = confirmed;
        final String give = refresh;
        if (mine != round || o == null) return;
        new Thread(new Runnable() {
            @Override public void run() {
                final String state = SpotLogin.state(base, token, o.id);
                final boolean sent = go && state.equals("ready") && SpotLogin.send(base, token, o, client, give);
                main.post(new Runnable() {
                    @Override public void run() {
                        if (mine != round) return;
                        if (sent) {
                            sp.edit().putLong(K_DONE, System.currentTimeMillis()).apply();
                            end("DONE. VISOR IS SIGNED IN. THIS PHONE HAS FORGOTTEN THE SIGN IN.");
                        }
                        else if (state.equals("refused")) end("THE TV SAID NO. NOTHING WAS SENT.");
                        else if (state.equals("gone") || (go && state.equals("ready"))) end("THAT DID NOT REACH THE TV IN TIME. SIGN IN AGAIN.");
                        else main.postDelayed(new Runnable() {
                            @Override public void run() { poll(mine, base, token, client); }
                        }, 1000);
                    }
                });
            }
        }, "visor-spotify").start();
    }

    /** Forgets the sign in, whatever happened to it. */
    private void end(String what) {
        round++;
        refresh = "";
        offer = null;
        confirmed = false;
        say(what);
    }
}
