package com.nokoding.visorlink;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.Toast;
import android.app.NotificationManager;

/** NOTIFICATIONS: everything about what goes to the TV. Reached from the home screen and from SETTINGS. */
final class NotificationsScreen extends PageScreen {
    private final SharedPreferences sp;
    private long testedAt;
    private final SharedPreferences.OnSharedPreferenceChangeListener results = new SharedPreferences.OnSharedPreferenceChangeListener() {
        @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
            if (Prefs.K_RESULT_AT.equals(key)) refill();
        }
    };

    NotificationsScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
    }

    @Override
    String title() {
        return "NOTIFICATIONS";
    }

    @Override
    void onResume() {
        super.onResume();
        sp.registerOnSharedPreferenceChangeListener(results);
    }

    @Override
    void onPause() {
        sp.unregisterOnSharedPreferenceChangeListener(results);
        super.onPause();
    }

    @Override
    void fill(LinearLayout col) {
        NotificationManager nm = (NotificationManager) host.getSystemService(Context.NOTIFICATION_SERVICE);
        boolean access = nm != null && nm.isNotificationListenerAccessGranted(new ComponentName(host, LinkService.class));
        col.addView(CutCard.row(host, MsIcon.TASK_ALT, "NOTIFICATION ACCESS", access ? "ALLOWED" : "OFF. TAP TO ALLOW", new Runnable() {
            @Override public void run() {
                try {
                    host.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch (RuntimeException e) {
                    Toast.makeText(host, "OPEN SETTINGS → NOTIFICATIONS → DEVICE AND APP NOTIFICATIONS", Toast.LENGTH_LONG).show();
                }
            }
        }));
        CutCard send = new CutCard(host, Ui.CYAN);
        send.addView(toggle(MsIcon.SEND, "FORWARD NOTIFICATIONS", "SENDING TO THE TV", "OFF", Prefs.K_FORWARD, true));
        send.addView(toggle(MsIcon.DO_NOT_DISTURB_ON, "DO NOT DISTURB", "ON. NOTHING IS SENT", "OFF", Prefs.K_DND, false));
        send.addView(toggle(MsIcon.MIC, "VOICE REPLY", "ON", "OFF", Prefs.K_VOICE_REPLY, true));
        send.addView(toggle(MsIcon.MUSIC_NOTE, "PHONE MUSIC", "SHOWS ON THE TV", "OFF", Prefs.K_PHONE_MUSIC, false));
        col.addView(send);

        heading(col, "WHEN TO SEND");
        CutCard when = new CutCard(host, Ui.PINK);
        when.addView(toggle(MsIcon.MOBILE, "SKIP WHILE SCREEN IS ON", "ON", "OFF", Prefs.K_SKIP_SCREEN, true));
        when.addView(toggle(MsIcon.WIFI, "ONLY ON WIFI", "ON", "OFF", Prefs.K_WIFI_ONLY, true));
        col.addView(when);

        heading(col, "WHAT GOES");
        java.util.Set<String> apps = sp.getStringSet(Prefs.K_APPS, null);
        int n = apps == null ? 0 : apps.size();
        col.addView(row(MsIcon.APPS, "PER-APP RULES", n == 0 ? "NO APPS CHOSEN" : n + (n == 1 ? " APP" : " APPS") + " FORWARDED", "apps"));
        col.addView(row(MsIcon.RECORD_VOICE_OVER, "ALEXA", sp.getBoolean(AlexaHub.K_ON, false) ? "ON" : "OFF", "alexa"));

        String r = sp.getString(Prefs.K_RESULT, "");
        boolean since = testedAt > 0 && sp.getLong(Prefs.K_RESULT_AT, 0) >= testedAt;
        col.addView(CutCard.row(host, MsIcon.SEND, "SEND TEST NOTE", testedAt == 0 ? "SHOWS A NOTE ON THE TV NOW"
                : !since ? "SENDING" : LinkResult.good(r) ? "SENT. LOOK AT THE TV." : r, new Runnable() {
            @Override public void run() {
                if (Prefs.token(sp) == null) {
                    host.openDetail("pair");
                    return;
                }
                sp.edit().remove(Prefs.K_RESULT).apply();
                testedAt = System.currentTimeMillis();
                Sender.send(host, Payload.test(testedAt), SystemClock.elapsedRealtime());
                refill();
            }
        }));
    }

    private ToggleRow toggle(int icon, String label, String on, String off, final String key, boolean dflt) {
        return new ToggleRow(host, icon, label, on, off, sp.getBoolean(key, dflt), new CyberSwitch.Listener() {
            @Override public void onChanged(boolean on) {
                sp.edit().putBoolean(key, on).apply();
                if (Prefs.K_VOICE_REPLY.equals(key) && !on) ReplyPoller.BOOK.clear();
                if (Prefs.K_PHONE_MUSIC.equals(key)) sp.edit().putBoolean(Prefs.K_MUSIC_OFFERED, true).apply();
            }
        });
    }
}
