package com.nokoding.visorlink;

import android.widget.LinearLayout;
import java.util.List;

/** SETTINGS, DIAGNOSTICS: the checks, what can be shared, and what was sent. Each row opens its own page. */
final class DiagnosticsScreen extends PageScreen {
    DiagnosticsScreen(MainActivity host) {
        super(host);
    }

    @Override
    String title() {
        return "DIAGNOSTICS";
    }

    @Override
    boolean asksDeck() {
        return true;
    }

    @Override
    void fill(LinearLayout col) {
        heading(col, "CHECKS");
        col.addView(row(MsIcon.MOUSE, "MOUSE AND KEYBOARD", stepState("test.mouse"), "step:test.mouse"));
        col.addView(row(MsIcon.PLAY_CIRCLE, "PLAY ON TV", stepState("test.play"), "step:test.play"));
        col.addView(row(MsIcon.DEVICES, "IPHONE AND IPAD ALERTS", stepState("test.iphone"), "step:test.iphone"));
        heading(col, "SHARE");
        col.addView(row(MsIcon.PHOTO_CAMERA, "TV PICTURE", stepState("tv.picture"), "step:tv.picture"));
        col.addView(row(MsIcon.SUMMARIZE, "TV REPORT", stepState("tv.report"), "step:tv.report"));
        heading(col, "ACTIVITY");
        LinkLog.load(host);
        List<String> lines = LinkLog.RING.newestFirst();
        col.addView(row(MsIcon.RECEIPT_LONG, "LINK LOG", lines.isEmpty() ? "NOTHING SENT YET" : lines.get(0), "linklog"));
    }
}
