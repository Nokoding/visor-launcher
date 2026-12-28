package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.util.ArrayList;

/** 2.23 notifications: the model, the rules, the store (dedupe, stack, history), the Discord guess and the card key table. */
final class Tests223B {
    private Tests223B() {}

    static NoteModel.Note note(String key, String pkg, boolean dm, boolean mention) {
        NoteModel.Note n = new NoteModel.Note(NoteModel.SRC_TV, key);
        n.pkg = pkg; n.app = pkg; n.sender = "Sender"; n.text = "hello"; n.dm = dm; n.mention = mention;
        return n;
    }

    static void run() {
        model();
        rules();
        store();
        discord();
        gate();
    }

    static void model() {
        section("2.23 NoteModel: classify, persistent, ignore, wake, dnd, times");
        check(NoteModel.classify(false, false) == NoteModel.PLAIN && NoteModel.classify(true, false) == NoteModel.DM
                && NoteModel.classify(false, true) == NoteModel.MENTION && NoteModel.classify(true, true) == NoteModel.MENTION, "classify: plain, DM, mention (mention wins)");
        check(NoteModel.persistent(true, null, false) && NoteModel.persistent(false, "call", false) && NoteModel.persistent(false, "alarm", false)
                && NoteModel.persistent(false, "progress", false) && NoteModel.persistent(false, "transport", false) && NoteModel.persistent(false, "msg", true), "persistent: ongoing, call, alarm, progress, transport, KEEP");
        check(!NoteModel.persistent(false, "msg", false) && !NoteModel.persistent(false, null, false), "a plain message is not persistent");
        check(NoteModel.ignore("com.nokoding.deck", "com.nokoding.deck", "msg", false, false, false, false), "Visor's own notifications are ignored");
        check(NoteModel.ignore("android", "x", "msg", false, false, false, false) && NoteModel.ignore("com.android.systemui", "x", "msg", false, false, false, false), "system packages are ignored");
        check(NoteModel.ignore("com.app", "x", "msg", false, true, false, false) && NoteModel.ignore("com.app", "x", "msg", false, false, true, false), "group summaries and empty notes are ignored");
        check(NoteModel.ignore("com.app", "x", "transport", false, false, false, false) && NoteModel.ignore("com.app", "x", null, true, false, false, false), "media and plain ongoing notes are ignored");
        check(!NoteModel.ignore("com.app", "x", "call", true, false, false, false) && !NoteModel.ignore("com.app", "x", "alarm", true, false, false, false)
                && !NoteModel.ignore("com.app", "x", "progress", true, false, false, true), "a call, an alarm and a KEEP app get through");
        check(!NoteModel.ignore("com.app", "x", "msg", false, false, false, false), "a normal message gets through");
        check(NoteModel.defaultRule("com.discord") == NoteModel.WAKE_DM && NoteModel.defaultRule("com.other") == NoteModel.WAKE_NEVER, "defaults: Discord DM AND MENTION ONLY, every other app NEVER WAKE");
        check(NoteModel.ruleAllows(NoteModel.WAKE_ALWAYS, false, false) && !NoteModel.ruleAllows(NoteModel.WAKE_DM, false, false)
                && NoteModel.ruleAllows(NoteModel.WAKE_DM, true, false) && NoteModel.ruleAllows(NoteModel.WAKE_DM, false, true) && !NoteModel.ruleAllows(NoteModel.WAKE_NEVER, true, true), "the three wake rules");
        check(!NoteModel.mayWake(NoteModel.WAKE_ALWAYS, true, true, true, false) && !NoteModel.mayWake(NoteModel.WAKE_ALWAYS, true, true, false, true)
                && NoteModel.mayWake(NoteModel.WAKE_DM, true, false, false, false), "Do Not Disturb and a mute stop any wake");
        check(!NoteModel.mayPop(false, false, false) && !NoteModel.mayPop(true, true, false) && !NoteModel.mayPop(true, false, true) && NoteModel.mayPop(true, false, false), "pop ups obey the switch, DND and mutes");
        check(!NoteModel.dndActive(0, 100) && NoteModel.dndActive(-1, 100) && NoteModel.dndActive(200, 100) && !NoteModel.dndActive(100, 100), "dnd: off, forever, until a time");
        check(NoteModel.dndUntil(NoteModel.DND_HOUR, 1000) == 1000 + 3600000L && NoteModel.dndUntil(NoteModel.DND_FOREVER, 1000) == -1 && NoteModel.dndUntil(NoteModel.DND_OFF, 1000) == 0, "dnd values");
        check(NoteModel.dndMode(-1, 5) == NoteModel.DND_FOREVER && NoteModel.dndMode(9, 5) == NoteModel.DND_HOUR && NoteModel.dndMode(3, 5) == NoteModel.DND_OFF, "dnd mode reads back");
        check(NoteModel.toastMs(false, false, 6) == 6000 && NoteModel.toastMs(true, false, 6) == 0 && NoteModel.toastMs(false, true, 6) == 0 && NoteModel.toastMs(false, false, 7) == 6000, "toast time: 6 s, never for persistent or calls, a bad setting is 6 s");
        check(NoteModel.clampToast(4) == 4 && NoteModel.clampToast(15) == 15 && NoteModel.clampScene(120) == 120 && NoteModel.clampScene(31) == 30 && NoteModel.clampPort(80) == 8765 && NoteModel.clampPort(9000) == 9000, "setting clamps");
        check(NoteModel.timeText(0, 0, true).isEmpty() && NoteModel.timeText(9 * 3600000L + 41 * 60000L, 0, true).equals("09:41")
                && NoteModel.timeText(21 * 3600000L + 5 * 60000L, 0, false).equals("9:05 PM") && NoteModel.timeText(30 * 60000L, 0, false).equals("12:30 AM"), "time text 24 and 12 hour");
        check(NoteModel.clean("  a\n\tb   c‮d ", 50).equals("a b c d") && NoteModel.clean(null, 5).isEmpty() && NoteModel.clean("abcdefgh", 3).equals("abc"), "clean: control and bidi characters, runs of spaces, the cap");
        String emoji = "ab😀";
        check(NoteModel.clean(emoji, 3).equals("ab"), "clean never cuts an emoji in half");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 5000; i++) big.append('x');
        check(NoteModel.clean(big.toString(), NoteModel.MAX_TEXT).length() == 400, "text is cut to 400");
    }

    static void rules() {
        section("2.23 NoteRules: per app rules, KEEP, mutes, saving");
        NoteRules r = NoteRules.load("", "");
        check(r.rule("com.discord") == NoteModel.WAKE_DM && r.rule("com.x") == NoteModel.WAKE_NEVER && !r.keep("com.x"), "an empty list gives the defaults");
        r.setRule("com.x", NoteModel.WAKE_ALWAYS);
        r.setKeep("com.y", true);
        check(r.rule("com.x") == NoteModel.WAKE_ALWAYS && r.keep("com.y") && r.rule("com.y") == NoteModel.WAKE_NEVER, "set a rule, set KEEP");
        r.setRule("com.x", NoteModel.WAKE_NEVER);
        check(!r.changed("com.x"), "back to the default stores nothing");
        r.setRule("com.discord", NoteModel.WAKE_NEVER);
        check(r.rule("com.discord") == NoteModel.WAKE_NEVER && r.changed("com.discord"), "Discord can be set away from its default");
        r.mute("com.m", 1000);
        check(r.muted("com.m", 1000 + 3599999) && !r.muted("com.m", 1000 + 3600000) && !r.muted("com.zz", 1), "a mute lasts one hour");
        String a = r.saveRules(), b = r.saveMutes(5000);
        NoteRules r2 = NoteRules.load(a, b);
        check(r2.rule("com.discord") == NoteModel.WAKE_NEVER && r2.keep("com.y") && r2.muted("com.m", 6000) && r2.saveRules().equals(a), "round trip");
        check(r.saveMutes(1000 + 3600000).isEmpty(), "ended mutes are not saved");
        NoteRules bad = NoteRules.load("junk com.a=9 com.b=3 com..c=x =2 com.d=1 not/a/pkg=1 com.e=-1", "com.m=zzz com.n=-5 com.o=77");
        check(bad.rule("com.d") == NoteModel.WAKE_DM && !bad.changed("com.a") && !bad.changed("com.b") && !bad.changed("com.e") && bad.muted("com.o", 1) && !bad.muted("com.n", 1), "bad entries are skipped, good ones stay");
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < 3000; i++) huge.append("com.a").append(i).append("=1 ");
        check(NoteRules.load(huge.toString(), "").packages(0).isEmpty(), "a string over the cap reads as empty");
        NoteRules many = NoteRules.load("", "");
        for (int i = 0; i < 400; i++) many.setRule("com.p" + i, NoteModel.WAKE_ALWAYS);
        check(many.packages(0).size() == NoteRules.MAX_ENTRIES, "the list is capped");
        check(NoteRules.plainPkg("com.discord") && !NoteRules.plainPkg("a b") && !NoteRules.plainPkg("") && !NoteRules.plainPkg("a=b") && !NoteRules.plainPkg(null), "plain package names");
    }

    static void store() {
        section("2.23 NoteModel.Store: dedupe within 3 s, stack of 5, history of 50, timers");
        NoteModel.Store s = new NoteModel.Store();
        check(s.post(note("a", "p", false, false), 1000, true, 6000) == NoteModel.ADDED && s.list.size() == 1 && s.toastCount() == 1, "first post adds a card");
        NoteModel.Note upd = note("a", "p", true, false);
        upd.text = "newer";
        check(s.post(upd, 3500, true, 6000) == NoteModel.UPDATED && s.list.size() == 1 && s.list.get(0).text.equals("newer") && s.list.get(0).dm, "the same key within 3 s updates the card");
        check(s.list.get(0).shownUntil == 9500, "an update restarts the timer");
        check(s.post(note("a", "p", false, false), 3500 + 3001, true, 6000) == NoteModel.ADDED && s.list.size() == 2, "the same key after 3 s adds a new card");
        NoteModel.Store t = new NoteModel.Store();
        for (int i = 0; i < 7; i++) t.post(note("k" + i, "p", false, false), 1000 + i * 4000L, true, 0);
        check(t.toastCount() == 5 && t.list.size() == 7, "at most 5 visible, the older ones stay in the list");
        ArrayList<NoteModel.Note> ts = t.toasts();
        check(ts.get(0).id.equals("tv:k6") && ts.get(4).id.equals("tv:k2"), "newest on top");
        NoteModel.Store h = new NoteModel.Store();
        for (int i = 0; i < 80; i++) h.post(note("h" + i, "p", false, false), 1000 + i * 5000L, false, 0);
        check(h.list.size() == 50 && h.list.get(0).id.equals("tv:h79") && h.list.get(49).id.equals("tv:h30"), "history keeps the newest 50");
        NoteModel.Store e = new NoteModel.Store();
        e.post(note("t1", "p", false, false), 0, true, 6000);
        NoteModel.Note per = note("t2", "p", false, false);
        per.persistent = true;
        e.post(per, 0, true, 0);
        check(e.nextExpiry() == 6000 && !e.expire(5999) && e.expire(6000) && e.toastCount() == 1 && e.list.size() == 2, "a timed toast leaves the stack but stays in the list");
        check(e.nextExpiry() == -1 && !e.expire(99999999) && e.toasts().get(0).persistent, "a persistent note never times out");
        e.post(note("t3", "p", false, false), 100000, true, 6000);
        e.leaveSoon(100500);
        check(e.find("tv:t3").shownUntil == 103500 && e.find("tv:t2").shownUntil == 0, "Back: a normal toast leaves after 3 s, a persistent one stays");
        e.freeze(0);
        check(e.find("tv:t3").shownUntil == 0, "an expanded card stops every timer");
        e.rearm(200000, 6000);
        check(e.find("tv:t3").shownUntil == 206000 && e.find("tv:t2").shownUntil == 0, "rearm gives a normal toast a full time again");
        check(e.dismiss("tv:t3") && !e.find("tv:t3").toast && e.find("tv:t3") != null && !e.dismiss("tv:t3"), "dismiss leaves the stack and keeps the note");
        check(e.remove("tv:t3") && e.find("tv:t3") == null && !e.remove("tv:t3"), "delete removes it");
        NoteModel.Store m = new NoteModel.Store();
        m.post(note("m1", "com.a", false, false), 0, true, 0);
        m.post(note("m2", "com.b", false, false), 0, true, 0);
        m.post(note("m3", "com.a", false, false), 0, true, 0);
        check(m.removeToastsOf("com.a") == 2 && m.toastCount() == 1 && m.list.size() == 3, "mute takes that app's pop ups away");
        check(m.indexOfToast("tv:m2") == 0 && m.indexOfToast("tv:m1") == -1, "index inside the stack");
        check(m.unread() == 3, "all unread");
        m.clearToasts();
        check(m.toastCount() == 0 && m.list.size() == 3, "clear pop ups keeps the list");
        m.clear();
        check(m.list.isEmpty(), "clear all empties the list");
        NoteModel.Note p1 = new NoteModel.Note(NoteModel.SRC_PHONE, "k"), p2 = new NoteModel.Note(NoteModel.SRC_TV, "k");
        check(!p1.id.equals(p2.id), "the same key from the phone and from the TV are two notes");
    }

    static void discord() {
        section("2.23 DiscordGuess (unverified heuristic)");
        check(DiscordGuess.dm("msg", "alice", "alice", false) && DiscordGuess.dm(null, "alice", "", false), "a message with no channel marker is a DM");
        check(!DiscordGuess.dm("msg", "alice (#general)", "", false) && !DiscordGuess.dm("msg", "alice", "server > #chat", false), "a # marks a channel");
        check(!DiscordGuess.dm("msg", "alice", "alice", true) && !DiscordGuess.dm("promo", "alice", "alice", false), "a group or another category is not a DM");
        check(DiscordGuess.mention("a", "b", "bob mentioned you in chat") && DiscordGuess.mention("Bob MENTIONED YOU", "", "") && !DiscordGuess.mention("a", "b", "hello"), "mentioned you");
        check(DiscordGuess.isDiscord("com.discord") && !DiscordGuess.isDiscord("com.discordx") && !DiscordGuess.isDiscord(null), "the Discord package");
        check(DiscordGuess.dmGeneric("msg", false) && !DiscordGuess.dmGeneric("msg", true) && !DiscordGuess.dmGeneric("email", false), "other apps: a chat message that is not a group");
    }

    static final int NONE = NoteGate.PASS;

    static int d(int code, boolean pad, boolean showing, boolean expanded, boolean takes) {
        return NoteGate.decide(code, pad, showing, expanded, takes, true, NoteGate.CENTER);
    }

    static void gate() {
        section("2.23 NoteGate: the card key table (remote, gamepad, collapsed, expanded, Back)");
        // nothing showing: nothing taken
        boolean quiet = true;
        for (int c = 1; c < 300; c++) quiet &= d(c, false, false, false, false) == NONE && d(c, true, false, true, true) == NONE;
        check(quiet, "no card on screen: every key passes");
        // 2.40: FLYOUT is the only style. Collapsed, a remote gives up only the expand key, which opens the flyout.
        boolean only = true;
        for (int c = 1; c < 300; c++) {
            int a = d(c, false, true, false, false);
            if (c == NoteGate.CENTER || c == NoteGate.ENTER || c == NoteGate.NUMPAD_ENTER) only &= a == NoteGate.FLY_OPEN; else only &= a == NONE;
        }
        check(only, "remote, collapsed toast: only OK (the expand key) is taken, every other key passes");
        check(NoteGate.decide(NoteGate.BACK, false, true, false, true, true, NoteGate.CENTER) == NONE, "remote, collapsed: Back passes");
        check(NoteGate.decide(82, false, true, false, false, true, 82) == NoteGate.FLY_OPEN && NoteGate.decide(NoteGate.CENTER, false, true, false, false, true, 82) == NONE
                && NoteGate.decide(NoteGate.ENTER, false, true, false, false, true, 82) == NONE, "a learned expand key replaces OK, and OK then passes");
        // the APP MENU card: D-pad, OK, Back only
        boolean exp = true;
        for (int c = 1; c < 300; c++) {
            int a = d(c, false, true, true, false), want;
            switch (c) {
                case NoteGate.CENTER: case NoteGate.ENTER: case NoteGate.NUMPAD_ENTER: want = NoteGate.OPEN; break;
                case NoteGate.UP: want = NoteGate.PREV; break;
                case NoteGate.DOWN: want = NoteGate.NEXT; break;
                case NoteGate.LEFT: case NoteGate.BACK: case NoteGate.ESCAPE: want = NoteGate.COLLAPSE; break;
                case NoteGate.A: want = NoteGate.OPEN; break;
                case NoteGate.B: want = NoteGate.COLLAPSE; break;
                default: want = NONE; break;
            }
            if (a != want) exp = false;
        }
        check(exp, "remote, APP MENU card: OK chooses, Up and Down move, Left and Back close, nothing else is taken");
        check(d(24, false, true, true, false) == NONE && d(25, false, true, true, false) == NONE && d(164, false, true, true, false) == NONE
                && d(3, false, true, true, false) == NONE && d(82, false, true, true, false) == NONE && d(85, false, true, true, false) == NONE, "volume, mute, home, menu and media pass through an expanded card");
        check(NoteGate.decide(82, false, true, true, false, true, 82) == NoteGate.OPEN, "the learned expand key chooses on an expanded card too");
        // gamepad: the flyout, like the remote
        check(NoteGate.decide(NoteGate.MODE, true, true, false, false, true, 23) == NoteGate.FLY_OPEN, "pad, collapsed in a game: PS opens the flyout");
        check(NoteGate.decide(NoteGate.MODE, true, true, false, false, false, 23) == NONE, "PS passes when the app keeps the PS button");
        boolean game = true;
        for (int c = 1; c < 300; c++) if (c != NoteGate.MODE) game &= d(c, true, true, false, false) == NONE;
        check(game, "pad, collapsed, an app in front: nothing but PS is taken (PS5 behaviour)");
        boolean atOnce = true;
        for (int c = 1; c < 300; c++) atOnce &= d(c, true, true, false, true) == (c == NoteGate.A || c == NoteGate.MODE ? NoteGate.FLY_OPEN : NONE);
        check(atOnce, "pad on Visor home, the screensaver or the scene: A or PS opens the flyout, nothing else is taken");
        check(d(NoteGate.A, true, true, true, false) == NoteGate.OPEN && d(NoteGate.B, true, true, true, false) == NoteGate.COLLAPSE
                && d(NoteGate.UP, true, true, true, false) == NoteGate.PREV && d(NoteGate.DOWN, true, true, true, false) == NoteGate.NEXT
                && d(NoteGate.LEFT, true, true, true, false) == NoteGate.COLLAPSE, "pad, APP MENU card: A chooses, B and Left close, Up and Down move");
        check(d(NoteGate.MODE, true, true, true, false) == NONE, "pad, expanded: the second PS press passes on to the control center");
        check(d(106, true, true, true, false) == NoteGate.SWALLOW && d(NoteGate.X, true, true, true, false) == NoteGate.SWALLOW, "pad, expanded: other pad buttons are taken, so the game gets nothing");
        check(d(24, true, true, true, false) == NONE && d(NoteGate.BACK, true, true, true, false) == NoteGate.COLLAPSE, "pad, expanded: volume passes, Back collapses");
        // Back always leaves
        boolean back = true;
        for (int mode = 0; mode < 8; mode++) {
            boolean pad = (mode & 1) != 0, expanded = (mode & 2) != 0, takes = (mode & 4) != 0;
            int a = d(NoteGate.BACK, pad, true, expanded, takes);
            back &= expanded ? a == NoteGate.COLLAPSE : a == NONE;
        }
        check(back, "Back is never swallowed: it collapses an expanded card and passes otherwise");
        // pairs
        NoteGate g = new NoteGate();
        check(g.onKey(NoteGate.CENTER, true, 0, false, true, false, false, true) == NoteGate.FLY_OPEN && g.eaten(NoteGate.CENTER), "down is taken");
        check(g.onKey(NoteGate.CENTER, true, 1, false, true, false, false, true) == NoteGate.SWALLOW, "its repeat is taken");
        check(g.onKey(NoteGate.CENTER, false, 0, false, true, true, false, true) == NoteGate.SWALLOW && !g.eaten(NoteGate.CENTER), "its up is taken, even if the card changed state");
        check(g.onKey(NoteGate.CENTER, false, 0, false, true, true, false, true) == NONE, "an up with no taken down passes");
        check(g.onKey(24, true, 0, false, true, false, false, true) == NONE && g.onKey(24, true, 3, false, true, false, false, true) == NONE, "a passed key passes with its repeats");
        g.expandKey = 82;
        check(g.onKey(82, true, 0, false, true, false, false, true) == NoteGate.FLY_OPEN, "the gate's expand key is changeable");
        g.reset();
        check(!g.eaten(82), "reset forgets half presses");
        check(NoteGate.validExpandKey(82) && NoteGate.validExpandKey(23) && !NoteGate.validExpandKey(4) && !NoteGate.validExpandKey(3) && !NoteGate.validExpandKey(24)
                && !NoteGate.validExpandKey(96) && !NoteGate.validExpandKey(0) && !NoteGate.validExpandKey(26), "the expand key can be almost any remote key, never Back, Home, power, volume or a pad button");
    }
}
