package com.nokoding.visorlink;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Packs, Android only: turns a file the user picked into the file that goes into a slot (sounds re-encoded when needed,
 * images scaled, theme and model checked). The rules are in PackLimits, AudioPlan and ImagePlan (JVM tests). This class
 * only carries them out with the picker's Uri, BitmapFactory and AudioPrep.
 *
 * NOT TESTED on a phone. Blocking: call it from a worker thread.
 */
final class PackPrep {
    private PackPrep() {}

    static final class Prepared {
        File file;
        String ext = "", label = "", how = "", error;
    }

    private static Prepared fail(String why) {
        Prepared p = new Prepared();
        p.error = why;
        return p;
    }

    static String displayName(ContentResolver cr, Uri u) {
        Cursor c = null;
        try {
            c = cr.query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null) return n;
            }
        } catch (RuntimeException ignored) {
            // fall through to the last path part
        } finally {
            if (c != null) c.close();
        }
        String last = u.getLastPathSegment();
        return last == null ? "file" : last;
    }

    /** Copies the picked file into a private temp file. Stops at maxBytes and returns null when the file is bigger. */
    private static File copyIn(ContentResolver cr, Uri u, File dir, long maxBytes) throws IOException {
        File tmp = new File(dir, ".pick.tmp");
        InputStream in = cr.openInputStream(u);
        if (in == null) throw new IOException("no stream");
        long total = 0;
        try {
            OutputStream out = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > maxBytes) { tmp.delete(); return null; }
                    out.write(buf, 0, n);
                }
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
        return tmp;
    }

    /** work is a private folder for temp files. The returned file lives in it. */
    static Prepared prepare(Context ctx, Uri uri, String slot, File work) {
        int kind = PackLimits.kind(slot);
        if (kind == PackLimits.K_NONE) return fail("UNKNOWN SLOT");
        if (!work.isDirectory() && !work.mkdirs()) return fail("NO ROOM TO WORK");
        ContentResolver cr = ctx.getContentResolver();
        String name = displayName(cr, uri);
        String ext = PackLimits.extOf(name);
        try {
            switch (kind) {
                case PackLimits.K_SOUND: return sound(cr, uri, slot, work, name, ext);
                case PackLimits.K_ICON: case PackLimits.K_WALL: return image(cr, uri, slot, work, name, ext, kind == PackLimits.K_ICON);
                default: return text(cr, uri, slot, work, name, kind == PackLimits.K_THEME);
            }
        } catch (IOException e) {
            return fail("COULD NOT READ THE FILE");
        } catch (RuntimeException e) {
            return fail("COULD NOT READ THE FILE");
        } catch (OutOfMemoryError e) {
            return fail("THE IMAGE IS TOO BIG FOR THIS PHONE TO SCALE");
        }
    }

    private static Prepared sound(ContentResolver cr, Uri uri, String slot, File work, String name, String ext) throws IOException {
        File src = copyIn(cr, uri, work, 100L * 1024 * 1024);
        if (src == null) return fail("THE FILE IS OVER 100 MB");
        boolean call = PackLimits.isCall(slot);
        AudioPrep.Info info = AudioPrep.probe(src);
        AudioPlan.Decision d = AudioPlan.decide(call, ext, src.length(), info == null ? 0 : info.durationMs, info == null ? 2 : info.channels, info == null ? 44100 : info.sampleRate);
        Prepared p = new Prepared();
        p.label = name;
        if (d.action == AudioPlan.COPY) {
            File dst = new File(work, "prepared." + ext);
            dst.delete();
            if (!src.renameTo(dst)) return fail("COULD NOT SAVE THE FILE");
            p.file = dst;
            p.ext = ext;
            p.how = "SENT AS IT IS, " + PackLimits.size(dst.length());
            return p;
        }
        if (info == null) { src.delete(); return fail("THE PHONE CANNOT READ THIS AUDIO FILE"); }
        if (d.action == AudioPlan.REFUSE) { src.delete(); return fail(d.why); }
        File dst = new File(work, "prepared.m4a");
        String err = AudioPrep.encode(src, dst, d);
        src.delete();
        if (err != null) { dst.delete(); return fail(err); }
        if (dst.length() > PackLimits.cap(slot)) { dst.delete(); return fail("STILL OVER " + PackLimits.size(PackLimits.cap(slot)) + " AFTER CONVERTING"); }
        p.file = dst;
        p.ext = "m4a";
        p.how = "CONVERTED TO AAC, " + d.bitrate / 1000 + " KBIT/S, " + PackLimits.size(dst.length()) + (info.durationMs > d.maxSeconds * 1000L ? ", CUT TO " + d.maxSeconds + " S" : "");
        return p;
    }

    private static Prepared image(ContentResolver cr, Uri uri, String slot, File work, String name, String ext, boolean icon) throws IOException {
        File src = copyIn(cr, uri, work, 40L * 1024 * 1024);
        if (src == null) return fail("THE FILE IS OVER 40 MB");
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(src.getPath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) { src.delete(); return fail("THE PHONE CANNOT READ THIS IMAGE"); }
        String mt = o.outMimeType == null ? "" : o.outMimeType;
        String realExt = mt.equals("image/png") ? "png" : mt.equals("image/jpeg") ? "jpg" : mt.equals("image/webp") ? "webp" : "";
        Prepared p = new Prepared();
        p.label = name;
        boolean asIs = icon ? ImagePlan.iconAsIs(realExt, o.outWidth, o.outHeight, src.length()) : ImagePlan.wallpaperAsIs(realExt, o.outWidth, o.outHeight, src.length());
        if (asIs) {
            File dst = new File(work, "prepared." + realExt);
            dst.delete();
            if (!src.renameTo(dst)) return fail("COULD NOT SAVE THE FILE");
            p.file = dst;
            p.ext = realExt;
            p.how = "SENT AS IT IS, " + o.outWidth + "x" + o.outHeight;
            return p;
        }
        int[] target = icon ? ImagePlan.fitEdge(o.outWidth, o.outHeight, PackLimits.ICON_EDGE) : ImagePlan.fitWallpaper(o.outWidth, o.outHeight);
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = ImagePlan.sampleSize(o.outWidth, o.outHeight, Math.max(target[0], target[1]));
        Bitmap big = BitmapFactory.decodeFile(src.getPath(), d);
        src.delete();
        if (big == null) return fail("THE PHONE CANNOT READ THIS IMAGE");
        try {
            boolean alpha = big.hasAlpha();
            boolean png = icon || alpha;
            long cap = PackLimits.cap(slot);
            int quality = PackLimits.JPEG_QUALITY;
            int tw = target[0], th = target[1];
            byte[] bytes = null;
            for (int tries = 0; tries < 8; tries++) {
                Bitmap s = tw == big.getWidth() && th == big.getHeight() ? big : Bitmap.createScaledBitmap(big, tw, th, true);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                s.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, png ? 100 : quality, bos);
                if (s != big) s.recycle();
                bytes = bos.toByteArray();
                if (bytes.length <= cap) break;
                if (icon && Math.max(tw, th) > PackLimits.ICON_EDGE_SMALL) {
                    int[] t2 = ImagePlan.fitEdge(tw, th, PackLimits.ICON_EDGE_SMALL);
                    tw = t2[0];
                    th = t2[1];
                } else if (!png && quality > 55) {
                    quality -= 11;
                } else {
                    tw = Math.max(1, tw * 3 / 4);
                    th = Math.max(1, th * 3 / 4);
                }
                bytes = null;
            }
            if (bytes == null || bytes.length > cap) return fail("COULD NOT GET THE IMAGE UNDER " + PackLimits.size(cap));
            p.ext = png ? "png" : "jpg";
            File dst = new File(work, "prepared." + p.ext);
            OutputStream out = new FileOutputStream(dst);
            try { out.write(bytes); } finally { out.close(); }
            p.file = dst;
            p.how = "SCALED TO " + tw + "x" + th + ", " + PackLimits.size(bytes.length);
            return p;
        } finally {
            big.recycle();
        }
    }

    private static Prepared text(ContentResolver cr, Uri uri, String slot, File work, String name, boolean theme) throws IOException {
        long cap = PackLimits.cap(slot);
        File src = copyIn(cr, uri, work, cap + 1);
        if (src == null) return fail(theme ? "A THEME FILE IS AT MOST 8 KB" : "OVER 1.5 MB. REDUCE THE MODEL FIRST (VISOR TAKES UP TO 24000 TRIANGLES)");
        byte[] b = new byte[(int) src.length()];
        InputStream in = new java.io.FileInputStream(src);
        try {
            int n = 0, k;
            while (n < b.length && (k = in.read(b, n, b.length - n)) > 0) n += k;
        } finally {
            in.close();
        }
        String why = theme ? ImagePlan.themeProblem(b) : ImagePlan.modelProblem(b);
        if (why != null) { src.delete(); return fail(why); }
        Prepared p = new Prepared();
        p.ext = theme ? "json" : "obj";
        File dst = new File(work, "prepared." + p.ext);
        dst.delete();
        if (!src.renameTo(dst)) return fail("COULD NOT SAVE THE FILE");
        p.file = dst;
        p.label = name;
        p.how = "CHECKED, " + PackLimits.size(dst.length());
        return p;
    }
}
