package com.nokoding.deck;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;

/**
 * 2.47: asks for the Bluetooth (nearby devices) permission, so the tile can name what is connected. The control center is
 * an overlay window, which cannot ask, so this see through activity does. Private builds only (manifest).
 */
public final class BtAskActivity extends Activity {
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) return;
        if (BtHost.granted(this)) { finish(); return; }
        try { requestPermissions(new String[]{BtHost.PERMISSION}, 1); } catch (Throwable t) { finish(); }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean ok = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (!ok) Toast.makeText(this, "Without it Visor can name only gamepads, remotes and audio devices.", Toast.LENGTH_LONG).show();
        finish();
    }
}
