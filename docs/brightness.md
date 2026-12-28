# Brightness, idle dim and night light (2.31, night light rebuilt in 2.59)

Change the screen brightness from the gamepad, with no TV remote. Like the idle dim in SmartTube, but under your control. Hold R1 and spin the right stick, the same way the volume works. R1 and a click of the right stick (R3) turns a night light on and off, and it fades.

The brightness part is a software dim. Visor draws a black layer over the screen. It does not change the TV's own backlight, because a TV box cannot. The picture gets darker, but the panel still lights up the same. The real backlight level of the TV is the one thing this feature cannot reach.

## Gestures

| Gesture | What it does |
|---|---|
| Hold R1, spin the right stick clockwise | Brighter. Counter clockwise is darker. A bar shows the level while you do it |
| R1 and R3 (click the right stick while R1 is held) | Night light on or off. It fades in 2 seconds |
| R1 alone, a short press | What R1 always did. Visor waits for the key to come up before it switches the shoulder, so a hold with the stick never switches anything |
| Any key, stick or touch after an idle dim | Brings the full level back in a quarter of a second |

The stick can also be set to UP AND DOWN (BRIGHTNESS STICK). SPIN is the default. UP AND DOWN steps once per push and repeats while you hold the stick.

The steps are 5 percent from 30 up, 3 percent from 15 to 29 and 2 percent below. Small steps down at the dark end make it easy to stop at the level you want.

R1 is the default hold key. Setup has a BRIGHTNESS KEY row (OFF or HOLD with another key). If it is the same key as STICK VOLUME, the volume keeps the stick and brightness gives it up. The night light click still works then.

The same works over other apps when the PS overlay (the accessibility service) is on. Without the service it works inside Visor only.

## Night light
A layer of amber painted over the picture adds light, so black turned golden, contrast dropped and blue was hardly removed. A real night light multiplies each color: red stays, green drops some, blue drops a lot and black stays black.

The picture is made on a computer from Visor's own numbers. It is not a TV screenshot.

### Read this first

On the test box the plain COLOR MATRIX and NIGHT DISPLAY turned the picture nearly black. The likely cause is the box's display chip applying the change with wrong math. The TV and its color settings are not involved. This is not proven yet.

So since 2.60 the test also tries ways round that chip:

- THROUGH THE GPU: SurfaceFlinger puts the whole picture together on the GPU (call 1008) and colors it there.
- THROUGH THE GPU, WAY 2: the same through a switch of Amlogic's own display software (`debug.hwc.force_gpu`). Some Amlogic boxes have it.
- UP and DOWN: make a matrix 1.5 to 16 times stronger, in case the chip only scales it wrong.

Android 14's source refuses calls 1008 and 1015 to the adb shell, so a stock box may skip those. OVERLAY always works, and it is still a tint over the picture.

The GPU ways cost speed while night light is on, and a protected video (Netflix and others) could show black. If that happens, set NIGHT LIGHT METHOD to OVERLAY.

### The methods

| Method | How | Needs | Real color |
|---|---|---|---|
| COLOR MATRIX | `service call SurfaceFlinger 1015` with a diagonal red, green, blue matrix, through Visor's own adb client | Full build, ADB set up, a box that allows it | yes |
| NIGHT DISPLAY | `night_display_activated` and `night_display_color_temperature` | The secure settings grant, a box that acts on it | yes, 2600 to 4100 K only |
| OVERLAY | One see through layer | Nothing | no |

NIGHT LIGHT METHOD (ADVANCED) has AUTO, COLOR MATRIX, NIGHT DISPLAY and OVERLAY. AUTO uses the method you said yes to in the test, and the overlay until then. Since 2.60 COLOR MATRIX and NIGHT DISPLAY do nothing until the test got a yes for them, so picking a row can no longer turn the picture dark. A yes from before 2.60 does not count. The two real methods never run together with the overlay tint. The brightness dim stays the black layer. If the TV's own night light was already on before Visor, Visor leaves it alone and uses the overlay.

### NIGHT LIGHT TEST

Setup, SYSTEM, LOOK, BRIGHTNESS AND NIGHT LIGHT. It is also offered once, the first time night light goes on while Visor's home is in front. For each method that can be tried it shows black, greys, white, skin tones and color bars with the method on, and asks IS WHITE WARM AND BLACK STILL BLACK? OK is yes and saves it. RIGHT goes to the next. UP and DOWN brighten or darken a matrix that came out wrong. BACK stops. No answer in 15 seconds undoes it and goes on. Leaving the screen any other way undoes it too. The normal picture comes back for a moment between two methods, and the first page says what to do when it is dark. When nothing works it says so and keeps the overlay.

