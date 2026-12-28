package com.nokoding.deck;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;

/**
 * 2.30: keeps Deck's adb key and certificate in the app's private files (adbc.pk8 and adbc.crt). Made on first use.
 * The key lets Deck act as an adb client on the TV it paired with, so it is as private as the app's other data
 * (android:allowBackup is false). Nothing here exports it: no method hands the bytes to the screen, a log or the
 * network. forget() deletes both files and the saved connection, and the TV then needs pairing again. Not run on a TV.
 */
final class AdbCKeyStore {
    private static final String KEY_FILE = "adbc.pk8", CERT_FILE = "adbc.crt", PREFS = "deck_adbc", K_HOST = "host", K_PORT = "port";
    private static AdbCKeys cached;

    private AdbCKeyStore() {}

    static synchronized AdbCKeys get(Context c) throws GeneralSecurityException, IOException {
        if (cached != null) return cached;
        File dir = c.getApplicationContext().getFilesDir();
        File kf = new File(dir, KEY_FILE), cf = new File(dir, CERT_FILE);
        if (kf.isFile() && cf.isFile()) {
            try {
                cached = AdbCKeys.load(read(kf), read(cf));
                return cached;
            } catch (GeneralSecurityException | IOException e) {
                // unreadable: make a new one, the TV needs pairing again
            }
        }
        AdbCKeys k = AdbCKeys.generate("Deck");
        write(kf, k.privateKeyBytes());
        write(cf, k.certificateBytes());
        cached = k;
        return k;
    }

    static synchronized boolean exists(Context c) {
        File dir = c.getApplicationContext().getFilesDir();
        return new File(dir, KEY_FILE).isFile() && new File(dir, CERT_FILE).isFile();
    }

    static void saveConnection(Context c, String host, int port) {
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(K_HOST, host).putInt(K_PORT, port).apply();
    }

    /** The last connection that worked as host:port, or an empty string. */
    static String savedConnection(Context c) {
        SharedPreferences p = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String h = p.getString(K_HOST, "");
        int port = p.getInt(K_PORT, 0);
        return h == null || h.isEmpty() || port <= 0 ? "" : h + ":" + port;
    }

    static int savedPort(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(K_PORT, 0);
    }

    /** Deletes the key, the certificate and the saved connection. Returns true when anything was there. */
    static synchronized boolean forget(Context c) {
        File dir = c.getApplicationContext().getFilesDir();
        boolean a = new File(dir, KEY_FILE).delete();
        boolean b = new File(dir, CERT_FILE).delete();
        File t1 = new File(dir, KEY_FILE + ".tmp"), t2 = new File(dir, CERT_FILE + ".tmp");
        boolean t = (t1.exists() && t1.delete()) | (t2.exists() && t2.delete());
        SharedPreferences p = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean had = p.contains(K_HOST) || p.contains(K_PORT);
        p.edit().clear().apply();
        cached = null;
        return a || b || t || had;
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
        if (!tmp.renameTo(f)) throw new IOException("COULD NOT SAVE THE KEY");
    }
}
