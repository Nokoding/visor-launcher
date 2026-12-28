package com.nokoding.deck;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Looper;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

import java.io.DataInputStream;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * 2.62 mouse and keyboard: NOT part of the app's process. Deck's own adb client starts it with app_process as the shell
 * user, which may open /dev/uhid. It makes the virtual devices, writes the reports Deck sends over loopback, pastes text
 * with the shell's clipboard, and hides the TV's on-screen keyboard while the virtual keyboard is plugged in. It ends with
 * its connection, and its devices end with it. It logs nothing. Not run on a TV.
 */
@android.annotation.SuppressLint({ "PrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi" })
public final class VmkHelper {
    static final String IME = "show_ime_with_hard_keyboard";
    private static final int QUIET_MS = 30_000;

    private final FileDescriptor[] devices = new FileDescriptor[3];
    private final PrintStream out;
    /** What the setting was: a number, "null" for unset, or "skip" when Deck could not read it. */
    private final String imeBefore;
    private boolean imeChanged;
    private byte[] keyboardNow = new byte[8];

    private ClipboardManager clipboard;
    private ClipData clipBefore;
    private Thread restore;

    private VmkHelper(PrintStream out, String imeBefore) {
        this.out = out;
        this.imeBefore = imeBefore;
    }

    /** Arguments: port, token, the setting before. */
    public static void main(String[] args) {
        if (args.length < 3 || !args[2].matches("null|skip|[0-9]{1,2}")) return;
        try (Socket s = new Socket(InetAddress.getByName("127.0.0.1"), Integer.parseInt(args[0]))) {
            s.setTcpNoDelay(true);
            PrintStream out = new PrintStream(s.getOutputStream(), true, "UTF-8");
            out.println(args[1]);
            s.setSoTimeout(QUIET_MS);
            VmkHelper h = new VmkHelper(out, args[2]);
            try {
                h.serve(new DataInputStream(s.getInputStream()));
            } finally {
                h.end();
            }
        } catch (Throwable ignored) {
            // Deck is gone: end() ran, and the kernel drops the devices with this process
        }
        System.exit(0);
    }

    private void serve(DataInputStream in) throws IOException {
        try {
            plug(VmkHid.MOUSE);
            plug(VmkHid.MEDIA);
        } catch (ErrnoException e) {
            out.println((devices[VmkHid.MOUSE] == null ? "NO OPEN " : "NO MAKE ") + OsConstants.errnoName(e.errno));
            return;
        }
        out.println("READY " + (findClipboard() ? "1" : "0"));
        while (true) {
            int letter = in.read();
            if (letter < 0) return;
            int n = in.readUnsignedShort();
            if (n > VmkWire.PLAIN_MAX + 16) return;
            byte[] p = new byte[n];
            in.readFully(p);
            if (letter == VmkInput.CMD_QUIT) return;
            if (letter == VmkInput.CMD_REPORT) report(p);
            else if (letter == VmkInput.CMD_OPEN) openKeyboard();
            else if (letter == VmkInput.CMD_CLOSE) closeKeyboard();
            else if (letter == VmkInput.CMD_TEXT) paste(new String(p, StandardCharsets.UTF_8));
        }
    }

    private void end() {
        closeKeyboard();
        restoreClipboard();
        unplug(VmkHid.MOUSE);
        unplug(VmkHid.MEDIA);
    }

    // ------------------------------------------------------------------ devices

    private void plug(int device) throws ErrnoException, IOException {
        FileDescriptor fd = Os.open("/dev/uhid", OsConstants.O_RDWR, 0);
        devices[device] = fd;
        write(fd, VmkHid.create(device));
        waitOpen(fd);
    }

    /** Waits until Android has opened the new device, so the first keys are not lost. Gives up after a second and a half. */
    private void waitOpen(FileDescriptor fd) throws ErrnoException, IOException {
        StructPollfd p = new StructPollfd();
        p.fd = fd;
        p.events = (short) OsConstants.POLLIN;
        byte[] event = new byte[VmkHid.EVENT_SIZE];
        long end = System.nanoTime() + 1_500_000_000L;
        while (System.nanoTime() < end) {
            if (Os.poll(new StructPollfd[]{p}, 100) <= 0) continue;
            if (Os.read(fd, event, 0, event.length) >= 4 && event[0] == VmkHid.UHID_OPEN) return;
        }
    }

    private static void write(FileDescriptor fd, byte[] event) throws ErrnoException, IOException {
        Os.write(fd, event, 0, event.length);
    }

