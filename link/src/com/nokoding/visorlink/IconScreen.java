package com.nokoding.visorlink;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 1.12 SETTINGS, APP ICON: five icons, one tap picks one. It takes effect when the app is left. NOT tried on a phone. */
final class IconScreen extends Screen {
    private static final int[] ICONS = {R.mipmap.ic_app, R.mipmap.ic_retro, R.mipmap.ic_visor, R.mipmap.ic_sunset, R.mipmap.ic_tvphone};
    private final TextView[] marks = new TextView[ICONS.length];
    private final CutCard[] cards = new CutCard[ICONS.length];

    IconScreen(MainActivity host) { super(host); }

    @Override
    String title() { return "APP ICON"; }

    @Override
    protected View build() {
        LinearLayout col = newColumn();
        col.addView(Ui.help(host, "THE NEW ICON SHOWS AFTER YOU LEAVE THE APP. SOME PHONES DROP THE OLD SHORTCUT FROM THE HOME SCREEN, THEN ADD IT AGAIN FROM THE APP LIST."));
        for (int i = 0; i < ICONS.length; i++) {
            final int n = i;
            CutCard card = new CutCard(host, Ui.PURPLE);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            ImageView picture = new ImageView(host);
            picture.setImageResource(ICONS[i]);
            card.addView(picture, new LinearLayout.LayoutParams(Ui.dp(host, 56), Ui.dp(host, 56)));
            LinearLayout words = new LinearLayout(host);
            words.setOrientation(LinearLayout.VERTICAL);
            words.setPadding(Ui.dp(host, 14), 0, 0, 0);
            words.addView(Ui.label(host, IconSet.NAMES[i], 15, Ui.TEXT));
            marks[i] = Ui.text(host, "IN USE", 12, Ui.GOOD, true);
            words.addView(marks[i], Ui.matchWrap(host, 4));
            card.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    AppIcons.pick(host, n);
                    mark(true);
                }
            });
            cards[i] = card;
            col.addView(card);
        }
        mark(false);
        return page(col);
    }

    private void mark(boolean animate) {
        int wanted = AppIcons.wanted(host), now = AppIcons.current(host);
        for (int i = 0; i < ICONS.length; i++) {
            String word = i != wanted ? "" : wanted == now ? "IN USE" : "PICKED. SHOWS WHEN YOU LEAVE THE APP";
            if (!word.isEmpty()) marks[i].setText(word);
            if (animate) {
                Anim.visible(marks[i], !word.isEmpty());
                if (i == wanted) Anim.flash(host, cards[i].background());
            } else {
                marks[i].setVisibility(word.isEmpty() ? View.GONE : View.VISIBLE);
            }
            cards[i].background().setColors(Ui.PANEL, i == wanted ? Ui.CYAN : Ui.PURPLE);
            cards[i].setSelected(i == wanted);
        }
    }

    @Override
    void onResume() { mark(false); }
}
