package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.util.HashMap;
import java.util.List;

/** 2.27 GRANT MYSELF: merging component names into the colon separated settings, and the report. */
final class Tests227A {
    private Tests227A() {}

    /** A fake secure settings table. */
    static final class FakeStore implements SelfGrant.Store {
        final HashMap<String, String> m = new HashMap<>();
        final java.util.ArrayList<String> writes = new java.util.ArrayList<>();
        String refuse;       // key that throws
        boolean revert;      // Android silently changes the value back
        @Override public String get(String key) { return m.get(key); }
        @Override public String put(String key, String value) {
            if (key.equals(refuse)) return "SecurityException";
            writes.add(key + "=" + value);
            if (!revert) m.put(key, value);
            return null;
        }
    }

    static void run() {
        section("2.27 SelfGrant: list merging");
        String L = SelfGrant.LISTENER, S = SelfGrant.SERVICE;
        check(SelfGrant.plan(null, L).value.equals(L) && SelfGrant.plan(null, L).change, "an unset setting gets just Visor");
        check(SelfGrant.plan("null", L).value.equals(L), "the literal null adb prints counts as unset");
        check(SelfGrant.plan("", L).value.equals(L) && SelfGrant.plan("  ", L).value.equals(L), "an empty value counts as unset");
        SelfGrant.Plan p = SelfGrant.plan("com.a/.A:com.b/com.b.B", L);
        check(p.value.equals("com.a/.A:com.b/com.b.B:" + L) && p.change && p.others == 2, "other apps stay in order, Visor goes last: " + p.value);
        p = SelfGrant.plan("com.a/.A:" + L, L);
        check(!p.change && p.value.equals("com.a/.A:" + L) && p.others == 1, "already listed: no change and the list is the same");
        p = SelfGrant.plan("com.nokoding.deck/.DeckNoteService", L);
        check(!p.change, "the short form of Visor's own entry counts as listed");
        p = SelfGrant.plan("com.nokoding.deck/.DeckNoteService:com.x/.X", L);
        check(!p.change && p.value.equals("com.nokoding.deck/.DeckNoteService:com.x/.X"), "a short form entry is not rewritten");
        p = SelfGrant.plan(":com.a/.A::", L);
        check(p.value.equals("com.a/.A:" + L), "blank pieces are dropped");
        p = SelfGrant.plan("com.a/.A:com.a/.A", L);
        check(p.value.equals("com.a/.A:com.a/.A:" + L), "another app's duplicate entry is kept as it was");
        check(SelfGrant.listed("com.x/.X:" + S, S) && !SelfGrant.listed("com.x/.X", S) && !SelfGrant.listed(null, S), "listed() finds the entry and handles null");
        check(!SelfGrant.listed("com.nokoding.deck/.DeckNoteService", S), "the listener is not the service");
        check(SelfGrant.expand("a.b/.C").equals("a.b/a.b.C") && SelfGrant.expand("a.b/a.b.C").equals("a.b/a.b.C") && SelfGrant.expand("a.b/c.D").equals("a.b/c.D"), "expand: short, long and foreign class names");
        check(SelfGrant.expand(null).equals("") && SelfGrant.expand("nothing").equals("nothing") && SelfGrant.expand("a/").equals("a/"), "expand: odd input is returned as it is");
        check(!SelfGrant.same("", "") && SelfGrant.same("a/.B", "a/a.B"), "same(): empty is never the same");
        check(SelfGrant.without("com.a/.A:" + L + ":com.b/.B", L).equals("com.a/.A:com.b/.B"), "without() takes only Visor out");
        check(SelfGrant.without(L, L).equals("") && SelfGrant.without(null, L).equals(""), "without() gives empty when Visor was alone");
        check(SelfGrant.without("com.nokoding.deck/.DeckNoteService:com.b/.B", L).equals("com.b/.B"), "without() also takes the short form");
        // idempotence as a property
        String[] starts = {null, "", "null", "com.a/.A", "com.a/.A:com.b/.B", L, "com.z/.Z:" + L};
        boolean idem = true, keeps = true;
        for (String st : starts) {
            SelfGrant.Plan one = SelfGrant.plan(st, L);
            SelfGrant.Plan two = SelfGrant.plan(one.value, L);
            idem &= !two.change && two.value.equals(one.value);
            for (String e : SelfGrant.entries(st)) keeps &= SelfGrant.listed(one.value, e);
        }
        check(idem, "planning twice never changes anything the second time");
        check(keeps, "no other entry is ever lost");
        check(SelfGrant.safeComponent(L) && SelfGrant.safeComponent(S) && !SelfGrant.safeComponent("nope") && !SelfGrant.safeComponent("a/b c") && !SelfGrant.safeComponent("a/b:c") && !SelfGrant.safeComponent(null), "safeComponent");
        check(L.equals("com.nokoding.deck/com.nokoding.deck.DeckNoteService") && S.equals(PsSetup.SERVICE), "the names match the manifest and PsSetup");

        section("2.27 SelfGrant: grant, report and take back");
        FakeStore f = new FakeStore();
        SelfGrant.Report r = SelfGrant.grant(f, false, true, true, true);
        check(r.needsPermission && f.writes.isEmpty() && r.summary.contains("ADB GRANT") && r.lines.get(1).contains("pm grant com.nokoding.deck android.permission.WRITE_SECURE_SETTINGS"), "without the permission nothing is written and the one adb line is shown");
        f = new FakeStore();
        f.m.put(SelfGrant.A11Y_SETTING, "com.google.android.marvin.talkback/.TalkBackService");
        f.m.put(SelfGrant.LISTENER_SETTING, "com.other/.Listener");
        r = SelfGrant.grant(f, true, true, true, true);
        check(r.wrote && !r.refused && r.listenerListed && r.serviceListed, "a normal grant writes both");
        check(f.m.get(SelfGrant.LISTENER_SETTING).equals("com.other/.Listener:" + L), "the listener list keeps the other app");
        check(f.m.get(SelfGrant.A11Y_SETTING).equals("com.google.android.marvin.talkback/.TalkBackService:" + S), "the service list keeps TalkBack");
        check("1".equals(f.m.get(SelfGrant.A11Y_FLAG)), "accessibility is switched on");
        check(r.lines.get(0).contains("WRITTEN AND READ BACK") && r.lines.get(1).contains("WRITTEN AND READ BACK"), "the lines say written and read back");
        check(r.summary.startsWith("WRITTEN"), "the summary says written, not running: " + r.summary);
        int w = f.writes.size();
        r = SelfGrant.grant(f, true, true, true, true);
        check(f.writes.size() == w && !r.wrote && r.summary.equals("ALREADY LISTED") && r.lines.get(0).contains("ALREADY LISTED"), "the second grant writes nothing");
        f = new FakeStore();
        f.m.put(SelfGrant.A11Y_FLAG, "1");
        r = SelfGrant.grant(f, true, true, false, true);
        check(f.writes.size() == 1 && f.writes.get(0).startsWith(SelfGrant.A11Y_SETTING) && r.serviceListed && !r.listenerListed, "only the service is granted when only it is asked, and a flag that is already 1 is not written again");
        f = new FakeStore();
        r = SelfGrant.grant(f, true, false, true, true);
        check(r.lines.get(0).contains("NOT IN THIS BUILD") && !f.m.containsKey(SelfGrant.LISTENER_SETTING) && f.m.containsKey(SelfGrant.A11Y_SETTING), "the public build has no listener: it is skipped and said");
        check(r.summary.startsWith("WRITTEN"), "the service alone still counts for the public build: " + r.summary);
        f = new FakeStore();
        f.refuse = SelfGrant.LISTENER_SETTING;
        r = SelfGrant.grant(f, true, true, true, true);
        check(r.refused && r.lines.get(0).contains("REFUSED") && !r.listenerListed && r.serviceListed && r.summary.contains("REFUSED"), "a refused write is reported and the other one still runs");
        f = new FakeStore();
        f.revert = true;
        r = SelfGrant.grant(f, true, true, true, false);
        check(r.refused && r.lines.get(0).contains("READ BACK DOES NOT HAVE IT") && !r.listenerListed, "a value Android changed back is not reported as written");
        f = new FakeStore();
        f.m.put(SelfGrant.LISTENER_SETTING, "com.o/.O$Inner:bad value!");
        r = SelfGrant.grant(f, true, true, true, false);
        check(r.refused && f.writes.isEmpty() && r.lines.get(0).contains("ODD CHARACTERS"), "a list with odd characters is left alone");
        f = new FakeStore();
        f.m.put(SelfGrant.A11Y_SETTING, "com.x/.X");
        SelfGrant.grant(f, true, true, true, true);
        r = SelfGrant.revoke(f, true, true);
        check(r.wrote && f.m.get(SelfGrant.A11Y_SETTING).equals("com.x/.X") && f.m.get(SelfGrant.LISTENER_SETTING).equals("") && r.summary.equals("TAKEN BACK"), "take back removes only Visor: " + f.m);
        r = SelfGrant.revoke(f, true, true);
        check(!r.wrote && r.summary.equals("NOTHING TO TAKE BACK"), "taking back twice does nothing the second time");
        r = SelfGrant.revoke(new FakeStore(), false, true);
        check(r.needsPermission && r.lines.get(1).contains("disallow_listener"), "take back without the permission shows the adb line");

        section("2.27 SelfGrant: live check and status");
        check(SelfGrant.live("OVERLAY SERVICE", true, true).equals("OVERLAY SERVICE: RUNNING."), "live: running");
        check(SelfGrant.live("OVERLAY SERVICE", false, false).contains("NOT LISTED"), "live: not listed");
        String blocked = SelfGrant.live("OVERLAY SERVICE", true, false);
        check(blocked.contains("LISTED BUT NOT RUNNING") && blocked.contains("ACCESS_RESTRICTED_SETTINGS allow"), "live: listed but not running points at the restricted settings line");
        check(SelfGrant.status(true, true, true, true, true).equals("BOTH RUNNING"), "status: both running");
        check(SelfGrant.status(false, false, false, false, false).equals("NEEDS ADB GRANT FIRST"), "status: nothing, no permission");
        check(SelfGrant.status(true, false, false, false, false).equals("READY TO GRANT"), "status: permission, nothing granted");
        check(SelfGrant.status(true, true, false, true, false).equals("LISTED, NOT ALL RUNNING"), "status: listed, not running");
        check(SelfGrant.status(false, true, true, true, false).equals("LISTED, NOT ALL RUNNING"), "status: listed without the permission");
        boolean plain = true;
        List<String> all = new java.util.ArrayList<>(r.lines);
        for (String s : SelfGrant.stillNeedsAdb()) all.add(s);
        for (String s : all) plain &= s.indexOf('\u2014') < 0 && s.indexOf('\u2013') < 0 && s.indexOf(';') < 0;
        check(plain && SelfGrant.stillNeedsAdb().length >= 5, "no dashes or semicolons in the texts");
    }
}
