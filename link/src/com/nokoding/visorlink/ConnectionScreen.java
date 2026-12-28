package com.nokoding.visorlink;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** DEVELOPER TOOLS, CONNECTION: LOW LATENCY, LINK KEEP ALIVE, the battery settings, the TV port and the latency numbers. NOT tried on a phone. */
final class ConnectionScreen extends Screen {
    private final SharedPreferences sp;
    private TextView portNote, latSummary, latStrip, latPing;
    private GlowButton pingButton;
    private boolean alive = true;

    ConnectionScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
    }

    @Override
    String title() {
        return "CONNECTION";
    }

    @Override
    protected View build() {
        LinearLayout col = newColumn();

        CutCard keep = new CutCard(host, Ui.CYAN);
        keep.addView(new ToggleRow(host, "LINK KEEP ALIVE", "HOLDS THE PHONE AWAKE FOR TWO MINUTES WHILE A VOICE REPLY MAY COME",
                Prefs.keepAlive(sp), new CyberSwitch.Listener() {
                    @Override public void onChanged(boolean on) { sp.edit().putBoolean(Prefs.K_KEEP_ALIVE, on).apply(); }
                }));
        keep.addView(new ToggleRow(host, "LOW LATENCY", Build.VERSION.SDK_INT >= 34
                ? "KEEPS WI-FI OUT OF POWER SAVE WHILE THE SCREEN IS ON" : "KEEPS WI-FI OUT OF POWER SAVE SO NOTES DO NOT WAIT",
                Prefs.lowLatency(sp), new CyberSwitch.Listener() {
                    @Override public void onChanged(boolean on) { sp.edit().putBoolean(Prefs.K_LOW_LATENCY, on).apply(); }
                }));
        keep.addView(Ui.help(host, "LATE NOTES OR REPLIES: SET VISOR LINK'S BATTERY USE TO UNRESTRICTED"), Ui.matchWrap(host, 6));
        keep.addView(Ui.button(host, "OPEN BATTERY SETTINGS", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { openBattery(); }
        }));
        col.addView(keep);

        CutCard port = new CutCard(host, Ui.PURPLE);
        port.addView(Ui.label(host, "TV PORT", 14, Ui.TEXT));
        final EditText field = Ui.field(host, "8765", InputType.TYPE_CLASS_NUMBER);
        field.setText(String.valueOf(Prefs.tvPort(sp)));
        port.addView(field, Ui.matchWrap(host, 8));
        port.addView(Ui.button(host, "SAVE PORT", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { savePort(field.getText().toString()); }
        }));
        portNote = Ui.help(host, "MATCH THE LINK PORT IN VISOR SETUP");
        port.addView(portNote, Ui.matchWrap(host, 6));
        col.addView(port);

        CutCard lat = new CutCard(host, Ui.PINK);
        lat.addView(Ui.label(host, "LATENCY", 15, Ui.TEXT));
        latSummary = Ui.text(host, "", 13, Ui.TEXT, true);
        latSummary.setPadding(0, Ui.dp(host, 6), 0, 0);
        lat.addView(latSummary);
        latStrip = Ui.text(host, "", 12, Ui.CYAN, false);
        lat.addView(latStrip);
        latPing = Ui.text(host, "", 12, Ui.DIM, false);
        lat.addView(latPing);
        pingButton = Ui.button(host, "PING NOW", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { ping(); }
        });
        lat.addView(pingButton);
        col.addView(lat);
        show();
        return page(col);
    }

    @Override
    void onResume() {
        show();
    }

    @Override
    void onDestroy() {
        alive = false;
    }

    private void show() {
        if (latSummary == null) return;
        LatencyStats st = Sender.STATS;
        Anim.swap(latSummary, st.summary());
        latStrip.setText(st.strip());
        latStrip.setVisibility(st.count() == 0 ? View.GONE : View.VISIBLE);
        Anim.swap(latPing, st.pingLine());
        latPing.setTextColor(st.pingFailed() ? Ui.BAD : Ui.DIM);
        pingButton.setEnabled(Prefs.token(sp) != null);
    }

    private void ping() {
        pingButton.setEnabled(false);
        new Thread(new Runnable() {
            @Override public void run() {
                Prefs.setResult(sp, Sender.ping(host));
                host.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (alive) show();
                    }
                });
            }
        }, "visorlink-ping").start();
    }

    private void savePort(String text) {
        int port = Address.parsePort(text.trim(), -1);
        if (port < 0) {
            Anim.swap(portNote, "PORT MUST BE 1 TO 65535");
            return;
        }
        if (Prefs.token(sp) == null) {
            Anim.swap(portNote, "PAIR WITH A TV FIRST");
            return;
        }
        Prefs.saveAddress(sp, Prefs.tvHost(sp), port);
        Sender.forgetAddress();
        Anim.swap(portNote, "SAVED");
    }

    private void openBattery() {
        try {
            host.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (RuntimeException e) {
            try {
                host.startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (RuntimeException e2) {
                Anim.swap(portNote, "COULD NOT OPEN. OPEN ANDROID SETTINGS → APPS → VISOR LINK → BATTERY.");
            }
        }
    }
}
