package com.nokoding.deck;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * 2.27 GRANT MYSELF, the Android half: reads and writes the secure settings for SelfGrant. Needs
 * WRITE_SECURE_SETTINGS (Deck holds it after the one pm grant). Not run on a TV. The decisions are SelfGrant's.
 */
final class SelfGrantRunner {
    private SelfGrantRunner() {}

    static boolean holds(Context c) {
        try { return c.checkSelfPermission(SelfGrant.PERMISSION) == PackageManager.PERMISSION_GRANTED; } catch (Throwable t) { return false; }
    }

    /** The public build (VISOR_NET=0) has no notification listener in its manifest. */
    static boolean listenerInBuild(Context c) {
        try {
            c.getPackageManager().getServiceInfo(new ComponentName(c.getPackageName(), c.getPackageName() + ".DeckNoteService"), 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static SelfGrant.Store store(final Context c) {
        return new SelfGrant.Store() {
            @Override public String get(String key) {
                try { return Settings.Secure.getString(c.getContentResolver(), key); } catch (Throwable t) { return null; }
            }

            @Override public String put(String key, String value) {
                try {
                    return Settings.Secure.putString(c.getContentResolver(), key, value) ? null : "ANDROID SAID NO";
                } catch (SecurityException e) {
                    return "SECURITY EXCEPTION";
                } catch (Throwable t) {
                    return t.getClass().getSimpleName();
                }
            }
        };
    }

    static SelfGrant.Report grant(Context c, boolean listener, boolean service) {
        return SelfGrant.grant(store(c), holds(c), listenerInBuild(c), listener, service);
    }

    static SelfGrant.Report revoke(Context c) {
        return SelfGrant.revoke(store(c), holds(c), listenerInBuild(c));
    }

    static boolean listenerListed(Context c) { return SelfGrant.listed(store(c).get(SelfGrant.LISTENER_SETTING), SelfGrant.LISTENER); }

    static boolean serviceListed(Context c) { return SelfGrant.listed(store(c).get(SelfGrant.A11Y_SETTING), SelfGrant.SERVICE); }
}
