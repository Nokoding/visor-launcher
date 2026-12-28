package com.nokoding.visorlink;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A card with a header that opens and closes its body, so a long screen stays short. */
final class Fold {
    private Fold() {}

    /** A card with a title row. Add the content to body(card). open decides if it starts open. */
    static CutCard make(Context c, String title, int edge, boolean open) {
        final CutCard card = new CutCard(c, edge);
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setMinimumHeight(Ui.dp(c, 40));
        TextView t = Ui.label(c, title, 15, Ui.TEXT);
        head.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        final TextView state = Ui.label(c, open ? "CLOSE" : "OPEN", 11, edge);
        state.setTag("state");
        head.addView(state);
        final LinearLayout body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(open ? View.VISIBLE : View.GONE);
        body.setTag("body");
        head.setClickable(true);
        head.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean show = body.getVisibility() != View.VISIBLE;
                body.setVisibility(show ? View.VISIBLE : View.GONE);
                state.setText(show ? "CLOSE" : "OPEN");
                Anim.flash(v.getContext(), card.background());
            }
        });
        card.addView(head);
        card.addView(body);
        return card;
    }

    /** Opens or folds a card from code. */
    static void set(CutCard card, boolean open) {
        body(card).setVisibility(open ? View.VISIBLE : View.GONE);
        ((TextView) card.findViewWithTag("state")).setText(open ? "CLOSE" : "OPEN");
    }

    static LinearLayout body(CutCard card) {
        return (LinearLayout) card.findViewWithTag("body");
    }

    static boolean isOpen(CutCard card) {
        return body(card).getVisibility() == View.VISIBLE;
    }

    static void setOpen(CutCard card, boolean open) {
        body(card).setVisibility(open ? View.VISIBLE : View.GONE);
    }
}
