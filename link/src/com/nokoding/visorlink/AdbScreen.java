package com.nokoding.visorlink;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Detail of TOOLS: the ADB terminal. One button, CONNECT (1.6, OneTap, needs Deck 2.53), then run shell commands with a
 * scrollback, a history and ready commands, and run the SETUP lists for Deck. All adb work is in AdbController and the
 * com.nokoding.visorlink.adb package. Pairing by hand (host, pairing port, code) stays under BY HAND. Leaving this screen closes the adb connection, like leaving the 1.1
 * screen did. NOT tried on a real phone and a real TV.
 */
final class AdbScreen extends Screen {
    private static final int REQ_APK = 41;
    private static final String PREFS = "visorlink_adb";
    private static final String K_HOST = "host";
    private static final String K_HISTORY = "history";
    /** 1.6: the one tap worked once, so opening the screen connects by itself. */
    private static final String K_TAPPED = "one_tap";

    /** 1.6: ready commands, each {label, command}. */
    static final String[][] READY = {
            {"CASTING LOG", "logcat -d -s DeckMiracast DeckAirPlay | tail -n 60"},
            {"TV MODEL", "getprop ro.product.model; getprop ro.build.version.release"},
            {"MEMORY", "cat /proc/meminfo | head -n 3"},
            {"APPS YOU ADDED", "pm list packages -3"},
    };

    private final boolean focusSetup;
    private final SharedPreferences adbPrefs;
    private final AdbController ctl;
    private final AdbDiscovery discovery;
    private final CommandHistory history;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean refreshQueued;
    private boolean alive = true;

