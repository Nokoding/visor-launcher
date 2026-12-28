package com.nokoding.deck;

import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;

/**
 * 2.38 voice reply, the Android side: records with SpeechRecognizer (never the recognizer activity, so no Google pop up),
 * mutes the recognizer's beep around start and stop, and fires the RemoteInput of a TV note. Main thread only.
 * The states and words are in VoiceReply.
 */
final class VoiceRunner {
    static final String PERMISSION = "android.permission.RECORD_AUDIO";
    private static final String P_MUTED = "voiceMutedByDeck";
    /** The start sound plays before the music stream is muted and the recognizer starts. */
    private static final long START_AFTER_MS = 180, UNMUTE_AFTER_READY_MS = 300, UNMUTE_AFTER_STOP_MS = 600, MUTE_MAX_MS = 2500;

    interface Host {
        void partial(int session, String text);
        void result(int session, String text);
        void error(int session, String why);
        /** Play the listen start (true) or listen stop (false) sound. */
        void sound(boolean start);
        /** The microphone level, about -2 to 10. */
        void level(float rms);
    }

    /** How to answer one TV notification. */
    static final class Handle {
        final PendingIntent intent;
        final RemoteInput[] inputs;

        Handle(PendingIntent intent, RemoteInput[] inputs) {
            this.intent = intent;
            this.inputs = inputs;
        }
    }

    private final Context ctx;
    private final Handler h;
    private final SharedPreferences prefs;
    private final Host host;
    private SpeechRecognizer rec;
    private Runnable pendingStart;
    private int session;
    private boolean muteBeep, mutedNow, stopSoundDue;
    /** 2.43: the recognizer reported a sound level above silence in this recording. */
    private boolean heard;
    /** The listen stop sound of this recording is already asked for: it plays once. */
    private boolean stopAsked;

    VoiceRunner(Context c, Handler h, SharedPreferences prefs, Host host) {
        this.ctx = c.getApplicationContext();
        this.h = h;
        this.prefs = prefs;
        this.host = host;
    }

    /** A crash or a kill while muted must not leave the TV silent: undoes Deck's own mute at the next start. */
    static void restoreSound(Context c, SharedPreferences prefs) {
        try {
            if (!prefs.getBoolean(P_MUTED, false)) return;
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
            prefs.edit().remove(P_MUTED).apply();
        } catch (Throwable ignored) {}
    }

