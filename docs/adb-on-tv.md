# ADB on the TV itself (2.27, reworked in 2.28, a real client in 2.30, one tap for the phone in 2.53)

Goal: a new TV user should not need a phone to get Visor's extras switched on. This page says what is built in Visor, what is real in which build and what nobody has verified yet. Nothing was run on a real TV, in any version. The pure parts (list merging, dialog parsing, the keypad state machine, argument checks, the log, the client's crypto and protocol against fake TVs on a computer, the setup list run, the shell guard) are unit tested on a computer. The Android parts compile and pass lint but are untested.

The recommended route is still the phone: the phone app pairs, connects and runs the setup commands. The TV side below is for people without it.

## The problem

Wireless debugging pairing needs a pairing port and a six digit code. Both live only while the "Pair device with pairing code" pop up is open on the TV. If you leave that screen, the code dies. A phone solves this by sitting beside the TV. A TV has no split screen and no reliable notification text box, so the tricks that Shizuku and LADB use on phones do not carry over.

## What is built

### 1. GRANT MYSELF (Setup, SYSTEM)

Visor already holds `WRITE_SECURE_SETTINGS` after the one `pm grant` (the VISOR DISPLAY step, see [adb-commands.md](adb-commands.md)). With it, Visor writes two secure settings itself:

- `enabled_notification_listeners` gets `com.nokoding.deck/com.nokoding.deck.DeckNoteService`.
- `enabled_accessibility_services` gets `com.nokoding.deck/com.nokoding.deck.PsService`, and `accessibility_enabled` is set to 1.

Rules, all unit tested (`SelfGrant`, `tests/Tests227A.java`):

- Both are one colon separated list for the whole TV. Other apps' entries are never dropped, reordered or rewritten. Visor is added once, at the end.
- It is idempotent. If Visor is already listed, in the long or the short form, nothing is written.
- After every write the value is read back. The result says "written and read back" only when it really is.
- A written setting is not a running service. The screen looks again 2.5 seconds later and says RUNNING, or LISTED BUT NOT RUNNING with the one adb line that is known to fix a sideloaded app on Android 13 and newer (`appops set com.nokoding.deck ACCESS_RESTRICTED_SETTINGS allow`).
- Without the permission nothing is written and the screen shows the one `pm grant` line.
- TAKE BACK removes only Visor's two entries.

Still needs the adb shell, because an app cannot do it: the grant of `WRITE_SECURE_SETTINGS` itself, usage access, the wake appop, the restricted settings appop, the home role and turning Google TV's launcher off, and installing an APK.

Unverified on a real box: whether Android 14 on the onn box starts the notification listener and the accessibility service after the setting is written, for a sideloaded app. The screen reports what it sees, so the first run answers it.

Since 2.47 the GRANT MYSELF screen is in ADB LAB, ADVANCED, and SETUP MYSELF does its two writes as part of one press.

### 2. ADB LAB (Setup, SYSTEM)

**The short screen.** ADB LAB opens on these rows and nothing else:

| Row | What it does |
|---|---|
| STATUS | One line: connected, or the next step |
| CONNECT | Reconnects if Visor has paired before (or uses a port just read off the screen), else runs START PAIRING. A reconnect that fails goes on to pairing |
| SETUP MYSELF | With ADB connected, runs the eleven setup lines and then switches on Visor's notification access and overlay service. Without ADB it does only that second part, if Visor holds `WRITE_SECURE_SETTINGS` |
| DEFAULT HOME APP | Android's home app page |
| ALLOWED PHONES | 2.53, full build with ADB connected or ready: the phones that may run commands, and forgetting one |
| LAST RESULT | What the last connect, pairing or setup said |
| ADVANCED | Everything else |

ADVANCED is the test bench with the tabs TEST, LOG, GUIDE and SHELL. Its SETUP STEPS row (the screen that used to open from SETUP MYSELF) shows each setup line with its result and has TAKE BACK.

On the test bench the first row of the TEST tab is START PAIRING and a GRANT MYSELF row sits right under its steps, so you do not have to hunt for either.

