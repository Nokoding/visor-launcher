package com.nokoding.visorlink;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.HttpAuthHandler;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebViewDatabase;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.net.ProxySelector;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 1.16 the browser of PLAY ON TV (docs/specs/browser.md): the system WebView, one box, recent sites and favorites, a small ad
 * block, and one bar with PLAY ON TV when a video is found. Only that button sends anything: a page cannot call into the app.
 * Addresses, titles and cookies are never logged. NOT tried on a phone.
 */
public final class BrowserActivity extends Activity {
    private static final String EXTRA_URL = "url", FILE = "browser";
    private static final String K_RECENT = "recent", K_FAVORITES = "favorites", K_ADBLOCK = "adblock", K_ADBLOCK_OFF = "adblock_off";
    private static final long POLL_MS = 1500, SETTLE_MS = 700;
    private static final int LOOK_AT_MOST = 16;

    static Intent open(Context c, String url) {
        return new Intent(c, BrowserActivity.class).putExtra(EXTRA_URL, url)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    private SharedPreferences sp;
    private List<String> recent, favorites;
    private Set<String> blockOff;
    private volatile boolean blockOn;
    /** A copy the web view's background thread may read. */
    private volatile Set<String> blockOffNow = Collections.emptySet();

    private FrameLayout root, stage;
    private LinearLayout column, bar, others;
    private WebView web;
    private ScrollView startPage, menuPage;
    private EditText box;
    private IconButton back, forward, reload, menu;
    private ProgressBar progress;
    private View full;
    private WebChromeClient.CustomViewCallback fullDone;

    /** Guarded by itself: the web view reports requests from its own threads. */
    private final WebFind finds = new WebFind();
    private final ExecutorService looker = Executors.newSingleThreadExecutor();
    private Upstream up;
    private volatile String page = "";
    private String userAgent = "";
    /** Goes up with every new page: an old answer is dropped. */
    private volatile int visit;
    private volatile int blocked;
    private boolean loading, resumed, showOthers, barHidden, wipeHistory;
    private String drawn = "", proxyHost = "";
    private long clearArmed, favoritesArmed;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!resumed || web == null) return;
            ask();
            web.postDelayed(this, POLL_MS);
        }
    };
    private final Runnable settle = new Runnable() {
        @Override public void run() { look(); }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        sp = getSharedPreferences(FILE, MODE_PRIVATE);
        recent = WebAddress.load(sp.getString(K_RECENT, null));
        favorites = WebAddress.load(sp.getString(K_FAVORITES, null));
        blockOn = sp.getBoolean(K_ADBLOCK, true);
        blockOff = new HashSet<String>(sp.getStringSet(K_ADBLOCK_OFF, Collections.<String>emptySet()));
        blockOffNow = new HashSet<String>(blockOff);
        up = new Upstream(new Upstream.Jar() {
            @Override public String get(String url) {
                String c = CookieManager.getInstance().getCookie(url);
                return c == null ? "" : c;
            }

            @Override public void set(String url, String cookie) { CookieManager.getInstance().setCookie(url, cookie); }
        }, NetGuard.PUBLIC, ProxySelector.getDefault());
        build();
        if (!makeWeb()) {
            Toast.makeText(this, "THIS PHONE HAS NO WEB VIEW. INSTALL OR TURN ON ANDROID SYSTEM WEBVIEW.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        String url = getIntent().getStringExtra(EXTRA_URL);
        if (saved == null && WebAddress.web(url)) load(url);
        else showStart(true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String url = intent.getStringExtra(EXTRA_URL);
        if (WebAddress.web(url)) load(url);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (web != null) {
            web.onResume();
            web.postDelayed(poll, POLL_MS);
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (web != null) {
            web.removeCallbacks(poll);
            web.onPause(); // the page rests, what the TV plays does not depend on it
        }
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        visit++;
        looker.shutdownNow();
        dropWeb();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ the frame

    private IconButton tool(LinearLayout into, int icon, String name, int colour, final Runnable run) {
        IconButton b = new IconButton(this, icon, null, name, colour);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { run.run(); }
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 46));
        p.rightMargin = Ui.dp(this, 2);
        into.addView(b, p);
        return b;
    }

    private void build() {
        root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {Ui.BG, 0xFF0C0618}));
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = Ui.row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 4));
        back = tool(top, MsIcon.ARROW_BACK, "Back", Ui.CYAN, new Runnable() {
            @Override public void run() { goBack(); }
        });
        forward = tool(top, MsIcon.ARROW_FORWARD, "Forward", Ui.CYAN, new Runnable() {
            @Override public void run() { if (web != null && web.canGoForward()) web.goForward(); }
        });
        box = Ui.field(this, "SEARCH OR TYPE A SITE", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        box.setTextSize(13);
        box.setImeOptions(EditorInfo.IME_ACTION_GO);
        box.setSelectAllOnFocus(true);
        box.setContentDescription("Search or type a site");
        box.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                String url = WebAddress.go(box.getText().toString());
                if (url != null) load(url);
                return true;
            }
        });
        box.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean on) {
                if (page.isEmpty()) return;
                box.setText(on ? page : shortAddress(page));
                if (on) box.selectAll();
            }
        });
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1f);
        wide.rightMargin = Ui.dp(this, 2);
        top.addView(box, wide);
        reload = tool(top, MsIcon.REFRESH, "Reload", Ui.CYAN, new Runnable() {
            @Override public void run() {
                if (web == null) return;
                if (loading) web.stopLoading();
                else web.reload();
            }
        });
        menu = tool(top, MsIcon.MORE_VERT, "Browser menu", Ui.PINK, new Runnable() {
            @Override public void run() { showMenu(menuPage.getVisibility() != View.VISIBLE); }
        });
        column.addView(top);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.PINK));
        progress.setVisibility(View.INVISIBLE);
        column.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 2)));

        stage = new FrameLayout(this);
        startPage = scroller();
        menuPage = scroller();
        menuPage.setBackgroundColor(Ui.BG);
        menuPage.setVisibility(View.GONE);
        stage.addView(startPage);
        stage.addView(menuPage);
        column.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setVisibility(View.GONE);
        bar.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), Ui.dp(this, 8));
        column.addView(bar);
        root.addView(column);
        setContentView(root);
    }

    private ScrollView scroller() {
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        s.setOverScrollMode(View.OVER_SCROLL_NEVER);
        s.setFillViewport(true);
        return s;
    }

    // ------------------------------------------------------------------ the web view

    @SuppressLint("SetJavaScriptEnabled") // a browser: video sites do not work without it. No JavaScript interface is added.
    @SuppressWarnings("deprecation")      // the two "from file URLs" switches are off by default, and set off all the same
    private boolean makeWeb() {
        try {
            web = new WebView(this);
        } catch (RuntimeException none) {
            return false;
        }
        web.setBackgroundColor(Ui.BG);
        web.setVisibility(View.INVISIBLE);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setGeolocationEnabled(false);
        s.setSafeBrowsingEnabled(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        userAgent = s.getUserAgentString();
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true); // video hosts inside a page need theirs
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener(new DownloadListener() {
            @Override public void onDownloadStart(String url, String agent, String disposition, String mime, long length) {
                // nothing is downloaded. A link straight to a video counts as a video found
                synchronized (finds) {
                    finds.add(url, mime, WebFind.refererFor(page, url), "", userAgent);
                }
                settleSoon();
                if (WebFind.classify(url, mime) == WebFind.NONE) toast("VISOR LINK DOES NOT DOWNLOAD FILES.");
            }
        });
        // a site's service worker fetches too
        try {
            ServiceWorkerController sw = ServiceWorkerController.getInstance();
            sw.getServiceWorkerWebSettings().setAllowFileAccess(false);
            sw.getServiceWorkerWebSettings().setAllowContentAccess(false);
            sw.setServiceWorkerClient(new ServiceWorkerClient() {
                @Override public WebResourceResponse shouldInterceptRequest(WebResourceRequest r) { return see(r); }
            });
        } catch (RuntimeException ignored) {
            // an old web view: only the page's own requests are seen
        }
        stage.addView(web, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return true;
    }

    private void dropWeb() {
        if (web == null) return;
        try {
            ServiceWorkerController.getInstance().setServiceWorkerClient(null);
        } catch (RuntimeException ignored) {
            // none was set
        }
        web.removeCallbacks(poll);
        web.removeCallbacks(settle);
        stage.removeView(web);
        web.destroy();
        web = null;
    }

    /** Looks at one request: an ad gets an empty answer, a video address is noted. Nothing is fetched here. */
    private WebResourceResponse see(WebResourceRequest r) {
        Uri uri = r.getUrl();
        String url = uri.toString(), from = page;
        String fromHost = from.isEmpty() ? null : PlayLink.host(from);
        if (AdBlock.blocks(blockOn, blockOffNow, uri.getHost(), fromHost, r.isForMainFrame())) {
            synchronized (finds) { blocked++; }
            return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
        }
        if (r.isForMainFrame() || !"GET".equals(r.getMethod()) || AdBlock.listed(uri.getHost())) return null;
        String referer = "", origin = "", agent = userAgent;
        for (Map.Entry<String, String> h : r.getRequestHeaders().entrySet()) {
            String k = h.getKey();
            if (k.equalsIgnoreCase("Referer")) referer = h.getValue();
            else if (k.equalsIgnoreCase("Origin")) origin = h.getValue();
            else if (k.equalsIgnoreCase("User-Agent")) agent = h.getValue();
        }
        boolean fresh;
        synchronized (finds) {
            fresh = finds.add(url, "", referer.isEmpty() ? WebFind.refererFor(from, url) : referer, origin, agent) != null;
        }
        if (fresh) settleSoon();
        return null; // the web view fetches it itself
    }

    private final class Client extends WebViewClient {
        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) { return see(r); }

        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            String url = r.getUrl().toString();
            if (WebAddress.web(url)) return false;
            if (r.hasGesture() && r.isForMainFrame()) offerApp(url); // only after a tap
            return true;
        }

        @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
            if (!WebAddress.web(url)) return;
            newPage(url);
            loading = true;
            tools();
            ask();
        }

        @Override public void onPageFinished(WebView v, String url) {
            loading = false;
            tools();
            if (WebAddress.web(url)) {
                if (wipeHistory) {
                    wipeHistory = false;
                    v.clearHistory(); // back from here leads to the start page, not to the page left behind
                    tools();
                }
                page = url;
                showAddress(url);
                WebAddress.visited(recent, url);
                sp.edit().putString(K_RECENT, WebAddress.save(recent)).apply();
                ask();
                render();
            }
        }

        @Override public void doUpdateVisitedHistory(WebView v, String url, boolean isReload) {
            if (!WebAddress.web(url)) return;
            // a site that changes pages without loading: another path is another video
            if (!loading && !isReload && !withoutQuery(url).equals(withoutQuery(page))) newPage(url);
            else if (!loading && !url.equals(page) && WebAddress.tvApp(url)) newPage(url);
            page = url;
            showAddress(url);
            tools();
            render();
        }

        @Override public void onReceivedSslError(WebView v, SslErrorHandler handler, SslError error) {
            handler.cancel(); // never on a bad certificate
            toast("THIS SITE'S CERTIFICATE IS WRONG, SO IT WAS NOT OPENED. CHECK THE PHONE'S DATE, OR LEAVE THE SITE.");
        }

        @Override public void onReceivedHttpAuthRequest(WebView v, HttpAuthHandler handler, String host, String realm) {
            login(handler, host);
        }

        @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
            // the page's process died: a new web view, the app goes on
            String url = page;
            dropWeb();
            if (!makeWeb()) finish();
            else {
                if (WebAddress.web(url)) load(url);
                else showStart(true);
                if (resumed) web.postDelayed(poll, POLL_MS);
            }
            return true;
        }
    }

    private final class Chrome extends WebChromeClient {
        @Override public void onProgressChanged(WebView v, int p) {
            progress.setProgress(p);
            progress.setVisibility(p < 100 ? View.VISIBLE : View.INVISIBLE);
        }

        @Override public void onShowCustomView(View view, CustomViewCallback done) {
            if (full != null) {
                done.onCustomViewHidden();
                return;
            }
            full = view;
            fullDone = done;
            view.setBackgroundColor(0xFF000000);
            view.setKeepScreenOn(true);
            root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            column.setVisibility(View.INVISIBLE);
            bars(false);
        }

        @Override public void onHideCustomView() { leaveFull(); }

        @Override public boolean onCreateWindow(WebView v, boolean dialog, boolean tapped, android.os.Message result) {
            if (!tapped) return false; // no pop ups a tap did not ask for
            final WebView catcher = new WebView(BrowserActivity.this);
            catcher.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest r) {
                    String url = r.getUrl().toString();
                    String host = r.getUrl().getHost();
                    if (WebAddress.web(url)) {
                        if (blockOn && AdBlock.listed(host)) synchronized (finds) { blocked++; }
                        else load(url);
                    } else offerApp(url);
                    w.post(new Runnable() {
                        @Override public void run() { catcher.destroy(); }
                    });
                    return true;
                }
            });
            ((WebView.WebViewTransport) result.obj).setWebView(catcher);
            result.sendToTarget();
            return true;
        }

        @Override public void onPermissionRequest(PermissionRequest r) {
            // camera, microphone, the protected video key: all refused
            for (String res : r.getResources()) {
                if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(res)) {
                    synchronized (finds) { finds.askedForKey(); }
                    render();
                }
            }
            r.deny();
        }

        @Override public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
            callback.invoke(origin, false, false);
        }

        @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> callback, FileChooserParams params) {
            callback.onReceiveValue(null); // no uploads
            return true;
        }
    }

    /** Another app's link. Asked first, and never with a named component or our own data. */
    private void offerApp(String url) {
        final Intent i;
        try {
            if (url.startsWith("intent:")) i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            else if (url.startsWith("market:")) i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            else return; // file:, content:, javascript:, data: and the rest go nowhere
        } catch (URISyntaxException e) {
            return;
        }
        i.setAction(Intent.ACTION_VIEW);
        i.addCategory(Intent.CATEGORY_BROWSABLE);
        i.setComponent(null);
        i.setSelector(null);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.replaceExtras((Bundle) null);
        // a page never opens Visor Link itself (its pairing links), nor a file of the phone
        String scheme = i.getData() == null ? "" : String.valueOf(i.getData().getScheme()).toLowerCase(java.util.Locale.ROOT);
        if (scheme.startsWith("visorlink") || scheme.equals("file") || scheme.equals("content") || getPackageName().equals(i.getPackage())) return;
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setMessage("THIS PAGE WANTS TO OPEN ANOTHER APP.")
                .setPositiveButton("OPEN", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        try {
                            startActivity(i);
                        } catch (ActivityNotFoundException | SecurityException e) {
                            toast("NO APP FOR THAT ON THIS PHONE.");
                        }
                    }
                })
                .setNegativeButton("STAY", null).show();
    }

    /** A password box: the phone's proxy asks, or a site does. Kept in memory for the relay when it is the proxy. */
    private void login(final HttpAuthHandler handler, final String host) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 20);
        col.setPadding(pad, pad / 2, pad, 0);
        final EditText name = Ui.field(this, "NAME", InputType.TYPE_CLASS_TEXT);
        final EditText pass = Ui.field(this, "PASSWORD", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        col.addView(name);
        col.addView(pass, Ui.matchWrap(this, 8));
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("SIGN IN TO " + host.toUpperCase(java.util.Locale.ROOT)).setView(col).setCancelable(false)
                .setPositiveButton("SIGN IN", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        String n = name.getText().toString(), p = pass.getText().toString();
                        if (host.equalsIgnoreCase(System.getProperty("http.proxyHost")) || host.equalsIgnoreCase(System.getProperty("https.proxyHost"))) {
                            up.proxyLogin = "Basic " + android.util.Base64.encodeToString((n + ":" + p).getBytes(StandardCharsets.UTF_8), android.util.Base64.NO_WRAP);
                        }
                        handler.proceed(n, p);
                    }
                })
                .setNegativeButton("CANCEL", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) { handler.cancel(); }
                }).show();
    }

    // ------------------------------------------------------------------ pages

    private static String withoutQuery(String url) {
        int i = 0;
        while (i < url.length() && url.charAt(i) != '?' && url.charAt(i) != '#') i++;
        return url.substring(0, i);
    }

    private void load(String url) {
        if (web == null) return;
        showStart(false);
        showMenu(false);
        InputMethodManager keys = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keys != null) keys.hideSoftInputFromWindow(box.getWindowToken(), 0);
        box.clearFocus();
        showAddress(url);
        web.loadUrl(url);
    }

    /** Only the site while the box is not in use. A page without encryption keeps its http in front. */
    private static String shortAddress(String url) {
        Uri u = Uri.parse(url);
        String host = u.getHost();
        if (host == null || host.isEmpty()) return url;
        if (host.startsWith("www.")) host = host.substring(4);
        return "https".equalsIgnoreCase(u.getScheme()) ? host : u.getScheme() + "://" + host;
    }

    private void showAddress(String url) {
        if (!box.isFocused()) box.setText(shortAddress(url));
    }

    private void newPage(String url) {
        visit++;
        page = url;
        synchronized (finds) {
            finds.clear();
            blocked = 0;
        }
        barHidden = showOthers = false;
        render();
    }

    private void tools() {
        boolean onStart = startPage.getVisibility() == View.VISIBLE;
        set(back, web != null && !onStart);
        set(forward, web != null && web.canGoForward());
        set(reload, !onStart);
        reload.setIcon(loading ? MsIcon.CLOSE : MsIcon.REFRESH, loading ? "Stop loading" : "Reload");
    }

    private static void set(View v, boolean on) {
        v.setEnabled(on);
        v.setAlpha(on ? 1f : 0.35f);
    }

    private void goBack() {
        if (web == null) return;
        if (web.canGoBack()) web.goBack();
        else showStart(true);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (full != null) leaveFull();
        else if (menuPage.getVisibility() == View.VISIBLE) showMenu(false);
        else if (startPage.getVisibility() != View.VISIBLE && web != null) goBack();
        else super.onBackPressed();
    }

    private void leaveFull() {
        if (full == null) return;
        root.removeView(full);
        full = null;
        column.setVisibility(View.VISIBLE);
        bars(true);
        WebChromeClient.CustomViewCallback done = fullDone;
        fullDone = null;
        if (done != null) done.onCustomViewHidden();
    }

    @SuppressWarnings("deprecation") // the newer controller needs Android 11, this app starts at 9
    private void bars(boolean show) {
        getWindow().getDecorView().setSystemUiVisibility(show ? 0 : View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    // ------------------------------------------------------------------ the start page

    private void showStart(boolean on) {
        if (on) {
            if (web != null && web.getUrl() != null) {
                web.stopLoading();
                web.loadUrl("about:blank"); // nothing goes on playing behind the start page
                wipeHistory = true;
            }
            newPage("");
            box.setText("");
            fillStart();
        }
        Anim.visible(startPage, on);
        if (web != null) web.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
        tools();
        render();
    }

    private void fillStart() {
        LinearLayout col = Ui.column(this);
        if (!favorites.isEmpty()) {
            col.addView(Ui.section(this, "FAVORITES"));
            tiles(col, favorites, Ui.PINK);
        }
        if (!recent.isEmpty()) {
            col.addView(Ui.section(this, "RECENT SITES"));
            tiles(col, recent, Ui.PURPLE);
        }
        CutCard how = new CutCard(this, Ui.CYAN);
        how.addView(Ui.label(this, "HOW IT WORKS", 14, Ui.TEXT));
        how.addView(Ui.help(this, "GO TO A SITE AND START THE VIDEO. WHEN VISOR LINK FINDS IT, PRESS PLAY ON TV."), Ui.matchWrap(this, 6));
        if (favorites.isEmpty()) how.addView(Ui.help(this, "KEEP A PAGE HERE WITH ADD TO FAVORITES IN THE MENU."), Ui.matchWrap(this, 6));
        col.addView(how);
        startPage.removeAllViews();
        startPage.addView(col);
    }

    private void tiles(LinearLayout col, List<String> urls, int edge) {
        LinearLayout row = null;
        for (int i = 0; i < urls.size(); i++) {
            if (i % 3 == 0) {
                row = Ui.row(this);
                col.addView(row, Ui.matchWrap(this, 8));
            }
            final String url = urls.get(i);
            CutCard tile = new CutCard(this, edge);
            TextView name = Ui.label(this, WebAddress.name(url), 12, Ui.TEXT);
            name.setLetterSpacing(0f);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(2);
            tile.addView(name, Ui.matchWrap(this, 0));
            tile.setGravity(Gravity.CENTER);
            tile.setMinimumHeight(Ui.dp(this, 76));
            tile.setClickable(true);
            tile.setFocusable(true);
            tile.setContentDescription(WebAddress.name(url));
            tile.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { load(url); }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            p.leftMargin = Ui.dp(this, 3);
            p.rightMargin = Ui.dp(this, 3);
            row.addView(tile, p);
        }
        for (int i = urls.size() % 3; i != 0 && i < 3; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, 1, 1f);
            p.leftMargin = p.rightMargin = Ui.dp(this, 3);
            row.addView(new View(this), p);
        }
    }

    // ------------------------------------------------------------------ the menu

    private void showMenu(boolean on) {
        if (on) fillMenu();
        Anim.visible(menuPage, on);
        menu.setSelected(on);
        render();
    }

    private GlowButton button(LinearLayout into, String label, int style, final Runnable run) {
        GlowButton b = Ui.button(this, label, style, new View.OnClickListener() {
            @Override public void onClick(View v) { run.run(); }
        });
        b.setMinimumHeight(Ui.dp(this, 52));
        b.setMinHeight(Ui.dp(this, 52));
        into.addView(b, Ui.matchWrap(this, 10));
        return b;
    }

    private void fillMenu() {
        LinearLayout col = Ui.column(this);
        final String url = startPage.getVisibility() == View.VISIBLE ? "" : page;
        if (!url.isEmpty()) {
            button(col, favorites.contains(url) ? "REMOVE FROM FAVORITES" : "ADD TO FAVORITES", GlowButton.CYAN, new Runnable() {
                @Override public void run() {
                    boolean had = favorites.contains(url);
                    if (!WebAddress.favorite(favorites, url) && !had) toast("NO ROOM. CLEAR SOME FAVORITES FIRST.");
                    sp.edit().putString(K_FAVORITES, WebAddress.save(favorites)).apply();
                    fillMenu();
                }
            });
            button(col, "START PAGE", GlowButton.QUIET, new Runnable() {
                @Override public void run() {
                    showMenu(false);
                    showStart(true);
                }
            });
        }
        CutCard ads = new CutCard(this, Ui.PINK);
        String count = url.isEmpty() ? "" : ", " + blocked + " BLOCKED HERE";
        ads.addView(new ToggleRow(this, MsIcon.SHIELD, "AD BLOCK", "ON" + count, "OFF", blockOn, new CyberSwitch.Listener() {
            @Override public void onChanged(boolean on) {
                blockOn = on;
                sp.edit().putBoolean(K_ADBLOCK, on).apply();
                reloadPage();
            }
        }));
        final String host = url.isEmpty() ? null : PlayLink.host(url);
        if (host != null && blockOn) {
            final String site = AdBlock.site(host);
            ads.addView(new ToggleRow(this, "OFF FOR THIS SITE", "IF " + site.toUpperCase(java.util.Locale.ROOT) + " DOES NOT WORK.",
                    blockOff.contains(site), new CyberSwitch.Listener() {
                        @Override public void onChanged(boolean off) {
                            if (off) blockOff.add(site);
                            else blockOff.remove(site);
                            blockOffNow = new HashSet<String>(blockOff);
                            sp.edit().putStringSet(K_ADBLOCK_OFF, new HashSet<String>(blockOff)).apply();
                            reloadPage();
                        }
                    }));
        }
        col.addView(ads);

        CutCard data = new CutCard(this, Ui.PURPLE);
        data.addView(Ui.label(this, "PRIVACY", 14, Ui.TEXT));
        data.addView(Ui.help(this, "CLEARING SIGNS YOU OUT OF SITES AND FORGETS RECENT SITES. FAVORITES HAVE THEIR OWN BUTTON."), Ui.matchWrap(this, 6));
        button(data, "CLEAR BROWSER DATA", GlowButton.DANGER, new Runnable() {
            @Override public void run() {
                if (System.currentTimeMillis() - clearArmed > 4000) {
                    clearArmed = System.currentTimeMillis();
                    toast("PRESS AGAIN TO CLEAR.");
                    return;
                }
                clearArmed = 0;
                clearData();
            }
        });
        button(data, "CLEAR FAVORITES", GlowButton.QUIET, new Runnable() {
            @Override public void run() {
                if (System.currentTimeMillis() - favoritesArmed > 4000) {
                    favoritesArmed = System.currentTimeMillis();
                    toast("PRESS AGAIN TO CLEAR.");
                    return;
                }
                favoritesArmed = 0;
                favorites.clear();
                sp.edit().remove(K_FAVORITES).apply();
                if (startPage.getVisibility() == View.VISIBLE) fillStart();
                toast("FAVORITES CLEARED.");
            }
        });
        col.addView(data);
        menuPage.removeAllViews();
        menuPage.addView(col);
    }

    private void reloadPage() {
        if (web != null && !page.isEmpty()) web.reload();
        menuPage.post(new Runnable() {
            @Override public void run() {
                if (menuPage.getVisibility() == View.VISIBLE) fillMenu();
            }
        });
    }

    private void clearData() {
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        WebStorage.getInstance().deleteAllData();
        WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword();
        up.proxyLogin = "";
        recent.clear();
        sp.edit().remove(K_RECENT).apply();
        showMenu(false);
        showStart(true);
        if (web != null) {
            web.clearCache(true);
            web.clearFormData();
            web.clearHistory();
        }
        toast("BROWSER DATA CLEARED.");
    }

    // ------------------------------------------------------------------ finding

    /** Reads what the script sees in the page. */
    private void ask() {
        if (web == null || page.isEmpty()) return;
        final int at = visit;
        web.evaluateJavascript(WebFind.SCRIPT, new ValueCallback<String>() {
            @Override public void onReceiveValue(String json) {
                if (at != visit) return;
                boolean wasLocked, fresh;
                synchronized (finds) {
                    wasLocked = finds.locked();
                    fresh = !finds.report(json, page, userAgent).isEmpty();
                    wasLocked ^= finds.locked();
                }
                if (fresh) settleSoon();
                if (fresh || wasLocked) render();
            }
        });
    }

    /** A player asks for several things at once: one look after it has settled. */
    private void settleSoon() {
        final View v = stage;
        v.post(new Runnable() {
            @Override public void run() {
                v.removeCallbacks(settle);
                v.postDelayed(settle, SETTLE_MS);
            }
        });
    }

    /** Looks at the videos not looked at yet, then asks whether the best one can go to the TV as a plain link. */
    private void look() {
        final int at = visit;
        looker.execute(new Runnable() {
            @Override public void run() {
                for (int i = 0; i < LOOK_AT_MOST && at == visit; i++) {
                    WebFind.Video next = null;
                    synchronized (finds) {
                        int seen = 0;
                        for (WebFind.Video v : finds.all()) {
                            if (v.probed) seen++;
                            else if (next == null) next = v;
                        }
                        if (seen >= LOOK_AT_MOST) next = null;
                    }
                    if (next == null) break;
                    // a copy is looked at, so that the page can go on reporting meanwhile
                    WebFind.Video copy = new WebFind.Video(next.url, next.kind, next.referer, next.origin, next.userAgent, next.order);
                    WebProbe.look(copy, up);
                    synchronized (finds) { take(next, copy); }
                }
                WebFind.Video best;
                synchronized (finds) {
                    best = null;
                    for (WebFind.Video v : finds.best()) {
                        if (v.probed) {
                            best = v;
                            break;
                        }
                    }
                }
                if (best != null && best.plain == null && at == visit) best.plain = WebProbe.plain(best, up);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (at == visit) render();
                    }
                });
            }
        });
    }

    private static void take(WebFind.Video into, WebFind.Video from) {
        into.probed = true;
        into.master = from.master;
        into.live = from.live;
        into.locked = from.locked;
        into.dead = from.dead;
        into.expired = from.expired;
        into.bytes = from.bytes;
        into.height = Math.max(into.height, from.height);
        if (from.seconds >= 0) into.seconds = from.seconds;
        into.children.clear();
        into.children.addAll(from.children);
    }

    // ------------------------------------------------------------------ the bar

    private String title() {
        String t = web == null || web.getTitle() == null ? "" : PlayFile.plain(web.getTitle());
        return t.isEmpty() || t.startsWith("http") ? WebAddress.name(page) : t;
    }

    /** Draws the bar for what is known now. The same state is not drawn twice. */
    private void render() {
        boolean away = startPage.getVisibility() == View.VISIBLE || menuPage.getVisibility() == View.VISIBLE || page.isEmpty();
        List<WebFind.Video> list;
        boolean locked, dash, expired = false;
        synchronized (finds) {
            // nothing is offered before it has been looked at
            list = new java.util.ArrayList<WebFind.Video>();
            for (WebFind.Video v : finds.best()) if (v.probed) list.add(v);
            locked = finds.locked() || (!page.isEmpty() && PlayLink.kind(page) == PlayLink.PROTECTED);
            dash = finds.onlyDash();
            for (WebFind.Video v : finds.all()) expired |= v.expired;
        }
        boolean app = WebAddress.tvApp(page);
        WebFind.Video best = list.isEmpty() || list.get(0).plain == null ? null : list.get(0);
        String say;
        if (away) say = "";
        else if (app) say = "app";
        else if (locked) say = "locked";
        else if (best != null) say = "play " + best.url + " " + best.plain + " " + list.size() + " " + showOthers;
        else if (dash) say = "dash";
        else if (expired && list.isEmpty()) say = "expired";
        else say = "";
        if (barHidden && !say.isEmpty()) say = "";
        String now = say + "|" + (say.isEmpty() ? "" : title());
        if (now.equals(drawn)) return;
        boolean was = bar.getVisibility() == View.VISIBLE;
        drawn = now;
        if (say.isEmpty()) {
            Anim.visible(bar, false);
            return;
        }
        bar.removeAllViews();
        CutCard card = new CutCard(this, say.equals("locked") || say.equals("dash") || say.equals("expired") ? Ui.PURPLE : Ui.PINK);
        card.setLayoutParams(Ui.matchWrap(this, 4));
        bar.animate().cancel(); // a bar on its way out stays after all
        bar.addView(card);
        if (say.equals("locked")) {
            words(card, "THIS SITE LOCKS ITS VIDEO", "USE ITS TV APP ON THE TV. VISOR LINK DOES NOT BREAK THE LOCK.");
        } else if (say.equals("dash")) {
            words(card, "THIS KIND OF STREAM IS NOT SUPPORTED YET", "IT IS A DASH STREAM. ANOTHER PLAYER OR SERVER ON THE PAGE MAY WORK.");
        } else if (say.equals("expired")) {
            words(card, "THE VIDEO LINK HAS EXPIRED", "RELOAD THE PAGE AND START THE VIDEO AGAIN.");
        } else {
            TextView name = Ui.oneLine(Ui.text(this, title(), 13, Ui.CYAN, false));
            card.addView(name);
            if (app) {
                card.addView(Ui.help(this, "THE TV'S OWN APP PLAYS THIS."), Ui.matchWrap(this, 4));
            } else if (best != null && !best.plain) {
                card.addView(Ui.help(this, "THE TV GETS IT THROUGH THIS PHONE. YOU CAN LOCK THE PHONE."), Ui.matchWrap(this, 4));
            }
            final WebFind.Video pick = best;
            button(card, "PLAY ON TV", GlowButton.PRIMARY, new Runnable() {
                @Override public void run() {
                    if (app) playPage();
                    else play(pick);
                }
            }).setTextSize(19);
            if (!app && list.size() > 1) {
                if (showOthers) {
                    for (int i = 1; i < list.size() && i < 7; i++) {
                        final WebFind.Video v = list.get(i);
                        button(card, WebFind.label(v), GlowButton.QUIET, new Runnable() {
                            @Override public void run() { play(v); }
                        }).setTextSize(13);
                    }
                }
                small(card, showOthers ? "HIDE THE OTHERS" : "OTHER VIDEOS (" + (list.size() - 1) + ")", new Runnable() {
                    @Override public void run() {
                        showOthers = !showOthers;
                        render();
                    }
                });
            }
        }
        small(card, "CLOSE", new Runnable() {
            @Override public void run() {
                barHidden = true;
                render();
            }
        });
        if (!was || bar.getAlpha() < 1f) slideUp();
    }

    private void words(CutCard card, String head, String help) {
        card.addView(Ui.text(this, head, 14, Ui.TEXT, true));
        card.addView(Ui.help(this, help), Ui.matchWrap(this, 4));
    }

    private void small(CutCard card, String label, final Runnable run) {
        TextView t = Ui.label(this, label, 12, Ui.DIM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 4));
        t.setMinHeight(Ui.dp(this, 36));
        t.setClickable(true);
        t.setFocusable(true);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { run.run(); }
        });
        card.addView(t);
    }

    private void slideUp() {
        long d = Anim.dur(this, 220);
        bar.animate().cancel();
        bar.setVisibility(View.VISIBLE);
        bar.setAlpha(d > 0 ? 0f : 1f);
        bar.setTranslationY(d > 0 ? Ui.dpf(this, 120) : 0f);
        if (d > 0) bar.animate().alpha(1f).translationY(0f).setDuration(d).start();
    }

    // ------------------------------------------------------------------ PLAY ON TV, only ever from a tap

    /** A YouTube or Twitch page: the link goes, the TV's app takes it. */
    private void playPage() {
        PlayJob job = new PlayJob();
        job.url = page;
        job.site = true;
        job.title = title();
        send(job);
    }

    private void play(final WebFind.Video v) {
        if (v.plain == null) {
            final int at = visit;
            toast("CHECKING THE VIDEO.");
            looker.execute(new Runnable() {
                @Override public void run() {
                    v.plain = WebProbe.plain(v, up);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (at == visit && resumed) play(v);
                        }
                    });
                }
            });
            return;
        }
        PlayJob job = new PlayJob();
        job.url = v.url;
        job.title = title().isEmpty() ? "Video" : title();
        job.type = v.kind == WebFind.HLS ? PlayFile.HLS : v.kind == WebFind.WEBM ? "video/webm" : "video/mp4";
        WebRelay relay = new WebRelay(up, new Upstream.As(v.userAgent, v.referer, v.origin), v.url, v.kind == WebFind.HLS);
        if (v.plain) job.spare = relay;
        else job.relay = relay;
        send(job);
    }

    private void send(PlayJob job) {
        job.state = PlayJob.READY;
        pausePage();
        PlaySession.APP.send(this, job);
        startActivity(new Intent(this, PlayActivity.class));
    }

    /** The page's own player stops. A player in a frame hears it by losing the sound. */
    private void pausePage() {
        if (web == null) return;
        web.evaluateJavascript(WebFind.PAUSE, null);
        AudioManager sound = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (sound == null) return;
        AudioFocusRequest take = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).build();
        sound.requestAudioFocus(take);
        sound.abandonAudioFocusRequest(take);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
