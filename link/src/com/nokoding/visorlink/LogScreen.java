package com.nokoding.visorlink;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** DEVELOPER TOOLS, LINK LOG: the newest first. */
final class LogScreen extends Screen {
    private TextView text;

    LogScreen(MainActivity host) {
        super(host);
    }

    @Override
    String title() {
        return "LINK LOG";
    }

    @Override
    protected View build() {
        LinearLayout col = newColumn();
        LinearLayout r = Ui.row(host);
        r.addView(Ui.cell(host, "REFRESH", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { show(); }
        }));
        r.addView(Ui.cell(host, "CLEAR", GlowButton.DANGER, new View.OnClickListener() {
            @Override public void onClick(View v) {
                LinkLog.clear(host);
                show();
            }
        }));
        col.addView(r);
        text = Ui.text(host, "", 11, Ui.TEXT, false);
        text.setTextIsSelectable(true);
        col.addView(text, Ui.matchWrap(host, 12));
        show();
        return page(col);
    }

    private void show() {
        LinkLog.load(host);
        List<String> lines = LinkLog.RING.newestFirst();
        StringBuilder b = new StringBuilder();
        for (String s : lines) b.append(s).append('\n');
        Anim.swap(text, b.length() == 0 ? "NOTHING LOGGED YET" : b.toString());
    }
}
