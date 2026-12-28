package com.nokoding.deck;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** 2.65: one answer of a /steps route: JSON, or a file when file is not null. Pure Java. */
final class StepAnswer {
    final int status;
    final String json;
    final File file;
    final String type, name;

    private StepAnswer(int status, String json, File file, String type, String name) {
        this.status = status;
        this.json = json;
        this.file = file;
        this.type = type;
        this.name = name;
    }

    static StepAnswer json(int status, String json) { return new StepAnswer(status, json, null, null, null); }

    static StepAnswer file(File f, String type, String name) { return new StepAnswer(200, "", f, type, name); }

    /** Writes an answer as a whole HTTP response. */
    static void write(OutputStream out, StepAnswer a) throws IOException {
        if (a.file == null) {
            out.write(NoteHttp.response(a.status, a.json).getBytes(StandardCharsets.UTF_8));
            out.flush();
            return;
        }
        try (InputStream in = new FileInputStream(a.file)) {
            String head = "HTTP/1.1 200 OK\r\nContent-Type: " + a.type + "\r\nContent-Length: " + a.file.length()
                    + "\r\nContent-Disposition: attachment; filename=\"" + a.name + "\"\r\nConnection: close\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            out.flush();
        }
    }
}
