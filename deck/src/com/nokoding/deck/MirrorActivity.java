package com.nokoding.deck;

import android.app.Activity;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * The screen of an AirPlay or Miracast session, in the ":cast" process: the mirror or video, or the card for audio,
 * over whatever was on the TV. (The AirPlay code is not here since 2.46: CodeBoard shows it.) It only shows what
 * the receiver with the turn says. Back ends the session, and finishing this activity brings the app from before back.
 */
public final class MirrorActivity extends Activity implements SurfaceHolder.Callback {
    private MirrorSource service;
    private FrameLayout root;
    private SurfaceView surface;
    private AirPlayCard card;
    private CastLook look;
    private boolean started;
    private View cover;
    private boolean revealed;
    private boolean closing;
    private int screenW, screenH;
    private final int[] placed = new int[4];

    @SuppressWarnings("deprecation")
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        service = MirrorSource.live;
        if (service == null || !service.session.busy()) {
            finish();
            return;
        }
        setTurnScreenOn(true);
        setShowWhenLocked(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        DisplayMetrics m = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(m);
        screenW = m.widthPixels;
        screenH = m.heightPixels;
        Ui.init(screenW, screenH);
        Ui.loadFonts(getAssets());
        // 2.51.1: asks the TV for its game mode while a cast shows, where the TV and the box support that
        if (android.os.Build.VERSION.SDK_INT >= 30) getWindow().setPreferMinimalPostProcessing(true);
        root = new FrameLayout(this);
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        surface = new SurfaceView(this);
        surface.getHolder().addCallback(this);
        surface.setVisibility(View.GONE);
        look = new CastLook(surface, new CastLook.Out() {
            @Override public int frames() { return service == null ? -1 : service.frames(); }
            @Override public void moved() { if (service != null) service.moved(); }
            @Override public void line(String text) { if (service != null) service.line(text); }
        });
        card = new AirPlayCard(this, service);
        root.addView(surface, new FrameLayout.LayoutParams(1, 1, Gravity.CENTER));
        cover = new View(this);
        cover.setBackgroundColor(0xFF000000);
        cover.setVisibility(View.GONE);
        root.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        root.addView(card, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        if (!service.reduce) overridePendingTransition(android.R.anim.fade_in, 0);
        service.screen = this;
        render();
    }

    void render() {
        if (card == null || closing) return;
        int k = service.session.screen();
        if (k != AirSession.IDLE) {
            boolean picture = k == AirSession.MIRROR || k == AirSession.VIDEO;
            // black behind the picture; nothing behind the cards, so the TV shows through them
            root.setBackgroundColor(picture ? 0xFF000000 : 0);
            surface.setVisibility(picture ? View.VISIBLE : View.GONE);
            if (picture) reveal(); else cover.setVisibility(View.GONE);
            if (picture) {
                int[] r = service.place(screenW, screenH);
                if (r[2] != placed[2] || r[3] != placed[3]) {
                    System.arraycopy(r, 0, placed, 0, 4);
                    surface.setLayoutParams(new FrameLayout.LayoutParams(r[2], r[3], Gravity.CENTER));
                    look.forget();
                }
            }
        }
        looks();
        card.refresh();
    }

    /** 2.48: look for movement only while a picture shows, this screen is in front and UNDIM ON MOVEMENT asks. */
    private void looks() {
        if (look == null) return;
        int k = closing || service == null ? AirSession.IDLE : service.session.screen();
        look.set(started && MirrorSource.look && (k == AirSession.MIRROR || k == AirSession.VIDEO));
    }

    /** 2.47: the picture comes up out of black, once. */
    private void reveal() {
        if (revealed) return;
        revealed = true;
        if (service.reduce) return;
        cover.setAlpha(1f);
        cover.setVisibility(View.VISIBLE);
        cover.animate().alpha(0f).setStartDelay(250).setDuration(700).withEndAction(() -> cover.setVisibility(View.GONE)).start();
    }

    @SuppressWarnings("deprecation")
    void close() {
        if (closing) return;
        closing = true;
        looks();
        if (card == null) {
            finish();
            return;
        }
        card.leave(() -> {
            finish();
            overridePendingTransition(0, 0);
        });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean back = k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B || k == KeyEvent.KEYCODE_ESCAPE;
        boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_BUTTON_A
                || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
        if (!back && !ok) return super.dispatchKeyEvent(e); // volume keys and the rest go where they always go
        if (e.getAction() == KeyEvent.ACTION_UP && card != null) {
            card.finishAnimation();
            if (back) service.endSession();
            else service.togglePlay();
        }
        return true;
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        if (service != null) service.surface(holder.getSurface());
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        if (service != null) service.surface(null);
    }

    /** 2.46: Deck's PS key gate and control center need to know this screen is what is in front. */
    @Override
    protected void onStart() {
        super.onStart();
        MirrorSource.screenFront = true;
        started = true;
        looks();
        if (service != null) service.tellCast(false);
    }

    @Override
    protected void onStop() {
        super.onStop();
        MirrorSource.screenFront = false;
        started = false;
        looks();
        if (service != null) service.tellCast(false);
        // Home or another app over a mirror: end it, rather than decode a picture nobody sees. Sound carries on.
        if (!closing && !isChangingConfigurations() && service != null) {
            int k = service.session.screen();
            if (k == AirSession.MIRROR || k == AirSession.VIDEO) service.endSession();
        }
    }

    @Override
    protected void onDestroy() {
        started = false;
        if (look != null) look.set(false);
        if (service != null && service.screen == this) service.screen = null;
        super.onDestroy();
    }
}
