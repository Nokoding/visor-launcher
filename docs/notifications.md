# Notifications

Visor can show the notifications of the apps on the TV box, and notes sent from your phone, as small cards on top of whatever is on screen. It can also wake the TV for a note you care about (a Discord message, for example), show it on a full screen scene with a big clock, and put the TV back to sleep afterwards.

The pure parts (the rules, the key map, pairing, parsing, the QR code, the clock fit) have automatic tests. The parts that touch Android (the listener, the overlay window, waking and locking the screen, the network receiver) have had limited testing on one TV box.

## Builds

The released app has all of this. A build made with `VISOR_NET=0` has no INTERNET, WAKE_LOCK or TURN_SCREEN_ON permission and no listener, so nothing arrives.

## Note style and voice reply
NOTE STYLE picks VISOR (default) or DISCORD, and a flyout on a note that takes a reply can be answered by voice. Both are in [voice-reply.md](voice-reply.md), with the added note fields and the `/replies` calls. Voice reply adds RECORD_AUDIO to the full build.

## OPEN APP and the card timer
OPEN APP starts the app on the TV. If the app is not installed on the box and the note came from a phone running Visor Link 1.4, the TV asks the phone to open it and the card says OPENING ON YOUR PHONE, then what the phone answered. Otherwise the card says APP NOT ON THE TV. The protocol is in [voice-reply.md](voice-reply.md#open-requests-243). The notifications list in the control center does the same.

A card's time shows as a faint fill of the accent color (15 percent) behind its text and pictures, on both note styles. It starts over the whole card and empties toward the left in a straight line. It stands still while the flyout or the APP MENU is open and goes on from the same place. Reduce effects keeps it. A card with no time limit has no fill. The thin bar along the bottom is gone. A card can no longer stay up for good after a message such as APP NOT ON THE TV.

## Turn it on

Four steps, once, from your phone in Termux (or run `bash deck/tools/setup-all.sh TVIP:PORT run --only notify`).

1. Give Visor notification access. Android has no button for a sideloaded TV app, so use adb:

```
adb shell cmd notification allow_listener com.nokoding.deck/com.nokoding.deck.DeckNoteService
```

   Setup, SYSTEM, NOTIFICATIONS, NOTIFICATION ACCESS shows ON or OFF, and OK tries to open the Android page for it.

2. Let Visor wake the screen. Android 14 has an app operation for it, and it can be off by default:

```
adb shell appops set com.nokoding.deck TURN_SCREEN_ON allow
```

3. Switch on the overlay service (see [ps-menu.md](ps-menu.md)). Pop ups over other apps, the wake scene and putting the TV to sleep all need it. Without it, notes only show on Visor's own screens and in the screensaver, and the list in the control center still fills.
4. Setup, SYSTEM, TESTS, TEST NOTE posts a note so you can see a pop up.

Undo: `adb shell cmd notification disallow_listener com.nokoding.deck/com.nokoding.deck.DeckNoteService` and `adb shell appops set com.nokoding.deck TURN_SCREEN_ON default`.

## What shows, and when

Three situations, decided when a note arrives:

- The Visor screensaver is showing. The scene (the filled clock on the left, the cards on the right) comes in over the screensaver with a transition, and the TV is not woken (it is already on). The screensaver's clock fades out while the scene is up and back when it leaves (2.32).
- The screen is off. A note wakes it only if the app's rule allows it (below), and only if the overlay service is on. Then the NOTE SCENE opens: the clock fills the left half, the cards sit on the right. When the scene ends and you pressed nothing, Visor asks Android to lock the screen again. Any key you press cancels that. If the rule does not allow a wake, the note goes to the list and the TV stays dark.
- The screen is on. A pop up stack shows at the top right or the bottom right, up to five cards, newest first. Each leaves after the TOAST TIME. A call, an alarm or an app on KEEP stays until you deal with it.

Do Not Disturb and a muted app keep everything quiet: no pop up, no wake, the note only goes to the list. While the PS menu is open the cards hide, and they come back when it closes. Reduce effects is respected.

### The rules

- Every app starts on NEVER WAKE, except Discord, which starts on DM AND MENTION ONLY. Per app, Setup, NOTIFICATIONS, PER-APP RULES, or the menu on an open card, picks ALWAYS WAKE, DM AND MENTION ONLY, NEVER WAKE, MUTE FOR 1 HOUR and KEEP. NEVER WAKE still shows a pop up when the TV is already on.
- KEEP makes an app's notes stay until you clear them.
- The listener ignores Visor's own notifications, the system's, group summaries, empty ones, and ongoing ones (media players, downloads, timers) unless they are a call, an alarm or from an app on KEEP.
- The same note arriving again within 3 seconds updates the card instead of adding a second one.
- Text is cut to 400 characters. The list keeps the newest 50 notes, in memory only. A Visor restart forgets them.
- Whether a Discord notification is a direct message or a mention is a guess from the notification's own fields (the category, a conversation title, the words "mentioned you"). It is unverified. NOTIFICATION LAB shows the raw fields so the guess can be tuned.

## Keys

The card takes very few remote keys, so the rest of the remote keeps working.

Since 2.40 FLYOUT is the only action style, for the remote and the gamepad. CLASSIC is gone, and a saved CLASSIC setting becomes FLYOUT.

Remote, collapsed toast: only the expand key. By default that is the PS menu key (REMOTE MENU KEY, or a key you gave the REMAP action OPEN VISOR PS MENU). A short press opens the flyout. A hold of 0.7 seconds still opens the control center. EXPAND KEY stays as an override, and OK is a choice there. If the remote has no PS menu key at all, OK opens it, so a toast is never stuck. Everything else goes to the app.

Gamepad, collapsed toast: over an app or game only the PS button, which opens the flyout. On Visor home, the screensaver and the scene, A opens it too.

In the flyout:

| Remote | Gamepad | Does |
|---|---|---|
| Up, Down, Left, Right | D-pad or left stick | Preview an action, the same direction again does it |
| OK | A | Open the app (A first confirms a previewed direction) |
| Back | B | Cancel |
| Hold Up or Down | Hold Up or Down, or L1 and R1 | Another note |

The APP MENU card (reached from the flyout) takes Up and Down to move, OK or A to choose, and Back, B or Left to close.

In the NOTE SCENE, Back leaves the scene (2.23.1). The pop ups go to the list and the scene ends. The TV stays on, because a key was pressed. In 2.23 the toast in the scene let Back pass to the app underneath, and nothing in the scene took it. That was the reason Back did not leave the wake scene in the first TV test. The cause comes from reading the code and the key table. It is not seen on a TV. The KEY list in NOTIFICATION LAB (below) shows who saw each key, so a repeat can be told apart.

### The flyout

The actions are arrows outside the card, see [flyout-arrows.md](flyout-arrows.md). The default directions are Up OPEN APP, Down DISMISS, Left MUTE 1 H and Right APP MENU. After 12 seconds with no key the flyout closes by itself. With several notes stacked it starts on the newest one.

### Fades
The wake scene starts black and fades in over 700 ms once the screen is on (or after 2.5 seconds at most). When the scene ends and Visor puts the TV to sleep, the scene fades to black over 900 ms first. A key or a new note during the fade out cancels the sleep and ends the scene. Reduce effects skips the fades. The window keeps the screen on during the fade, and the wake lock is let go once the scene has no cards.

### Wake panel delay and sleep settle
The wake transition used to start as soon as Android called the screen on. A TV panel switched on over HDMI CEC needs about 1 to 5 seconds to show a picture, so the animation was probably over before the picture came. WAKE PANEL DELAY (0 to 4 seconds, default 2) holds the wake scene black after the screen is on and starts the transition after that. A key after the first 400 ms ends the wait. SLEEP SETTLE (0, 200, 400, 800 or 1500 ms, default 400) is the wait after the sleep transition ended and before the lock. Reduce effects makes both zero. WAKE TEST and SLEEP TEST play the same path, so the delay can be tuned without waiting for a real note. The full trace and the timings are in [transitions.md](transitions.md).

### Transitions
The wake scene can come in, and go out, in five styles. They are drawn by Visor's own overlay window from its own pixels (clip masks on the Canvas). There are no bitmaps and no screenshots, so Visor never captures what is behind it.

| Style | Look |
|---|---|
| FADE | The 2.23.1 fade: black to the scene and back (700 ms in, 900 ms out) |
| CRT | A bright line opens to the full picture. Out: the picture closes to a line, then a dot (700 ms in, 800 ms out) |
| TILES | A grid of tiles (7 rows) lights up in a diagonal wave, and goes out the same way (850 ms) |
| GLITCH | Eight slices step sideways in 14 jumps and settle (650 ms) |
| MATRIX | Columns of falling rain reveal the scene, or wipe it away, with a trail of 9 cells (1200 ms) |
| RANDOM | A new style for every transition, never the same one twice in a row |

Setup, NOTIFICATIONS has three rows. TRANSITION picks the style for the wake in, and for sleep and Back too while TRANSITION OUT says SAME AS WAKE. TRANSITION OUT picks SAME AS WAKE or any style for the sleep out and the Back out. PREVIEW TRANSITION plays WAKE, SLEEP and BACK OUT on a mock scene. The default is FADE, so nothing changes until you pick one.

Where they apply:

- Wake in: after the screen is on, as the fade did.
- Sleep out: before Visor asks for the lock. The window keeps the screen on during the animation. A key or a new note during it cancels the sleep, as before.
- Back out (new): Back in the wake scene used to cut. It now plays the out animation over the app, then the scene ends. The surround is transparent here, so the screen under Visor shows through. A second Back finishes at once. Any other key, or a new note, stops it and keeps the cards.
- Reduce effects makes every transition instant. The preview ignores it on purpose and says so.

FADE for the wake and the sleep is still the 2.23.1 code. The new engine (TransitionRun) handles the four other styles for wake and sleep, and all five for Back. A guard of 3 seconds ends a leave that would hang. TILES and MATRIX clip the scene to a union of rectangles, which is cheap on paper and not measured on the box.

### The clock
The scene clock fills the left half. Each digit is drawn as an outline from the font and fitted to its own cell, so the clock uses the whole height and width and is not a small block in the middle. Digits that are narrow (a 1) get a narrower cell. The digits may stretch a little, up to 2.2 times, to fill the space. The clock is drawn once per minute into a picture and reused. The screensaver scene shares the same drawing.

NOTE CLOCK FONT picks the face and shows a preview. The four fonts are bundled, all under the SIL Open Font License 1.1 (the licences are in `docs/licenses`):

| Font | File | Size | How it was made |
|---|---|---|---|
| BARLOW (default) | Barlow Condensed ExtraBold | 5 KB | Digits and the colon only |
| OSWALD | Oswald Bold | 3 KB | Fixed to weight 700, digits and the colon only |
| BIG SHOULDERS | Big Shoulders Display ExtraBold | 5 KB | Fixed to weight 800, digits and the colon only |
| SAIRA | Saira Extra Condensed ExtraBold | 97 KB | Whole and unchanged, because its licence reserves the name Saira |

### The note sound
NOTE SOUND still turns the tone on or off. It plays the `note` sound of the active sound pack (note.wav, note.ogg or note.mp3, or a rename in pack.json), or the built in tone when the pack has none. NOTE SOUND FILE picks DEFAULT or one file from the sound pack folders (plain file names, wav, ogg or mp3, up to 1 MB, at most 60 listed). Choosing one plays it. A different sound per kind of note (message or call) is not done yet, except what a pack preset brings (2.26).

With packs (2.26) the order is: when a preset is active and it has a NOTE sound, that sound plays and NOTE SOUND FILE is not used. When the active preset has no NOTE sound, or no preset is active, the NOTE SOUND FILE choice plays. When that is DEFAULT, the sound pack's `note` sound or the built in tone plays. A call plays the active preset's CALL sound first when it has one. Changing the preset reloads the sounds.

## A note while the screensaver runs

With Visor's own screensaver running, a note shows on the screensaver as a scene. Visor cannot draw into another app's screensaver. DREAM NOTE TEST tries it, and the LINK LOG says at every screensaver start whether the cards are on.

### The decision, as a pure function
`NoteDecision.decide` replaces the if chain in `accept`. Inputs: notifications on, Do Not Disturb, muted, which screensaver is up (none, real, preview), whether it has a card surface, the screen state, the wake rule, the overlay service, whether the wake scene is up, whether cards already show, what is in front, and Reduce effects. Outputs: whether to show and whether to wake, the surface, the scene source (`SceneSource.OFF_SCREEN` or `DREAM`), the transition, the return path, the words for the LAB and the state in words.

| State | Surface | Transition | When the cards are done |
|---|---|---|---|
| Notifications off, Do Not Disturb, muted app | List only | none | |
| Screensaver running (real or preview) | Scene inside it | screensaver to scene (none if cards already show, or with Reduce effects) | Scene leaves back to the screensaver |
| Screen off, the rule allows, overlay service on | Wake scene | wake in, with the panel delay | Sleep if Visor woke the TV and no key was pressed, else the app under it |
| Screen off, the rule says no, or no overlay service | List only | none | |
| Screen on, no overlay service | List only | none | |
| Screen on, wake scene already up | The scene takes it | none | As the wake scene |
| Screen on (home or another app in front) | Toast | none | |

### The LINK LOG lines
Phone notes and Visor test notes write one NOTE line: `NOTE ARRIVED FROM pkg  STATE ...  DECISION ...  SURFACE ...  TRANSITION ...  THEN ...  FRONT pkg  SCREEN ...`. No note text, no sender, no token. STATE says SCREENSAVER RUNNING, SCREENSAVER PREVIEW RUNNING, SCREEN OFF, or SCREEN ON with VISOR IN FRONT, ANOTHER APP IN FRONT or FRONT APP UNKNOWN. When a transition starts there is a second line, for example `TRANSITION SCREENSAVER TO SCENE FADE 500 MS`. The screensaver itself writes `SCREENSAVER STARTED, CARDS ON` (or CARDS FAILED, CARDS OFF). Read them in Setup, SYSTEM, PHONE LINK, LINK LOG. If a note arrives during a screensaver and the line says STATE SCREEN ON, ANOTHER APP IN FRONT, then Visor's screensaver was not the one running, and FRONT names what was.

### DREAM NOTE TEST

Setup, SYSTEM, TESTS, DREAM NOTE TEST starts the screensaver preview, sends a test note after 3 seconds (the screensaver should switch to the scene) and clears the cards after 6 more seconds (the scene should leave back to the screensaver). Any key during it works like a key in the real screensaver. An app cannot start the real system screensaver (that needs a system permission), so the test uses the preview. The preview and the real screensaver share DreamRoot, the same scene code and the same decision.

## The control center

The control center has a NOTIFICATIONS section (see [control-center.md](control-center.md)). It shows DO NOT DISTURB, CLEAR ALL and the list of notes. OK opens the note's flyout with its four actions and voice reply (2.47, see [flyout-arrows.md](flyout-arrows.md)), Left or Right deletes the note, Square deletes it too, and Options (Start or Menu) clears the whole list after you press it a second time. DO NOT DISTURB here means until you turn it off. The gamepad L2 on a card means 1 hour.

## The home button
Visor home has a NOTIFICATIONS button (a bell) in the top bar, left of the network button. A small badge counts unread notes, up to 9+. OK, A or a pointer click opens the notes list in the control center, the same one holding the expand key opens, and marks the notes read. HOME NOTES BUTTON turns it off. Not tried on a TV.

## iPhone and iPad alerts
A third source of notes, over Bluetooth, in the full build: Setup → SYSTEM → PHONE LINK → IPHONE AND IPAD ALERTS. The alerts follow every rule on this page. See [iphone-alerts.md](iphone-alerts.md).

## Setup

Setup, SYSTEM, NOTIFICATIONS. Every row has a help sentence. Since 2.36 some rows named below live elsewhere: the phone link rows in SYSTEM, PHONE LINK, the tests in SYSTEM, TESTS, note sound and rumble in SYSTEM, SOUND AND FEEL, the transition and animation style rows in SYSTEM, LOOK, and the expand key in CONTROLS, ADVANCED.

| Row | What it does |
|---|---|
| SHOW NOTIFICATIONS | The master switch |
| NOTIFICATION ACCESS | Shows whether Android lets Visor read notifications, and opens the Android page |
| GRANT WITH ADB | The adb line from step 1 |
| OVERLAY SERVICE | Shows whether the overlay service runs |
| PHONE LINK | Turns the phone receiver on or off (off by default) |
| LINK KEEP ALIVE | 2.29. ON by default. Holds a wake lock and a Wi-Fi lock and runs a quiet service while the receiver is on. OFF is the lowest power |
| LINK STATUS | Listening on a port, or why not |
| LINK ADDRESS | The box's address and port |
| LINK PORT | One of 8765, 8766, 8780, 9000, 9100 |
| LINK LOG | 2.29. The saved link log, the latency line, the power state and the last wake (see [link-keepalive.md](link-keepalive.md)) |
| PAIRED DEVICES | The phones that may send notes (below) |
| PER-APP RULES | The wake rules, KEEP and unmute |
| TOAST TIME | 4, 6, 10 or 15 seconds |
| SCENE TIME | 15, 30, 60 or 120 seconds |
| TOAST POSITION | Top or bottom. Right side with VISOR, left side with DISCORD |
| NOTE STYLE | VISOR (default) or DISCORD (2.38) |
| VOICE REPLY | ON (default) or OFF (2.38) |
| REPLY KEY, MUTE GOOGLE BEEP, REPLY LANGUAGE, SEND WITHOUT REVIEW, MICROPHONE ACCESS | Under ADVANCED, see [voice-reply.md](voice-reply.md) (2.38) |
| REPLY TEST NOTE | In SYSTEM, TESTS. A repliable note that sends nothing (2.38) |
| TRANSITION | FADE, CRT, TILES, GLITCH, MATRIX or RANDOM (2.28) |
| TRANSITION OUT | SAME AS WAKE or a style, for sleep and Back (2.28) |
| WAKE PANEL DELAY | 0 to 4 seconds, default 2: black wait after the screen is on, before the wake transition (2.31) |
| SLEEP SETTLE | 0 to 1500 ms, default 400: wait after the sleep transition, before the lock (2.31) |
| PREVIEW TRANSITION | Plays the wake, sleep and Back animations (2.28) |
| EXPAND KEY | PS MENU KEY (the default), OK, or press another remote key to use it |
| DO NOT DISTURB | Off, 1 hour, until you turn it off |
| HOME NOTES BUTTON | ON (default) or OFF: the NOTIFICATIONS button with the unread count on Visor home (2.40) |
| FLYOUT ARROWS | ON (default) draws the flyout as arrows outside the card, OFF keeps the pills inside it (2.34) |
| NOTE CLOCK FONT | The scene clock face, with a preview |
| NOTE SOUND | A short tone for a new note (on by default) |
| NOTE SOUND FILE | DEFAULT or one file from the sound pack folders |
| RUMBLE ON NEW NOTE | A short buzz, only when a gamepad was the last input (off by default) |
| TEST NOTE | Posts a note from Visor |
| DREAM NOTE TEST | 2.32. Starts the screensaver preview, sends a test note after 3 seconds and clears it 6 seconds later, so the screensaver to scene transition and the way back both play |
| WAKE TEST, WAKE RESULT | See below |
| SLEEP TEST, SLEEP RESULT | See below |
| NOTIFICATION LAB | The last 20 raw notifications with what Visor decided, and the last 30 keys with who saw each one and what the card gate did (2.23.1). Memory only |

### WAKE TEST and SLEEP TEST

WAKE TEST gives you 10 seconds to turn the TV off, then wakes it with the same call a note uses and shows a test note. The result row says whether the screen was off and is now on. If it stayed off, the row says so and names the appop from step 2, which is the usual cause. If the screen was already on during the test, it says the test proved nothing.

SLEEP TEST waits 5 seconds, asks Android to lock the screen (the accessibility LOCK SCREEN action), and reads the screen state again 3 seconds later. It needs the overlay service.

The result rows refresh by themselves a few seconds later if you stay on the screen.

## Pairing a phone (Visor Link)

Visor Link is the phone side, a separate app. This is the TV side and the protocol.

Setup, NOTIFICATIONS, PAIRED DEVICES. PAIR NEW DEVICE needs PHONE LINK on and notification access given (since 2.29 the receiver no longer needs the listener service, see [link-keepalive.md](link-keepalive.md)). It opens a 2 minute window and shows a QR code (dark squares on a white tile), the box's address, the port and a 6 digit code, with the time left. NEW CODE starts a new window. The window closes when a phone pairs, when the time is up, or when you leave the screen. The list shows each paired phone with when it paired and when it was last seen, and OK twice removes one. REMOVE ALL forgets every phone.

The QR code holds a link: `visorlink://pair?h=ADDRESS&p=PORT&c=CODE&n=NAME`. Whether your phone's camera app offers to open a link with a custom scheme depends on the phone and was not tested here. The Pixel camera is reported not to offer it, and Samsung's camera is reported to. The fallback always works: in Visor Link tap FIND TV, tap the TV, and type the 6 digit code. Typing the address by hand also works.

### What the phone sends

The receiver is plain HTTP on the home network. It is not encrypted, so pair only at home and do not expose the port to the internet. It answers only senders on private addresses (10.x, 172.16 to 172.31, 192.168.x, link local), allows 10 requests a second per sender, and caps every body at 8 KB. It never logs a token or a code. The TV announces itself as `_visorlink._tcp` on the port (NsdManager), so a phone can list it.

| Request | Needs | Body | Answers |
|---|---|---|---|
| POST /pair | the window open | `{"v":1,"code":"123456","name":"Galaxy A15"}` | 200 `{"token":"64 hex characters","id":"..."}`, 403 wrong or expired code, 429 after more than 5 wrong tries (the window closes), 409 when 12 phones are already paired |
| GET /replies, POST /replies/ack | header `X-Visor-Token` | see [voice-reply.md](voice-reply.md) | 2.38, replies waiting for this phone, and the phone's answer |
| POST /note | header `X-Visor-Token` | below | 200 `{"ok":true}`, 401 unknown token (the phone was removed), 400 bad body, 413 too big |
| GET /ping | header `X-Visor-Token` | none | 200 `{"ok":true,"name":"Visor"}`, 401 |

The token is 32 random bytes made by the TV, one per phone. The TV keeps only its SHA-256 hash with the phone's id, name, paired time and last seen time, so a copy of Visor's settings does not give away a token. Tokens are compared in constant time.

A note:

```
{"v":1,"app":"Discord","pkg":"com.discord","title":"name","text":"message","conv":"name",
 "dm":true,"mention":false,"persistent":false,"when":1732600000000,"id":"abc"}
```

Everything is optional except some title or text. A wrong type counts as missing. Strings are cleaned and cut (app 60, package 200, title 120, conversation 120, id 200, text 400). A `when` more than 2 days from now is ignored. `dm`, `mention` and `persistent` are the phone's own judgement, and Visor marks them as set by the phone in the lab. Without an `id`, the same app, title and text count as the same note.

## The receiver since 2.29

The phone receiver is owned by LinkKeep, not by the listener service. It starts when Visor starts, after a boot or an update (a boot receiver), from the keep alive service, and from the listener. A watchdog restarts it, and a network change announces it again. A wake now checks itself 1.5 seconds later and retries once. The note card is drawn before its sound. The wire protocol is unchanged, so Visor Link 1.1 works as before. All of it is in [link-keepalive.md](link-keepalive.md).

## What could not be checked

Nothing ran on the TV. In order of how likely each is to need a fix:

- Whether the box lets Visor wake the screen at all. The wake uses a screen wake lock with ACQUIRE_CAUSES_WAKEUP, which Android 14 gates behind the TURN_SCREEN_ON appop. How an AOSP Google TV box behaves when the TV is off over HDMI (the box may keep the screen "on" while the TV is off) is unknown. WAKE TEST is the answer.
- Whether the LOCK SCREEN accessibility action puts a Google TV box to sleep. SLEEP TEST is the answer.
- Whether the overlay window can show over every app, and over the lock screen after a wake.
- How a notification from the real Discord app looks, so the DM and mention guess may be wrong. NOTIFICATION LAB shows what arrives.
- Whether the box lets the listener service stay bound after a reboot.
- 2.29: whether the box suspends or enters Low Power Standby while the TV is off, and whether the new locks and service stop a missed wake. The LINK LOG records it. See [link-keepalive.md](link-keepalive.md).
- The receiver, the NSD announcement and the QR scan from a phone camera.
- Whether the remote's keys reach the overlay service. INPUT LAB (Setup, SYSTEM) shows what each key reports, and the KEY list in NOTIFICATION LAB shows what the overlay saw.
- Whether Back now leaves the wake scene on the TV. The fix follows from the code and is tested as a rule only.
- The 2.23.1 input classifier on a real remote. It was tested on key sequences modelled from key layouts, not captured from a real device. INPUT LAB, LOG records the real one.
- The fades on a real HDMI wake and sleep, and whether the window stays up through the fade out.
- 2.31: how long the real panel takes to show a picture after the box wakes (the 2 second default is a guess), whether the first frame of the wake window is drawn before or after the display turns on, and whether the TV turns off only after the lock. WAKE TEST and SLEEP TEST are the way to find out.
- How the flyout looks and feels. Since 2.28 it is drawn inside the card: the veil, the hints sliding from the edges, the tilt (drawn with a matrix), the status line and the stacked note choice were never rendered on a screen here.
- How the five transitions look on the TV, and their cost on a 1.4 GB box. The geometry, the timing, the style choice and RANDOM never repeating are unit tested. The drawing is not. Whether Back out over a live app looks right (a transparent surround) is not seen.
- That a short press of the PS menu key on the real remote expands a toast and a hold opens the control center. The hold rules are unit tested. The key filter of the overlay service may not see a held key on the onn box.
- How the clock fill and the four fonts look from the couch, and the font preview.
- NOTE SOUND FILE playback on the TV.
- How the cards look from the couch.

What was verified on the build machine: the unit tests, the QR codes decode with OpenCV's reader for every version Visor can make, the build compiles with warnings as errors, and the manifest has the permissions listed above.

## Clearing cards
Dismissing cards used to cut them. Now it animates, like a phone notification center. The cards that go swipe up and fade together, and the cards below them move up to close the gap. The text of each leaving card is also typed away, one character at a time from the end (the body first, then the title, with a caret), while the card fades.

It runs for every way of dismissing: the card gate (DISMISS), CLEAR, MUTE and DO NOT DISTURB when they remove cards, the delete and clear tiles in the control center, and the list in the NOTIFICATION LAB.

- Setup, SYSTEM, LOOK, ADVANCED, CLEAR ANIMATION: FULL (slide, fade, typing and closing up), FADE ONLY (fade and closing up, shorter, no typing) or OFF (no animation). Default FULL. Reduce effects shows the final state at once whatever the row says.
- PREVIEW CLEAR posts three test notes and clears them, so you can see it.
- Any key finishes it at once.

Timing, from `NoteClear` (pure, with a fake clock): a card takes 420 ms in FULL and 260 ms in FADE ONLY. The first six cards start 70 ms apart and the rest go with the sixth, so the whole thing is never longer than 900 ms (770 ms at most). The cards below start to close up at 60 ms and take 340 ms in FULL (40 ms and 220 ms in FADE ONLY). A leaving card rises by 0.45 of its height. Typing runs over the first 80 percent of the card time and is limited to 80 characters for the title and for the body, so a long note costs no more than a short one.

The card window stays up until the animation ends, so the window is not hidden early when the last card goes. No new object is made per frame. The ghost copies of the leaving cards are taken once, when the clear begins.

Unit tested: the timeline (stagger, cap, progress, alpha, rise, typing counts, closing up, modes, Reduce effects), and source guards that every dismiss path calls `beginClear` before it changes the list. Not seen on a TV: how it looks, whether 900 ms feels right, how it looks over a game, and the typing on a small card.