**START PAIRING.** One button that does the chain in order and says each step in plain words, in four step rows under the button, in the lab log, and in a toast whenever you have to know something (the Visor screen is behind Settings by then). `AdbPairFlow` holds the rules, `AdbPairRunner` wires them to Android.

1. OVERLAY SERVICE. If PsService runs, done. If not and Visor holds `WRITE_SECURE_SETTINGS`, Visor writes its service entry (the GRANT MYSELF write for the service only) and waits up to 6 seconds for the service to come up. If Visor does not hold the permission, the chain stops and shows the one line: `adb shell pm grant com.nokoding.deck android.permission.WRITE_SECURE_SETTINGS`. If the entry is written and Android refuses, or the service never starts, the chain stops and says why. A service that never starts shows the restricted settings line (`adb shell appops set com.nokoding.deck ACCESS_RESTRICTED_SETTINGS allow`).
2. AUTO READ on for 3 minutes, with the keypad ready.
3. OPEN WIRELESS DEBUGGING, the intent chain below. If no intent opens anything, the step says BY HAND and shows the path, and the chain goes on, because you can open it yourself.
4. The one thing nobody else can do: press "Pair device with pairing code". The toast says so. Visor waits for the dialog. When AUTO READ recognises it, the keypad shows by itself with the port and code it read. A reminder toast comes every 20 seconds. After 3 minutes with no dialog the chain says so and points at the Menu key (the keypad by hand) or START PAIRING again.

Pressing START PAIRING again starts over. Nothing is faked: a step is DONE only when Android's answer said so. Unit tested with a fake clock: every step, the grant and the wait, the permission missing, a refused write, a service that never starts, AUTO READ failing, nothing opening, the dialog seen with and without the keypad, the 3 minute limit, the reminders, restart and cancel.

Where GRANT MYSELF lives: Setup, SYSTEM, the row GRANT MYSELF (it shows its own status) with ADB LAB right below it, and also as a row in ADB LAB, TEST, right under START PAIRING. Back from there returns to ADB LAB. It tries three ways of pairing the TV with its own Wireless debugging. Everything runs through the overlay service (PsService), so the service must be on, which GRANT MYSELF can do.

OPEN WIRELESS DEBUGGING tries these intents in order and logs which one started (`AdbIntents`):

1. The phone Settings Wireless debugging fragment (only boxes that use phone Settings).
2. The TV Settings Developer options activity, `com.android.tv.settings/.system.development.DevelopmentActivity`.
3. The Developer options action, `android.settings.APPLICATION_DEVELOPMENT_SETTINGS`.
4. The old Developer options action.
5. Plain Settings.

No public action for the Wireless debugging page itself was found for Google TV, so on the TV the usual result is Developer options, and you move down to Wireless debugging by hand. If Developer options is missing: Settings, System, About, press OK seven times on the build number.

**AUTO READ.** Turn it on, open Wireless debugging, press "Pair device with pairing code". For three minutes the service reads the text nodes of Settings windows only (never another app, never Visor) every 700 ms. `AdbDialogParse` finds the pairing port and the code in several wordings:

- A label such as "pairing code" or "IP address & Port" helps, but is not needed. The fallback is the shape of the data: a text of exactly six digits and a text like `192.168.1.23:41423`. That works in any language.
- Non breaking hyphens and spaces, bidi marks and non ASCII digits (Arabic-Indic) are cleaned first.
- A port outside 1024 to 65535, an address with a number over 255 and two different six digit candidates are refused, not guessed.
- The main page gives the connect port (an address and a port with no code).

The log says exactly what it saw: how many texts, the first twelve of them, what the parser made of them, and what it could not read. AUTO READ STATE sorts the failures apart: no Settings window yet, Android gives no text tree, the tree has no text, text but no dialog, a dialog with a missing port or code, or read. That tells you whether the screen text is blocked.

**OVERLAY KEYPAD.** A small number pad (`AdbKeypadView`) in an accessibility overlay window, not touchable and not focusable, so the dialog stays the focused window. In 2.27 it sat at the right edge and covered the port and the code of the dialog. 2.28 changes that:

- See through. The panel, the fields and the keys are drawn at about 60 percent (`AdbKeypadLook`: 0.60 panel, 0.58 keys, 0.60 fields), the focused key at 0.88, and the text is never faded. Tests keep these inside 55 to 65 percent.
- Smaller. 400 by 590 design pixels, was 520 by 800. The CODE and PORT lines at the top are 46 pixel text, so what AUTO READ read stays big on the pad.
- In a corner. It starts bottom left, away from the right half where TV Settings puts its dialogs. Menu while the pad is up moves it to the next corner (bottom left, bottom right, top right, top left, round again). The channel keys do the same (up is next, down is previous), for a remote with no Menu key.
- Smart placement. AUTO READ records the screen bounds of the texts the parser needs (the six digit code, the address with the port, the labels). The pad picks the corner that covers them least (`AdbKeypadLook.best`, pure and tested) and moves to a better corner when the dialog text shows up after the pad. A corner you chose with a key is never overridden.
- Menu rules (`AdbMenuKey`, tested): pad hidden, Menu shows it as before. Pad shown, a short Menu press moves it, a long Menu press hides it. Back still closes it. The key up of a key the pad took is taken too.

The pad is still not touchable and not focusable. The old behaviour of the rest stays: the D-pad moves, OK presses, number keys type, Home, volume, power and the PS button always pass. The D-pad moves, OK presses, number keys type, Back closes. It has two fields, CODE (6 digits) and PORT (4 or 5 digits, filled in when AUTO READ read it). It shows itself when the pairing dialog is recognised. Menu shows it by hand (and a long press hides it), which is the way in if AUTO READ cannot read the dialog. Home, volume, power and the PS button always pass, so it cannot trap the remote. It closes itself after three idle minutes. OVERLAY OVER SETTINGS says whether Android lists an accessibility overlay window above the Settings window, and the log has the view's own shown state.

**GUIDED TEXT.** The GUIDE tab shows numbered steps and the exact adb lines to run from another device, with the TV's address filled in when Visor knows it.

### 3. AdbBridge, the seam for a client

`AdbBridge` has `pair(host, port, code)`, `connect(host, port)` and `shell(cmd)`. All three block, so they run on a worker thread. `AdbBridges` holds the current one and checks the arguments first (`AdbArgs`), so a client never sees a bad host, a port out of range or a code that is not six digits, and a client that throws becomes a FAILED result.

### 4. The real adb client

Visor now carries its own small adb client, `AdbBridgeReal`, behind the `AdbBridge` seam. It is the phone app's (Visor Link, `com.nokoding.visorlink.adb`) own client, ported into Visor under an `AdbC` prefix because Visor keeps one flat package and the two apps share no code. It is this project's own code: no GPL library, the library libadb-android was only read as a reference. The cryptography is the same code as in the phone app, with the same test vectors.

- `AdbCSpake`: SPAKE2 over edwards25519, written from the BoringSSL algorithm that adbd uses, with BigInteger arithmetic. Not constant time, which is fine for one code typed on a home network. Not audited.
- `AdbCPair`: the pairing exchange after the TLS 1.3 connection to the pairing port: the code plus 64 bytes exported from the TLS session as the SPAKE2 password, HKDF-SHA256, AES-128-GCM, the key sent as a PeerInfo packet.
- `AdbCTls`: TLS 1.3 with Visor's own key and a self signed certificate as the client identity, and no check of the TV's certificate (adbd's is self signed, adb does not check it either, so lint's trust manager warnings are switched off for that one file in `deck/lint.xml`).
- `AdbCConn`: the connection: CNXN, the STLS upgrade that Wireless debugging asks for, then one service at a time (shell). `AdbCShell` wraps a line with a marker that prints the exit code.
- `AdbCKeys`, `AdbCPubkey`, `AdbCMsg`: the key and certificate, adb's own public key format, the packet format.
- `AdbCClient`: pair, connect and shell with plain words for every failure, and the own address rule below. `AdbCKeyStore` keeps the key in private files, `AdbCExport` does the one Android call pairing needs (Android 12 or newer, the onn box has Android 14).

