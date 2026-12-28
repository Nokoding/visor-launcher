package com.nokoding.deck;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * Deck's own process starting MiceBeacon through its adb client, when the Miracast receiver asks. The client and its
 * keys live in this process, so the receiver does not touch them. Not exported. Not run on a TV.
 */
public final class MiceBeaconStarter extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        final Context app = context.getApplicationContext();
        final String command = MiceIe.command(app.getApplicationInfo().sourceDir, intent.getIntExtra("port", 0),
                intent.getStringExtra("token"), String.valueOf(intent.getStringExtra("name")), intent.getStringExtra("ip"));
        if (command == null) {
            fail(app, "NO NETWORK ADDRESS");
            return;
        }
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                if (!AdbAutoConnect.ensure(app)) {
                    fail(app, "SET UP ADB LAB FIRST");
                } else {
                    AdbResult r = AdbBridges.shell(command);
                    if (!r.isOk()) fail(app, "ADB REFUSED: " + r.line());
                }
            } finally {
                pending.finish();
            }
        }, "deck-mice-beacon").start();
    }

    private static void fail(Context c, String why) {
        AdbLabRunner.note("MIRACAST BEACON: " + why);
        MirrorSource.write(new File(c.getFilesDir(), AirControl.BEACON_FILE), why.getBytes(StandardCharsets.UTF_8), false);
    }
}
