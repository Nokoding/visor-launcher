package com.nokoding.deck;

import android.content.Context;
import android.content.pm.PackageManager;

/**
 * 2.30: picks the bridge. When the build has INTERNET (the private build) and the AdbBridgeReal class is in the dex,
 * the real client is installed. The public build (VISOR_NET=0) has neither, so it keeps the stub and every pair,
 * connect and shell step says NEEDS ADB CLIENT. The class is found by name on purpose: the public build leaves its
 * source out, so no code here may name it. ProGuard keeps it in the private build (proguard-rules.pro). Safe to call
 * often. Not run on a TV.
 */
final class AdbBridgeLoader {
    private AdbBridgeLoader() {}

    private static boolean tried;

    static synchronized void ensure(Context c) {
        if (tried || c == null) return;
        tried = true;
        try {
            Context app = c.getApplicationContext();
            if (app.checkSelfPermission("android.permission.INTERNET") != PackageManager.PERMISSION_GRANTED) {
                AdbLabRunner.note("ADB CLIENT: THIS BUILD HAS NO INTERNET PERMISSION, SO THE STUB STAYS");
                return;
            }
            Class<?> k = Class.forName("com.nokoding.deck.AdbBridgeReal");
            Object o = k.getDeclaredConstructor(Context.class).newInstance(app);
            AdbBridges.install((AdbBridge) o);
            AdbLabRunner.note("ADB CLIENT: THE REAL CLIENT IS PLUGGED IN");
        } catch (ClassNotFoundException e) {
            AdbLabRunner.note("ADB CLIENT: NOT IN THIS BUILD, SO THE STUB STAYS");
        } catch (Throwable t) {
            AdbLabRunner.note("ADB CLIENT: COULD NOT START IT (" + t.getClass().getSimpleName() + "), SO THE STUB STAYS");
        }
    }
}