    /** True when this build asks for the microphone at all (the private build). */
    static boolean declared(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), PackageManager.GET_PERMISSIONS);
            if (pi.requestedPermissions != null) for (String p : pi.requestedPermissions) if (PERMISSION.equals(p)) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    static boolean granted(Context c) {
        try { return c.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED; } catch (Throwable t) { return false; }
    }

    /** Starts recording for one session. Problems come back through Host.error. */
    void start(final int s, final String language, boolean mute) {
        cancel();
        session = s;
        muteBeep = mute;
        stopSoundDue = false;
        stopAsked = false;
        heard = false;
        if (!granted(ctx)) { fail(s, "ALLOW THE MICROPHONE IN SETUP → NOTIFICATIONS → ADVANCED"); return; }
        boolean there = false;
        try { there = SpeechRecognizer.isRecognitionAvailable(ctx); } catch (Throwable ignored) {}
        if (!there) { fail(s, "THIS BOX HAS NO SPEECH SERVICE"); return; }
        host.sound(true);
        pendingStart = () -> {
            pendingStart = null;
            if (s != session) return;
            try {
                rec = SpeechRecognizer.createSpeechRecognizer(ctx);
                rec.setRecognitionListener(listener(s));
                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
                i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.getPackageName());
                if (!language.isEmpty()) i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language);
                mute();
                rec.startListening(i);
            } catch (Throwable t) {
                fail(s, "SPEECH COULD NOT START");
            }
        };
        h.postDelayed(pendingStart, START_AFTER_MS);
    }

    /** The key came up. */
    void stop() {
        if (pendingStart != null) {
            h.removeCallbacks(pendingStart);
            pendingStart = null;
            fail(session, "HOLD THE KEY WHILE YOU SPEAK");
            return;
        }
        if (rec == null) return;
        askStopSound();
        mute();
        try { rec.stopListening(); } catch (Throwable ignored) {}
        unmuteIn(UNMUTE_AFTER_STOP_MS);
    }

    /** Drops the recording without a result. */
    void cancel() {
        session = -1;
        if (pendingStart != null) { h.removeCallbacks(pendingStart); pendingStart = null; }
        if (rec != null) {
            mute();
            try { rec.cancel(); } catch (Throwable ignored) {}
            destroy();
            unmuteIn(UNMUTE_AFTER_STOP_MS);
        }
    }

    private void destroy() {
        SpeechRecognizer r = rec;
        rec = null;
        if (r != null) try { r.destroy(); } catch (Throwable ignored) {}
    }

    private void fail(int s, String why) {
        destroy();
        if (mutedNow) unmuteIn(UNMUTE_AFTER_STOP_MS);
        h.post(() -> host.error(s, why));
    }

    private void askStopSound() {
        if (!stopAsked) stopSoundDue = stopAsked = true;
    }

    private void finished() {
        askStopSound();   // the service can end a recording by itself, while the key is still held
        h.post(this::destroy);
        unmuteIn(UNMUTE_AFTER_STOP_MS);
    }

    // ------------------------------------------------------------------ the beep

    private final Runnable unmute = new Runnable() {
        @Override public void run() {
        if (mutedNow) {
            mutedNow = false;
            try {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
            } catch (Throwable ignored) {}
            prefs.edit().remove(P_MUTED).apply();
        }
        if (stopSoundDue) { stopSoundDue = false; host.sound(false); }
        }
    };

    /** MUTE GOOGLE BEEP: mutes the media stream for a moment. Never touches a stream that is already muted or a fixed volume. */
    private void mute() {
        if (!muteBeep || mutedNow) { if (mutedNow) unmuteIn(MUTE_MAX_MS); return; }
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null || am.isVolumeFixed() || am.isStreamMute(AudioManager.STREAM_MUSIC)) return;
            prefs.edit().putBoolean(P_MUTED, true).apply();
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
            mutedNow = true;
            unmuteIn(MUTE_MAX_MS);
        } catch (Throwable ignored) {}
    }

    private void unmuteIn(long ms) {
        h.removeCallbacks(unmute);
        h.postDelayed(unmute, ms);
    }

    // ------------------------------------------------------------------ the recognizer

    private static String first(Bundle b) {
        ArrayList<String> l = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return l == null || l.isEmpty() || l.get(0) == null ? "" : NoteModel.clean(l.get(0), NoteModel.MAX_TEXT);
    }

    private RecognitionListener listener(final int s) {
        return new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) { if (s == session) unmuteIn(UNMUTE_AFTER_READY_MS); }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) { if (s == session) { if (rmsdB > 0f) heard = true; host.level(rmsdB); } }
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() { if (s == session) { mute(); unmuteIn(UNMUTE_AFTER_STOP_MS); } }
            @Override public void onError(int error) {
                if (s != session) return;
                finished();
                host.error(s, VoiceReply.errorText(error, heard));
            }
            @Override public void onResults(Bundle results) {
                if (s != session) return;
                finished();
                host.result(s, first(results));
            }
            @Override public void onPartialResults(Bundle partial) { if (s == session) host.partial(s, first(partial)); }
            @Override public void onEvent(int eventType, Bundle params) {}
        };
    }

    // ------------------------------------------------------------------ sending a TV note's reply

    /** Fills the notification's RemoteInput with the text and fires its action. @return false when the app did not take it */
    static boolean send(Context c, Handle handle, String text) {
        try {
            Intent fill = new Intent();
            Bundle values = new Bundle();
            for (RemoteInput ri : handle.inputs) if (ri.getAllowFreeFormInput()) values.putCharSequence(ri.getResultKey(), text);
            RemoteInput.addResultsToIntent(handle.inputs, fill, values);
            RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT);
            handle.intent.send(c, 0, fill);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
