package com.nokoding.deck;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;

/**
 * 2.43: asks for the microphone over whatever is on screen. A note's flyout lives in an overlay window, which cannot ask
 * for a permission itself, so this see through activity does it and reports back. Private builds only (manifest).
 */
public final class MicAskActivity extends Activity {
    private boolean answered;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        NoteHub.get(this).micAskShown();
        if (saved != null) return;
        if (VoiceRunner.granted(this)) { finish(); return; }
        try { requestPermissions(new String[]{VoiceRunner.PERMISSION}, 1); } catch (Throwable t) { finish(); }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean ok = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (!ok) Toast.makeText(this, "No microphone, so voice reply cannot record. Allow it in Setup → NOTIFICATIONS → ADVANCED → MICROPHONE ACCESS.", Toast.LENGTH_LONG).show();
        answer();
        finish();
    }

    private void answer() {
        if (answered) return;
        answered = true;
        NoteHub.get(this).micAnswered(VoiceRunner.granted(this));
    }

    @Override
    protected void onDestroy() {
        if (isFinishing()) answer();
        super.onDestroy();
    }
}