    private void unplug(int device) {
        FileDescriptor fd = devices[device];
        if (fd == null) return;
        devices[device] = null;
        try { write(fd, VmkHid.destroy()); } catch (ErrnoException | IOException ignored) {}
        try { Os.close(fd); } catch (ErrnoException ignored) {}
    }

    private void report(byte[] p) throws IOException {
        if (p.length < 2 || p[0] < 0 || p[0] > 2 || devices[p[0]] == null) return;
        byte[] data = new byte[p.length - 1];
        System.arraycopy(p, 1, data, 0, data.length);
        if (p[0] == VmkHid.KEYBOARD) keyboardNow = data;
        try {
            write(devices[p[0]], VmkHid.input(data));
        } catch (ErrnoException e) {
            throw new IOException("uhid", e);
        }
    }

    // ------------------------------------------------------------------ the keyboard and the setting

    private void openKeyboard() {
        if (devices[VmkHid.KEYBOARD] != null) return;
        boolean set = !"skip".equals(imeBefore) && settings("put", "secure", IME, "0") != null;
        imeChanged |= set;
        keyboardNow = new byte[8];
        try {
            plug(VmkHid.KEYBOARD);
            out.println("KB 1 " + (set ? "1" : "0"));
        } catch (ErrnoException | IOException e) {
            unplug(VmkHid.KEYBOARD);
            out.println("KB 0 0");
        }
    }

    private void closeKeyboard() {
        boolean was = devices[VmkHid.KEYBOARD] != null;
        unplug(VmkHid.KEYBOARD);
        if (imeChanged) {
            String done = "null".equals(imeBefore) ? settings("delete", "secure", IME) : settings("put", "secure", IME, imeBefore);
            if (done != null) imeChanged = false;
        }
        if (was) out.println("KB - " + (imeChanged ? "0" : "1"));
    }

    /** The settings command, its output, or null when it failed. */
    private static String settings(String... words) {
        String[] cmd = new String[words.length + 1];
        cmd[0] = "/system/bin/settings";
        System.arraycopy(words, 0, cmd, 1, words.length);
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            byte[] b = new byte[256];
            int n = 0, r;
            while (n < b.length && (r = p.getInputStream().read(b, n, b.length - n)) > 0) n += r;
            return p.waitFor() == 0 ? new String(b, 0, n, StandardCharsets.UTF_8).trim() : null;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    // ------------------------------------------------------------------ text without keys

    /** The shell user's clipboard, under the shell's own name (as scrcpy does it). */
    @SuppressWarnings("deprecation")
    private boolean findClipboard() {
        try {
            Looper.prepareMainLooper();
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("systemMain").invoke(null);
            Context system = (Context) at.getMethod("getSystemContext").invoke(thread);
            Context shell = MiceShellContext.wrap(system);
            ClipboardManager m = (ClipboardManager) system.getSystemService(Context.CLIPBOARD_SERVICE);
            if (m == null) return false;
            Field f = ClipboardManager.class.getDeclaredField("mContext");
            f.setAccessible(true);
            f.set(m, shell);
            m.getPrimaryClip();
            clipboard = m;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private synchronized void paste(String text) {
        FileDescriptor fd = devices[VmkHid.KEYBOARD];
        if (clipboard == null || fd == null) return;
        try {
            if (restore == null) clipBefore = clipboard.getPrimaryClip();
            else restore.interrupt();
            clipboard.setPrimaryClip(ClipData.newPlainText("Visor", text));
            // Ctrl and V, then whatever was held before
            write(fd, VmkHid.input(VmkHid.keyboard(1, new int[0], 0)));
            write(fd, VmkHid.input(VmkHid.keyboard(1, new int[]{0x19}, 1)));
            write(fd, VmkHid.input(VmkHid.keyboard(0, new int[0], 0)));
            write(fd, VmkHid.input(keyboardNow));
            Thread.sleep(150);   // the app reads the clipboard when it gets the keys
        } catch (Throwable ignored) {
            // this text is lost, the keys go on
        }
        restore = new Thread(() -> {
            try {
                Thread.sleep(600);
            } catch (InterruptedException newerText) {
                return;
            }
            restoreClipboard();
        });
        restore.start();
    }

    private synchronized void restoreClipboard() {
        if (restore == null) return;
        restore = null;
        try {
            if (clipBefore != null) clipboard.setPrimaryClip(clipBefore);
            else clipboard.clearPrimaryClip();
        } catch (Throwable ignored) {
            // the TV keeps the typed text in its clipboard until something else is copied
        }
        clipBefore = null;
    }
}
