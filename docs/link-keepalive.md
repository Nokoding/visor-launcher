# Link keep alive and the link log
A TV box that sits idle for hours can suspend, block an app's network or stop its background work. Then notes from the phone arrive late or not at all. Visor holds the phone link open to counter that. The logic has automatic tests. Whether it is enough depends on the box, and the LINK LOG (Setup → SYSTEM → PHONE LINK → ADVANCED → LINK LOG) is there to show what happened.

## What changed

### A. Keep the link alive

LINK KEEP ALIVE in Setup, SYSTEM, PHONE LINK. ON by default. OFF is for the lowest power use. It only matters while PHONE LINK is on.

- **LinkKeep** owns the receiver now, not the notification listener. It starts, restarts and stops it to match PHONE LINK, LINK PORT and the INTERNET permission. A start that fails (port busy) is tried again after 2, 5, 15, 30, then 60 seconds.
- **A partial wake lock** (`deck:link`) while the receiver runs. It has a timeout of 10 minutes and the watchdog renews it, so a dead watchdog cannot hold the CPU awake for ever.
- **A Wi-Fi lock** (`deck:link`). Android 10 and newer get the low latency mode, Android 9 gets high performance. Android 14 turned the old high performance mode into low latency anyway. Android says low latency is active only while the screen is on and the app is in front, so in standby it is a hint at best. The wake lock and the service do the standby work.
- **A quiet foreground service** (LinkKeepService, type specialUse, notification channel `deck_link` at the lowest importance, no sound, no icon in a status bar). It keeps Visor's process at a higher priority. If Android refuses to start it, the log says so and the receiver runs without it.
- **A watchdog every minute.** Renews the wake lock, checks the receiver is alive, and every 3 minutes connects to itself from 127.0.0.1 to prove it answers. If not, it restarts the receiver. It also writes a line when it ran late, with how long the CPU was in deep sleep in that time.
- **Restart paths.** A boot and update receiver (BOOT_COMPLETED and MY_PACKAGE_REPLACED), opening Visor, the keep alive service, and the listener. When the system drops the notification listener, Visor asks Android to bind it again.
- **Network.** A callback on the default network. A new address announces the service again (a fresh NSD registration) and writes a line. If the address of the box changed, the line says the phone may have the old one.
- Everything is full build only. A `VISOR_NET=0` build (`VISOR_NET=0`) has none of it in its manifest, no INTERNET permission, and no receiver, and it builds and passes the same tests.

### B. A wake that checks itself

After a note wakes the TV, Visor checks 1.5 seconds later: is the box interactive and the display not off. If not, it tries once more with the stronger path: a fresh FULL wake lock that causes a wake up, and the note overlay window carries FLAG_TURN_SCREEN_ON for 2.5 seconds. Then it writes the result.

- The first try is exactly what worked before (SCREEN_BRIGHT with ACQUIRE_CAUSES_WAKEUP, tag `deck:note`, same time). Sleep (the lock screen action) is untouched.
- A partial wake lock is held during the wait, so the CPU cannot sleep before the check.
- Not tried: `PowerManager.wakeUp`. It needs the DEVICE_POWER signature permission, which an app cannot be given.
- The log line for a failed wake names the TURN_SCREEN_ON appop mode and, if the appop is fine, says to look at Low Power Standby. Setup, LINK LOG, LAST WAKE shows the last outcome.

### C. Latency, TV side

- The card is drawn first. The sound and the rumble run in their own message after the frame.
- The sounds are built and played on their own thread, and built ahead of the first note when the receiver comes up. They stay loaded for 3 minutes of quiet, not 1.
- Four handler threads that start at once and leave when idle, so two stalled sockets cannot hold a note back.
- The wire protocol is not changed. Visor Link 1.1 works as before. See [packs-protocol.md](packs-protocol.md) and [notifications.md](notifications.md).

### D. The link log

