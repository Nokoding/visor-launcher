package com.nokoding.deck;

import android.annotation.SuppressLint;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Build;

/**
 * 2.50: a Context that calls itself com.android.shell, for the helper that adb runs as the shell user (MiceBeacon).
 * A package context made from the system context is not enough: ContextImpl copies the caller's name from the context it
 * was made from, so the Wi-Fi service saw a name that does not belong to uid 2000 and refused with code 0. Found by
 * reading Android 14's source. Not run on a TV.
 */
class MiceShellContext extends ContextWrapper {
    static final String NAME = "com.android.shell";

    private MiceShellContext(Context base) {
        super(base);
    }

    static Context wrap(Context base) {
        return Build.VERSION.SDK_INT >= 31 ? new WithSource(base) : new MiceShellContext(base);
    }

    @Override public String getPackageName() { return NAME; }

    // public in the framework but hidden from the SDK: the same name and signature is what overrides it
    public String getOpPackageName() { return NAME; }

    @Override public String getAttributionTag() { return null; }

    @Override public Context getApplicationContext() { return this; }

    /** Android 12 and up. A class of its own, so Android 9 to 11 never meet the AttributionSource type. */
    @SuppressLint("NewApi")   // wrap() only makes one on 31 and up
    private static final class WithSource extends MiceShellContext {
        WithSource(Context base) {
            super(base);
        }

        @Override public AttributionSource getAttributionSource() {
            return new AttributionSource.Builder(android.os.Process.SHELL_UID).setPackageName(NAME).build();
        }
    }
}
