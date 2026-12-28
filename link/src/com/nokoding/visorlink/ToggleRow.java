package com.nokoding.visorlink;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A settings row: a condensed caps label, a help line under it, and a CyberSwitch at the right. The whole row toggles. */
final class ToggleRow extends LinearLayout {
    private final CyberSwitch sw;

    ToggleRow(Context c, String label, String help, boolean on, final CyberSwitch.Listener l) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 8));
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(VERTICAL);
        TextView t = Ui.label(c, label, 14, Ui.TEXT);
        texts.addView(t);
        if (help != null && !help.isEmpty()) {
            TextView h = Ui.help(c, help);
            h.setPadding(0, Ui.dp(c, 3), Ui.dp(c, 10), 0);
            h.setTag("state");
            texts.addView(h);
        }
        addView(texts, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        sw = new CyberSwitch(c);
        sw.setOn(on);
        sw.setListener(l);
        addView(sw);
        setClickable(true);
        setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { sw.toggle(); }
        });
    }

    /** 1.15: a menu page row: an icon, the title and its live state under it, which follows the switch. */
    ToggleRow(Context c, int icon, String label, final String whenOn, final String whenOff, boolean on, final CyberSwitch.Listener l) {
        this(c, label, on ? whenOn : whenOff, on, null);
        sw.setListener(new CyberSwitch.Listener() {
            @Override public void onChanged(boolean now) {
                TextView state = (TextView) findViewWithTag("state");
                if (state != null) state.setText(now ? whenOn : whenOff);
                if (l != null) l.onChanged(now);
            }
        });
        StepIcon mark = new StepIcon(c, icon, Ui.CYAN);
        LayoutParams p = new LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24));
        p.rightMargin = Ui.dp(c, 12);
        addView(mark, 0, p);
    }

    CyberSwitch toggle() {
        return sw;
    }
}
