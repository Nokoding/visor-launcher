package com.nokoding.visorlink;

import android.app.Notification;
import android.app.Person;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.HashMap;
import java.util.Map;

/**
 * Reads the phone's notifications, filters them and hands the survivors to the sender thread. 1.2: the clock starts at the
 * first line of onNotificationPosted (that is the "listener callback" in the LATENCY line). While the listener is connected it also
 * holds the Wi-Fi lock (LowLatency, only with a TV paired and the switch on) and watches for network changes, so the cached TV
 * address is checked when the phone changes network and not at the moment a note is waiting.
 */
public class LinkService extends NotificationListenerService {
    private static final Dedupe DEDUPE = new Dedupe();
    /** App labels do not change while the process lives, so a note does not ask the package manager every time. */
    private final Map<String, String> labels = new HashMap<>();
    private SharedPreferences sp;
    private ConnectivityManager.NetworkCallback netCallback;
    private boolean netFirst;
    /** 1.9: listens for Deck's knock while paired and on Wi-Fi. */
    private Knocks knocks;
    private boolean connected, knockWifi, knockBusy;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener = new SharedPreferences.OnSharedPreferenceChangeListener() {
        @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
            if (Prefs.K_LOW_LATENCY.equals(key) || Prefs.K_TOKEN.equals(key)) LowLatency.update(LinkService.this, LowLatency.wanted(p));
            if (Prefs.K_PHONE_MUSIC.equals(key) || Prefs.K_TOKEN.equals(key)) PhoneMusic.get(LinkService.this).update(true);
            if (Prefs.K_TOKEN.equals(key)) updateKnocks();
        }
    };

    @Override
    public void onListenerConnected() {
        sp = Prefs.of(this);
        sp.registerOnSharedPreferenceChangeListener(prefListener);
        LowLatency.update(this, LowLatency.wanted(sp));
        watchNetwork();
        PhoneMusic.get(this).update(true);
        synchronized (this) {
            connected = true;
            knockWifi = onWifi();
        }
        updateKnocks();
        Updater.schedule(this);
        Updater.keep(this);
    }

    @Override
    public void onDestroy() {
        stopWatching();
        super.onDestroy();
    }

    private void watchNetwork() {
        if (netCallback != null) return;
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return;
        netFirst = true;
        netCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) {
                if (netFirst) { netFirst = false; return; } // the first call only reports the network that is already there
                closeKnocks(); // the next capabilities report opens it again on the new network
                Sender.networkChanged(LinkService.this);
            }

            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities nc) {
                onNetwork(nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI));
            }

            @Override public void onLost(Network network) {
                onNetwork(false);
            }
        };
        try {
            cm.registerDefaultNetworkCallback(netCallback);
        } catch (RuntimeException e) {
            netCallback = null;
        }
    }

    private void stopWatching() {
        PhoneMusic.get(this).update(false);
        synchronized (this) { connected = false; }
        closeKnocks();
        if (sp != null) sp.unregisterOnSharedPreferenceChangeListener(prefListener);
        LowLatency.release();
        if (netCallback != null) {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            try {
                if (cm != null) cm.unregisterNetworkCallback(netCallback);
            } catch (RuntimeException ignored) {
                // already gone
            }
            netCallback = null;
        }
    }

    private synchronized void onNetwork(boolean wifi) {
        knockWifi = wifi;
        updateKnocks();
    }

    private synchronized void closeKnocks() {
        if (knocks != null) knocks.close();
    }

    private synchronized void updateKnocks() {
        if (!connected || !knockWifi || Prefs.token(sp) == null) {
            closeKnocks();
            return;
        }
        if (knocks == null) {
            final Context app = getApplicationContext();
            knocks = new Knocks(Knocks.PORT, a -> Address.isPrivateHost(a.getHostAddress()), SystemClock::elapsedRealtime, () -> ReplyPoller.kick(app));
        }
        boolean up = knocks.start();
        if (!up && !knockBusy) LinkLog.add(this, "KNOCK: PORT " + Knocks.PORT + " IS BUSY, THE TV CANNOT CALL THIS PHONE");
        knockBusy = !up;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        long t0 = SystemClock.elapsedRealtime();
        try {
            handle(sbn, t0);
        } catch (RuntimeException e) {
            // A bad notification must never kill the listener. Drop it.
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null) return;
        DEDUPE.forget(sbn.getKey());
        AlexaHub.gone(sbn.getKey());
        ReplyPoller.BOOK.remove(Payload.cap(sbn.getKey(), Payload.MAX_ID));
    }

    @Override
    public void onListenerDisconnected() {
        stopWatching();
        requestRebind(new ComponentName(this, LinkService.class));
    }

    private void handle(StatusBarNotification sbn, long t0) {
        if (sbn == null || sbn.getNotification() == null) return;
        NoteInput n = extract(sbn);
        NoteRules.Env env = new NoteRules.Env();
        env.ownPkg = getPackageName();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        env.screenOn = pm != null && pm.isInteractive();
        env.onWifi = onWifi();
        long now = System.currentTimeMillis();
        env.nowMs = now;
        SharedPreferences prefs = Prefs.of(this);
        String id = Payload.noteId(n);
        // the app posting our own reply back is not a new note
        if (ReplyPoller.BOOK.isEcho(id, n.text, t0)) return;
        ReplyActions.Handle reply = Prefs.voiceReply(prefs) && Prefs.token(prefs) != null ? ReplyActions.find(sbn.getNotification()) : null;
        if (reply != null) ReplyPoller.BOOK.refresh(id, reply.replyKey, reply);
        try {
            AlexaHub.note(this, n, env.screenOn, env.onWifi);
        } catch (RuntimeException e) {
            // Alexa trouble must not cost the TV its note
        }
        NoteRules.Decision d = NoteRules.decide(n, Prefs.config(prefs), env);
        if (!d.send) return;
        if (!DEDUPE.accept(n.key, n.title, n.text, now, reply != null)) return;
        if (reply != null) ReplyPoller.BOOK.put(id, reply.replyKey, reply, t0);
        ReplyPoller.BOOK.sent(id, n.pkg, sbn.getNotification().contentIntent, t0);   // 1.4: for OPEN APP on the TV
        Sender.send(this, Payload.build(n, d, now, reply == null ? null : reply.replyKey, Prefs.voiceReply(prefs) ? "none" : "off"), t0);
        if (Prefs.token(prefs) != null) ReplyPoller.kick(this);
    }

    private boolean onWifi() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network net = cm.getActiveNetwork();
        if (net == null) return false;
        NetworkCapabilities nc = cm.getNetworkCapabilities(net);
        return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    private NoteInput extract(StatusBarNotification sbn) {
        Notification nt = sbn.getNotification();
        Bundle ex = nt.extras == null ? new Bundle() : nt.extras;
        NoteInput n = new NoteInput();
        n.pkg = sbn.getPackageName();
        n.appLabel = label(n.pkg);
        n.category = nt.category;
        n.ongoing = sbn.isOngoing();
        n.groupSummary = (nt.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        n.key = sbn.getKey();
        n.whenMs = nt.when > 0 ? nt.when : sbn.getPostTime();
        n.title = str(ex.getCharSequence(Notification.EXTRA_TITLE));
        if (n.title.isEmpty()) n.title = str(ex.getCharSequence(Notification.EXTRA_TITLE_BIG));
        String big = str(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
        n.text = big.isEmpty() ? str(ex.getCharSequence(Notification.EXTRA_TEXT)) : big;
        String conv = str(ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
        n.conv = conv.isEmpty() ? null : conv;
        n.isGroup = ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false);
        latestMessage(ex, n);
        String sub = str(ex.getCharSequence(Notification.EXTRA_SUB_TEXT));
        if (sub.isEmpty()) sub = conv;
        n.sub = sub.isEmpty() || sub.equals(n.title) ? null : sub;
        return n;
    }

    /** MessagingStyle keeps every message in EXTRA_MESSAGES, newest last. Use the newest text and sender. */
    @SuppressWarnings("deprecation")
    private static void latestMessage(Bundle ex, NoteInput n) {
        Parcelable[] msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (msgs == null || msgs.length == 0) return;
        Parcelable last = msgs[msgs.length - 1];
        if (!(last instanceof Bundle)) return;
        Bundle b = (Bundle) last;
        String text = str(b.getCharSequence("text"));
        if (!text.isEmpty()) n.text = text;
        String sender = str(b.getCharSequence("sender"));
        if (sender.isEmpty()) {
            Parcelable p = b.getParcelable("sender_person");
            if (p instanceof Person) sender = str(((Person) p).getName());
        }
        // In a channel or a group the title is the place, so the sender is the better card title.
        if (!sender.isEmpty() && n.conv != null) n.title = sender;
    }

    private String label(String pkg) {
        String known = labels.get(pkg);
        if (known != null) return known;
        String out;
        try {
            PackageManager pm = getPackageManager();
            out = str(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (PackageManager.NameNotFoundException e) {
            out = pkg;
        }
        if (labels.size() > 200) labels.clear();
        labels.put(pkg, out);
        return out;
    }

    private static String str(CharSequence s) {
        return s == null ? "" : s.toString();
    }
}
