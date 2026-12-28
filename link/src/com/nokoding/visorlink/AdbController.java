package com.nokoding.visorlink;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;

import com.nokoding.visorlink.adb.AdbKeys;
import com.nokoding.visorlink.adb.AdbSession;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLSocket;

/**
 * Runs the ADB TERMINAL's work off the main thread: pair, connect, one command, a SETUP list, an APK install.
 * One job at a time. The terminal text lives in {@link #term}. Nothing here logs the pairing code. The screen
 * talks to this class and holds no adb logic of its own. All of it is unverified against a real TV.
 */
final class AdbController {
    interface Listener {
        /** New terminal text. May be called from any thread. */
        void onOutput();
        /** Status or busy state changed. May be called from any thread. */
        void onState();
    }

    private interface Task {
        void run() throws Exception;
    }

    static final int SHELL_IDLE_MS = 120000;
    static final int SETUP_IDLE_MS = 30000;
    static final int INSTALL_IDLE_MS = 180000;
    /** STOP gives a running command this long to end by itself, then the connection is closed. */
    static final int STOP_GRACE_MS = 1500;
    static final int SEARCH_MS = 8000;

    final TerminalBuffer term = new TerminalBuffer(TerminalBuffer.DEFAULT_MAX_CHARS);
    private final Context app;
    private final Listener ui;
    /** 1.17 the job that runs now, null when none does. STOP lets go of it at once. */
    private AdbRun current;
    /** The job a thread works for: what a stopped one still says is dropped. */
    private final ThreadLocal<AdbRun> mine = new ThreadLocal<>();
    private final AdbLink.Limits limits = new AdbLink.Limits();
    private volatile AdbSession session;
    private volatile String status = "NOT CONNECTED";
    private volatile boolean statusGood;
    private volatile String working = "";
    private volatile String connectedTo = "";
    /** 1.17 where the TV's own announcement said it is, for the line under the code field. */
    private volatile String foundAt = "";

    private final AdbSession.Sink sink = new AdbSession.Sink() {
        @Override public void onData(byte[] buf, int off, int len) {
            term.appendBytes(buf, off, len);
            ui.onOutput();
        }
    };

    AdbController(Context c, Listener l) {
        app = c.getApplicationContext();
        ui = l;
    }

    String status() { return status; }
    boolean statusGood() { return statusGood; }
    String foundAt() { return foundAt; }
    synchronized boolean busy() { return current != null; }
    String working() { return working; }
    boolean connected() { AdbSession s = session; return s != null && !s.isClosed(); }

    private boolean stale() {
        AdbRun r = mine.get();
        return r != null && r.stopped();
    }

    private void line(String s) {
        if (stale()) return;
        term.appendLine(s);
        ui.onOutput();
    }

    private void setStatus(String s, boolean good) {
        if (stale()) return;
        status = s;
        statusGood = good;
        ui.onState();
    }

    private boolean submit(String what, final Task t) {
        final AdbRun run = new AdbRun();
        synchronized (this) {
            if (current != null) {
                line("[BUSY: " + working + ". TAP STOP FIRST]");
                return false;
            }
            current = run;
            working = what;
        }
        ui.onState();
        AdbRun.daemon("visorlink-adb", new Runnable() {
            @Override public void run() {
                mine.set(run);
                try {
                    t.run();
                } catch (Exception e) {
                    line("[" + explain(e, false) + "]");
                } finally {
                    boolean still;
                    synchronized (AdbController.this) {
                        still = current == run;
                        if (still) {
                            current = null;
                            working = "";
                        }
                    }
                    if (still) ui.onState();
                }
            }
        });
        return true;
    }

    // ---- pairing

    /** Wireless debugging pairing: host, the pairing port, the 6 digit code. The code is used once and never logged. */
    void pair(final String host, final int port, final String code) {
        submit("PAIRING", new Task() {
            @Override public void run() throws Exception {
                pairNow(host, port, code);
            }
        });
    }

