package com.nokoding.visorlink;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * The shell. One activity: a home screen and a stack of detail screens (1.3, the bottom bar of 1.2 is gone). Back closes the top
 * detail screen and leaves the app on the home screen. The navigation rules are in NavState (JVM tested), the motion rules in
 * Motion. Built in code, no layout files, no AndroidX. NOT tried on a phone.
 */
public class MainActivity extends Activity {
    private static final int REQ_ZIP = 61;
    private final NavState nav = new NavState();
    private Screen home;
    /** The PACKS screen while it is open: its own detail screens are built from it. */
    private PacksScreen packs;
    private final List<Screen> details = new ArrayList<>();
    private FrameLayout rootLayout;
    private FrameLayout content;
    private TextView headerTitle;
    private TextView backButton;
    private Screen shown;
    private boolean resumed;
    /** 1.9: this activity while it is on screen. */
    private static java.lang.ref.WeakReference<MainActivity> front = new java.lang.ref.WeakReference<>(null);

    static MainActivity front() { return front.get(); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Prefs.of(this).edit().remove("code").apply(); // the old pairing string from the first test build
        setContentView(buildShell());
        ZipBox.APP.sweep(ZipImport.dir(this)); // copies left by a closed or killed app
        AppsScreen.firstRun(this);
        home = new HomeScreen(this);
        show(home, 0, true);
        Updater.schedule(this);
        Updater.keep(this);
        Updater.autoCheck(this, null);
        if (b == null) {
            askToNotify();
            boolean shared = isZip(getIntent());
            handleLink(getIntent()); // a rotation or restore must not pair again
            if (!shared && Anim.on(this)) {
                SplashView s = new SplashView(this);
                rootLayout.addView(s, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                s.play(null);
            }
        }
    }

    /** Android 13 and newer: needed for the new version notification only. */
    private void askToNotify() {
        if (Build.VERSION.SDK_INT >= 33 && Prefs.autoCheck(Prefs.of(this))
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLink(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        away = false;
        resumed = true;
        front = new java.lang.ref.WeakReference<>(this);
        if (shown != null) shown.onResume();
        // 1.9: ask the TV once, so opening the app by hand also finds what it asks
        if (Prefs.token(Prefs.of(this)) != null) ReplyPoller.kick(this);
        followAsk();
    }

    /** The TV asked for a Spotify sign in: show SPOTIFY and let it carry on, once. */
    void followAsk() {
        if (!resumed || !SpotAsk.APP.pending(SystemClock.elapsedRealtime())) return;
        SpotNotice.clear(this);
        if (!(shown instanceof SpotifyScreen)) {
            goHome();
            openDetail("spotify");
        }
        if (shown instanceof SpotifyScreen && SpotAsk.APP.take(SystemClock.elapsedRealtime())) ((SpotifyScreen) shown).asked();
    }

    @Override
    protected void onPause() {
        if (shown != null) shown.onPause();
        resumed = false;
        front.clear();
        super.onPause();
    }

    /** 1.12: true while another screen was opened from here and we expect to come back. */
    private boolean away;

    @Override
    public void startActivityForResult(Intent intent, int code, Bundle options) {
        away = true;
        super.startActivityForResult(intent, code, options);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // switching the launcher icon can close this activity, so it happens once the app is left
        if (!away && !isChangingConfigurations()) AppIcons.apply(this);
    }

    @Override
    protected void onDestroy() {
        for (Screen d : details) d.onDestroy();
        details.clear();
        if (home != null) home.onDestroy();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_ZIP) {
            if (result == RESULT_OK && data != null) takeZips(ZipImport.read(data.getData() != null && data.getClipData() == null
                    ? ZipShare.VIEW : ZipShare.SEND_MULTIPLE, data), false);
            return;
        }
        home.onActivityResult(req, result, data);
        for (Screen d : details) d.onActivityResult(req, result, data);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (shown != null && shown.onBack()) return;
        if (popDetail()) return;
        super.onBackPressed(); // a section root: leave the app
    }

    // ------------------------------------------------------------------ the frame

    private View buildShell() {
        rootLayout = new FrameLayout(this);
        rootLayout.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {Ui.BG, 0xFF0C0618}));
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 18), 0);
        backButton = Ui.label(this, "<", 26, Ui.CYAN);
        backButton.setGravity(Gravity.CENTER);
        backButton.setClickable(true);
        backButton.setContentDescription("Back");
        backButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onBackPressed(); }
        });
        header.addView(backButton, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        headerTitle = Ui.title(this, "VISOR LINK");
        headerTitle.setMaxLines(1);   // not single line: that would stop the text from shrinking
        headerTitle.setGravity(Gravity.CENTER_VERTICAL);
        // a long title or a large font shrinks to fit, it never cuts
        headerTitle.setAutoSizeTextTypeUniformWithConfiguration(10, 26, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        header.addView(headerTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        page.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54)));

        View line = new View(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] {0x00FF2E97, Ui.alpha(Ui.PINK, 0.8f), Ui.alpha(Ui.CYAN, 0.8f), 0x0022E4FF});
        line.setBackground(g);
        page.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1))));

        content = new FrameLayout(this);
        page.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        rootLayout.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return rootLayout;
    }

    // ------------------------------------------------------------------ navigation

    private Screen makeDetail(String id) {
        if ("pair".equals(id)) return new PairScreen(this);
        if ("play".equals(id)) return new PlayScreen(this);
        if ("control".equals(id)) return new CtlScreen(this);
        if ("icon".equals(id)) return new IconScreen(this);
        if ("apps".equals(id)) return new AppsScreen(this);
        if (id.startsWith("app:")) return new AppRuleScreen(this, id.substring(4));
        if ("updates".equals(id)) return new UpdatesScreen(this);
        if ("advanced".equals(id)) return new AdvancedScreen(this);
        if ("developer".equals(id)) return new DeveloperScreen(this);
        if ("connection".equals(id)) return new ConnectionScreen(this);
        if ("linklog".equals(id)) return new LogScreen(this);
        if ("packs".equals(id)) return packs = new PacksScreen(this);
        if ("edit".equals(id) || "tv".equals(id)) return packs == null ? null : packs.detail(id);
        if ("spotify".equals(id)) return new SpotifyScreen(this);
        if ("alexa".equals(id)) return new AlexaScreen(this);
        if ("adb".equals(id)) return new AdbScreen(this, false);
        // 1.15: the old "steps" page is DIAGNOSTICS now
        if ("steps".equals(id) || "diagnostics".equals(id)) return new DiagnosticsScreen(this);
        if (id.startsWith("step:")) return new StepScreen(this, id.substring(5));
        if ("yourtv".equals(id)) return new YourTvScreen(this);
        if ("notifications".equals(id)) return new NotificationsScreen(this);
        if ("decksetup".equals(id)) return new DeckSetupScreen(this);
        if ("deckadb".equals(id)) return new DeckAdbScreen(this);
        if ("appearance".equals(id)) return new AppearanceScreen(this);
        if ("stepguide".equals(id)) return new StepGuideScreen(this);
        if ("adbsetup".equals(id)) return new AdbScreen(this, true);
        if ("about".equals(id)) return new AboutScreen(this, false);
        if ("licences".equals(id)) return new AboutScreen(this, true);
        if ("sendzip".equals(id)) return new ZipScreen(this);
        return null;
    }

    /** Opens a detail screen. */
    void openDetail(String id) {
        if (nav.depth() >= NavState.MAX_DEPTH || id.equals(nav.top())) return;
        Screen s = makeDetail(id);
        if (s == null || !nav.push(id)) return;
        details.add(s);
        show(s, 1, true);
    }

    /** Closes the top detail screen. False on the home screen. */
    boolean popDetail() {
        if (details.isEmpty()) return false;
        Screen gone = details.remove(details.size() - 1);
        nav.pop();
        if (gone == packs) packs = null;
        Screen below = details.isEmpty() ? home : details.get(details.size() - 1);
        show(below, -1, false); // coming back to a screen the user already saw: no entrance
        gone.onDestroy();
        return true;
    }

    /** Puts a screen on show: slides it in, slides the old one out, updates the header. */
    private void show(Screen target, int dir, boolean stagger) {
        Screen old = shown;
        if (old == target) return;
        if (old != null && resumed) old.onPause();
        shown = target;
        View nv = target.view();
        if (nv.getParent() instanceof ViewGroup) ((ViewGroup) nv.getParent()).removeView(nv);
        Anim.settle(nv);
        content.addView(nv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        for (int i = content.getChildCount() - 1; i >= 0; i--) {
            View c = content.getChildAt(i);
            if (c != nv && (old == null || c != old.view())) { Anim.settle(c); content.removeViewAt(i); }
        }
        if (old != null) {
            final View ov = old.view();
            Anim.slideOut(ov, -dir, Motion.DETAIL_MS, new Runnable() {
                @Override public void run() { content.removeView(ov); }
            });
        }
        if (dir != 0) Anim.slideIn(nv, dir, Motion.DETAIL_MS);
        if (stagger && target.column() != null) Anim.staggerIn(target.column());
        boolean detail = !details.isEmpty();
        Anim.visible(backButton, detail, View.INVISIBLE);
        Anim.swap(headerTitle, detail ? target.title() : "VISOR LINK");
        if (resumed) target.onResume();
    }

    // ------------------------------------------------------------------ zips (1.5)

    /** IMPORT ZIP: the system's file picker. */
    void pickZip() {
        try {
            startActivityForResult(ZipImport.picker(), REQ_ZIP);
        } catch (RuntimeException e) {
            Toast.makeText(this, "NO FILE PICKER ON THIS PHONE. SHARE THE ZIP TO VISOR LINK.", Toast.LENGTH_LONG).show();
        }
    }

    /** Copies the files in and opens SEND ZIP. From another app it opens over the home screen. Nothing is sent. */
    private void takeZips(List<String> uris, boolean fromOutside) {
        if (uris.isEmpty()) return;
        ZipImport.take(this, uris);
        if (!"sendzip".equals(nav.top())) {
            if (fromOutside) goHome();
            openDetail("sendzip");
        }
        if (shown instanceof ZipScreen) ((ZipScreen) shown).render();
    }

    private static boolean isZip(Intent intent) {
        return intent != null && ZipShare.wants(intent.getAction(), intent.getDataString());
    }

    /** A share or "open with". It is handled once: the intent is emptied, and one brought back from recents is ignored. */
    private void handleZip(Intent intent) {
        if ((intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        String action = intent.getAction();
        List<String> uris = ZipImport.read(action, intent);
        intent.setAction(Intent.ACTION_MAIN);
        intent.setData(null);
        intent.setClipData(null);
        intent.removeExtra(Intent.EXTRA_STREAM);
        takeZips(uris, true);
    }

    // ------------------------------------------------------------------ links

    /** A visorlink://pair link from a QR code opens PAIRED TV, which fills the boxes and pairs at once. */
    private void handleLink(Intent intent) {
        if (intent == null) return;
        if ("updates".equals(intent.getStringExtra(Updater.EXTRA_OPEN))) {
            intent.removeExtra(Updater.EXTRA_OPEN);
            goHome();
            openDetail("updates");
            return;
        }
        if ("spotify".equals(intent.getStringExtra(Updater.EXTRA_OPEN))) {
            // only opens the screen. Carrying on by itself needs a fresh ask from the TV (followAsk)
            intent.removeExtra(Updater.EXTRA_OPEN);
            goHome();
            openDetail("spotify");
            return;
        }
        // 1.13: PAIR WITH YOUR TV on the Play on TV sheet. It only opens the screen.
        if ("pair".equals(intent.getStringExtra(Updater.EXTRA_OPEN))) {
            intent.removeExtra(Updater.EXTRA_OPEN);
            goHome();
            openDetail("pair");
            return;
        }
        if (isZip(intent)) {
            handleZip(intent);
            return;
        }
        if (!Intent.ACTION_VIEW.equals(intent.getAction())) return;
        Uri data = intent.getData();
        if (data == null) return;
        intent.setData(null); // handled once: a recreated screen must not pair again
        goHome();
        if ("visorlink-spotify".equals(data.getScheme())) {
            openDetail("spotify");
            if (shown instanceof SpotifyScreen) ((SpotifyScreen) shown).applyCallback(data.toString());
            return;
        }
        openDetail("pair");
        if (shown instanceof PairScreen) ((PairScreen) shown).applyLink(data.toString());
    }

    private void goHome() {
        while (popDetail()) {
            // one level at a time, so each screen is closed properly
        }
    }
}
