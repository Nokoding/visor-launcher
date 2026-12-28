package com.nokoding.visorlink;

import android.widget.LinearLayout;

/** SETTINGS, DECK SETUP: SET UP EVERYTHING on top, then the single lines, each with a page of its own. */
final class DeckSetupScreen extends PageScreen {
    DeckSetupScreen(MainActivity host) {
        super(host);
    }

    @Override
    String title() {
        return "VISOR SETUP";
    }

    @Override
    boolean asksDeck() {
        return true;
    }

    @Override
    void fill(LinearLayout col) {
        Steps.Board b = StepHub.board;
        col.addView(row(MsIcon.TASK_ALT, "SET UP EVERYTHING", SettingsRows.setup(host), "step:setup.all"));
        if (b == null || !StepHub.problem.isEmpty()) {
            col.addView(Ui.help(host, Prefs.token(Prefs.of(host)) == null ? "PAIR WITH YOUR TV FIRST."
                    : StepHub.problem.isEmpty() ? "ASKING THE TV" : StepHub.problem), Ui.matchWrap(host, 10));
            return;
        }
        heading(col, "ONE LINE AT A TIME");
        for (Steps.Step s : b.group(Steps.SETUP)) {
            if (!"setup.all".equals(s.id)) col.addView(row(MsIcon.CHECK_CIRCLE, s.title, stepState(s.id), "step:" + s.id));
        }
    }
}
