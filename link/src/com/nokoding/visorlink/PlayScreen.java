package com.nokoding.visorlink;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 1.13 PLAY ON TV, from inside the app: what is playing now, pick a video, paste a link, choose the player. Sending itself
 * happens on the same sheet a share opens (PlayActivity). NOT tried on a phone.
 */
final class PlayScreen extends Screen {
    private static final int REQ_VIDEO = 62;

    private final SharedPreferences sp;
    private CutCard now;
    private TextView nowText, playerHelp;
    private GlowButton stop;
    private EditText link;
    private LinearLayout players;
    private PlayAsk.Menu menu;
    private int asked;
    private final Runnable changed = new Runnable() {
        @Override public void run() { refresh(); }
    };

    PlayScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
    }

    @Override
    String title() { return "PLAY ON TV"; }

    @Override
    protected View build() {
        LinearLayout col = newColumn();

        now = new CutCard(host, Ui.PINK);
        nowText = Ui.text(host, "", 13, Ui.TEXT, true);
        now.addView(nowText);
        stop = button("STOP", GlowButton.DANGER, new Runnable() {
            @Override public void run() { PlaySession.APP.stopVideo(host); }
        });
        now.addView(stop);
        now.addView(button("SHOW", GlowButton.QUIET, new Runnable() {
            @Override public void run() { host.startActivity(new Intent(host, PlayActivity.class)); }
        }));
        col.addView(now);

        col.addView(CutCard.row(host, MsIcon.PUBLIC, "BROWSER", "FIND A VIDEO ON A SITE AND PLAY IT ON THE TV", new Runnable() {
            @Override public void run() { host.startActivity(new Intent(host, BrowserActivity.class)); }
        }));

        CutCard pick = new CutCard(host, Ui.CYAN);
        pick.addView(Ui.help(host, "FROM ANOTHER APP, SHARE A VIDEO OR A LINK AND PICK PLAY ON TV."), Ui.matchWrap(host, 2));
        pick.addView(button("PICK A VIDEO", GlowButton.PRIMARY, new Runnable() {
            @Override public void run() { pick(true); }
        }));
        pick.addView(button("PICK FROM FILES", GlowButton.QUIET, new Runnable() {
            @Override public void run() { pick(false); }
        }));
        link = Ui.field(host, "PASTE A LINK", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        pick.addView(link, Ui.matchWrap(host, 14));
        pick.addView(button("PASTE AND PLAY", GlowButton.CYAN, new Runnable() {
            @Override public void run() { playLink(); }
        }));
        col.addView(pick);

        CutCard player = new CutCard(host, Ui.PURPLE);
        player.addView(Ui.label(host, "PLAYER", 15, Ui.TEXT));
        playerHelp = Ui.help(host, "");
        player.addView(playerHelp, Ui.matchWrap(host, 6));
        players = new LinearLayout(host);
        players.setOrientation(LinearLayout.VERTICAL);
        player.addView(players, Ui.matchWrap(host, 0));
        col.addView(player);
        refresh();
        return page(col);
    }

    private GlowButton button(String label, int style, final Runnable run) {
        GlowButton b = Ui.button(host, label, style, new View.OnClickListener() {
            @Override public void onClick(View v) { run.run(); }
        });
        b.setMinimumHeight(Ui.dp(host, 52));
        b.setMinHeight(Ui.dp(host, 52));
        b.setLayoutParams(Ui.matchWrap(host, 10));
        return b;
    }

    @Override
    void onResume() {
        PlaySession.APP.listen(changed);
        refresh();
        askPlayers();
    }

    @Override
    void onPause() {
        PlaySession.APP.forget(changed);
    }

    private void refresh() {
        if (now == null) return;
        PlayJob job = PlaySession.APP.active();
        Anim.visible(now, job != null);
        if (job == null) return;
        Anim.swap(nowText, job.title + "\n" + job.head + (job.state == PlayJob.STOPPED && !job.help.isEmpty() ? "\n" + job.help : ""));
        Anim.visible(stop, job.canStop());
    }

    private void pick(boolean gallery) {
        Intent files = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*");
        Intent first = gallery && Build.VERSION.SDK_INT >= 33 ? new Intent("android.provider.action.PICK_IMAGES").setType("video/*") : files;
        try {
            host.startActivityForResult(first, REQ_VIDEO);
        } catch (RuntimeException e) {
            try {
                host.startActivityForResult(files, REQ_VIDEO);
            } catch (RuntimeException none) {
                Toast.makeText(host, "NO FILE PICKER ON THIS PHONE. SHARE THE VIDEO TO VISOR LINK.", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    void onActivityResult(int req, int result, Intent data) {
        if (req != REQ_VIDEO || result != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        Intent i = new Intent(host, PlayActivity.class).setAction(Intent.ACTION_SEND).setType("video/*").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("", uri));
        host.startActivity(i);
    }

    /** What is in the box, else what is on the clipboard. */
    private void playLink() {
        String text = link.getText().toString().trim();
        if (text.isEmpty()) {
            ClipboardManager m = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData c = m == null ? null : m.getPrimaryClip();
            CharSequence s = c == null || c.getItemCount() == 0 ? null : c.getItemAt(0).getText();
            if (s != null) text = s.toString().trim();
        }
        if (text.isEmpty()) {
            Toast.makeText(host, "COPY A LINK FIRST, OR TYPE IT IN THE BOX.", Toast.LENGTH_LONG).show();
            return;
        }
        // a link typed without http in front
        if (PlayLink.first(text) == null && text.indexOf(' ') < 0 && text.indexOf('.') > 0) text = "https://" + text;
        link.setText("");
        host.startActivity(new Intent(host, PlayActivity.class).setAction(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text));
    }

    // ------------------------------------------------------------------ the player

    private void askPlayers() {
        final String token = Prefs.token(sp);
        final int mine = ++asked;
        if (token == null) {
            showPlayers(null, "PAIR WITH YOUR TV TO SEE ITS PLAYERS.");
            return;
        }
        if (menu == null) showPlayers(null, "ASKING THE TV");
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                AddressCache.Addr a = Sender.address(sp);
                final PlayHttp.Reply r = a == null ? new PlayHttp.Reply(-1, "", false)
                        : PlayHttp.call(a.ip, a.port, PlayAsk.PATH, token, null);
                host.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (mine != asked) return;
                        PlayAsk.Menu m = PlayAsk.menu(r.status, r.body);
                        if (m != null) {
                            showPlayers(m, m.players.isEmpty() ? "NO VIDEO PLAYER ON THE TV. INSTALL VLC, MX PLAYER OR NOVA THERE."
                                    : m.ask ? "THE TV IS SET TO ASK EVERY TIME." : "USED FOR THE NEXT VIDEO.");
                        } else {
                            showPlayers(null, r.status < 0 ? "TV NOT FOUND. CHECK THAT IT IS ON AND ON THE SAME WIFI."
                                    : r.status == 401 ? "THE TV REMOVED THIS PHONE. PAIR AGAIN." : "THE TV NEEDS VISOR 2.67 OR NEWER.");
                        }
                    }
                });
            }
        }, "visorlink-play-players");
        t.setDaemon(true);
        t.start();
    }

    private void showPlayers(PlayAsk.Menu m, String help) {
        menu = m;
        Anim.swap(playerHelp, help);
        players.removeAllViews();
        if (m == null || m.players.isEmpty()) return;
        String mine = sp.getString(PlaySession.K_PLAYER, "");
        players.addView(choice("THE TV DECIDES", "", mine));
        for (PlayAsk.Player p : m.players) players.addView(choice(p.name, p.pkg, mine));
        long d = Anim.dur(host, 180);
        players.animate().cancel();
        players.setAlpha(d > 0 ? 0f : 1f);
        if (d > 0) players.animate().alpha(1f).setDuration(d).start();
    }

    private View choice(final String name, final String pkg, String mine) {
        boolean on = pkg.equals(mine);
        GlowButton b = button(name, on ? GlowButton.CYAN : GlowButton.QUIET, new Runnable() {
            @Override public void run() {
                sp.edit().putString(PlaySession.K_PLAYER, pkg).apply();
                if (menu != null) showPlayers(menu, menu.ask ? "THE TV IS SET TO ASK EVERY TIME." : "USED FOR THE NEXT VIDEO.");
            }
        });
        b.setSelected(on);
        return b;
    }
}