Visor cannot check this itself. A screenshot does not hold the color change.

### The colors

Red is always 1. Green and blue are multipliers on the picture's values, as Android applies them.

- 2600 to 4100 K: Android's published coefficients ([source.android.com, night light](https://source.android.com/docs/core/display/night-light), native set).
- 1900 to 2600 K: a smooth curve on to green 0.55 and blue 0.12.
- 4100 to 6500 K: a smooth curve up to 1, 1, 1.

WARMTH goes from LESS WARM (4300 K) to MORE WARM (1900 K) in 12 steps. The default is 2700 K. Old settings move over: LOW to 3700, MEDIUM to 3300, HIGH to 2900 K. NIGHT DISPLAY is held by Android between about 2596 and 4082 K, and the row says THIS TV STOPS AT 2600K when you ask for more.

### The overlay, before and after

A layer cannot multiply, so Visor looks for the one see through color whose result is nearest to the multiply over 22 greys and colors, with an extra cost for raised black. Color values are 0 to 255.

| Setting | Black before | Black now | White before | White now | A true multiply's white | Score before | Score now |
|---|---|---|---|---|---|---|---|
| 3700 K (was LOW) | 30, 18, 7 | 26, 10, 0 | 250, 238, 227 | 231, 215, 205 | 255, 210, 169 | 0.056 | 0.041 |
| 3300 K (was MEDIUM) | 48, 29, 11 | 31, 12, 0 | 242, 223, 205 | 226, 207, 195 | 255, 202, 151 | 0.094 | 0.059 |
| 2900 K (was HIGH) | 65, 39, 15 | 36, 14, 0 | 232, 206, 182 | 221, 199, 185 | 255, 192, 132 | 0.149 | 0.082 |
| 2700 K (new default) | | 39, 16, 0 | | 218, 194, 179 | 255, 187, 122 | | 0.096 |

Lower score is better. It is less golden, redder, dimmer and black is raised less. It is still not a night light like the Apple one, and whites stay much less warm than a true multiply. At 2900 K most of the better score comes from the darker black: on color alone the old HIGH was about as close (0.057 against 0.059).

### Changes over time

- By hand it fades in 2 seconds.
- By schedule it warms over the 20 minutes before the start and cools over the 20 minutes after the end, one small step every 30 seconds.
- BEDTIME (OFF by default, 20:00 to 03:00) goes on to a warmer value (BEDTIME WARMTH, 1900 K) until the schedule's END time, with the same 20 minute ramp. It works while night light is on, with or without the schedule.
- A switch by hand stays until the next start or end.
- Reduce effects: no fades and no ramps, changes come at the times themselves.

### Safety for the color

- Whoever turned it on turns it off: night light off, a method change, RESET DIM, and NORMAL COLORS in the SAFE MENU.
- A reboot clears the matrix, so removing Visor is covered by restarting the box. NIGHT DISPLAY is a saved setting: run RESET DIM before you remove Visor.
- After a restart of Visor, a wake or a reboot, Visor applies it again. After a reboot that needs ADB to be up. Without ADB it uses the overlay (or NIGHT DISPLAY if that is what you said yes to), says NO ADB in DIM STATUS and tries again every minute.
- A matrix that is on while ADB is gone cannot be taken back until ADB returns or the box restarts. DIM STATUS says so.
- A failed write is tried once more, then Visor falls back.
- Android writes the same matrix when its own color features change (Extra Dim, color correction, inversion). Visor puts its own back after its Extra Dim writes and on wake. Its reset also clears theirs until Android writes again.

## Where else it lives

- Control center: the BRIGHTNESS box in the QUICK section. OK grabs it, the arrows change the level and OK or Back lets go (2.39). See [control-center.md](control-center.md).
- Button remap: three actions, BRIGHTNESS UP, BRIGHTNESS DOWN and NIGHT LIGHT TOGGLE. See [button-remap.md](button-remap.md).
- Setup, SYSTEM, LOOK, BRIGHTNESS AND NIGHT LIGHT and its ADVANCED screen. The brightness key, stick and invert are in Setup, CONTROLS, ADVANCED, and DIM TEST is in Setup, SYSTEM, TESTS.

## The rows