    /** Blocking, on the job's thread. secret is the typed code or the one tap's password and is never logged. */
    private boolean pairNow(String host, int port, String secret) throws Exception {
        setStatus("CHECKING THE CODE", false);
        line("pairing with " + host + ":" + port);
        if (!AdbPairingTls.available()) {
            trouble(AdbTrouble.OLD_PHONE);
            return false;
        }
        try {
            AdbLink.pair(mine.get(), host, port, secret, AdbKeyStore.get(app), AdbInput.keyName(Build.MODEL), new AdbLink.Exporter() {
                @Override public byte[] export(SSLSocket s) throws IOException { return AdbPairingTls.export(s); }
            }, limits);
            setStatus("PAIRED WITH " + host + ". NOW CONNECTING OR TAP CONNECT", true);
            line("[PAIRED. This phone is now an allowed computer on that TV.]");
            return true;
        } catch (AdbRun.Stopped e) {
            throw e;
        } catch (Exception e) {
            trouble(AdbTrouble.from(e, true));
            return false;
        }
    }

    private void trouble(AdbTrouble t) {
        setStatus(t.line(), false);
        line("[" + t.line() + "]");
    }

    // ---- the TV's own code, no Deck needed

    private static final String PREFS = "visorlink_adb", K_PAIRED = "paired_host";

    /**
     * The TV's pairing pop up is open and its code is typed here. The address and both ports come from what the TV
     * announces on the network. Then it connects. done is told whether it did.
     */
    void pairWithCode(final String code, final Done done) {
        submit("PAIRING", new Task() {
            @Override public void run() throws Exception {
                done.done(pairWithCodeNow(code));
            }
        });
    }

    interface Done {
        void done(boolean connected);
    }

    private boolean pairWithCodeNow(String code) throws Exception {
        if (!AdbPairingTls.available()) {
            trouble(AdbTrouble.OLD_PHONE);
            return false;
        }
        foundAt = "";
        setStatus("LOOKING FOR THE TV", false);
        String tv = Prefs.tvHost(Prefs.of(app));
        String[] at = announced(AdbDiscovery.PAIRING, tv, false);
        if (at == null) {
            trouble(AdbTrouble.NO_POPUP);
            return false;
        }
        foundAt = at[0] + ":" + at[1];
        ui.onState();
        if (!pairNow(at[0], Integer.parseInt(at[1]), code)) return false;
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(K_PAIRED, at[0]).apply();
        if (connectOwn()) return true;
        if (status.startsWith("PAIRED") || status.equals("LOOKING FOR THE TV")) trouble(AdbTrouble.NO_CONNECT_PORT);
        return false;
    }

