package com.nokoding.visorlink;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/**
 * 1.13 PLAY ON TV: reads what was shared before anything is sent. A file is opened and checked that it can be read from any
 * place (players jump around), then its picture is looked at. A link that does not say what it is, is asked for its type.
 * Blocking: a worker thread. Nothing is copied and nothing is logged. NOT tried on a phone.
 */
final class PlayOpen {
    private PlayOpen() {}

    private static final int PROBE_MS = 5000;

    /** Plain words for the sheet: {title, help}. Null when the job is ready to send. */
    static String[] file(Context c, PlayJob job) {
        ContentResolver r = c.getContentResolver();
        String mime = null, name = null;
        try {
            mime = r.getType(job.uri);
            try (Cursor q = r.query(job.uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (q != null && q.moveToFirst() && !q.isNull(0)) name = q.getString(0);
            }
        } catch (RuntimeException ignored) {
            // the other app's provider failed: go on with what we have
        }
        if (name == null) name = job.uri.getLastPathSegment();
        if (!PlayFile.isVideo(mime, name)) return words("THAT IS NOT A VIDEO", "SHARE A VIDEO FILE OR A LINK.");
        job.title = PlayFile.title(name);
        String ending = PlayFile.ending(name, mime);
        job.type = PlayFile.type(mime, ending);
        job.urlName = PlayFile.urlName(name, ending);

        AssetFileDescriptor afd = null;
        boolean taken = false;
        try {
            afd = r.openAssetFileDescriptor(job.uri, "r");
            if (afd == null) return cannotOpen();
            ParcelFileDescriptor pfd = afd.getParcelFileDescriptor();
            FileDescriptor fd = pfd.getFileDescriptor();
            long whole = pfd.getStatSize();
            if (whole < 0) return cannotJump();
            Os.lseek(fd, 0, OsConstants.SEEK_CUR); // fails on a pipe or a socket
            long start = afd.getStartOffset(), length = afd.getLength();
            if (length < 0) length = whole - start;
            if (length <= 0) return words("THE VIDEO IS EMPTY", "PICK ANOTHER ONE.");
            FileChannel channel = new FileInputStream(fd).getChannel();
            if (channel.read(ByteBuffer.allocate(1), start + length - 1) != 1) return cannotJump();
            job.open(afd, channel, start, length);
            taken = true;
            job.warning = look(fd, start, length);
            return null;
        } catch (ErrnoException e) {
            return cannotJump();
        } catch (IOException | RuntimeException e) {
            return cannotOpen();
        } finally {
            if (!taken && afd != null) {
                try { afd.close(); } catch (IOException ignored) { /* closed */ }
            }
        }
    }

    private static String[] words(String title, String help) { return new String[] {title, help}; }

    private static String[] cannotOpen() { return words("CANNOT OPEN THE VIDEO", "SAVE IT TO THE PHONE FIRST, THEN SHARE IT AGAIN."); }

    private static String[] cannotJump() {
        return words("THIS APP ONLY STREAMS IT", "A PLAYER HAS TO JUMP AROUND IN THE FILE. SAVE THE VIDEO TO THE PHONE, THEN SHARE IT AGAIN.");
    }

    /** One line about the picture when the TV box may fail with it. "" also when the phone cannot read it. */
    private static String look(FileDescriptor fd, long start, long length) {
        int width = 0, height = 0, profile = -1, transfer = -1;
        String codec = "";
        MediaExtractor x = new MediaExtractor();
        try {
            x.setDataSource(fd, start, length);
            for (int i = 0; i < x.getTrackCount(); i++) {
                MediaFormat f = x.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("video/")) continue;
                codec = mime;
                width = number(f, MediaFormat.KEY_WIDTH, 0);
                height = number(f, MediaFormat.KEY_HEIGHT, 0);
                profile = number(f, MediaFormat.KEY_PROFILE, -1);
                transfer = number(f, MediaFormat.KEY_COLOR_TRANSFER, -1);
                break;
            }
        } catch (IOException | RuntimeException ignored) {
            // some containers the phone cannot read, the TV's player may
        } finally {
            x.release();
        }
        if (width <= 0 || height <= 0) {
            MediaMetadataRetriever m = new MediaMetadataRetriever();
            try {
                m.setDataSource(fd, start, length);
                width = Integer.parseInt(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                height = Integer.parseInt(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            } catch (RuntimeException ignored) {
                width = height = 0;
            } finally {
                try { m.release(); } catch (IOException | RuntimeException ignored) { /* gone */ }
            }
        }
        return PlayFile.warning(width, height, codec, profile, transfer);
    }

    private static int number(MediaFormat f, String key, int otherwise) {
        try {
            return f.containsKey(key) ? f.getInteger(key) : otherwise;
        } catch (RuntimeException e) {
            return otherwise;
        }
    }

    /** A shared text. subject is the title some apps give with a link. */
    static String[] link(PlayJob job, String text, String subject) {
        String url = PlayLink.first(text);
        if (url == null) return words("NO LINK IN IT", "SHARE A LINK THAT STARTS WITH HTTP, OR A VIDEO FILE.");
        job.url = url;
        String given = PlayFile.plain(subject);
        switch (PlayLink.kind(url)) {
            case PlayLink.SITE:
                job.site = true;
                job.title = given.isEmpty() ? PlayLink.host(url) : given;
                return null;
            case PlayLink.PROTECTED:
                return words("THIS SITE IS COPY PROTECTED", "ITS VIDEOS PLAY ONLY IN ITS OWN APP. OPEN THAT APP ON THE TV.");
            case PlayLink.DIRECT:
                job.type = PlayLink.pathType(url);
                break;
            default: {
                String said = ask(url);
                job.browsable = true;
                if (said == null) return words("CANNOT REACH THE LINK", "CHECK THAT IT OPENS ON THE PHONE, THEN SHARE IT AGAIN.");
                String type = PlayLink.served(said, url);
                if (type == null) return words("NO VIDEO IN THAT LINK", "IT IS A PAGE. OPEN IT IN THE BROWSER, START THE VIDEO, THEN PRESS PLAY ON TV.");
                job.browsable = false;
                job.type = type;
            }
        }
        String name = PlayLink.nameOf(url);
        job.title = !given.isEmpty() ? given : name.isEmpty() ? "Video" : name;
        return null;
    }

    /** What the server says the address is: HEAD, or the first byte where HEAD is refused. "" for no type, null for no answer. */
    private static String ask(String url) {
        String t = ask(url, "HEAD");
        return t == null ? ask(url, "GET") : t;
    }

    private static String ask(String url, String method) {
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) java.net.URI.create(url).toURL().openConnection();
            c.setConnectTimeout(PROBE_MS);
            c.setReadTimeout(PROBE_MS);
            c.setRequestMethod(method);
            if ("GET".equals(method)) c.setRequestProperty("Range", "bytes=0-0");
            int code = c.getResponseCode();
            if (code >= 400) return null;
            String type = c.getContentType();
            return type == null ? "" : type;
        } catch (IOException | RuntimeException e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
