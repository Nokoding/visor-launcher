package com.nokoding.visorlink;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 1.3 LINK LOG (Deck's name for the same thing): the last LogRing.MAX events in a private file. It records that a note was sent,
 * a reply was relayed or an update was checked, never a title, a text or a token.
 */
final class LinkLog {
    static final LogRing RING = new LogRing();
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static boolean loaded;

    private LinkLog() {}

    private static File file(Context c) {
        return new File(c.getApplicationContext().getFilesDir(), "linklog.txt");
    }

    static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true;
        try {
            RING.load(new String(Files.readAllBytes(file(c).toPath()), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException ignored) {
            // no log yet
        }
    }

    static void add(Context c, String line) {
        load(c);
        RING.add(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + "  " + line);
        save(c);
    }

    static void clear(Context c) {
        load(c);
        RING.clear();
        save(c);
    }

    private static void save(Context c) {
        final File f = file(c);
        IO.execute(new Runnable() {
            @Override public void run() {
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(RING.save().getBytes(StandardCharsets.UTF_8));
                } catch (IOException | RuntimeException ignored) {
                    // the log is only a help
                }
            }
        });
    }
}
