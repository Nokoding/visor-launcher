package com.nokoding.deck;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.61: the Bluetooth side of the iPhone and iPad alerts. The TV pairs with an iPhone or iPad and reads its alerts the way
 * a watch does. Two ways in: the TV shows itself and the phone connects, or the TV finds the phone while its Bluetooth
 * settings are open. Everything runs on the main thread, one request at a time, and close() gives all of it back.
 *
 * 2.64: the same code serves the pairing screen (with the test) and the background link (AncsKeep). The background link
 * pairs with nothing and searches for nothing: it waits for the one paired device, over Bluetooth LE only.
 * Private build only, Android 12 and newer.
 */
@SuppressLint("MissingPermission")   // the screen asks first, and every way in catches the refusal
@SuppressWarnings("deprecation")     // Android 12 has only the older calls
@TargetApi(31)
final class AncsLink {
    /** One alert with its words. It is never saved or logged here. */
    static final class Alert {
        final int uid, category, flags;
        final String appId, app, title, text;
        /** 2.67: the iPhone says this alert changed, it is not a new one. */
        final boolean update;

        Alert(AncsWire.Event e, AncsWire.Answer a, String name) {
            uid = e.uid;
            update = e.kind == AncsWire.CHANGED;
            category = e.category;
            flags = e.flags;
            appId = a.app;
            app = name == null || name.isEmpty() ? a.app : name;
            title = a.title;
            text = a.message;
        }
    }

    /** The screen or the background link. All calls come on the main thread. */
    interface Host {
        void changed();
        void alert(Alert a);
        /** The phone says an alert is gone. */
        default void gone(int uid) {}
        /** Background link only: the connection ended. */
        default void lost() {}
    }

    static final class Found {
        final BluetoothDevice device;
        final String name;
        final boolean paired;

        Found(BluetoothDevice device, String name, boolean paired) {
            this.device = device;
            this.name = name;
            this.paired = paired;
        }
    }

    private static final long CONNECT_MS = 15_000, AGAIN_MS = 6_000, SETTLE_MS = 1_200, ANSWER_MS = 4_000, QUIET_MS = 25_000, PAIR_MS = 60_000;
    /** An old pile of alerts is not worth asking for one by one. */
    private static final int QUEUE_MOST = 12, WAITING_MOST = 32;

    final AncsTest test = new AncsTest();
    final List<Found> found = new ArrayList<>();
    boolean showing;
    String showProblem = "";

