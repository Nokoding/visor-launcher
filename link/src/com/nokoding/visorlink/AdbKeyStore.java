package com.nokoding.visorlink;

import android.content.Context;

import com.nokoding.visorlink.adb.AdbKeys;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;

/**
 * Keeps this phone's adb key and certificate in the app's private files (adbkey.pk8 and adbkey.crt). Made on first
 * use. The key lets this phone act as an adb client for every TV it paired with, so it is as private as the app's
 * other data (no backup, android:allowBackup is false). "FORGET KEY" deletes it, and every TV then needs pairing again.
 */
final class AdbKeyStore {
    private static final String KEY_FILE = "adbkey.pk8";
    private static final String CERT_FILE = "adbkey.crt";
    private static AdbKeys cached;

    private AdbKeyStore() {}

    static synchronized AdbKeys get(Context c) throws GeneralSecurityException, IOException {
        if (cached != null) return cached;
        File dir = c.getApplicationContext().getFilesDir();
        File kf = new File(dir, KEY_FILE);
        File cf = new File(dir, CERT_FILE);
        if (kf.isFile() && cf.isFile()) {
            try {
                cached = AdbKeys.load(read(kf), read(cf));
                return cached;
            } catch (GeneralSecurityException | IOException e) {
                // unreadable: make a new one, the TVs need pairing again
            }
        }
        AdbKeys k = AdbKeys.generate("Visor Link");
        write(kf, k.privateKeyBytes());
        write(cf, k.certificateBytes());
        cached = k;
        return k;
    }

    static synchronized boolean exists(Context c) {
        File dir = c.getApplicationContext().getFilesDir();
        return new File(dir, KEY_FILE).isFile() && new File(dir, CERT_FILE).isFile();
    }

    /** Deletes the key. Returns true when something was deleted. */
    static synchronized boolean forget(Context c) {
        File dir = c.getApplicationContext().getFilesDir();
        boolean a = new File(dir, KEY_FILE).delete();
        boolean b = new File(dir, CERT_FILE).delete();
        cached = null;
        return a || b;
    }

    private static byte[] read(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) Math.min(f.length(), 65536)];
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) break;
                off += n;
            }
            return java.util.Arrays.copyOf(b, off);
        }
    }

    private static void write(File f, byte[] data) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
            out.getFD().sync();
        }
        if (!tmp.renameTo(f)) throw new IOException("could not save the key");
    }
}
