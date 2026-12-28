package com.nokoding.deck;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * 2.55 SPOTIFY: the sign in, in one file in Deck's private storage (never in the settings file, so no backup of
 * settings carries it). Written to a second file first and renamed over, so it is whole or it is the old one. Pure Java.
 */
final class SpotStore {
    private static final Pattern CLIENT = Pattern.compile("[0-9a-fA-F]{32}");
    private static final Pattern REFRESH = Pattern.compile("[A-Za-z0-9_.~+/=-]{16,1500}");
    private static final int FILE_MAX = 2000;

    static boolean clientShaped(String s) { return s != null && CLIENT.matcher(s).matches(); }

    static boolean refreshShaped(String s) { return s != null && REFRESH.matcher(s).matches(); }

    static final class Login {
        final String clientId, refresh;
        Login(String clientId, String refresh) { this.clientId = clientId; this.refresh = refresh; }
    }

    private final File file, temp;

    SpotStore(File file) {
        this.file = file;
        this.temp = new File(file.getPath() + ".new");
    }

    /** Null when nobody is signed in. */
    synchronized Login load() {
        if (!file.isFile() || file.length() > FILE_MAX) return null;
        try (InputStream in = new FileInputStream(file)) {
            byte[] b = new byte[FILE_MAX];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            String[] lines = new String(b, 0, n, StandardCharsets.UTF_8).split("\n");
            if (lines.length != 3 || !"1".equals(lines[0]) || !clientShaped(lines[1]) || !refreshShaped(lines[2])) return null;
            return new Login(lines[1], lines[2]);
        } catch (IOException e) {
            return null;
        }
    }

    synchronized boolean save(String clientId, String refresh) {
        if (!clientShaped(clientId) || !refreshShaped(refresh)) return false;
        try (FileOutputStream out = new FileOutputStream(temp)) {
            OutputStream o = out;
            o.write(("1\n" + clientId + "\n" + refresh + "\n").getBytes(StandardCharsets.UTF_8));
            o.flush();
            out.getFD().sync();
        } catch (IOException e) {
            temp.delete();
            return false;
        }
        if (temp.renameTo(file)) return true;
        temp.delete();
        return false;
    }

    synchronized void clear() {
        temp.delete();
        file.delete();
    }
}