**Which build has what.** The full build (VISOR_NET=1, the default, asks for INTERNET) has the client. `AdbBridgeLoader` plugs it in when the app holds INTERNET and the class is there. A `VISOR_NET=0` build (VISOR_NET=0, no INTERNET) is built by `deck/tools/build.sh` without every `AdbC*.java` file and without `AdbBridgeReal.java`, so it holds no adb client and no code that opens a socket to adbd. It keeps `AdbBridgeStub`, and every pair, connect and shell step there still says NEEDS ADB CLIENT. A guard test checks that no file that stays in a `VISOR_NET=0` build names one of those classes in code.

**ADB LAB with the client.**

- START PAIRING (2.28) now goes on after the dialog is seen. Steps 5 PAIR WITH THE TV and 6 CONNECT TO THE TV appear under the first four, in the same style, when the client is plugged in. Step 5 waits for the port and code (AUTO READ reads them, or the keypad), the client pairs, and step 6 connects to the connect port read off the main Wireless debugging page. Each step says WORKING, DONE, FAILED or BY HAND, and a toast says the same. A wrong code stops the chain at step 5 with its reason. No connect port in 90 seconds ends it BY HAND and points at CONNECT. `AdbPairFlow` is unchanged, `AdbPairTail` holds the two new steps, `AdbPairRunner` drives both.
- PAIR WITH WHAT WAS READ, CONNECT and their results work with the client. CONNECT also tries the port saved from the last connect when none was read.
- SHELL tab: a preset list of read only commands (who am I, the model, the Android version, is Visor installed, the accessibility list, the notification listeners, the usage access appop, the wireless debugging flag, free memory), the exact line shown, RUN SHELL COMMAND, the result, DISCONNECT and FORGET ADB KEY. A remote has no keyboard, so there is no free text box yet. The log tab shows every step.

### 5. SETUP MYSELF (2.30, Setup, SYSTEM, ADB LAB)

After a successful connect it runs the setup list on the TV itself, eleven lines, each shown with its result (the list is in [adb-commands.md](adb-commands.md), SETUP MYSELF, the whole list). For each line the state machine (`AdbSetupRun`) first reads the setting with the matching read command, and says ALREADY SET without sending anything if it is in place. Otherwise it sends the setter, reads again and says SET AND CHECKED, or says the check did not match, or FAILED with the first line the TV printed. One failing line does not stop the others. A connection that breaks stops the run and says NOT RUN for the rest. Run it twice and the second run changes nothing. `AdbSetupList` is the only list a button can run, and the runner refuses any line that is not in it. Nothing in the list is marked dangerous. Three of the eleven lines (battery whitelist, run in the background, standby bucket) are not in setup-all.sh, see the Background section of [adb-commands.md](adb-commands.md).