    private final Context ctx;
    private final Host host;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final BluetoothAdapter adapter;
    private final BluetoothManager manager;
    private final AncsWire.Joiner joiner = new AncsWire.Joiner();
    private final ArrayDeque<byte[]> asks = new ArrayDeque<>();
    private final java.util.HashMap<String, String> names = new java.util.HashMap<>();
    private AncsWire.Answer waitsForName;
    private boolean listening, searching, asking, closed;
    private BluetoothDevice target;
    private BluetoothGatt gatt;
    private BluetoothGattServer server;
    private int attempt;
    /** Events that wait for their words, by number. */
    private final java.util.LinkedHashMap<Integer, AncsWire.Event> waiting = new java.util.LinkedHashMap<Integer, AncsWire.Event>() {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<Integer, AncsWire.Event> e) { return size() > WAITING_MOST; }
    };
    private final boolean background;
    private List<String> saved = new ArrayList<>();
    private boolean heard, up, direct;
    private int fails, asked;
    private long waitingFrom, upAt;

    AncsLink(Context c, Host host) { this(c, host, false); }

    AncsLink(Context c, Host host, boolean background) {
        this.background = background;
        ctx = c.getApplicationContext();
        this.host = host;
        manager = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = manager == null ? null : manager.getAdapter();
    }

    boolean on() { return adapter != null && adapter.isEnabled(); }

    boolean canShow() { return on() && adapter.getBluetoothLeAdvertiser() != null; }

    /** The name an iPhone or iPad shows for this TV. */
    String tvName() {
        try {
            String n = adapter == null ? null : adapter.getName();
            return n == null || n.isEmpty() ? "THIS TV" : n;
        } catch (SecurityException e) {
            return "THIS TV";
        }
    }

    boolean busy() { return target != null; }

    // ---- finding the phone

    void search() {
        if (closed || !on()) return;
        listen();
        try {
            for (BluetoothDevice d : adapter.getBondedDevices()) seen(d, d.getName());
            searching = true;
            if (!adapter.isDiscovering()) adapter.startDiscovery();
        } catch (SecurityException ignored) {}
        host.changed();
    }

    private void stopSearch() {
        searching = false;
        try { if (adapter != null && adapter.isDiscovering()) adapter.cancelDiscovery(); } catch (SecurityException ignored) {}
    }

    private void seen(BluetoothDevice d, String name) {
        if (d == null) return;
        int major = d.getBluetoothClass() == null ? 0 : d.getBluetoothClass().getMajorDeviceClass();
        if (!AncsTest.maybePhone(major, name)) return;
        Found f = new Found(d, name, d.getBondState() == BluetoothDevice.BOND_BONDED);
        for (int i = 0; i < found.size(); i++) if (found.get(i).device.equals(d)) { found.set(i, f); return; }
        found.add(f);
    }

    /** Hears Bluetooth and pairing changes until close(). The screen asks for it at once. */
    void listen() {
        if (listening || closed) return;
        listening = true;
        IntentFilter f = new IntentFilter(BluetoothDevice.ACTION_FOUND);
        f.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        // the Bluetooth app sends these, so the receiver is exported; only Android may send them
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(events, f, Context.RECEIVER_EXPORTED);
        else ctx.registerReceiver(events, f);
    }

    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (closed || i.getAction() == null) return;
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            try {
                switch (i.getAction()) {
                    case BluetoothDevice.ACTION_FOUND:
                    case BluetoothDevice.ACTION_NAME_CHANGED:
                        String n = i.getStringExtra(BluetoothDevice.EXTRA_NAME);
                        if (d != null) seen(d, n != null ? n : d.getName());
                        break;
                    case BluetoothAdapter.ACTION_DISCOVERY_FINISHED:
                        if (searching && !busy()) h.postDelayed(searchOn, 2_000);
                        break;
                    case BluetoothDevice.ACTION_BOND_STATE_CHANGED:
                        int state = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, 0);
                        // a phone hides behind changing addresses, so the one that paired may be named differently now
                        if (d != null && busy() && state == BluetoothDevice.BOND_BONDED && test.step() == AncsTest.PAIR) target = d;
                        if (d != null && d.equals(target)) bond(state);
                        break;
                    case BluetoothAdapter.ACTION_STATE_CHANGED:
                        if (!on() && busy()) fail(AncsTest.BT_OFF);
                        break;
                    default:
                }
            } catch (SecurityException ignored) {}
            host.changed();
        }
    };

    private final Runnable searchOn = () -> { if (searching && !busy()) search(); };

    // ---- the other way round: the TV shows itself

    void show() {
        if (closed || showing) return;
        listen();
        stopSearch();
        advertise(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY, AdvertiseSettings.ADVERTISE_TX_POWER_HIGH);
        host.changed();
    }

    /** Back to the list: the TV stops showing itself. */
    void hide() { stopShow(true); }

    /** A device this feature knows may be connected already, and then nothing new would come by. */
    void resume(List<String> known) {
        if (closed || busy() || !on()) return;
        try {
            for (BluetoothDevice d : manager.getConnectedDevices(BluetoothProfile.GATT)) {
                if (!AncsPlan.mayConnect(known, d.getAddress(), d.getBondState() == BluetoothDevice.BOND_BONDED)) continue;
                begin(d);
                return;
            }
        } catch (RuntimeException ignored) {}
    }

    /** One of these is still paired with the TV. */
    boolean bonded(List<String> addresses) {
        try {
            if (on()) for (BluetoothDevice d : adapter.getBondedDevices()) if (AncsPlan.mayConnect(addresses, d.getAddress(), true)) return true;
        } catch (RuntimeException ignored) {}
        return false;
    }

    private void advertise(int mode, int power) {
        showProblem = "";
        BluetoothLeAdvertiser a = on() ? adapter.getBluetoothLeAdvertiser() : null;
        if (a == null) { showProblem = "THIS BOX CANNOT SHOW ITSELF OVER BLUETOOTH LE."; return; }
        try {
            if (server == null) server = manager.openGattServer(ctx, new BluetoothGattServerCallback() {
                @Override public void onConnectionStateChange(BluetoothDevice d, int status, int state) {
                    h.post(() -> {
                        if (closed || state != BluetoothProfile.STATE_CONNECTED || d == null) return;
                        if (background) { arrived(d); return; }
                        // iOS connects, then the TV asks for the pairing. A controller's LE link also comes by here
                        if (!showing || busy()) return;
                        if (d.getBondState() == BluetoothDevice.BOND_BONDED && !AncsPlan.mayBePhone(majorOf(d), inputService(d), nameOf(d), inputNames())) return;
                        stopShow(false);
                        begin(d);
                    });
                }
            });
            AdvertiseSettings s = new AdvertiseSettings.Builder().setAdvertiseMode(mode).setTxPowerLevel(power).setConnectable(true).build();
            // asks for Apple's service, and says keyboard, because iOS lists few other kinds in its Bluetooth settings
            AdvertiseData data = new AdvertiseData.Builder().addServiceUuid(new ParcelUuid(AncsWire.KEYBOARD))
                    .addServiceSolicitationUuid(new ParcelUuid(AncsWire.SERVICE)).build();
            AdvertiseData more = new AdvertiseData.Builder().setIncludeDeviceName(true).build();
            showing = true;
            a.startAdvertising(s, data, more, shown);
        } catch (RuntimeException e) {
            showProblem = "ANDROID DID NOT LET VISOR SHOW THIS TV.";
            stopShow(!background);
        }
    }

    /** Offers the keyboard and controller service, as the TV's remote does. */
    private static boolean inputService(BluetoothDevice d) {
        try {
            ParcelUuid[] all = d.getUuids();
            if (all != null) for (ParcelUuid u : all) if (AncsWire.KEYBOARD.equals(u.getUuid())) return true;
        } catch (SecurityException ignored) {}
        return false;
    }

    /** What Android uses as remotes, keyboards and controllers right now. */
    private static List<String> inputNames() {
        List<String> out = new ArrayList<>();
        for (int id : android.view.InputDevice.getDeviceIds()) {
            android.view.InputDevice d = android.view.InputDevice.getDevice(id);
            if (d != null && !d.isVirtual() && d.isExternal()) out.add(d.getName());
        }
        return out;
    }

    private static int majorOf(BluetoothDevice d) {
        try { return d.getBluetoothClass() == null ? 0 : d.getBluetoothClass().getMajorDeviceClass(); } catch (SecurityException e) { return 0; }
    }

    private static String nameOf(BluetoothDevice d) {
        try { return d.getName(); } catch (SecurityException e) { return null; }
    }

    private final AdvertiseCallback shown = new AdvertiseCallback() {
        @Override public void onStartFailure(int code) {
            h.post(() -> {
                if (closed) return;
                showProblem = "THIS BOX REFUSED TO SHOW ITSELF, CODE " + code + (code == ADVERTISE_FAILED_DATA_TOO_LARGE ? ". ITS BLUETOOTH NAME IS TOO LONG." : ".");
                if (background) {
                    showing = false;
                    h.removeCallbacks(slower);
                    h.postDelayed(slower, AncsPlan.askAgainMs(fails++));
                } else stopShow(true);
                host.changed();
            });
        }
    };

    /** The server stays while its connection is in use, because closing it could drop the link the phone made. */
    private void stopShow(boolean serverToo) {
        if (showing) {
            showing = false;
            try { BluetoothLeAdvertiser a = adapter.getBluetoothLeAdvertiser(); if (a != null) a.stopAdvertising(shown); } catch (RuntimeException ignored) {}
        }
        if (serverToo && server != null) {
            try { server.close(); } catch (RuntimeException ignored) {}
            server = null;
        }
    }

    // ---- 2.64 the background link: wait for the paired device, come back when it left

    void keep(List<String> addresses) {
        saved = addresses;
        waitForPhone();
    }

    /** True once the alerts are being read. */
    boolean reading() { return gatt != null && test.step() >= AncsTest.ALERT; }

    private void waitForPhone() {
        if (closed || !on()) return;
        h.removeCallbacks(waitAgain);
        h.removeCallbacks(slower);
        dropGatt();
        test.restart();
        up = false;
        waitingFrom = android.os.SystemClock.elapsedRealtime();
        stopShow(false);
        advertise(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY, AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM);
        h.postDelayed(slower, AncsPlan.FAST_MS);
        // and a quiet request that the Bluetooth chip answers by itself when the phone can be heard
        open(bondedSaved(), true);
        host.changed();
    }

    private final Runnable waitAgain = this::waitForPhone;

    /** After the first minute the TV shows itself in low power. */
    private final Runnable slower = () -> {
        if (closed || up || !on()) return;
        boolean fast = AncsPlan.fastAdvertise(android.os.SystemClock.elapsedRealtime() - waitingFrom);
        stopShow(false);
        advertise(fast ? AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY : AdvertiseSettings.ADVERTISE_MODE_LOW_POWER,
                AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM);
    };

    private BluetoothDevice bondedSaved() {
        try {
            for (BluetoothDevice d : adapter.getBondedDevices()) if (AncsPlan.mayConnect(saved, d.getAddress(), true)) return d;
        } catch (RuntimeException ignored) {}
        return null;
    }

    private void open(BluetoothDevice d, boolean whenHeard) {
        if (d == null) return;
        target = d;
        test.reached(AncsTest.CONNECT);
        direct = !whenHeard;
        try { gatt = d.connectGatt(ctx, whenHeard, link, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, h); }
        catch (RuntimeException ignored) {}
        if (direct) h.postDelayed(connectSlow, gatt == null ? 100 : AncsPlan.DIRECT_MS);
    }

    /** Something connected to the TV's server. Only the paired device counts, never a controller or the remote. */
    private void arrived(BluetoothDevice d) {
        if (closed || up || direct) return;
        try {
            if (!AncsPlan.mayConnect(saved, d.getAddress(), d.getBondState() == BluetoothDevice.BOND_BONDED)) return;
        } catch (RuntimeException e) {
            return;
        }
        dropGatt();
        test.restart();
        open(d, false);
    }

    private void failed() {
        dropGatt();
        h.removeCallbacks(waitAgain);
        h.postDelayed(waitAgain, AncsPlan.retryMs(fails));
        fails = AncsPlan.failsAfter(fails, 0);
    }

    // ---- pair, connect

    void begin(BluetoothDevice d) {
        if (closed) return;
        listen();
        stopSearch();
        stopShow(false);
        dropGatt();
        target = d;
        attempt = 0;
        test.restart();
        if (!on()) { fail(AncsTest.BT_OFF); return; }
        try {
            if (d.getBondState() == BluetoothDevice.BOND_BONDED) { paired(); return; }
            h.postDelayed(pairSlow, PAIR_MS);
            // searching makes pairing fail, so it gets a moment to stop
            h.postDelayed(() -> {
                if (closed || d != target || d.getBondState() != BluetoothDevice.BOND_NONE) return;
                try { if (!d.createBond()) fail(AncsTest.PAIR_NO); } catch (SecurityException e) { fail(AncsTest.PAIR_NO); }
            }, 500);
        } catch (SecurityException e) {
            fail(AncsTest.PAIR_NO);
        }
        host.changed();
    }

    void again() { if (target != null) begin(target); }

    private final Runnable pairSlow = () -> { if (busy() && test.step() == AncsTest.PAIR) fail(AncsTest.PAIR_NO); };

    private void bond(int state) {
        if (state == BluetoothDevice.BOND_BONDED) { if (test.step() == AncsTest.PAIR) paired(); }
        else if (state == BluetoothDevice.BOND_NONE) { dropGatt(); test.restart(); fail(AncsTest.PAIR_NO); }
    }

    private void paired() {
        h.removeCallbacks(pairSlow);
        test.reached(AncsTest.CONNECT);
        h.postDelayed(connect, SETTLE_MS);
        host.changed();
    }

    private final Runnable connect = new Runnable() {
        @Override public void run() {
            if (closed || target == null || gatt != null) return;
            try {
                gatt = target.connectGatt(ctx, false, link, AncsTest.classic(attempt) ? BluetoothDevice.TRANSPORT_BREDR : BluetoothDevice.TRANSPORT_LE,
                        BluetoothDevice.PHY_LE_1M_MASK, h);
            } catch (RuntimeException ignored) {}
            h.removeCallbacks(connectSlow);
            h.postDelayed(connectSlow, gatt == null ? 100 : CONNECT_MS);
        }
    };

    private final Runnable connectSlow = () -> { if (backgroundLink()) failed(); else nextTry(); };

    private boolean backgroundLink() { return background; }

    private void nextTry() {
        if (closed || test.step() > AncsTest.CONNECT) return;
        dropGatt();
        attempt++;
        // once it had worked the link is looked for until the screen closes
        if (attempt < AncsTest.TRIES || test.trouble() == AncsTest.LOST) h.postDelayed(connect, SETTLE_MS);
        else fail(AncsTest.CONNECT_NO);
        if (attempt >= AncsTest.TRIES) attempt = 0;
        host.changed();
    }

    private void fail(int what) {
        h.removeCallbacks(pairSlow);
        h.removeCallbacks(connect);
        h.removeCallbacks(connectSlow);
        test.fail(what);
        host.changed();
    }

    private void dropGatt() {
        h.removeCallbacks(connect);
        h.removeCallbacks(connectSlow);
        h.removeCallbacks(discover);
        h.removeCallbacks(subscribe);
        h.removeCallbacks(answerSlow);
        direct = false;
        heard = false;
        asked = 0;
        waiting.clear();
        asks.clear();
        joiner.clear();
        names.clear();   // Apple: numbers and names are good for one connection
        waitsForName = null;
        asking = false;
        BluetoothGatt g = gatt;
        gatt = null;
        if (g == null) return;
        try { g.disconnect(); } catch (RuntimeException ignored) {}
        try { g.close(); } catch (RuntimeException ignored) {}
    }

    // ---- the link itself. connectGatt was given the main thread's handler, so all of this runs there

    private final BluetoothGattCallback link = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
            if (closed || g != gatt) return;
            if (state == BluetoothProfile.STATE_CONNECTED) {
                h.removeCallbacks(connectSlow);
                if (background) {
                    up = true;
                    upAt = android.os.SystemClock.elapsedRealtime();
                    h.removeCallbacks(slower);
                    stopShow(false);
                }
                test.connected(!background && AncsTest.classic(attempt));
                // a bigger packet first; the search for services starts when that is settled, or soon by itself
                boolean asked = false;
                try { asked = g.requestMtu(247); } catch (RuntimeException ignored) {}
                h.postDelayed(discover, asked ? 2_500 : 600);
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (background) {
                    fails = AncsPlan.failsAfter(fails, up ? android.os.SystemClock.elapsedRealtime() - upAt : 0);
                    up = false;
                    dropGatt();
                    test.restart();
                    h.removeCallbacks(waitAgain);
                    h.postDelayed(waitAgain, AncsPlan.retryMs(fails));
                    host.lost();
                    host.changed();
                    return;
                }
                if (test.step() <= AncsTest.CONNECT) { h.removeCallbacks(connectSlow); nextTry(); return; }
                test.lost();
                dropGatt();
                h.postDelayed(connect, 3_000);
            }
            host.changed();
        }

        @Override public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            if (closed || g != gatt || test.step() != AncsTest.SERVICE) return;
            h.removeCallbacks(discover);
            h.postDelayed(discover, 200);
        }

        @Override public void onServiceChanged(BluetoothGatt g) {
            if (closed || g != gatt) return;
            h.removeCallbacks(discover);
            h.postDelayed(discover, 300);
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (closed || g != gatt) return;
            if (g.getService(AncsWire.SERVICE) == null) {
                test.fail(AncsTest.SERVICE_NO);
                h.removeCallbacks(discover);
                h.postDelayed(discover, againMs());
            } else {
                test.services(g.getService(AncsWire.MEDIA) != null);
                h.removeCallbacks(subscribe);
                h.post(subscribe);
            }
            host.changed();
        }

        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            if (closed || g != gatt) return;
            if (status != BluetoothGatt.GATT_SUCCESS) {
                if (test.alerts() == 0) test.fail(AncsTest.ALLOW_NO);
                h.removeCallbacks(subscribe);
                h.postDelayed(subscribe, againMs());
            } else if (AncsWire.DATA.equals(d.getCharacteristic().getUuid())) {
                turnOn(AncsWire.SOURCE);
            } else {
                test.reached(AncsTest.ALERT);
                // iOS stays silent on a subscription from before ALLOW was tapped, so a quiet one is made again
                h.removeCallbacks(subscribe);
                // not for the background link: a quiet phone is normal there
                if (!background && !heard && test.alerts() == 0) h.postDelayed(subscribe, QUIET_MS);
            }
            host.changed();
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            if (closed || g != gatt || status == BluetoothGatt.GATT_SUCCESS) return;
            answered();   // the phone says no answer comes for this one, for example because the alert is gone
        }

        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue();
            if (Build.VERSION.SDK_INT < 33 && v != null) came(g, c, v.clone());
        }

        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) { came(g, c, value); }
    };

    private final Runnable discover = new Runnable() {
        @Override public void run() {
            if (closed || gatt == null) return;
            boolean ok = false;
            try { ok = gatt.discoverServices(); } catch (RuntimeException ignored) {}
            if (!ok) h.postDelayed(this, AGAIN_MS);
        }
    };

    private final Runnable subscribe = () -> { if (!closed && gatt != null) turnOn(AncsWire.DATA); };

    /** The answers first, then the list of what comes, so nothing is missed. */
    private void turnOn(java.util.UUID which) {
        boolean ok = false;
        try {
            BluetoothGattService s = gatt.getService(AncsWire.SERVICE);
            BluetoothGattCharacteristic c = s == null ? null : s.getCharacteristic(which);
            BluetoothGattDescriptor d = c == null ? null : c.getDescriptor(AncsWire.CCCD);
            if (d != null && gatt.setCharacteristicNotification(c, true)) {
                if (Build.VERSION.SDK_INT >= 33) ok = gatt.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS;
                else { d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); ok = gatt.writeDescriptor(d); }
            }
        } catch (RuntimeException ignored) {}
        if (!ok) {
            h.removeCallbacks(subscribe);
            h.postDelayed(subscribe, againMs());
        }
    }

    /** The screen asks again quickly, the background link less and less often. */
    private long againMs() { return background ? AncsPlan.askAgainMs(asked++) : AGAIN_MS; }

    // ---- alerts

    private void came(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] v) {
        if (closed || g != gatt) return;
        if (AncsWire.SOURCE.equals(c.getUuid())) {
            AncsWire.Event e = AncsWire.event(v);
            if (e == null) return;
            heard = true;
            h.removeCallbacks(subscribe);
            if (e.kind == AncsWire.REMOVED) {
                waiting.remove(e.uid);
                host.gone(e.uid);
                return;
            }
            // 2.67: an app that sends an alert again under the same name (Visor Link's test) may only get "changed".
            // Its words are asked for too, and the host decides whose changes count
            boolean changed = e.kind == AncsWire.CHANGED && background && !e.existing();
            if (changed && (waiting.containsKey(e.uid) || asks.size() >= QUEUE_MOST)) return;
            if (!changed && (e.kind != AncsWire.ADDED || !AncsPlan.wanted(e.flags, background))) return;
            waiting.put(e.uid, e);
            if (asks.size() < QUEUE_MOST) asks.add(AncsWire.ask(e.uid));
            else if (!e.existing()) { asks.pollLast(); asks.add(AncsWire.ask(e.uid)); }
            next();
        } else if (AncsWire.DATA.equals(c.getUuid())) {
            AncsWire.Answer a = joiner.add(v);
            if (a == null) return;
            if (a.name) {
                names.put(a.app, a.title);
                if (waitsForName != null && waitsForName.app.equals(a.app)) tell(waitsForName, a.title);
                waitsForName = null;
            } else {
                test.alert();
                String n = names.get(a.app);
                if (n != null || a.app.isEmpty()) tell(a, n);
                else {
                    waitsForName = a;
                    asks.addFirst(AncsWire.askName(a.app));
                }
            }
            answered();
        }
    }

    private void tell(AncsWire.Answer a, String name) {
        AncsWire.Event e = waiting.remove(a.uid);
        if (e == null) return;   // the phone took it back while the words were on their way
        host.alert(new Alert(e, a, name));
        host.changed();
    }

    private void answered() {
        h.removeCallbacks(answerSlow);
        asking = false;
        next();
    }

    private final Runnable answerSlow = () -> {
        joiner.clear();
        if (waitsForName != null) { tell(waitsForName, null); waitsForName = null; }
        answered();
    };

    private void next() {
        if (closed || asking || gatt == null) return;
        byte[] ask = asks.poll();
        if (ask == null) return;
        boolean ok = false;
        try {
            BluetoothGattService s = gatt.getService(AncsWire.SERVICE);
            BluetoothGattCharacteristic c = s == null ? null : s.getCharacteristic(AncsWire.CONTROL);
            if (c != null && Build.VERSION.SDK_INT >= 33) ok = gatt.writeCharacteristic(c, ask, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS;
            else if (c != null) { c.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT); c.setValue(ask); ok = gatt.writeCharacteristic(c); }
        } catch (RuntimeException ignored) {}
        asking = true;
        h.postDelayed(answerSlow, ok ? ANSWER_MS : 500);
    }

    /** What to remember so that only this device may connect later: its address, and the paired entry with its name. */
    String address() {
        if (target == null) return "";
        StringBuilder out = new StringBuilder();
        try {
            out.append(target.getAddress());
            boolean listed = false;
            for (BluetoothDevice d : adapter.getBondedDevices()) listed |= d.getAddress().equals(target.getAddress());
            String name = target.getName();
            if (!listed && name != null) for (BluetoothDevice d : adapter.getBondedDevices()) if (name.equals(d.getName())) out.append(',').append(d.getAddress());
        } catch (RuntimeException ignored) {}
        return out.toString();
    }

    /** True when the TV still holds a pairing with an iPhone or iPad that is not the one in use. */
    boolean oldPairing(List<String> inUse) {
        try {
            if (on()) for (BluetoothDevice d : adapter.getBondedDevices()) if (AncsPlan.oldPairing(d.getName(), d.getAddress(), inUse)) return true;
        } catch (RuntimeException ignored) {}
        return false;
    }

    /** The pairing stays, so a second test starts at once. The user can forget it in the Bluetooth settings. */
    void close() {
        if (closed) return;
        stopSearch();
        dropGatt();
        stopShow(true);
        closed = true;
        h.removeCallbacksAndMessages(null);
        if (listening) try { ctx.unregisterReceiver(events); } catch (RuntimeException ignored) {}
        listening = false;
    }
}
