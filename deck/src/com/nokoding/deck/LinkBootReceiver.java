package com.nokoding.deck;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 2.29 LINK KEEP ALIVE: starts the phone receiver after the box boots and after Deck is updated, so the link does not wait for
 * someone to open Deck or for Android to bind the notification listener. It only asks LinkKeep to look at the settings and do what they
 * say. Not exported: only the system's own broadcasts reach it. Declared only between the VISOR_NET markers of the manifest.
 */
public final class LinkBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            String a = intent == null ? null : intent.getAction();
            if (a == null) return;
            String shortName = a.substring(a.lastIndexOf('.') + 1);
            LinkLog.processStart(ctx, "BROADCAST " + shortName);
            LinkLog.get(ctx).add(LinkLogFmt.K_PROC, "BROADCAST " + shortName);
            LinkKeep.get(ctx).request("broadcast " + shortName.toLowerCase(java.util.Locale.ROOT));
            // 2.59: the night light comes back after a boot or an update without waiting for someone to open Deck
            android.content.SharedPreferences p = ctx.getSharedPreferences("deck", Context.MODE_PRIVATE);
            if (p.getBoolean(DimConfig.K_NIGHT, false) || p.getBoolean(DimConfig.K_SCHED, false)) {
                DimHub dim = DimHub.get(ctx);
                if (!dim.started()) dim.start();
            }
            // 2.44: AirPlay ALWAYS ON comes back after a boot, and after an update whatever was on stays on
            AirControl.onStartUp(ctx, Intent.ACTION_BOOT_COMPLETED.equals(a));
        } catch (Throwable ignored) {
            // a receiver must never crash the process
        }
    }
}