| Row | What it does |
|---|---|
| BRIGHTNESS | The level, from the floor to 100 percent |
| NIGHT LIGHT | On or off |
| WARMTH | LESS WARM to MORE WARM, 4300 to 1900 K in 12 steps. Default 2700. It changes while you turn it |
| NIGHT LIGHT SCHEDULE | OFF by default. ON turns the night light on and off by the clock |
| NIGHT LIGHT START, END | 18:00 to 02:00 and 04:00 to 10:00 in 30 minute steps. Defaults 22:00 and 07:00 |
| BEDTIME | OFF by default, or 20:00 to 03:00 |
| NIGHT LIGHT TEST | Finds which real color method works on your TV |
| BEDTIME WARMTH | ADVANCED. Default 1900 K |
| IDLE DIM TIME | OFF, 30 SECONDS, 1 MINUTE, 2 MINUTES, 5 MINUTES. Default 1 MINUTE |
| IDLE DIM LEVEL | 15, 25, 35, 50 or 65 percent. Default 35 |
| UNDIM ON MOVEMENT | OFF, CASTING ONLY (default) or ALL APPS. Full build only, see [Movement](#movement-brings-the-picture-back-248) |
| DIM FLOOR | 5, 10, 15, 20, 30 or 40 percent. Default 15. The level can never go below it |
| DIM METHOD | OVERLAY, or EXTRA DIM (TRY) |
| NIGHT LIGHT METHOD | AUTO, COLOR MATRIX, NIGHT DISPLAY or OVERLAY |
| BRIGHTNESS KEY, BRIGHTNESS STICK, BRIGHTNESS INVERT | The hold key, SPIN or UP AND DOWN, and the direction |
| DIM TEST | Goes to the floor, shows the night light, then goes back (about 5 seconds), and says what it did |
| DIM STATUS | Which method is in use and what Android answered |
| RESET DIM | Full brightness and night light off. It also hands back Extra Dim and Night Display if Visor had switched them on. The other rows keep their values |

Every row has a one sentence help line in the footer.

## Idle dim

After the idle time with no key, stick or touch, the screen dims to the idle level over 1.5 seconds. Any input brings it back in 250 ms. The clock stays at zero, so the screen is never dimmed, while:

- media is playing (a media session in the playing, buffering or connecting state, or music playing for the audio manager),
- a game is in front (Visor cannot see a stick outside itself, so a game would be dimmed while you play),
- the wake scene or the screensaver is showing,
- a KEEP prompt or the game profile prompt is up,
- the PS menu is open or DIM TEST is running.

Seeing the media sessions needs the notification listener, which exists in the full build only. Without it (a `VISOR_NET=0` build, or the listener switched off) Visor asks the audio manager if music is active. That catches music and most video apps, but not every one. DIM STATUS names the source in use.

A new notification card brings the dim back too, so you can see it.

## Movement brings the picture back
A moving picture resets the idle clock, and undims a screen that already dimmed. A still picture dims after the usual time. The row is Setup, SYSTEM, LOOK, BRIGHTNESS AND NIGHT LIGHT, ADVANCED, UNDIM ON MOVEMENT. Nothing here has run on a TV.

| Choice | What Visor looks at |
|---|---|
| OFF | Nothing |
| CASTING ONLY (default) | The AirPlay or Miracast picture, while it shows |
| ALL APPS | The same, and other apps |

With IDLE DIM TIME set to OFF, Visor does not look at anything.

**Casting.** Every 3 to 15 seconds (2.51.1, it was twice a second and slowed casts down), less often when a look is slow, and only when new frames came in, Visor copies the mirror surface into a 128 by 72 picture, averages it to 32 by 18 brightness values and compares them with the last ones. The dim layer is a separate window, so it is not in that copy. It needs the PS menu service, like the dim layer over the mirror.

**Other apps.** The PS menu service takes a screenshot through Android (Android 11 and newer), shrinks it at once and compares it the same way. It only does this in the last 8 seconds before the dim and while dimmed, about every 2.5 seconds. It waits longer between looks when one takes more than 150 ms or is refused (up to 30 seconds). DIM STATUS shows what the last look took, or why it failed.

**Pictures.** They are never saved, logged or sent. Each one is closed or wiped right after it is shrunk. Visor keeps only the 576 brightness values of the last look in memory, for the next compare.

**Not looked at:** Visor's home, the control center, the PS menu, note cards, the AirPlay code, the KEEP prompt, the ADB keypad and other screensavers. A game in front or playing media already keeps the screen bright, so there is no look then either.

**What counts as movement:**

- At least about 2 percent of the screen has to change. A cursor or a small clock is below that.
- A small spot (under about 6 percent) that changes again and again in one place, like a spinner, counts twice and is then ignored.
- An even change of brightness, like the dim itself or a fade, is cancelled.
- An all black picture, which is how protected video reads, is not movement.

**Things to expect:**

- With ALL APPS, anything that moves by itself brings the screen back, for example a preview that plays on the Google TV home screen or a slideshow.
- While a note card stays on screen, ALL APPS does not look.
- Slow typing on a mirrored iPad may change too little to count.

**After the update.** ALL APPS needs a new ability of the PS menu service (taking screenshots). Android 14's source shows that an update keeps an accessibility service switched on and does not ask again. That is read from the code and has not been seen on the onn box. If the PS button stops working after the update, run the enable command again ([ps-menu.md](ps-menu.md)).

## Safety

- The floor. The level cannot be set below DIM FLOOR (never below 5 percent), and the overlay is never more than 95 percent black. The saved level is also lifted to a safe start after a restart, so a dark save cannot lock you out.
- RESET DIM, the remap actions and the control center tile are other ways back.
- The dim is a window with no focus and no touch, so it never takes a key or a click.
- Reduce effects is honoured. The level and the night light change at once with no fade.
- The level is saved. It survives a restart of Visor, sleep and wake, and a reboot of the box.

## How it is drawn

A full screen window of type accessibility overlay (the same as the PS menu and the note cards) holds one ARGB color: the black dim, with the night light layer under it when the method is OVERLAY. Fades are a smoothstep over 250 ms (a step), 450 ms (by hand), 1500 ms (idle dim), 250 ms (idle restore) and 2000 ms (night light on or off). The layer uses a ValueAnimator with no allocation per frame. A COLOR MATRIX fade is one shell line of 16 calls with short sleeps, sent from a worker thread. The window is added again on top whenever the menu or a card window is added, so the dim is always the top layer.

Inside Visor, when the overlay service is not running, the same colour layer sits in Visor's own window.

No new permission is needed.

Since 2.47 the dim window is never taken down to move it on top. A second window is added and drawn first, and only then is the old one removed, so the screen does not flash bright when a note or the control center opens. The same hand over is used between Visor's own layer and the overlay one. The flash seen when opening Android settings was not reproduced on its own. It is expected to be fixed by the same change, and that is not proven.

## The optional dim method

EXTRA DIM (TRY) uses the Android 14 setting reduce_bright_colors_activated and its level, through WRITE_SECURE_SETTINGS (which Visor already holds after GRANT MYSELF). Each write is read back. If the value does not stick, Visor falls back to the overlay and says so in DIM STATUS. Extra Dim goes back to off after a reboot unless Android is told otherwise, and Visor leaves that alone. Whether the onn box has it at all is not known.

## Tested and not tested

2.59 (Tests259): the colors at known points, rising with no jump, the overlay's score and black against the old one, the commands and how their answers are read, the ladder, the test's steps and time outs, the ramps and bedtime across midnight, and the moving of old settings. **Nothing of 2.59 has run on a TV.** Not known: whether the box takes COLOR MATRIX or NIGHT DISPLAY, how long one `service call` takes there (so whether a fade really lasts about 2 seconds), and how any of it looks.

2.48 (Tests248): the compare with a cursor, a clock, a spinner, scrolling, page changes, fades, the night tint, compression noise and a black frame, the rules for when to look and how often, and that a good reply poll stays out of LINK LOG. Not run on a TV: whether PixelCopy can read the onn box's video surface, whether the screenshot call works there, what either one costs, and how the 2 percent limit feels.

Unit tested (`deck/tools/test.sh`, Tests231Dim, Tests231DimB): the level and alpha math, the floor, the safe start, the night colour, the step table, the fade timings and easing, the idle clock with a fake time, the busy rules, the schedule edges (including the wrap past midnight), the config clean up, the hold gate (R1 never taken, R3 only while R1 is held, tap on key up), the stick wrapper for SPIN and UP AND DOWN, the event dedupe, the remap action ids and counts, the row help and source guards.

Not run on a TV, so not seen: how dark the 5 percent floor really is, how the amber tint looks, how the fades look, whether the DualSense right stick with R1 held is seen by the key filter as expected, the R1 deferral on a real pad, whether the media session or the audio manager spots every player, whether a game that uses the full screen draws over the dim, and whether EXTRA DIM and NIGHT DISPLAY exist and stick on the box. DIM TEST and DIM STATUS are there to tell you.
