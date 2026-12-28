package com.nokoding.visorlink;

import android.content.SharedPreferences;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Detail of LINK: pair with a TV. FIND TV lists the TVs mDNS sees, or type the address, port and the 6 digit code, or open a
 * QR link (applyLink). The logic is the 1.1 main screen's, unchanged: POST /pair on a worker thread, the address check before
 * anything leaves the phone, the draft of the address boxes. Only the layout moved. When pairing works the screen closes.
 */
final class PairScreen extends Screen {
    private final SharedPreferences sp;
    private EditText hostField, portField, codeField;
    private TextView codeHint, findLine, resultLine;
    private GlowButton findButton, unpairButton;
    private LinearLayout foundList;
    private Discovery discovery;
    private final Map<String, String[]> found = new LinkedHashMap<>();
    /** The TV name picked in FIND TV or given by a QR link. Cleared when the user types a new address. */
    private String chosenName = "";
    private boolean settingHost, busy, loading, alive = true;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener = new SharedPreferences.OnSharedPreferenceChangeListener() {
        @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
            if (Prefs.K_RESULT.equals(key) || Prefs.K_RESULT_AT.equals(key) || Prefs.K_TOKEN.equals(key)) showResult();
        }
    };

    PairScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
    }

    @Override
    String title() {
        return "PAIR A TV";
    }

    @Override
    protected View build() {
        discovery = new Discovery(host, new Discovery.Listener() {
            @Override public void onFound(final String name, final String h, final int port) {
                host.runOnUiThread(new Runnable() { @Override public void run() { addFound(name, h, port); } });
            }
            @Override public void onLost(final String name) {
                host.runOnUiThread(new Runnable() { @Override public void run() { removeFound(name); } });
            }
            @Override public void onStopped() {
                host.runOnUiThread(new Runnable() { @Override public void run() { showFindState(); } });
            }
        });
        loading = true;
        LinearLayout col = newColumn();
        col.addView(Ui.help(host, "ON THE TV: SETUP → PAIRED DEVICES → PAIR NEW DEVICE. IT SHOWS A CODE AND A QR CODE. SCANNING THE QR CODE PAIRS AT ONCE."));

        CutCard find = new CutCard(host, Ui.CYAN);
        find.addView(Ui.label(host, "FIND TV", 15, Ui.TEXT));
        findButton = Ui.button(host, "FIND TV", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleFind(); }
        });
        find.addView(findButton);
        findLine = Ui.help(host, "");
        findLine.setPadding(0, Ui.dp(host, 6), 0, 0);
        find.addView(findLine);
        foundList = new LinearLayout(host);
        foundList.setOrientation(LinearLayout.VERTICAL);
        find.addView(foundList);
        col.addView(find);

        CutCard manual = new CutCard(host, Ui.PURPLE);
        manual.addView(Ui.label(host, "TV ADDRESS (IF FIND TV SEES NOTHING)", 13, Ui.PURPLE));
        hostField = Ui.field(host, "192.168.1.50", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hostField.setText(sp.getString(Prefs.K_HOST, ""));
        hostField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { if (!settingHost) chosenName = ""; }
        });
        manual.addView(hostField, Ui.matchWrap(host, 6));
        LinearLayout pc = Ui.row(host);
        LinearLayout portBox = new LinearLayout(host);
        portBox.setOrientation(LinearLayout.VERTICAL);
        portBox.addView(Ui.label(host, "PORT", 13, Ui.PURPLE));
        portField = Ui.field(host, String.valueOf(Address.DEFAULT_PORT), InputType.TYPE_CLASS_NUMBER);
        String savedPort = sp.getString(Prefs.K_PORT, "");
        portField.setText(savedPort.isEmpty() ? String.valueOf(Address.DEFAULT_PORT) : savedPort);
        portBox.addView(portField, Ui.matchWrap(host, 6));
        LinearLayout codeBox = new LinearLayout(host);
        codeBox.setOrientation(LinearLayout.VERTICAL);
        codeBox.addView(Ui.label(host, "6 DIGIT CODE", 13, Ui.PURPLE));
        codeField = Ui.field(host, "123456", InputType.TYPE_CLASS_NUMBER);
        codeField.setFilters(new InputFilter[] {new InputFilter.LengthFilter(Code.LENGTH)});
        codeBox.addView(codeField, Ui.matchWrap(host, 6));
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        pl.rightMargin = Ui.dp(host, 8);
        pl.topMargin = Ui.dp(host, 14);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f);
        cl.topMargin = Ui.dp(host, 14);
        pc.addView(portBox, pl);
        pc.addView(codeBox, cl);
        manual.addView(pc);
        codeHint = Ui.help(host, "");
        codeHint.setPadding(0, Ui.dp(host, 6), 0, 0);
        manual.addView(codeHint);
        codeField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { showCodeHint(); }
        });
        showCodeHint();
        col.addView(manual);

        col.addView(Ui.button(host, "PAIR", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { pairFromFields(); }
        }));
        unpairButton = Ui.button(host, "UNPAIR THIS PHONE", GlowButton.DANGER, new View.OnClickListener() {
            @Override public void onClick(View v) { unpair(); }
        });
        col.addView(unpairButton);
        resultLine = Ui.text(host, "", 16, Ui.TEXT, true);
        resultLine.setPadding(0, Ui.dp(host, 12), 0, Ui.dp(host, 4));
        col.addView(resultLine);
        col.addView(Ui.help(host, "UNPAIR ONLY MAKES THIS PHONE FORGET ITS TOKEN. THE TV KEEPS THE DEVICE IN ITS LIST UNTIL YOU REMOVE IT THERE."));
        loading = false;
        showFindState();
        showResult();
        return page(col);
    }

    @Override
    void onResume() {
        sp.registerOnSharedPreferenceChangeListener(prefListener);
        showResult();
        showFindState();
    }

    @Override
    void onPause() {
        discovery.stop(); // also releases the multicast lock
        sp.unregisterOnSharedPreferenceChangeListener(prefListener);
        saveFields();
    }

    @Override
    void onDestroy() {
        alive = false;
        discovery.stop();
        sp.unregisterOnSharedPreferenceChangeListener(prefListener);
    }

    // ------------------------------------------------------------------ fields and state

    private void showCodeHint() {
        String c = codeField.getText().toString();
        if (c.isEmpty()) {
            codeHint.setText("SIX DIGITS, SHOWN ON THE TV FOR 2 MINUTES");
            codeHint.setTextColor(Ui.DIM);
        } else if (Code.valid(c)) {
            codeHint.setText("CODE FORMAT OK");
            codeHint.setTextColor(Ui.GOOD);
        } else {
            codeHint.setText("THE CODE HAS 6 DIGITS");
            codeHint.setTextColor(Ui.BAD);
        }
    }

    private void showResult() {
        if (resultLine == null) return;
        String r = sp.getString(Prefs.K_RESULT, "");
        if (r.isEmpty()) {
            resultLine.setText("");
        } else {
            resultLine.setText(r);
            resultLine.setTextColor(LinkResult.good(r) ? Ui.GOOD : LinkResult.PAIRING.equals(r) ? Ui.DIM : Ui.BAD);
        }
        unpairButton.setVisibility(Prefs.token(sp) != null ? View.VISIBLE : View.GONE);
    }

    /** Saves the address and port boxes as a draft. "host:port" typed in the address box moves the port over. */
    private void saveFields() {
        if (hostField == null || loading) return;
        String rawHost = hostField.getText().toString();
        int p = Address.portInHost(rawHost);
        String h = Address.cleanHost(rawHost);
        String port = p > 0 ? String.valueOf(p)
                : String.valueOf(Address.parsePort(portField.getText().toString(), Address.DEFAULT_PORT));
        sp.edit().putString(Prefs.K_HOST, h).putString(Prefs.K_PORT, port).apply();
        if (!h.equals(rawHost.trim())) setHost(h);
        if (!port.equals(portField.getText().toString().trim())) portField.setText(port);
    }

    private void setHost(String h) {
        settingHost = true;
        hostField.setText(h);
        settingHost = false;
    }

    // ------------------------------------------------------------------ pairing

    private void pairFromFields() {
        saveFields();
        String raw = hostField.getText().toString();
        startPair(Address.cleanHost(raw), Address.parsePort(portField.getText().toString(), Address.DEFAULT_PORT),
                codeField.getText().toString(), chosenName);
    }

    /** POST /pair on a worker thread. Checks the inputs first, so a bad one never leaves the phone. */
    private void startPair(final String h, final int port, final String code, String name) {
        if (busy) return;
        if (!Address.isPrivateHost(h)) { Prefs.setResult(sp, LinkResult.BAD_ADDRESS); return; }
        if (!Code.valid(code)) { Prefs.setResult(sp, LinkResult.BAD_CODE); return; }
        busy = true;
        Prefs.setResult(sp, LinkResult.PAIRING);
        final String tvName = name == null || name.isEmpty() ? h : name;
        final String phoneName = Build.MODEL == null || Build.MODEL.isEmpty() ? "Android phone" : Build.MODEL;
        new Thread(new Runnable() {
            @Override public void run() {
                TvClient.PairOutcome o = TvClient.pair(h, port, code, phoneName, Http.TIMEOUT_MS * 3);
                if (o.token != null) {
                    Prefs.savePairing(sp, o.token, h, port, tvName);
                    Sender.forgetAddress(); // the cache starts over from the new pairing
                }
                Prefs.setResult(sp, o.result);
                final boolean ok = o.token != null;
                host.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        if (!alive) return;
                        showResult();
                        if (ok) {
                            codeField.setText("");
                            view().postDelayed(new Runnable() {
                                @Override public void run() { if (alive && !busy) host.popDetail(); }
                            }, 800);
                        }
                    }
                });
            }
        }, "visorlink-pair").start();
    }

    private void unpair() {
        Prefs.clearToken(sp);
        Sender.forgetAddress();
        Prefs.setResult(sp, LinkResult.UNPAIRED);
        showResult();
    }

    /** A visorlink://pair link from a QR code. Fills the boxes and pairs at once when the code is there. */
    void applyLink(String link) {
        try {
            DeepLink d = DeepLink.parse(link);
            if (d.problem != DeepLink.NONE) {
                Prefs.setResult(sp, LinkResult.fromLink(d.problem));
                return;
            }
            setHost(d.host);
            portField.setText(String.valueOf(d.port));
            chosenName = d.name;
            codeField.setText(d.code);
            saveFields();
            if (d.canPair()) startPair(d.host, d.port, d.code, d.name);
            else Prefs.setResult(sp, LinkResult.BAD_CODE);
        } catch (RuntimeException e) {
            Prefs.setResult(sp, LinkResult.BAD_LINK);
        }
    }

    // ------------------------------------------------------------------ FIND TV

    private void toggleFind() {
        if (discovery.running()) {
            discovery.stop();
            return;
        }
        found.clear();
        foundList.removeAllViews();
        if (!discovery.start()) {
            findLine.setText("COULD NOT START THE SEARCH. TYPE THE TV ADDRESS BELOW.");
            findLine.setTextColor(Ui.BAD);
            return;
        }
        showFindState();
    }

    private void showFindState() {
        if (findButton == null) return;
        if (discovery.running()) {
            findButton.setText("SEARCHING, TAP TO STOP");
            findLine.setText(found.isEmpty() ? "LOOKING FOR TVS ON THIS NETWORK" : "TAP A TV TO CHOOSE IT");
            findLine.setTextColor(Ui.DIM);
        } else {
            findButton.setText("FIND TV");
            findLine.setText(found.isEmpty() ? "NO SEARCH YET, OR NO TV FOUND. TYPE THE ADDRESS BELOW." : "TAP A TV TO CHOOSE IT");
            findLine.setTextColor(Ui.DIM);
        }
    }

    private void addFound(String name, String h, int port) {
        if (!alive) return;
        found.put(name, new String[] {h, String.valueOf(port)});
        redrawFound();
    }

    private void removeFound(String name) {
        if (!alive) return;
        found.remove(name);
        redrawFound();
    }

    private void redrawFound() {
        foundList.removeAllViews();
        for (final Map.Entry<String, String[]> e : found.entrySet()) {
            final String name = e.getKey();
            final String h = e.getValue()[0];
            final String port = e.getValue()[1];
            GlowButton fb = Ui.button(host, name + "  " + h + ":" + port, GlowButton.QUIET, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    setHost(h);
                    portField.setText(port);
                    chosenName = name;
                    findLine.setText("CHOSEN: " + name + ". NOW TYPE THE CODE AND TAP PAIR.");
                    findLine.setTextColor(Ui.GOOD);
                }
            });
            fb.setTextSize(13);
            foundList.addView(fb);
        }
        showFindState();
    }
}