    /** A TV this phone paired with by code, found again by what it announces. Quiet when there is none. */
    private boolean connectOwn() throws Exception {
        String host = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_PAIRED, "");
        if (host == null || host.isEmpty()) return false;
        setStatus("LOOKING FOR THE TV", false);
        String[] at = announced(AdbDiscovery.CONNECT, host, true);
        return at != null && connectNow(at[0], Integer.parseInt(at[1]), limits.hello);
    }

    // ---- connect

    void connect(final String host, final int port) {
        submit("CONNECTING", new Task() {
            @Override public void run() throws Exception {
                connectNow(host, port, limits.allow);
            }
        });
    }

    private boolean connectNow(String host, int port, int waitMs) throws Exception {
        closeSession();
        setStatus("CONNECTING", false);
        line("connecting to " + host + ":" + port);
        try {
            AdbRun run = mine.get();
            AdbSession s = AdbLink.connect(run, host, port, AdbKeyStore.get(app), AdbInput.keyName(Build.MODEL), Build.VERSION.SDK_INT >= 29, waitMs, limits);
            synchronized (this) {
                if (run.stopped()) {
                    close(s);
                    throw new AdbRun.Stopped();
                }
                session = s;
            }
            connectedTo = host + ":" + port;
            setStatus("CONNECTED TO " + connectedTo + (s.isTls() ? " (TLS)" : ""), true);
            line("[CONNECTED] " + s.banner());
            return true;
        } catch (AdbRun.Stopped e) {
            throw e;
        } catch (Exception e) {
            trouble(AdbTrouble.from(e, false));
            return false;
        }
    }

    // ---- 1.6 the one tap (OneTap)

    /** Called with the outcome, on the job's thread. */
    interface TapDone {
        void done(OneTap.Outcome o);
    }

    /** The one button. mayAsk false only tries the remembered way and is quiet when the TV has to be asked. */
    void oneTap(final boolean mayAsk, final TapDone done) {
        submit("CONNECTING", new Task() {
            @Override public void run() throws Exception {
                if (connectOwn()) {
                    done.done(new OneTap.Outcome(OneTap.CONNECTED, "CONNECTED"));
                    return;
                }
                setStatus("CONNECTING", false); // a failed own try must not pass for the one tap's answer
                SharedPreferences sp = Prefs.of(app);
                String tv = Prefs.tvHost(sp);
                int port = Prefs.tvPort(sp);
                String token = Prefs.token(sp);
                OneTap.Outcome o = new OneTap(tv, port, token, tapPhone()).run(mayAsk);
                if (o.result == OneTap.NO_TV) {
                    // the router may have given the TV a new address
                    setStatus("LOOKING FOR THE TV", false);
                    AddressCache.Addr a = new TvResolver(app).refresh(token, 4000);
                    if (a != null) {
                        Prefs.saveAddress(sp, a.ip, a.port);
                        o = new OneTap(a.ip, a.port, token, tapPhone()).run(mayAsk);
                    }
                }
                if (o.result != OneTap.CONNECTED) {
                    AdbTrouble t = AdbTrouble.tap(o);
                    // when pairing or connecting itself failed, the status already says why
                    boolean told = o.result == OneTap.FAILED && status.contains("(A-");
                    if (!told) setStatus(t.line(), false);
                    if (mayAsk && !told) line("[" + t.line() + "]");
                }
                if (!stale()) done.done(o);
            }
        });
    }

    /** OPEN IT ON THE TV. */
    void openLabOnTv() {
        submit("ASKING THE TV", new Task() {
            @Override public void run() {
                SharedPreferences sp = Prefs.of(app);
                boolean ok = new OneTap(Prefs.tvHost(sp), Prefs.tvPort(sp), Prefs.token(sp), tapPhone()).openLab();
                line(ok ? "[THE TV IS OPENING ADB LAB. DO THE STEP THERE, THEN TAP CONNECT HERE]"
                        : "[THE TV DID NOT OPEN IT. ON THE TV: VISOR → SETUP → SYSTEM → ADB LAB]");
            }
        });
    }

    private OneTap.Phone tapPhone() {
        return new OneTap.Phone() {
            @Override public String publicKey() throws Exception { return AdbKeyStore.get(app).publicKeyBase64(); }
            @Override public String checkCode() throws Exception { return AdbKeyStore.get(app).checkCode(); }
            @Override public String name() { return Build.MODEL; }
            @Override public byte[] decrypt(byte[] data) throws Exception { return AdbKeyStore.get(app).decrypt(data); }
            @Override public boolean canPair() { return AdbPairingTls.available(); }
            @Override public boolean pair(String host, int port, String password) {
                try { return pairNow(host, port, password); } catch (Exception e) { line("[PAIRING FAILED: " + explain(e, true) + "]"); return false; }
            }
            @Override public boolean connect(String host, int port) {
                try { return connectNow(host, port, limits.hello); } catch (Exception e) { line("[CONNECT FAILED: " + explain(e, false) + "]"); return false; }
            }
            @Override public int findPairPort(String service) { return find(AdbDiscovery.PAIRING, service, null); }
            @Override public int findConnectPort(String host) { return find(AdbDiscovery.CONNECT, null, host); }
            @Override public void say(String text) {
                line(text);
                setStatus(text.replace("[", "").replace("]", ""), false);
            }
            @Override public boolean cancelled() { return stale(); }
            @Override public void sleep(long ms) {
                try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        };
    }

    /** mDNS: the port announced under a pairing name, or by the TV at this address. 0 after 8 seconds. */
    private int find(String type, String service, String host) {
        String[] at = search(type, service, host, true);
        return at == null ? 0 : Integer.parseInt(at[1]);
    }

    /** {host, port} of what is announced, the wanted host first. only true takes no other host. */
    private String[] announced(String type, String host, boolean only) {
        String[] at = search(type, null, host, true);
        return at != null || only || host == null || host.isEmpty() ? at : search(type, null, null, false);
    }

    private String[] search(String type, final String service, final String host, boolean wantHost) {
        final LinkedBlockingQueue<String[]> got = new LinkedBlockingQueue<>();
        final boolean match = wantHost && host != null && !host.isEmpty();
        AdbDiscovery d = new AdbDiscovery(app, new AdbDiscovery.Listener() {
            @Override public void onFound(String t, String name, String h, int port) {
                if (service != null && !(name.equals(service) || name.startsWith(service + " ("))) return;
                if (match && !host.equals(h)) return;
                got.offer(new String[] {h, String.valueOf(port)});
            }
            @Override public void onStopped() { }
        });
        if (!d.start(type)) return null;
        try {
            // in small steps, so STOP ends the search at once
            for (int waited = 0; waited < SEARCH_MS && !stale(); waited += 100) {
                String[] at = got.poll(100, TimeUnit.MILLISECONDS);
                if (at != null) return at;
            }
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            d.stop();
        }
    }

    private void closeSession() {
        AdbSession s;
        synchronized (this) {
            s = session;
            session = null;
        }
        if (s != null) close(s);
    }

    /** Off the caller's thread: closing writes to the network, and Android forbids that on the main thread. */
    private static void close(final AdbSession s) {
        AdbRun.daemon("visorlink-adb-close", new Runnable() {
            @Override public void run() { AdbRun.close(s); }
        });
    }

    /** Drops the connection. Safe from any thread, also while a job runs. */
    void disconnect() {
        closeSession();
        setStatus("NOT CONNECTED", false);
        line("[DISCONNECTED]");
    }

    /**
     * STOP. A search, pairing or connecting ends at once. A running command is asked to end and the connection stays; when the
     * TV does not answer that, the connection is closed. Either way one can try again straight away.
     */
    void stop() {
        final AdbRun run;
        final AdbSession s = session;
        final boolean command = s != null && !s.isClosed() && (working.equals("RUNNING") || working.equals("SETUP") || working.startsWith("INSTALLING"));
        synchronized (this) {
            run = current;
        }
        if (run == null) return;
        if (command) {
            line("[STOP SENT]");
            AdbRun.daemon("visorlink-adb-stop", new Runnable() {
                @Override public void run() {
                    s.stopCurrent();
                }
            });
            AdbRun.daemon("visorlink-adb-stop-wait", new Runnable() {
                @Override public void run() {
                    try { Thread.sleep(STOP_GRACE_MS); } catch (InterruptedException e) { return; }
                    // a SETUP list goes on to its next command, so it is let go of as well
                    if (letGo(run) && session == s) {
                        closeSession();
                        setStatus("NOT CONNECTED", false);
                        line("[STOPPED. THE TV DID NOT ANSWER, SO THE CONNECTION WAS CLOSED. TAP CONNECT]");
                    }
                }
            });
            return;
        }
        if (!letGo(run)) return;
        AdbTrouble t = AdbTrouble.from(new AdbRun.Stopped(), false);
        setStatus(t.line(), false);
        line("[" + t.line() + "]");
    }

    /** Ends the job when it is still the one that runs. */
    private boolean letGo(AdbRun run) {
        synchronized (this) {
            if (current != run) return false;
            current = null;
            working = "";
        }
        run.stop();
        ui.onState();
        return true;
    }

    /** Called when the screen goes away. */
    void shutdown() {
        AdbRun run;
        synchronized (this) {
            run = current;
            current = null;
        }
        if (run != null) run.stop();
        closeSession();
    }

    // ---- commands

    /** One shell command typed in the terminal. */
    void run(final String command) {
        final AdbSession s = session;
        if (s == null || s.isClosed()) {
            line("[NOT CONNECTED. PAIR AND CONNECT FIRST]");
            return;
        }
        submit("RUNNING", new Task() {
            @Override public void run() throws Exception {
                line("$ " + command);
                try {
                    s.shell(command, sink, SHELL_IDLE_MS);
                } catch (IOException e) {
                    line("[" + explain(e, false) + "]");
                    afterBreak(s);
                }
            }
        });
    }

    /** Runs SETUP lists one after the other and prints every command first. */
    void runSetup(final List<SetupLists.SetupList> lists) {
        final AdbSession s = session;
        if (s == null || s.isClosed()) {
            line("[NOT CONNECTED. PAIR AND CONNECT FIRST]");
            return;
        }
        submit("SETUP", new Task() {
            @Override public void run() throws Exception {
                SetupRunner.Shell sh = new SetupRunner.Shell() {
                    @Override public String exec(String command) throws IOException {
                        final StringBuilder out = new StringBuilder();
                        s.shell(command, new AdbSession.Sink() {
                            @Override public void onData(byte[] b, int off, int len) {
                                out.append(new String(b, off, len, java.nio.charset.StandardCharsets.UTF_8));
                            }
                        }, SETUP_IDLE_MS);
                        return out.toString();
                    }
                };
                SetupRunner.Log log = new SetupRunner.Log() {
                    @Override public void line(String text) { AdbController.this.line(text); }
                };
                try {
                    SetupRunner.Result r = lists.size() == 1 ? SetupRunner.run(lists.get(0), sh, log) : SetupRunner.runAll(lists, sh, log);
                    if (lists.size() == 1) line(r.ok() ? "done." : "done, but these did not finish: " + r.failed);
                } catch (IOException e) {
                    line("[" + explain(e, false) + "]");
                    afterBreak(s);
                }
            }
        });
    }

    /** Installs an APK picked on the phone with `cmd package install -r -S size`. */
    void install(final ContentResolver cr, final Uri uri) {
        final AdbSession s = session;
        if (s == null || s.isClosed()) {
            line("[NOT CONNECTED. PAIR AND CONNECT FIRST]");
            return;
        }
        submit("INSTALLING", new Task() {
            @Override public void run() throws Exception {
                String name = "the file";
                long size = -1;
                Cursor c = null;
                try {
                    c = cr.query(uri, new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null);
                    if (c != null && c.moveToFirst()) {
                        String n = c.getString(0);
                        if (n != null) name = n.replaceAll("[^A-Za-z0-9._ -]", "_");
                        if (!c.isNull(1)) size = c.getLong(1);
                    }
                } finally {
                    if (c != null) c.close();
                }
                if (size <= 0) {
                    line("[COULD NOT READ THE FILE SIZE OF " + name + "]");
                    return;
                }
                InputStream raw = cr.openInputStream(uri);
                if (raw == null) {
                    line("[COULD NOT OPEN " + name + "]");
                    return;
                }
                try {
                    final long total = size;
                    line("installing " + name + " (" + total + " bytes) with cmd package install -r -S " + total);
                    final StringBuilder tail = new StringBuilder();
                    InputStream counted = new FilterInputStream(raw) {
                        long sent;
                        int lastPct = -1;
                        @Override public int read(byte[] b, int off, int len) throws IOException {
                            int n = super.read(b, off, len);
                            if (n > 0) {
                                sent += n;
                                int pct = (int) Math.min(100, sent * 100 / total);
                                if (pct != lastPct) {
                                    lastPct = pct;
                                    working = "INSTALLING " + pct + "%";
                                    ui.onState();
                                }
                            }
                            return n;
                        }
                    };
                    try {
                        s.install(counted, total, new AdbSession.Sink() {
                            @Override public void onData(byte[] b, int off, int len) {
                                sink.onData(b, off, len);
                                tail.append(new String(b, off, len, java.nio.charset.StandardCharsets.UTF_8));
                                if (tail.length() > 400) tail.delete(0, tail.length() - 400);
                            }
                        }, INSTALL_IDLE_MS);
                        line(tail.toString().contains("Success") ? "[INSTALLED]" : "[DONE. CHECK THE OUTPUT ABOVE, IT DID NOT SAY Success]");
                    } catch (IOException e) {
                        line("[" + explain(e, false) + "]");
                        afterBreak(s);
                    }
                } finally {
                    try { raw.close(); } catch (IOException ignored) { /* closed */ }
                }
            }
        });
    }

    private void afterBreak(AdbSession s) {
        if (s.isClosed() || session != s) return;
        // a timeout or a read error leaves the stream in an unknown state: the safe thing is a fresh connection
        closeSession();
        setStatus("NOT CONNECTED", false);
    }

    /** Plain words and a code for an exception. Never holds the pairing code. */
    static String explain(Throwable e, boolean pairing) {
        return AdbTrouble.from(e, pairing).line();
    }
}
