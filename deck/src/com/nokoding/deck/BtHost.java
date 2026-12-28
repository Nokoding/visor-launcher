package com.nokoding.deck;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.hardware.input.InputManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;

import java.util.List;

/**
 * 2.47: what is connected over Bluetooth, for the tile. Gamepads, remotes and keyboards come from InputDevice and
 * headphones and speakers from the audio outputs, neither needs a permission. With BLUETOOTH_CONNECT (the private build,
 * Android 12 and up) the paired devices are read too. It listens while the control center is open, it never polls.
 */
final class BtHost {
    static final String PERMISSION = "android.permission.BLUETOOTH_CONNECT";

    /** True when this build declares the permission, so there is something to ask for. */
    static boolean declared(Context c) {
        if (Build.VERSION.SDK_INT < 31) return false;
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), PackageManager.GET_PERMISSIONS);
            if (p.requestedPermissions != null) for (String s : p.requestedPermissions) if (PERMISSION.equals(s)) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    static boolean granted(Context c) {
        return Build.VERSION.SDK_INT >= 31 && c.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean mayAsk(Context c) { return declared(c) && !granted(c); }

    /** The connected devices, the paired ones first. */
    static List<BtPlan.Dev> devices(Context c) {
        List<BtPlan.Dev> out = BtPlan.list();
        try { BtPlan.merge(out, paired(c)); } catch (Throwable ignored) {}
        try { BtPlan.merge(out, inputs()); } catch (Throwable ignored) {}
        try { BtPlan.merge(out, audio(c)); } catch (Throwable ignored) {}
        return out;
    }

    private static List<BtPlan.Dev> paired(Context c) {
        List<BtPlan.Dev> out = BtPlan.list();
        if (!granted(c)) return out;
        try {
            BluetoothManager m = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter a = m == null ? null : m.getAdapter();
            if (a == null || !a.isEnabled()) return out;
            // Android keeps isConnected() out of the public API. If a version takes it away, the other two sources remain.
            java.lang.reflect.Method connected = BluetoothDevice.class.getMethod("isConnected");
            for (BluetoothDevice d : a.getBondedDevices()) {
                if (!Boolean.TRUE.equals(connected.invoke(d))) continue;
                String name = Build.VERSION.SDK_INT >= 30 ? d.getAlias() : null;
                if (name == null) name = d.getName();
                int major = d.getBluetoothClass() == null ? 0 : d.getBluetoothClass().getMajorDeviceClass();
                int cls = d.getBluetoothClass() == null ? 0 : d.getBluetoothClass().getDeviceClass();
                out.add(new BtPlan.Dev(name, BtPlan.ofClass(major, cls, name)));
            }
        } catch (SecurityException | ReflectiveOperationException ignored) {}
        return out;
    }

    private static List<BtPlan.Dev> inputs() {
        List<BtPlan.Dev> out = BtPlan.list();
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d == null || d.isVirtual() || (Build.VERSION.SDK_INT >= 29 && !d.isExternal())) continue;
            boolean pad = (d.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD;
            boolean keys = (d.getSources() & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD;
            if (!pad && !keys) continue;   // the box's own buttons, HDMI CEC, a mouse's extra node
            boolean letters = d.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC;
            out.add(new BtPlan.Dev(d.getName(), BtPlan.ofInput(pad, letters, d.getName())));
        }
        return out;
    }

    private static List<BtPlan.Dev> audio(Context c) {
        List<BtPlan.Dev> out = BtPlan.list();
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return out;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            boolean bt = t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                    || (Build.VERSION.SDK_INT >= 31 && (t == AudioDeviceInfo.TYPE_BLE_HEADSET || t == AudioDeviceInfo.TYPE_BLE_SPEAKER));
            if (!bt) continue;
            String name = String.valueOf(d.getProductName());
            int kind = BtPlan.ofName(name) == BtPlan.SPEAKER || (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                    ? BtPlan.SPEAKER : BtPlan.HEADPHONES;
            out.add(new BtPlan.Dev(name, kind));
        }
        return out;
    }

    // ---- events, while the control center is up

    private Context ctx;
    private Runnable then;
    private BroadcastReceiver receiver;
    private AudioDeviceCallback audioCallback;
    private InputManager.InputDeviceListener inputListener;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tell = () -> { if (then != null) then.run(); };

    /** Several events come for one device, so they are gathered. */
    private void changed() {
        h.removeCallbacks(tell);
        h.postDelayed(tell, 250);
    }

    void start(Context c, Runnable onChange) {
        stop();
        ctx = c.getApplicationContext();
        then = onChange;
        try {
            InputManager im = (InputManager) ctx.getSystemService(Context.INPUT_SERVICE);
            inputListener = new InputManager.InputDeviceListener() {
                @Override public void onInputDeviceAdded(int id) { changed(); }
                @Override public void onInputDeviceRemoved(int id) { changed(); }
                @Override public void onInputDeviceChanged(int id) {}
            };
            im.registerInputDeviceListener(inputListener, h);
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            audioCallback = new AudioDeviceCallback() {
                @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) { changed(); }
                @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) { changed(); }
            };
            am.registerAudioDeviceCallback(audioCallback, h);
            receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) { changed(); }
            };
            IntentFilter f = new IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED);
            f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
            f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
            // the Bluetooth app sends these, so the receiver is exported; only Android may send them
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED);
            else ctx.registerReceiver(receiver, f);
        } catch (Throwable ignored) {}
    }

    void stop() {
        h.removeCallbacks(tell);
        then = null;
        if (ctx == null) return;
        try { if (inputListener != null) ((InputManager) ctx.getSystemService(Context.INPUT_SERVICE)).unregisterInputDeviceListener(inputListener); } catch (Throwable ignored) {}
        try { if (audioCallback != null) ((AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE)).unregisterAudioDeviceCallback(audioCallback); } catch (Throwable ignored) {}
        try { if (receiver != null) ctx.unregisterReceiver(receiver); } catch (Throwable ignored) {}
        inputListener = null;
        audioCallback = null;
        receiver = null;
        ctx = null;
    }
}