Setup, SYSTEM, PHONE LINK, ADVANCED, LINK LOG. A small ring of 400 lines, saved to `Android/data/com.nokoding.deck/files/linklog.txt` (or Visor's private folder if that is not there), so it survives a restart. Nothing is sent anywhere and no token or note text is ever written. Since 2.48 it leaves out the phone's good `GET /replies` polls, which pushed other lines out. A poll that fails is still listed. It shows on screen and sits in that file. You can pull it with adb yourself: `adb pull /sdcard/Android/data/com.nokoding.deck/files/linklog.txt`.

One line per event. Each has the date and time, a kind and the facts:

| Kind | What it records |
|---|---|
| START, STOP | The receiver started or stopped, and why (setting, port, watchdog, network). A failed start says why. |
| REQ | Every request: method, path, sender address, status, how long it took, time since the request before, and a mark when it was the first after 10 quiet minutes. Flood lines are counted, not listed. The self check from 127.0.0.1 is not listed. |
| NOTE | A phone note: its package, what Visor decided (shows, wakes, list only and why), the screen state. A line when the card was drawn, with the steps of the latency. No note text. |
| WAKE | A wake request with the screen before and the appop, the check after each try, the outcome, and advice when it failed. |
| LOCK | The wake lock, the Wi-Fi lock and the service: taken, lost, renewed after a loss, refused. |
| POWER | Doze, light Doze, battery saver, Low Power Standby and whether Visor is exempt, battery optimization, the standby bucket, the screen, and the CPU deep sleep time since the last line. Written when the receiver comes up, before and after a wake, after a late watchdog, and every 15 minutes. |
| NET | The network came or went, which kind, the address, a changed address, the announcement. |
| WATCH | The watchdog ran late, found the receiver down, or is still alive (every 15 minutes). |
| PROC | Why the process started (the first part to run), and what the last process died of (Android 11 and newer keeps that record: low memory, frozen and killed, crash, and so on). |

The same screen has a LATENCY line for the last 20 phone notes (last, median, best, worst) and the steps of the last 5: PARSE (connection arrived to note read), QUEUE (waiting for the main thread), DRAW (to the card being drawn). It is the TV side only: there is no clock sync with the phone, so the phone and the Wi-Fi are not in it.

## Which fix needs which

| Fix | Needs | Needs adb |
|---|---|---|
| Receiver starts after boot and update | PHONE LINK on, full build | No |
| Receiver stays up when the listener drops | Nothing | No |
| Wake lock, Wi-Fi lock | LINK KEEP ALIVE on, WAKE_LOCK (in the full build) | No |
| Keep alive service | LINK KEEP ALIVE on, FOREGROUND_SERVICE_SPECIAL_USE (in the full build) | No |
| Wake check and retry | The TURN_SCREEN_ON appop allowed and the overlay service on | Appop: `appops set com.nokoding.deck TURN_SCREEN_ON allow` |
| Link log, latency line | Full build | No |
| Doze allowlist, background run, standby bucket | Nothing in Visor | Yes, the block below |
| Low Power Standby off | Only if the log shows it on and the rest did not help | Yes, an optional line below |
| Fast notes (card first, sound thread) | Nothing | No |

## The adb block

Run from Termux, after `adb connect`. These change how Android treats Visor's power use. Do them one at a time, and read the checks after.

```
adb shell dumpsys deviceidle whitelist +com.nokoding.deck
adb shell cmd appops set com.nokoding.deck RUN_ANY_IN_BACKGROUND allow
adb shell am set-standby-bucket com.nokoding.deck active
```

What each one does:

- The first puts Visor on the Doze and battery optimization allowlist. Allowlisted apps keep network access and partial wake locks in Doze and App Standby. It also lets the keep alive service start from the background. It lasts across reboots.
- The second turns off the background restriction for Visor.
- The third puts Visor in the active standby bucket. Android may move it again after a while, so it is a nudge.

Read only checks (they change nothing):

```
adb shell dumpsys deviceidle whitelist | grep com.nokoding.deck
adb shell appops get com.nokoding.deck RUN_ANY_IN_BACKGROUND
adb shell am get-standby-bucket com.nokoding.deck
adb shell dumpsys power | grep -i "low power standby"
adb shell settings get global low_power_standby_enabled
adb shell dumpsys deviceidle | grep -i "mState\|mLightState"
adb shell cmd appops get com.nokoding.deck TURN_SCREEN_ON
```

Undo:

```
adb shell dumpsys deviceidle whitelist -com.nokoding.deck
adb shell cmd appops set com.nokoding.deck RUN_ANY_IN_BACKGROUND default
adb shell am set-standby-bucket com.nokoding.deck working_set
```

The bucket has no reset command, so the last line only moves it somewhere ordinary.

By script: `bash deck/tools/setup-all.sh TVIP:PORT run --only power` asks before each of the three. `bash deck/tools/install-all.sh` has an optional step 4B that does the same. `setup-all.sh TVIP:PORT status` shows the read only checks.

Optional, only if the log says LOW POWER STANDBY ON and the notes still fail with LINK KEEP ALIVE on and the three lines above done: turn the feature off for the whole box with `adb shell settings put global low_power_standby_enabled 0`. This is a setting for the whole TV, not for Visor, and Android may put it back. To undo it, put 1 back. I have not run this on the onn box. Visor does not do it for you and no script does.

## How to read the log after the next failure

Open Setup, SYSTEM, PHONE LINK, ADVANCED, LINK LOG right after a note fails to wake the TV. Find the lines near the time of the test. The newest are first.

- **No REQ line at that time at all.** The request never reached Visor. Look at what is just before it. A WATCH line saying the watchdog ran late, with a CPU DEEP SLEEP time, means the box was suspended. If LINK KEEP ALIVE was on, a POWER line with LOW POWER STANDBY ON shows that Android took the wake lock away. A NET line that says the address changed means the phone has the old address: give the box a fixed address in the router. A PROC line that says the process started, with PREVIOUS PROCESS ENDED, says what killed it (LOW MEMORY, FROZEN AND KILLED).
- **A REQ line marked THE FIRST AFTER A QUIET TIME, and a NOTE line.** The request arrived. The NOTE line says what Visor decided. LIST ONLY (OVERLAY SERVICE IS OFF) means the PS overlay service was not running, so no wake.
- **WAKE lines.** REQUEST shows the screen and the appop before. CHECK AFTER TRY 1 shows the screen 1.5 seconds later. If the outcome is WOKE ONLY ON THE SECOND TRY, the stronger path matters. If it is DID NOT WAKE, the line after it says which of the appop or Low Power Standby to look at first.
- **A long TOOK or a big PARSE number.** The sockets were slow. QUEUE is the main thread being busy. DRAW is the time to draw the card.

## Tested and not tested

Unit tested on the JVM (`bash deck/tools/test.sh`): the ring buffer, the line words and the date stamp, the log file (restart, compaction, damaged files, the very big file), the flood gate, the latency tracker and its stats, the wake decision (awake rule, retry, give up, outcome text), the keep alive plan (what to start and stop for every combination of settings), the Wi-Fi mode by API level, the backoff, the late tick and deep sleep arithmetic, and the re announce rule. Source guards check that the new code writes no token and opens no outgoing connection, that the manifest has the new parts only inside the private markers, that every wake lock has a timeout, that the card is drawn before the sound, and that the routes of the protocol are the same. Setup rows have their help sentences. The scripts were run against a fake adb.

Not tested, because nothing runs on a TV here: whether the box suspends, whether Low Power Standby is on, whether the wake lock and the service change what the box does in standby, the stronger wake path and the window flag, the foreground service start from the background on Android 14, the network callback, the NSD announcement again, the exit record at a process start, how long the sound work really took, and how much power the wake lock costs. All of these are written to the log, so the next test shows them.

Power: LINK KEEP ALIVE keeps the CPU awake while PHONE LINK is on. On an always plugged in box that is a small cost, but it is not zero. Turn LINK KEEP ALIVE off in Setup if you want the lowest power. The receiver still runs, and the log still records everything, but the box can sleep again.
