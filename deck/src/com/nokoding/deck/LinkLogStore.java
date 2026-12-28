package com.nokoding.deck;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * 2.29: the LINK LOG file. A LinkLogRing in memory plus a plain text file in Deck's own storage that survives a restart.
 * Java file code only, no Android types, so the tests run it on the JVM.
 *
 * Lines are appended to the file one by one (cheap). When the file holds twice the ring size it is rewritten from the ring,
 * so it never grows past about 2 x max lines. A read or write error is counted and ignored: the log must never hurt the
 * receiver. Nothing leaves the box. The only reader is the screen and an adb pull by the user.
 */
final class LinkLogStore {
    static final long FILE_READ_MAX = 512 * 1024;

    private final File file;
    private final LinkLogRing ring;
    private final int max;
    private int fileLines;
    private int errors;
    private boolean loaded;

    LinkLogStore(File file, int max) {
        this.file = file;
        this.max = Math.max(1, max);
        this.ring = new LinkLogRing(this.max);
    }

    /** Reads the saved file into the ring. Safe to call more than once. */
    synchronized void load() {
        if (loaded) return;
        loaded = true;
        if (file == null) return;
        try {
            if (!file.isFile()) return;
            long len = file.length();
            try (InputStream in = new FileInputStream(file)) {
                if (len > FILE_READ_MAX) {
                    long skip = len - FILE_READ_MAX;
                    while (skip > 0) { long s = in.skip(skip); if (s <= 0) break; skip -= s; }
                }
                ByteArrayOutputStream b = new ByteArrayOutputStream((int) Math.min(len, FILE_READ_MAX));
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                String text = new String(b.toByteArray(), StandardCharsets.UTF_8);
                LinkLogRing r = LinkLogRing.fromText(text, max);
                for (int i = 0; i < r.size(); i++) ring.add(r.get(i));
                fileLines = r.size();
            }
        } catch (IOException | RuntimeException e) {
            errors++;
        }
    }

    /** Adds a line to the memory ring only. Returns the cleaned line, or null when nothing was left of it. */
    synchronized String add(String line) {
        load();
        return ring.add(line);
    }

    /** Writes one cleaned line to the end of the file, and rewrites the file when it has grown to twice the ring. */
    synchronized void persist(String cleaned) {
        if (file == null || cleaned == null) return;
        try {
            File dir = file.getParentFile();
            if (dir != null && !dir.isDirectory()) dir.mkdirs();
            try (FileOutputStream o = new FileOutputStream(file, true)) {
                o.write((cleaned + "\n").getBytes(StandardCharsets.UTF_8));
            }
            fileLines++;
            if (fileLines > max * 2) rewrite();
        } catch (IOException | RuntimeException e) {
            errors++;
        }
    }

    /** add and persist in one call, for the tests and for callers already on a worker thread. */
    synchronized void append(String line) {
        persist(add(line));
    }

    private void rewrite() throws IOException {
        File tmp = new File(file.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp, false)) {
            o.write(ring.toText().getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(file)) {
            // rename over an existing file can fail on some systems: write in place instead
            try (FileOutputStream o = new FileOutputStream(file, false)) {
                o.write(ring.toText().getBytes(StandardCharsets.UTF_8));
            }
            tmp.delete();
        }
        fileLines = ring.size();
    }

    synchronized ArrayList<String> newestFirst(int limit) {
        load();
        return ring.newestFirst(limit);
    }

    synchronized int size() {
        load();
        return ring.size();
    }

    synchronized int errors() { return errors; }

    /** Empties the ring and deletes the file. */
    synchronized void clear() {
        load();
        ring.clear();
        fileLines = 0;
        try { if (file != null && file.exists() && !file.delete()) errors++; } catch (RuntimeException e) { errors++; }
    }
}