    private Chip stateChip;
    private TextView statusLine;
    private TextView workingLine;
    private EditText hostField;
    private EditText pairPortField;
    private EditText codeField;
    private EditText connectPortField;
    private TextView findLine;
    private GlowButton findPairButton;
    private GlowButton findConnectButton;
    private LinearLayout foundList;
    private TextView terminalText;
    private ScrollView terminalScroll;
    private EditText commandField;
    private ScrollView pageScroll;
    private CutCard setupCard;
    private ScanView scan;
    private GlowButton tapButton;
    private GlowButton labButton;
    private GlowButton pairDeckButton;
    private LinearLayout codeBox;
    private EditText tvCodeField;
    private GlowButton codeButton;
    private TextView foundLine;
    private GlowButton stopButton;
    private final Map<String, String[]> found = new LinkedHashMap<>();
    private String finding = "";

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            refreshQueued = false;
            drawTerminal();
            drawState();
        }
    };

    AdbScreen(MainActivity host, boolean focusSetup) {
        super(host);
        this.focusSetup = focusSetup;
        adbPrefs = host.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        history = CommandHistory.parse(adbPrefs.getString(K_HISTORY, ""), CommandHistory.DEFAULT_MAX);
        ctl = new AdbController(host, new AdbController.Listener() {
            @Override public void onOutput() { queueRefresh(); }
            @Override public void onState() { queueRefresh(); }
        });
        discovery = new AdbDiscovery(host, new AdbDiscovery.Listener() {
            @Override public void onFound(final String type, final String name, final String h, final int port) {
                host.runOnUiThread(new Runnable() { @Override public void run() { addFound(type, name, h, port); } });
            }
            @Override public void onStopped() {
                host.runOnUiThread(new Runnable() { @Override public void run() { showFindState(); } });
            }
        });
    }

    @Override
    String title() {
        return focusSetup ? "VISOR SETUP" : "ADB TERMINAL";
    }

    private void queueRefresh() {
        synchronized (this) {
            if (refreshQueued) return;
            refreshQueued = true;
        }
        main.postDelayed(refresh, 80);
    }

    // ---- screen

    @Override
    protected View build() {
        LinearLayout col = newColumn();

        FrameLayoutBox top = new FrameLayoutBox(host);
        CutCard status = top.card;
        stateChip = new Chip(host);
        LinearLayout chips = Ui.row(host);
        chips.addView(stateChip);
        status.addView(chips);
        statusLine = Ui.text(host, "", 15, Ui.TEXT, true);
        statusLine.setPadding(0, Ui.dp(host, 8), 0, 0);
        status.addView(statusLine);
        workingLine = Ui.text(host, "", 12, Ui.DIM, false);
        status.addView(workingLine);
        scan = top.scan;
        // 1.6 the one button
        tapButton = Ui.button(host, "CONNECT", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { tap(true); }
        });
        tapButton.setTextSize(22);
        status.addView(grow(tapButton, 68));
        labButton = Ui.button(host, "OPEN IT ON THE TV", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) {
                labButton.setVisibility(View.GONE);
                ctl.openLabOnTv();
            }
        });
        labButton.setVisibility(View.GONE);
        status.addView(grow(labButton, 52));
        pairDeckButton = Ui.button(host, "PAIR WITH VISOR", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { host.openDetail("pair"); }
        });
        pairDeckButton.setVisibility(View.GONE);
        status.addView(grow(pairDeckButton, 52));
        // the way that needs nothing from Deck: the TV's own code, address and ports are found by themselves
        codeBox = new LinearLayout(host);
        codeBox.setOrientation(LinearLayout.VERTICAL);
        codeBox.setPadding(0, Ui.dp(host, 10), 0, 0);
        codeBox.addView(Ui.help(host, "OR USE THE TV'S CODE. ON THE TV: SETTINGS → SYSTEM → DEVELOPER OPTIONS → WIRELESS DEBUGGING. TURN IT ON, THEN PICK PAIR DEVICE WITH PAIRING CODE. LEAVE IT OPEN."));
        tvCodeField = Ui.field(host, "6 digit code from the TV", InputType.TYPE_CLASS_NUMBER);
        tvCodeField.setFilters(new InputFilter[] {new InputFilter.LengthFilter(Code.LENGTH)});
        codeBox.addView(tvCodeField, Ui.matchWrap(host, 6));
        codeBox.addView(Ui.help(host, "ONLY THE CODE. THE PHONE FINDS THE TV'S ADDRESS AND PORT BY ITSELF."), Ui.matchWrap(host, 6));
        foundLine = Ui.text(host, "", 12, Ui.CYAN, true);
        foundLine.setVisibility(View.GONE);
        codeBox.addView(foundLine, Ui.matchWrap(host, 4));
        codeButton = Ui.button(host, "PAIR WITH CODE", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { doPairWithCode(); }
        });
        codeBox.addView(grow(codeButton, 52));
        if (AdbPairingTls.available()) status.addView(codeBox);
        stopButton = Ui.button(host, "STOP", GlowButton.DANGER, new View.OnClickListener() {
            @Override public void onClick(View v) { ctl.stop(); }
        });
        stopButton.setVisibility(View.GONE);
        status.addView(grow(stopButton, 52));
        // 1.14: the usual jobs run through Deck, without any adb on this phone
        status.addView(grow(Ui.button(host, "VISOR'S ADB", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { host.openDetail("deckadb"); }
        }), 52));
        TextView how = Ui.help(host, "CONNECT WORKS ONCE THIS PHONE HAS PAIRED, BY THE CODE OR BY PRESSING OK ON THE TV.");
        how.setPadding(0, Ui.dp(host, 8), 0, 0);
        status.addView(how);
        col.addView(top);

        // the terminal and the command line come first: they are what the user uses most
        CutCard term = new CutCard(host, Ui.PINK);
        term.addView(Ui.label(host, "TERMINAL", 14, Ui.TEXT));
        terminalScroll = new TerminalScroll(host);
        terminalScroll.setBackground(new CutDrawable(host, 0xFF0B0714, Ui.PURPLE, 0.2f, 8));
        terminalScroll.setPadding(Ui.dp(host, 10), Ui.dp(host, 10), Ui.dp(host, 10), Ui.dp(host, 10));
        terminalText = Ui.text(host, "", 12, Ui.TEXT, false);
        terminalText.setTextIsSelectable(true);
        terminalScroll.addView(terminalText, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        term.addView(terminalScroll, Ui.lp(host, ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(host, 240), 8));

        commandField = Ui.field(host, "pm list packages | head", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        commandField.setImeOptions(EditorInfo.IME_ACTION_SEND);
        commandField.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent ev) {
                if (actionId == EditorInfo.IME_ACTION_SEND || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    doRun();
                    return true;
                }
                return false;
            }
        });
        term.addView(commandField, Ui.matchWrap(host, 10));
        LinearLayout r1 = Ui.row(host);
        r1.addView(flex("RUN", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { doRun(); }
        }));
        r1.addView(flex("STOP", GlowButton.DANGER, new View.OnClickListener() {
            @Override public void onClick(View v) { ctl.stop(); }
        }));
        term.addView(r1);
        LinearLayout r2 = Ui.row(host);
        r2.addView(flex("UP", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { walk(true); }
        }));
        r2.addView(flex("DOWN", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { walk(false); }
        }));
        r2.addView(flex("CLEAR", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { ctl.term.clear(); drawTerminal(); }
        }));
        term.addView(r2);
        LinearLayout r3 = Ui.row(host);
        r3.addView(flex("COPY ALL", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { copyAll(); }
        }));
        r3.addView(flex("SHARE", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { share(); }
        }));
        term.addView(r3);
        term.addView(Ui.section(host, "READY COMMANDS"));
        LinearLayout chipRow = null;
        for (int i = 0; i < READY.length; i++) {
            if (i % 2 == 0) {
                chipRow = Ui.row(host);
                term.addView(chipRow);
            }
            final String command = READY[i][1];
            chipRow.addView(flex(READY[i][0], GlowButton.QUIET, new View.OnClickListener() {
                @Override public void onClick(View v) { ctl.run(command); }
            }));
        }
        term.addView(Ui.help(host, "EACH COMMAND RUNS IN A NEW SHELL ON THE TV (adb shell), SO cd AND VARIABLES DO NOT CARRY OVER. UP AND DOWN WALK THE HISTORY. THE LAST 50 COMMANDS ARE KEPT ON THIS PHONE."), Ui.matchWrap(host, 8));
        col.addView(term);

        // the way of 1.1 to 1.5, under a fold: address, ports and code by hand
        CutCard byHand = Fold.make(host, "BY HAND", Ui.PURPLE, false);
        LinearLayout pb = Fold.body(byHand);
        pb.addView(Ui.section(host, "1. PAIR (ONCE PER TV)"));
        String pairHelp = AdbPairingTls.available()
                ? "ON THE TV: SETTINGS → SYSTEM → DEVELOPER OPTIONS → WIRELESS DEBUGGING. TURN IT ON, THEN PICK PAIR DEVICE WITH PAIRING CODE. KEEP THAT POP UP OPEN. IT SHOWS AN ADDRESS WITH A PORT AND A 6 DIGIT CODE."
                : "THIS PHONE HAS ANDROID " + Build.VERSION.RELEASE + ". PAIRING NEEDS ANDROID 12 OR NEWER. PAIR FROM A COMPUTER WITH ADB PAIR, THEN USE CONNECT BELOW.";
        pb.addView(Ui.help(host, pairHelp));
        pb.addView(Ui.section(host, "TV ADDRESS"));
        hostField = Ui.field(host, "192.168.1.50", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        String savedHost = adbPrefs.getString(K_HOST, "");
        if (savedHost.isEmpty()) savedHost = Prefs.tvHost(Prefs.of(host));
        hostField.setText(savedHost);
        pb.addView(hostField);
        pb.addView(Ui.section(host, "PAIRING PORT"));
        pairPortField = Ui.field(host, "from the pairing pop up", InputType.TYPE_CLASS_NUMBER);
        pb.addView(pairPortField);
        pb.addView(Ui.section(host, "6 DIGIT PAIRING CODE"));
        codeField = Ui.field(host, "123456", InputType.TYPE_CLASS_NUMBER);
        codeField.setFilters(new InputFilter[] {new InputFilter.LengthFilter(Code.LENGTH)});
        pb.addView(codeField);
        findPairButton = Ui.button(host, "FIND PAIRING PORT", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleFind(AdbDiscovery.PAIRING); }
        });
        pb.addView(findPairButton);
        pb.addView(Ui.button(host, "PAIR", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { doPair(); }
        }));

        LinearLayout cb = pb;
        cb.addView(Ui.section(host, "2. CONNECT"));
        cb.addView(Ui.help(host, "THE CONNECT PORT IS ON THE MAIN WIRELESS DEBUGGING SCREEN, UNDER IP ADDRESS AND PORT. IT CHANGES EVERY TIME WIRELESS DEBUGGING IS SWITCHED ON. PORT 5555 WORKS TOO IF YOU TURNED ADB OVER NETWORK ON FROM A COMPUTER."));
        cb.addView(Ui.section(host, "CONNECT PORT"));
        connectPortField = Ui.field(host, "from the main screen", InputType.TYPE_CLASS_NUMBER);
        cb.addView(connectPortField);
        findConnectButton = Ui.button(host, "FIND CONNECT PORT", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleFind(AdbDiscovery.CONNECT); }
        });
        cb.addView(findConnectButton);
        findLine = Ui.help(host, "");
        findLine.setPadding(0, Ui.dp(host, 6), 0, 0);
        cb.addView(findLine);
        foundList = new LinearLayout(host);
        foundList.setOrientation(LinearLayout.VERTICAL);
        cb.addView(foundList);
        LinearLayout cr = Ui.row(host);
        cr.addView(flex("CONNECT", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { doConnect(); }
        }));
        cr.addView(flex("DISCONNECT", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { ctl.disconnect(); }
        }));
        cb.addView(cr);
        col.addView(byHand);

        // 3. setup for Deck
        setupCard = Fold.make(host, "SETUP FOR VISOR ON THE TV", Ui.PURPLE, focusSetup);
        LinearLayout sb = Fold.body(setupCard);
        sb.addView(Ui.help(host, "ONE TIME STEPS THAT ANDROID DOES NOT LET AN APP DO FOR ITSELF. EVERY COMMAND IS PRINTED IN THE TERMINAL BEFORE IT RUNS. NEEDS A CONNECTION."));
        sb.addView(Ui.button(host, "INSTALL AN APK FROM THIS PHONE", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { pickApk(); }
        }));
        for (final SetupLists.SetupList l : SetupLists.ALL) {
            sb.addView(Ui.button(host, l.title, GlowButton.QUIET, new View.OnClickListener() {
                @Override public void onClick(View v) { ctl.runSetup(Arrays.asList(l)); }
            }));
            sb.addView(Ui.help(host, l.help));
        }
        sb.addView(Ui.button(host, "RUN ALL SETUP", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { ctl.runSetup(SetupLists.ALL); }
        }));
        sb.addView(Ui.help(host, "RUN ALL DOES THE SIX LISTS ABOVE IN ORDER. IT NEVER TURNS GOOGLE TV'S LAUNCHER OFF."));
        sb.addView(Ui.button(host, SetupLists.CHECK.title, GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { ctl.runSetup(Arrays.asList(SetupLists.CHECK)); }
        }));
        col.addView(setupCard);

        // 4. more
        CutCard more = Fold.make(host, "HISTORY AND KEY", Ui.PURPLE, false);
        LinearLayout mb = Fold.body(more);
        mb.addView(Ui.button(host, "CLEAR HISTORY", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { history.clear(); adbPrefs.edit().remove(K_HISTORY).apply(); }
        }));
        mb.addView(Ui.button(host, "FORGET THIS PHONE'S ADB KEY", GlowButton.DANGER, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ctl.disconnect();
                boolean had = AdbKeyStore.forget(host);
                adbPrefs.edit().remove(K_TAPPED).remove("paired_host").apply();
                ctl.term.appendLine(had ? "[KEY DELETED. EVERY TV NEEDS PAIRING AGAIN]" : "[THERE WAS NO KEY]");
                drawTerminal();
            }
        }));
        col.addView(more);

        ctl.term.appendLine("ADB terminal. Tap CONNECT. First time, or if it fails: type the TV's code above and tap PAIR WITH CODE.");
        drawTerminal();
        drawState();
        pageScroll = page(col);
        if (adbPrefs.getBoolean(K_TAPPED, false)) tap(false);
        if (focusSetup) {
            pageScroll.post(new Runnable() {
                @Override public void run() {
                    if (alive && setupCard != null) pageScroll.scrollTo(0, Math.max(0, setupCard.getTop() - Ui.dp(host, 8)));
                }
            });
        }
        return pageScroll;
    }

    // ---- 1.6 the one tap

    private void tap(final boolean mayAsk) {
        if (labButton != null) labButton.setVisibility(View.GONE);
        if (pairDeckButton != null) pairDeckButton.setVisibility(View.GONE);
        ctl.oneTap(mayAsk, new AdbController.TapDone() {
            @Override public void done(final OneTap.Outcome o) {
                main.post(new Runnable() {
                    @Override public void run() {
                        if (!alive) return;
                        if (o.result == OneTap.CONNECTED) adbPrefs.edit().putBoolean(K_TAPPED, true).apply();
                        if (o.result == OneTap.NEEDS_LAB) labButton.setVisibility(View.VISIBLE);
                        if (o.result == OneTap.NOT_PAIRED) pairDeckButton.setVisibility(View.VISIBLE);
                    }
                });
            }
        });
    }

    private void doPairWithCode() {
        String code = Code.normalize(tvCodeField.getText().toString());
        String err = AdbInput.checkCode(code);
        if (err != null) {
            ctl.term.appendLine("[" + err + "]");
            drawTerminal();
            return;
        }
        tvCodeField.setText(""); // single use, not left on the screen
        ctl.pairWithCode(code, new AdbController.Done() {
            @Override public void done(final boolean connected) {
                main.post(new Runnable() {
                    @Override public void run() {
                        if (alive && connected) adbPrefs.edit().putBoolean(K_TAPPED, true).apply();
                    }
                });
            }
        });
    }

    private void copyAll() {
        ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        cm.setPrimaryClip(ClipData.newPlainText("ADB terminal", ctl.term.text()));
        // Android 13 and newer show their own "copied" box
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(host, "Copied", Toast.LENGTH_SHORT).show();
    }

    private void share() {
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ctl.term.text());
        try {
            host.startActivity(Intent.createChooser(i, "Share the output"));
        } catch (RuntimeException e) {
            ctl.term.appendLine("[NOTHING ON THIS PHONE CAN SHARE TEXT]");
            drawTerminal();
        }
    }

    /** A row cell that grows with its text, so large fonts and narrow phones never cut it. */
    private GlowButton flex(String label, int style, View.OnClickListener l) {
        GlowButton b = Ui.cell(host, label, style, l);
        b.setMinHeight(Ui.dp(host, 46));
        b.setMinimumHeight(Ui.dp(host, 46));
        b.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
        return b;
    }

    private GlowButton grow(GlowButton b, int minDp) {
        b.setMinHeight(Ui.dp(host, minDp));
        b.setMinimumHeight(Ui.dp(host, minDp));
        b.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
        return b;
    }

    /** The status card with the scan line over it. */
    private static final class FrameLayoutBox extends android.widget.FrameLayout {
        final CutCard card;
        final ScanView scan;

        FrameLayoutBox(Context c) {
            super(c);
            card = new CutCard(c, Ui.CYAN);
            addView(card, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            scan = new ScanView(c);
            addView(scan, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            setLayoutParams(Ui.matchWrap(c, 4));
        }
    }

    /** A scroll box inside the page's scroll view: it keeps the touch so the terminal scrolls, not the page. */
    private static final class TerminalScroll extends ScrollView {
        TerminalScroll(Context c) { super(c); }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            if (e.getAction() == MotionEvent.ACTION_UP) performClick();
            return super.onTouchEvent(e);
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }
    }

    // ---- lifecycle

    @Override
    void onPause() {
        discovery.stop();
        saveHost();
    }

    @Override
    void onDestroy() {
        alive = false;
        discovery.stop();
        ctl.shutdown();
        main.removeCallbacks(refresh);
        if (scan != null) scan.stop();
    }

    // ---- drawing

    private void drawTerminal() {
        if (terminalText == null) return;
        terminalText.setText(ctl.term.text());
        terminalScroll.post(new Runnable() {
            @Override public void run() { terminalScroll.fullScroll(View.FOCUS_DOWN); }
        });
    }

    private void drawState() {
        if (statusLine == null) return;
        String s = ctl.status();
        boolean good = ctl.statusGood();
        statusLine.setText(s);
        statusLine.setTextColor(good ? Ui.GOOD : Ui.DIM);
        stateChip.set(good ? "CONNECTED" : "NOT CONNECTED", good ? Ui.GOOD : Ui.DIM);
        tapButton.setText(good && ctl.connected() ? "CONNECT AGAIN" : "CONNECT");
        tapButton.setEnabled(!ctl.busy());
        codeButton.setEnabled(!ctl.busy());
        codeBox.setVisibility(good && ctl.connected() ? View.GONE : View.VISIBLE);
        String w = ctl.working();
        workingLine.setText(w.isEmpty() ? "" : "WORKING: " + w);
        Anim.visible(stopButton, ctl.busy());
        String at = ctl.foundAt();
        foundLine.setText(at.isEmpty() ? "" : "FOUND THE TV AT " + at);
        Anim.visible(foundLine, !at.isEmpty());
        if (w.isEmpty()) scan.stop(); else scan.start();
    }

    // ---- actions

    private String hostOrComplain() {
        String err = AdbInput.checkHost(hostField.getText().toString());
        if (err != null) {
            ctl.term.appendLine("[" + err + "]");
            drawTerminal();
            return null;
        }
        saveHost();
        return Address.cleanHost(hostField.getText().toString());
    }

    private int portOrComplain(EditText f) {
        String err = AdbInput.checkPort(f.getText().toString());
        if (err != null) {
            ctl.term.appendLine("[" + err + "]");
            drawTerminal();
            return -1;
        }
        return Address.parsePort(f.getText().toString(), -1);
    }

    private void saveHost() {
        if (hostField == null) return;
        String h = Address.cleanHost(hostField.getText().toString());
        if (!h.isEmpty()) adbPrefs.edit().putString(K_HOST, h).apply();
    }

    private void doPair() {
        String h = hostOrComplain();
        if (h == null) return;
        int port = portOrComplain(pairPortField);
        if (port < 0) return;
        String code = Code.normalize(codeField.getText().toString());
        String err = AdbInput.checkCode(code);
        if (err != null) {
            ctl.term.appendLine("[" + err + "]");
            drawTerminal();
            return;
        }
        ctl.pair(h, port, code);
        codeField.setText(""); // the code is single use, do not leave it on the screen
    }

    private void doConnect() {
        String h = hostOrComplain();
        if (h == null) return;
        int port = portOrComplain(connectPortField);
        if (port < 0) return;
        ctl.connect(h, port);
    }

    private void doRun() {
        String cmd = commandField.getText().toString();
        String err = AdbInput.checkCommand(cmd);
        if (err != null) {
            ctl.term.appendLine("[" + err + "]");
            drawTerminal();
            return;
        }
        history.add(cmd);
        adbPrefs.edit().putString(K_HISTORY, history.serialize()).apply();
        commandField.setText("");
        ctl.run(cmd.trim());
    }

    private void walk(boolean up) {
        String s = up ? history.previous() : history.next();
        if (s == null) return;
        commandField.setText(s);
        commandField.setSelection(s.length());
    }

    private void pickApk() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/vnd.android.package-archive", "application/octet-stream"});
        try {
            host.startActivityForResult(i, REQ_APK);
        } catch (RuntimeException e) {
            ctl.term.appendLine("[NO FILE PICKER FOUND ON THIS PHONE]");
            drawTerminal();
        }
    }

    @Override
    void onActivityResult(int req, int result, Intent data) {
        if (req != REQ_APK || result != android.app.Activity.RESULT_OK || data == null) return;
        Uri u = data.getData();
        if (u != null) ctl.install(host.getContentResolver(), u);
    }

    // ---- FIND (mDNS)

    private void toggleFind(String type) {
        if (discovery.running() && type.equals(finding)) {
            discovery.stop();
            return;
        }
        found.clear();
        foundList.removeAllViews();
        finding = type;
        if (!discovery.start(type)) {
            findLine.setText("COULD NOT START THE SEARCH. TYPE THE ADDRESS AND PORT.");
            findLine.setTextColor(Ui.BAD);
            return;
        }
        showFindState();
    }

    private void showFindState() {
        if (findLine == null) return;
        boolean running = discovery.running();
        findPairButton.setText(running && AdbDiscovery.PAIRING.equals(finding) ? "SEARCHING, TAP TO STOP" : "FIND PAIRING PORT");
        findConnectButton.setText(running && AdbDiscovery.CONNECT.equals(finding) ? "SEARCHING, TAP TO STOP" : "FIND CONNECT PORT");
        if (running) {
            findLine.setText(found.isEmpty() ? "LOOKING ON THIS NETWORK (30 SECONDS)" : "TAP ONE TO FILL IN THE ADDRESS AND PORT");
        } else {
            findLine.setText(found.isEmpty() ? "NOTHING FOUND. TYPE THE ADDRESS AND PORT FROM THE TV." : "TAP ONE TO FILL IN THE ADDRESS AND PORT");
        }
        findLine.setTextColor(Ui.DIM);
    }

    private void addFound(final String type, String name, final String h, final int port) {
        if (!alive) return;
        found.put(name + "@" + h + ":" + port, new String[] {type, name, h, String.valueOf(port)});
        foundList.removeAllViews();
        List<String[]> items = new ArrayList<>(found.values());
        for (final String[] it : items) {
            GlowButton fb = Ui.button(host, it[1] + "  " + it[2] + ":" + it[3], GlowButton.QUIET, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    hostField.setText(it[2]);
                    if (AdbDiscovery.PAIRING.equals(it[0])) pairPortField.setText(it[3]);
                    else connectPortField.setText(it[3]);
                }
            });
            fb.setTextSize(13);
            foundList.addView(fb);
        }
        showFindState();
    }
}
