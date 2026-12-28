package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.43.2: the ON PHONE or ON TV tug of rope. Nothing here ran on a TV. */
final class Tests2432 {
    private Tests2432() {}

    static void run() {
        section("2.43.2 the tug of rope");
        TugChoice t = new TugChoice();
        check(!t.active() && t.step(-1) == TugChoice.PENDING && t.position() == 0, "no choice, no step");
        t.start("a");
        check(t.active() && t.isFor("a") && !t.isFor("b") && t.position() == 0, "starts in the middle");
        check(t.step(-1) == TugChoice.PENDING && t.step(-1) == TugChoice.PHONE && !t.active() && t.position() == -2, "two lefts open the phone");
        t.start("a");
        check(t.step(1) == TugChoice.PENDING && t.step(1) == TugChoice.TV && t.position() == 2, "two rights open the TV");
        t.start("a");
        check(t.step(-1) == TugChoice.PENDING && t.step(1) == TugChoice.PENDING && t.position() == 0, "one right takes a left back");
        check(t.step(1) == TugChoice.PENDING && t.step(1) == TugChoice.TV, "after one left it takes three rights");
        t.start("a");
        t.step(-1);
        check(t.step(0) == TugChoice.PENDING && t.position() == -1, "no direction, no step");
        t.cancel();
        check(!t.active() && !t.isFor("a") && t.position() == 0, "cancel clears it");

        section("2.43.2 when the card asks");
        check(OpenPlan.ask(true, true) && !OpenPlan.ask(true, false) && !OpenPlan.ask(false, true) && !OpenPlan.ask(false, false), "only with both sides");
        OpenPlan.Seen seen = new OpenPlan.Seen();
        seen.put("com.a", "d", "k1");
        seen.put("com.a", "d", "k2");
        check(seen.get("com.a")[1].equals("k2") && seen.get("com.b") == null, "the latest note of an app");
        seen.put("com.c", "d", "");
        check(seen.get("com.c") == null, "a note with no id is not kept");
        for (int i = 0; i < OpenPlan.Seen.MAX; i++) seen.put("p" + i, "d", "k");
        check(seen.get("com.a") == null && seen.get("p0") != null, "the oldest goes past the cap");

        section("2.43.2 the flyout comes back");
        NoteFlyout f = new NoteFlyout();
        f.begin(100);
        f.press(NoteFlyout.UP, 110);
        f.press(NoteFlyout.UP, 120);
        f.resume(130);
        check(f.active && f.armed == NoteFlyout.NONE && f.openedAt == 100 && !f.closing(131), "open again without a new slide in");
    }
}
