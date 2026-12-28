package com.nokoding.visorlink;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Parcelable;
import android.os.StatFs;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 1.5: the Android side of taking zips in: reading a share or "open with" intent and the file picker's answer, and copying
 * each file into the app's cache off the main thread. The permission to read another app's file ends with the activity, so
 * the copy is made at once. The rules are ZipShare's and ZipBox's (JVM tests).
 */
final class ZipImport {
    private ZipImport() {}

    private static final ExecutorService COPIES = Executors.newSingleThreadExecutor();

    static File dir(Context c) {
        return new File(c.getCacheDir(), "zipin");
    }

    /** The file picker for one or many zips. Some file apps call a zip a plain binary file, so that type is allowed too. */
    static Intent picker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/zip", "application/x-zip", "application/x-zip-compressed",
                "application/octet-stream"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        return i;
    }

    /** The addresses in a share, an "open with" or a picker answer. Never throws: the sender may put anything in there. */
    @SuppressWarnings("deprecation")
    static List<String> read(String action, Intent in) {
        List<String> streams = new ArrayList<String>();
        String data = null;
        try {
            Uri d = in.getData();
            if (d != null) data = d.toString();
            if (ZipShare.SEND_MULTIPLE.equals(action)) {
                ArrayList<Parcelable> l = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (l != null) for (Parcelable p : l) if (p instanceof Uri) streams.add(p.toString());
            } else {
                Parcelable p = in.getParcelableExtra(Intent.EXTRA_STREAM);
                if (p instanceof Uri) streams.add(p.toString());
            }
            if (streams.isEmpty() && in.getClipData() != null) {
                for (int i = 0; i < in.getClipData().getItemCount(); i++) {
                    Uri u = in.getClipData().getItemAt(i).getUri();
                    if (u != null) streams.add(u.toString());
                }
            }
        } catch (RuntimeException ignored) {
            // an intent that cannot be read hands over nothing
        }
        return ZipShare.pick(action, data, streams);
    }

    /** Puts each file in the box and starts its copy. */
    static void take(Context c, List<String> uris) {
        final ContentResolver cr = c.getApplicationContext().getContentResolver();
        final ZipBox box = ZipBox.APP;
        final File dir = dir(c);
        final File cache = c.getCacheDir();
        box.prune();
        for (String s : uris) {
            final ZipBox.Item it = box.add(dir, null);
            if (it == null) return;
            final Uri u = Uri.parse(s);
            COPIES.execute(new Runnable() {
                @Override public void run() {
                    it.name = ZipShare.name(displayName(cr, u));
                    InputStream in = null;
                    long free = 0;
                    try {
                        free = new StatFs(cache.getPath()).getAvailableBytes();
                        in = cr.openInputStream(u);
                    } catch (Exception ignored) {
                        // copy() says the file could not be read
                    }
                    box.copy(it, in, free);
                }
            });
        }
    }

    private static String displayName(ContentResolver cr, Uri u) {
        try {
            Cursor c = cr.query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst() && c.getString(0) != null) return c.getString(0);
                } finally {
                    c.close();
                }
            }
        } catch (RuntimeException ignored) {
            // the last part of the address will do
        }
        return u.getLastPathSegment();
    }
}