### 6. Safety rules
- The client only talks to this TV. `AdbSelf` allows a host only when it is one of the addresses Android lists for this device, or loopback. Anything else is refused before a socket is opened, for pairing and connecting. The own LAN address is tried first, then 127.0.0.1 once, and the log says which one worked.
- The key is made on first use and stays in `adbc.pk8` and `adbc.crt` in Visor's private files. Nothing exports it: no screen, log, toast or network call gets the bytes, and a guard test keeps `privateKeyBytes` inside the key class and the key store. The pairing code is never written to the log or to a result text.
- TAKE BACK (ADB LAB, ADVANCED, SETUP STEPS, and FORGET ADB KEY in the lab's SHELL tab) closes the connection and deletes the key, the certificate and the saved connection. The TV probably keeps listing the old key under Wireless debugging (not checked), so remove it there too if you care, and pair again to use the client.
- The shell box refuses `rm`, `rmdir`, `unlink`, `reboot` and the other ways to restart the box, `su`, nested shells and wrappers (`sh`, `eval`, `xargs` and the like), a command inside another command, `pm uninstall` and `pm clear` of any package but Visor (also as `cmd package`), and `settings put` or `delete` in the global table except `window_animation_scale`, `transition_animation_scale` and `animator_duration_scale`. It splits a line at `;`, `&&`, `||`, `|`, `&` and new lines and checks every part. The message is a plain sentence. This guards against slips, it is not a sandbox. The checks are pure and tested (`AdbShellGuard`), and they run in the bridge and again in the client.

## One tap for the phone

Visor Link 1.6 asks Visor to pair it. Nobody types an address, a port or a code.

1. The phone sends its ADB public key and its name over the paired link (`POST /adb/pair`). Visor checks that it has an ADB connection of its own and that Wireless debugging is on, then shows the card. It answers 202 and a request id.
2. The phone asks how it stands (`GET /adb/pair/<id>`): waiting, refused, failed with a reason, or ready.
3. After OK on the TV, Visor's ADB client starts a small helper (`TvAdbHelper`) as the shell user. The helper gets a random password and service name through a socket on the TV, never as a command argument, and opens a wireless debugging pairing with them.
4. Visor answers ready with the pairing port, the connect port, the service name, and the password encrypted to the phone's key (RSA OAEP with SHA-256). The phone pairs, connects and reports back (`POST /adb/pair/<id>/done`). The pairing window closes then, or after 60 seconds.
5. Visor remembers the phone and the fingerprint of its key. Later `GET /adb/port` gives it the current connect port, with no card. `POST /adb/lab` only opens ADB LAB on the TV.

### Safety

- The link token alone is not enough to run a command. A new phone needs OK on the card, and there is no setting to skip it.
- No link route can answer the card. It has nothing to tap. Only a key press from a real device on Bluetooth or USB counts: the down and the up from the same device, at least 1.2 seconds after the card appears. Refused: `adb input`, the virtual remotes the Google TV phone app types through, and keys built into the box such as CEC (the TV's own remote over HDMI). The card says so and stays up.
- The link is plain HTTP. The password is never readable on it. The card and the phone show a check code made from the phone's key, so a key swapped on the way shows as two different codes.
- One request at a time, 60 seconds to answer. After two refusals there is no card for ten minutes. A card that is closed or not answered holds the next one back for 30 seconds.
- ALLOWED PHONES lists them with their codes. OK twice forgets one, and Visor asks Android to unpair it too. When it cannot, it says to remove it under Wireless debugging.
- LINK LOG gets one line a step, with no password, key or token.

### Run against a real adbd (Android 14 emulator image, not the onn box)

Visor's client paired with Android's pairing server, connected over TLS to Wireless debugging and ran shell lines. The whole one tap ran in one go: `service call adb 10` gave the port, the helper (started through Visor's own shell) opened the pairing window, the phone app's client paired, Android listed the key under the fingerprint Visor computes, and UNPAIR removed it. The helper often got no adb service on its first ask and died, so it now waits for it. The image does not check keys on connect, so a refused key was not tried.

### Not verified

None of this has run on a TV or a phone. In particular: the calls to Android's "adb" service (`enablePairingByQrCode`, `getPairedDevices`, `unpairDevice`, read from Android 14's source), finding the pairing port by its name, whether the card comes up over other apps, whether the onn remote reads as a real external device, and the real `adbd` accepting the pairing. The request rules, the key check, the encryption between Visor's code and the phone's code and the HTTP round trip are tested on a computer.

A `VISOR_NET=0` build has none of it: no routes, no card, no helper.

## What is a stub

A `VISOR_NET=0` build has no ADB client. `AdbBridgeStub` answers every call with NOT AVAILABLE, and the LAB shows NEEDS ADB CLIENT for PAIR, CONNECT, SHELL and SETUP MYSELF. Nothing is faked. The full build replaces the stub with `AdbBridgeReal` at start up (see section 4). To plug another client in, implement `AdbBridge` and call `AdbBridges.install(client)` once.

## What is unverified

All of it is unverified on a TV. Nothing was run on a real TV, not the pairing, not the connect, not the setup list. In particular, for the 2.30 client:

- Wireless debugging TLS pairing against the real adbd. The client follows the AOSP pairing notes and the BoringSSL SPAKE2 algorithm, and the SPAKE2 vectors come from an oracle that is known to work with Android 11 on a phone. The tests use fake TVs written from the same notes, so they prove the client is self consistent, not that adbd accepts it.
- Whether Android 14 on the onn box lets an app connect to its own device's adbd at all, over the Wi-Fi address or over loopback, and whether adbd accepts a client that sits on the same device. The client tries the own LAN address first and loopback second and logs which one worked.
- Whether `SSLSockets.exportKeyingMaterial` works on the box's TLS provider, which pairing needs.
- Whether the checks of SETUP MYSELF read what the box prints: the format of `appops get`, `am get-standby-bucket`, `dumpsys deviceidle whitelist` and `dumpsys package` differs between builds. A reading that does not match shows as CHECK DID NOT MATCH with the reading, so the first run answers it.
- Whether the box honours the three Power state lines (docs/adb-commands.md).
- How START PAIRING feels with steps 5 and 6, and whether the connect port is on screen when step 6 needs it.

And from 2.27 and 2.28:

- The wording of the real Google TV pairing dialog. The parser was tested on samples written from the phone dialog and on shape alone.
- Whether Android hands the service the dialog's text. Android 14 lets a view hide its data from services that are not declared accessibility tools (`android:isAccessibilityTool`). Visor's service does not declare it. If AUTO READ STATE says BLOCKED, that attribute in `res/xml/ps_service.xml` is the first thing to try.
- Whether the window list works. The lab widens the service flags while it runs (`FLAG_RETRIEVE_INTERACTIVE_WINDOWS`, `FLAG_INCLUDE_NOT_IMPORTANT_VIEWS`) and puts them back after. Android may refuse a flag change at run time.
- 2.28: how START PAIRING feels on the real box, whether Android starts the service within the 6 seconds after the write, and whether the toasts show over Settings.
- 2.28: where the real dialog puts its texts, so whether bottom left is really the free corner, whether the node bounds of the dialog texts are real screen pixels there, and whether 60 percent is readable over the dialog. The numbers are in `AdbKeypadLook` and are one line each to change.
- 2.28: whether the remote has a Menu key and whether Settings gives the channel keys to the key filter.
- Whether the keypad stays visible over Settings. Some builds have an option "Allow screen overlays on Settings". An accessibility overlay is not the kind that option hides, but nobody has seen it on this box.
- Which address pairing accepts when Visor pairs with its own TV. The lab uses the address in the dialog, then the TV's own Wi-Fi address, then 127.0.0.1.
- That the key filter still gets keys while Settings is in front on this box (the PS button check in Setup, CONTROLS, ADVANCED answers the same question).

## Where the code is

2.30: `AdbCSpake`, `AdbCPubkey`, `AdbCKeys`, `AdbCMsg`, `AdbCTls`, `AdbCPair`, `AdbCConn`, `AdbCShell`, `AdbCClient`, `AdbCKeyStore`, `AdbCExport`, `AdbBridgeReal`, `AdbBridgeLoader`, `AdbSelf`, `AdbShellGuard`, `AdbShellPresets`, `AdbSetupList`, `AdbSetupRun`, `AdbSetupRunner`, `AdbPairTail`. Tests are in `tests/Tests230*.java` (the ported crypto and session tests, the setup run, the guard, the tail and the source guards). `SelfGrant`, `SelfGrantRunner`, `AdbDialogParse`, `AdbKeypad`, `AdbKeypadView`, `AdbKeypadLook` (2.28), `AdbMenuKey` (2.28), `AdbPairFlow` (2.28), `AdbPairRunner` (2.28), `AdbLabRunner`, `AdbLabState`, `AdbLabLog`, `AdbIntents`, `AdbGuide`, `AdbBridge`, `AdbBridgeStub`, `AdbBridges`, `AdbArgs`, `AdbResult`. Tests are in `tests/Tests227*.java` and `tests/Tests228Adb.java`. PsService has two small hooks: the key filter asks `AdbLabRunner.key` (it returns at once when the pad is not up) and shutdown calls `AdbLabRunner.stop`.

## Checks and setup from the phone

Visor Link 1.14 can start a fixed list of jobs Visor runs itself, so the phone needs no adb. A step that runs a command, takes a picture or reads a log needs the phone on
ALLOWED PHONES. The phone sends an id only, never a command. MAKE A TV REPORT takes addresses, device names, tokens, codes,
passwords and note text out of its text files. Nothing of it has run on a TV.
