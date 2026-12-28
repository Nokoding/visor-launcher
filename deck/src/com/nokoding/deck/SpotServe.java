package com.nokoding.deck;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * 2.55 SPOTIFY: the routes a paired phone hands the sign in over with (SpotHand does the thinking), found by name like
 * the other doors and left out of the public build. The request body and what is in it are never logged.
 */
final class SpotServe implements PhoneAdbDoor, SpotHand.Host {
    private final SpotHand hand = new SpotHand(this);
    private volatile Context app;

    SpotServe() {}

    @Override public boolean takes(String path) { return SpotHand.takes(path); }

    @Override public PackRoutes.Reply take(Context c, NoteHttp.Head head, InputStream body, String deviceId, String deviceName) {
        app = c.getApplicationContext();
        String text = "";
        long n = head.contentLength;
        if (n > SpotHand.BODY_MAX) return new PackRoutes.Reply(413, "{\"error\":\"body too big\"}");
        if (n > 0) {
            byte[] b = new byte[(int) n];
            try {
                for (int at = 0, got; at < b.length; at += got) {
                    got = body.read(b, at, b.length - at);
                    if (got < 0) return new PackRoutes.Reply(400, "{\"error\":\"short body\"}");
                }
            } catch (IOException e) {
                return new PackRoutes.Reply(400, "{\"error\":\"short body\"}");
            }
            text = new String(b, StandardCharsets.UTF_8);
        }
        return hand.handle(head.method, head.path, text, deviceId, deviceName);
    }

    @Override public ArrayList<String[]> phones(Context c) { return new ArrayList<>(); }

    @Override public void forget(Context c, String fingerprint, java.util.function.Consumer<String> said) {}

    String[] card(String id) { return hand.card(id); }
    boolean accept(String id) { return hand.accept(id); }
    void refuse(String id) { hand.refuse(id); }

    @Override public long now() { return SystemClock.elapsedRealtime(); }

    @Override public boolean showCard(String id) {
        Context a = app;
        if (a == null) return false;
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                Context from = PsService.live != null ? PsService.live : a;
                from.startActivity(new Intent(a, SpotAskActivity.class).putExtra(SpotAskActivity.EXTRA_ID, id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            } catch (Throwable t) {
                hand.refuse(id);
            }
        });
        return true;
    }

    @Override public boolean signedIn() { return SpotTile.core(app).signedIn(); }

    @Override public boolean save(String clientId, String refresh) { return SpotTile.core(app).signIn(clientId, refresh); }

    @Override public void log(String line) {
        Context a = app;
        if (a != null) LinkLog.get(a).add(LinkLogFmt.K_NOTE, line);
    }
}
