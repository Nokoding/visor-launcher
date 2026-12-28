package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** 2.29 guards on the sources, the manifest, the scripts and the docs. They read the files, so they run with -Ddeck.src (tools/test.sh does). */
final class Tests229A {
    private Tests229A() {}

    private static String rd(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    static void run() {
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        try {
            File deck = new File(dir, "../../../..");
            sources(dir);
            manifest(deck);
            stageB(dir);
            stageC(dir);
            docs(deck);
        } catch (Exception e) {
            check(false, "the 2.29 guards ran: " + e);
        }
    }

    private static void sources(String dir) throws Exception {
        section("2.29 guards: link log and link keep alive sources");
        String[] names = {"LinkLog", "LinkLogRing", "LinkLogFmt", "LinkLogStore", "LinkLogGate", "LinkLatency", "LinkPower", "LinkKeep", "LinkKeepPlan", "LinkKeepService", "LinkBootReceiver", "WakeVerify", "WakeVerifyRun"};
        boolean noToken = true, noDash = true, noPrint = true, noNet = true;
        String dashes = "";
        for (String n : names) {
            File f = new File(dir, n + ".java");
            if (!f.isFile()) continue;
            String s = rd(f);
            noToken &= !s.contains("X-Visor-Token") && !s.contains("header(") && !s.contains("sha256") && !s.contains("PairBook") && !s.contains("P_PAIRS");
            noPrint &= !s.contains("System.out") && !s.contains("printStackTrace") && !s.contains("android.util.Log");
            noNet &= !s.contains("java.net.URL") && !s.contains("HttpURLConnection") && !s.contains("new Socket(\"") && !s.contains("sendBroadcast");
            if (s.indexOf('\u2014') >= 0 || s.indexOf('\u2013') >= 0) { noDash = false; dashes += " " + n; }
        }
        check(noToken, "the link log and keep alive code never touches a token, a header or the pairing book");
        check(noPrint && noNet, "they print nothing to the system log and open no outgoing connection (the log stays on the box)");
        check(noDash, "no long dash in the new sources:" + dashes);
        String srv = rd(new File(dir, "NoteServer.java"));
        check(srv.contains("LinkLogFmt.req(") && srv.contains("StatusOut") && srv.contains("arrival"), "every request is timed and written to the link log with its status and the time since the last one");
        check(!srv.contains("hub.submit(nr.note, labFor(nr.note, device));") && srv.contains("hub.submit(nr.note, labFor(nr.note, device), arrival)"), "a phone note carries its arrival time into the hub");
        check(srv.contains("q.local") && srv.contains("if (!q.local)"), "the receiver's own check from 127.0.0.1 is not listed as a request");
        String svc = rd(new File(dir, "DeckNoteService.java"));
        check(!svc.contains("NoteServer") && svc.contains("requestRebind(") && svc.contains("LinkKeep.get(this).request("), "the listener service no longer owns the receiver, and asks Android to bind it again when it drops");
        String keep = rd(new File(dir, "LinkKeep.java"));
        check(keep.contains("new NoteServer(") && keep.contains("registerDefaultNetworkCallback") && keep.contains("createWifiLock(") && keep.contains("PARTIAL_WAKE_LOCK") && keep.contains("cpu.acquire(LinkKeepPlan.wakeLockMs())"), "LinkKeep owns the receiver, watches the network and holds a Wi-Fi lock and a bounded partial wake lock");
        check(!keep.contains("cpu.acquire()") && keep.contains("cpu.acquire(LinkKeepPlan.wakeLockMs())"), "the wake lock always has a timeout, so a dead watchdog cannot hold the CPU awake for ever");
        String note = rd(new File(dir, "NoteNet.java"));
        check(note.contains("new NsdManager.RegistrationListener()") && note.contains("synchronized void stop()"), "the service announcement makes a fresh listener for every start, so it can be announced again");
        String home = rd(new File(dir, "HomeActivity.java"));
        check(home.contains("new Panel.Row(\"LINK KEEP ALIVE\")") && home.contains("new Panel.Row(\"LINK LOG\")") && home.contains("new Panel(this, \"linklog\"") && home.contains("new Panel.Row(\"LATENCY\")"), "Setup has LINK KEEP ALIVE, LINK LOG and the LATENCY line");
        check(home.contains("NOTHING IS COPIED OR SENT OFF THIS BOX"), "the link log screen says nothing leaves the box");
        check(RowHelp.of("notes", "LINK KEEP ALIVE") != null && RowHelp.of("linklog", "2026-11-26 14:03:22") != null && RowHelp.of("linklog", "NOTE 2") != null, "the new rows and the log lines have a help sentence");
    }

    private static void manifest(File deck) throws Exception {
        section("2.29 guards: manifest");
        String full = rd(new File(deck, "AndroidManifest.xml"));
        String pub = Guards27.publicManifest(full);
        String[] bits = {"FOREGROUND_SERVICE_SPECIAL_USE", "android.permission.FOREGROUND_SERVICE\"", "RECEIVE_BOOT_COMPLETED", ".LinkKeepService", ".LinkBootReceiver", "BOOT_COMPLETED", "foregroundServiceType"};
        boolean inPrivate = true, notPublic = true;
        for (String b : bits) { inPrivate &= full.contains(b); notPublic &= !pub.contains(b); }
        check(inPrivate, "the private manifest has the keep alive service, the boot receiver and their permissions");
        check(notPublic, "the public manifest (VISOR_NET=0) has none of them");
        check(full.split("VISOR_NET:BEGIN", -1).length == 3 && full.split("VISOR_NET:END", -1).length == 3, "still two VISOR_NET blocks");
        int svc = full.indexOf(".LinkKeepService"), end = full.lastIndexOf("VISOR_NET:END");
        check(svc > full.indexOf("DeckNoteService") && svc < end, "the service sits inside the second VISOR_NET block");
        int tag = full.indexOf("<service", svc - 60);
        String tagText = full.substring(tag, full.indexOf(">", tag));
        check(tagText.contains("android:exported=\"false\"") && tagText.contains("specialUse"), "the keep alive service is not exported and has the specialUse type");
        int rec = full.indexOf(".LinkBootReceiver");
        String recText = full.substring(rec, full.indexOf(">", rec));
        check(recText.contains("android:exported=\"false\""), "the boot receiver is not exported");
        check(full.contains("PROPERTY_SPECIAL_USE_FGS_SUBTYPE"), "the special use subtype is declared");
    }

    private static void stageB(String dir) throws Exception {
        section("2.29 guards: wake that checks itself");
        String wr = rd(new File(dir, "WakeVerifyRun.java"));
        String hub = rd(new File(dir, "NoteHub.java"));
        check(wr.contains("PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, \"deck:note\")"), "the first try is the wake lock that worked before 2.29 (same flags, same tag)");
        check(wr.contains("FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP") && wr.contains("WakeVerify.next(attempt, awake)") && wr.contains("WakeVerify.CHECK_MS"), "the retry is a fresh FULL wake lock, decided by WakeVerify.next after CHECK_MS");
        check(wr.contains("host.pokeOverlay(true)") && wr.contains("LinkPower.turnScreenOnAppop(app)") && wr.contains("WakeVerify.advice("), "the stronger try also pokes the overlay window, and a failed wake logs the appop and the advice");
        check(!wr.contains(".acquire()") && wr.contains("cpu.acquire(ms + 12_000)"), "every wake lock has a timeout");
        check(wr.contains("takeCpu(holdMs)"), "the CPU is held awake while the wake is checked");
        check(!wr.contains(".wakeUp(") && !wr.contains("\"wakeUp\""), "no direct PowerManager.wakeUp call, it needs the DEVICE_POWER signature permission");
        check(hub.contains("wakeRun.wake(ms, why)") && !hub.contains("screenLock") && hub.contains("private void releaseScreen() { wakeRun.release(); }"), "NoteHub hands its wake to WakeVerifyRun and keeps no screen lock of its own");
        check(hub.contains("acquireScreen(sceneSeconds() * 1000L + 8000L, \"NOTE\")") && hub.contains("global(GLOBAL_LOCK_SCREEN)"), "a note still wakes for the scene time plus 8 s, and the sleep still uses the lock screen action");
        String ov = rd(new File(dir, "NoteOverlay.java"));
        check(ov.contains("public void wakeFlag(boolean on)") && ov.contains("turnOn = false;"), "the overlay window can carry FLAG_TURN_SCREEN_ON and drops it when it is hidden");
    }

    private static void stageC(String dir) throws Exception {
        section("2.29 guards: latency");
        String hub = rd(new File(dir, "NoteHub.java"));
        int acc = hub.indexOf("private void accept(NoteModel.Note n, String labText)");
        String body = acc < 0 ? "" : hub.substring(acc, hub.indexOf("\n    }\n", acc));
        int ch = body.lastIndexOf("        changed();\n");
        int fb = body.indexOf("h.post(() -> newNoteFeedback(call));");
        check(ch > 0 && fb > ch && !body.contains("        newNoteFeedback(n.call);"), "the card is drawn first: changed() runs before the sound and the rumble, which wait in their own message");
        check(hub.contains("new android.os.HandlerThread(\"deck-note-snd\")") && hub.contains("soundHandler().post(") && hub.contains("private volatile Sounds sounds;"), "the sound is built and played on its own thread, not on the main thread");
        int pl = hub.indexOf("private void playNoteSound()");
        String pb = pl < 0 ? "" : hub.substring(pl, hub.indexOf("\n    }\n", pl));
        check(pb.contains("soundHandler().post(") && !pb.contains("new Sounds("), "playNoteSound only hands the work to the sound thread");
        check(hub.contains("void prewarmSounds()") && rd(new File(dir, "LinkKeep.java")).contains("hub.prewarmSounds()"), "the sounds are built ahead of the first note when the receiver comes up");
        check(hub.contains("SOUND_IDLE_MS = 3 * 60_000"), "the sounds stay loaded for 3 minutes of quiet instead of 1");
        String srv = rd(new File(dir, "NoteServer.java"));
        check(srv.contains("new ThreadPoolExecutor(4, 4,") && srv.contains("allowCoreThreadTimeOut(true)"), "four handler threads start at once and leave when idle, so two stalled sockets cannot hold a note back");
        check(srv.contains("final long arrival = SystemClock.elapsedRealtime();") && hub.contains("lat.begin(n.id, arrivalMs)") && hub.contains("\"PARSE\"") && hub.contains("\"QUEUE\""), "the LATENCY clock starts when the connection is accepted and has PARSE and QUEUE steps");
        String view = rd(new File(dir, "NoteView.java"));
        check(view.contains("hub.drawn(slots[i].id)") && view.indexOf("rebuild(w, h);") < view.indexOf("hub.drawn(slots[i].id)"), "the clock stops when NoteView has built and is drawing the card");
        check(hub.contains("latency.drop(n.id)"), "a note that goes to the list only does not leave a mark behind");
        String proto = rd(new File(dir, "NoteHttp.java"));
        check(proto.contains("R_PAIR = 1, R_NOTE = 2, R_PING = 3, R_REPLIES = 6") && proto.contains("\"/note\".equals(path)") && proto.contains("\"/ping\".equals(path)") && proto.contains("\"/pair\".equals(path)"), "the wire protocol is unchanged: the same routes and the same route numbers");
    }

    private static void docs(File deck) throws Exception {
        section("2.29 guards: docs");
        File root = new File(deck, "..");
        String keep = rd(new File(root, "docs/link-keepalive.md"));
        String adb = rd(new File(root, "docs/adb-commands.md"));
        String readme = rd(new File(root, "README.md"));
        String setup = rd(new File(deck, "tools/setup-all.sh"));
        String inst = rd(new File(deck, "tools/install-all.sh"));
        String[] cmds = {"dumpsys deviceidle whitelist +", "RUN_ANY_IN_BACKGROUND allow", "am set-standby-bucket"};
        boolean all = true;
        for (String c : cmds) all &= keep.contains(c) && adb.contains(c) && readme.contains(c) && setup.contains(c);
        check(all, "the three power commands are in the keep alive doc, the adb doc, the README and setup-all.sh");
        check(adb.contains("## Power state") && adb.contains("| power |") && readme.contains("### Power state") && readme.contains("| power |"), "the power group and the Power state sections are listed");
        check(adb.contains("all eight groups") && !adb.contains("all seven groups"), "the adb doc counts eight groups");
        check(inst.contains("STEP 4B OF 5") && inst.contains("--only power") && inst.contains("--skip power"), "install-all.sh has the optional step 4B and keeps the power group out of step 4");
        check(setup.contains("ALL=\"access overlay display saver home notify update power\""), "setup-all.sh lists the power group last");
        check(keep.contains("Which fix needs which") && keep.contains("How to read the log") && keep.contains("linklog.txt") && keep.contains("Tested and not tested"), "the keep alive doc has the needs table, the log reading guide and the tested list");
        check(readme.contains("docs/link-keepalive.md") && readme.contains("LINK KEEP ALIVE") && readme.contains("LINK LOG"), "the README links the doc and lists the two Setup rows");
        boolean noDash = true;
        String bad = "";
        String dash1 = String.valueOf((char) 0x2014), dash2 = String.valueOf((char) 0x2013);
        String[] texts = {keep, adb, readme, setup, inst, rd(new File(root, "docs/notifications.md"))};
        for (String t : texts) if (t.contains(dash1) || t.contains(dash2)) { noDash = false; }
        check(noDash, "no em or en dashes in the 2.29 docs and scripts" + bad);
    }
}
