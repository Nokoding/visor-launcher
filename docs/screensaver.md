# Visor screensaver

New in 2.7. Visor has its own screensaver. Android calls it a "dream", so the code calls it DeckDream, but it is the same thing as the screensaver in your TV's settings. It shows a big clock and the date in the HUD style, with your wallpaper (or the built-in skyline) panning slowly behind it, heavily dimmed. The clock block moves to a new place every minute so no part of the screen holds a bright shape for hours.

![The screensaver clock. A drawing of the screen, not a photo.](images/tv-screensaver.webp)

## The music screen
Full build only. It needs Visor's notification access, which is how Android lets an app see what is playing. A `VISOR_NET=0` build has no rows for it and its screensaver is as before.

When the screensaver starts while music plays, or was paused less than 5 minutes ago, it shows the song in place of the clock: cover, title, artist, album, a progress line, bars and a small clock. Music that starts while the screensaver is up fades in. Five minutes after it stops the clock comes back. A note scene, an AirPlay code card and a cast picture come first.

Both pictures are computer renders of Visor's drawing code with made up covers and songs. They are not TV screenshots, and the fonts, blur and colours may look a little different on the box.

What counts as music: a known music app, an app Android files under audio, or a playback marked as music, and AirPlay sound. Known video apps never count. With two playing, the one that started last is shown.

### Over other apps

A music app can keep the TV awake, so Android never starts a screensaver. MUSIC SCREEN AFTER covers that: with music playing and no key for that long, Visor opens the same screen over the app. It needs the PS menu service. Without the service it only opens over Visor's own home screen.

It does not open over a video, a game, a menu, a prompt, a note scene, a code card or a cast picture, and it goes away if one of those comes. Leaving it returns to the same app with the music still playing. Visor knows a video by the app's name, its category or what its player says. An app that Visor does not know and that says nothing about its video could be covered if music plays at the same time.

### Keys

| Key | What it does |
|---|---|
| OK, A, play/pause | Play or pause |
| Left, Right | Previous or next song |
| Up, Down | Volume |
| Back and any other key | Leaves |
| Home, PS button, menu key | Leaves and does its usual job |

A key shows a hint line for 3 seconds. AirPlay sound is played and skipped on the sender, not on the TV. From the Android 14 source: an interactive screensaver gets the arrows and OK, and Back would wake it, so Visor reads keys before Android's own handling. Home and power never reach a screensaver. Media and volume keys may be taken by the system first. Which keys your remote really delivers has not been tried.

### Music settings

SCREENSAVER has MUSIC SCREEN (ON by default), PHONE MUSIC (ON by default, 2.54) and ADVANCED:

| Row | What it does |
|---|---|
| MUSIC SCREEN STYLE | NEON (default) or GLASS, a calmer frosted card |
| MUSIC SCREEN AFTER | OFF, 1, 2 (default), 5 or 10 minutes without a key |
| MUSIC BARS | REAL (default), CALM or OFF |
| MUSIC BARS ACCESS | Shown until Visor has the microphone permission |
| PREVIEW MUSIC SCREEN | Shows it now, with a made up song when nothing plays |
| MUSIC SOURCE | What Visor hears right now, or that the listener is off |

SCREENSAVER DIM sets how dark the background is. Reduce effects stops the drift and the glitch, uses plain fades and keeps CALM bars still. The whole layout moves a little every minute against burn in.

### About the bars

REAL bars read the level of everything the TV plays, with Android's Visualizer. Android 14 asks for two permissions for that: RECORD_AUDIO, which you grant, and MODIFY_AUDIO_SETTINGS, which comes with the install. Nothing is recorded, saved or sent. Grant the first from the MUSIC BARS ACCESS row or with:

```
adb shell pm grant com.nokoding.deck android.permission.RECORD_AUDIO
```

If Android refuses, or gives only silence for 2 seconds while music plays, the bars are CALM (a made up motion) and the MUSIC BARS row says why. REAL bars have not been tried on any Android 14 device. It is not known whether your box allows them over another app or in the screensaver, or whether Spotify's sound shows up in them at all.

### Music on the phone
With Visor Link 1.7 and PHONE MUSIC on in the phone app, the same screen shows what plays on the phone, under the phone's name. The styles and MUSIC SCREEN AFTER work as for music on the TV. PHONE MUSIC in SCREENSAVER (ON by default) is the TV's switch for it, and MUSIC SCREEN off turns it off too. Not tried on a TV or a phone.

- Which shows: music from an app on the TV, then AirPlay, then the phone. Anything cast to the TV keeps the phone off the screen. Of two phones, the one that started last.
- The bars are CALM. The sound is not on the TV.
- OK, Left and Right go to the phone. Rewind and fast forward seek ten seconds. Up, Down and the remote's volume keys change the phone's volume, not the TV's. Mute stays the TV's.
- The screen over another app does not keep the TV awake for phone music, so the TV's own screensaver and sleep go on as usual.
- MUSIC SCREEN AFTER can open over a video that says nothing about itself while the phone plays. Visor only knows a video by the app's name, its category or what its player says.
- Whether the volume keys of your remote reach Visor at all is not known. Many remotes send volume to the TV set itself. Up and Down do the same.

How it travels is in [visor-link.md](visor-link.md).

## Try it first

Setup, SYSTEM, LOOK, SCREENSAVER, PREVIEW SCREENSAVER starts it right now inside Visor. Any key, any pointer move, a touch or a gamepad push ends it and puts you back in Setup. From your phone:

```
adb shell am start -n com.nokoding.deck/.HomeActivity --es deck_cmd preview_screensaver
```

The preview is the same screen the real screensaver shows. It does not tell you whether the TV will start the real one, that is the next part.

## Make it the TV's screensaver

Visor's dream does nothing until Android is told to use it. Four settings are involved, and Visor's helper script writes exactly these and nothing else:

```
adb shell settings put secure screensaver_components com.nokoding.deck/com.nokoding.deck.DeckDream
adb shell settings put secure screensaver_enabled 1
adb shell settings put secure screensaver_activate_on_sleep 1
adb shell settings put system screen_off_timeout 900000
```

The last one is optional. It sets how long the TV must sit idle before the screensaver starts (900000 ms is 15 minutes). Leave it out to keep the idle time you have now.

From Termux, in one go:

```
bash deck/tools/enable-screensaver.sh TVIP:PORT on        # keep the idle time
bash deck/tools/enable-screensaver.sh TVIP:PORT on 15     # start after 15 idle minutes
bash deck/tools/enable-screensaver.sh TVIP:PORT status    # show what is set
bash deck/tools/enable-screensaver.sh TVIP:PORT off       # drop Visor's choice
```

TVIP:PORT is the same Wireless debugging address the other helper scripts use. `on` prints what it found first, so if you were using another screensaver you can put it back by hand. It writes the four settings, reads them back and stops with an error if the TV did not keep them. MINUTES must be a whole number from 1 to 120. `off` only acts when Visor's dream is the current one.

By hand, to take Visor's choice away again (Android then uses its own default screensaver):

```
adb shell settings delete secure screensaver_components
```

Setup, SYSTEM, LOOK, SCREENSAVER, SET AS SYSTEM SCREENSAVER shows the same commands on the TV, and SCREENSAVER STATUS reads the settings back and says whether Visor's dream is the current one.

## What each setting does, from the Android 14 sources

Visor's choices come from reading the Android 14 (android14-release) source, not from guessing. Where a claim could not be checked without a device it says so.

- `screensaver_components` names the dream as `package/class`. It can hold a comma separated list and the first valid entry wins (DreamManagerService.getDreamComponentsForUser). An entry is valid when the service exists and declares the BIND_DREAM_SERVICE permission. If none is valid, Android falls back to `screensaver_default_component`. DeckDream declares that permission.
- `screensaver_enabled` must be 1 or dreams never start (PowerManagerService.canDreamLocked checks it). The Settings library (DreamBackend.isEnabled) reads it with a default from the device's config.
- `screensaver_activate_on_sleep` decides what happens when the idle time ends. PowerManagerService.shouldNapAtBedTimeLocked returns true when it is 1 (or when the device is docked and `screensaver_activate_on_dock` is 1). Only then does Android start a dream instead of turning the display off. The AOSP TV screensaver page does not write this setting, so TV builds must default it to on. Setting it to 1 explicitly is harmless and makes sure.
- The idle time is `screen_off_timeout` in the system table, in milliseconds. The AOSP TV screensaver page (TvSettings DaydreamFragment) reads and writes exactly that setting and offers 5, 15, 30, 60 and 120 minutes, with 30 minutes as its default. Its "start now" row calls DreamBackend.startDreaming().
- A third party README (Aerial Views) claims Android TV 12 and newer ignore values under 6 minutes. That is not in the AOSP sources I read, and the TV page's own shortest choice is 5 minutes. Visor's script accepts 1 to 120 and the docs here do not promise that short values work on your box.
- `adb shell cmd dreams start-dreaming` exists but needs root (DreamShellCommand.enforceCallerIsRoot). It will not work from adb shell. Use PREVIEW SCREENSAVER, or the TV's own "start now" if it has one.

## Your box and Google TV's own screensaver

The speed-up in [guide-termux.md](guide-termux.md) turned off Google TV's own screensaver app (com.google.android.apps.tv.dreamx). Visor's dream replaces it. On a normal Google TV that app is what the "Ambient mode" setting runs, and with it off that setting has nothing to show.

Plain Android TV has a screensaver page in Settings where you pick a screensaver and the start time. Google TV, since about 2023, mostly does not. The Aerial Views project says nearly all current Google TV devices have no screen for choosing a third party screensaver, and its guide uses the same adb setting as above. So on a Google TV box the adb route is the normal way, not a workaround.

Setup, SYSTEM, LOOK, SCREENSAVER, OPEN ANDROID SCREENSAVER SETTINGS tries two things in order: Android's own DREAM_SETTINGS screen, and the AOSP TV settings screensaver page (com.android.tv.settings, DaydreamActivity, which is exported in the AOSP manifest). It does not check first whether either exists, because checking would need a new line in Visor's manifest. If neither opens, the row greys out and says NOT ON THIS TV. Use the adb commands then.

To go back to Google's screensaver, turn its app on again and point the setting at it:

```
adb shell pm enable com.google.android.apps.tv.dreamx
adb shell settings put secure screensaver_components com.google.android.apps.tv.dreamx/.service.Backdrop
```

The class name in the second line comes from the Aerial Views guide, not from your box. Check it first with `adb shell settings get secure screensaver_components` before you changed anything (the helper script prints it when you run `on`).

## Use someone else's screensaver

Any app that declares a DreamService can be the screensaver. Find its component name, then set it the same way:

```
adb shell cmd package query-services -a android.service.dreams.DreamService
adb shell settings put secure screensaver_components PACKAGE/CLASS
adb shell settings put secure screensaver_enabled 1
adb shell settings put secure screensaver_activate_on_sleep 1
```

The first command lists every installed dream (it is Android's package manager shell command, `cmd package query-services`, and it was not run here). Use the package and class it prints. If a dream is also an app with its own settings, open that app and set it up first. `settings get secure screensaver_components` shows what is set now. Visor's SCREENSAVER STATUS row shows it too.

Whether a given third party dream works on a box with Google TV's screensaver app turned off has not been tried here.

## The settings

All in Setup, SYSTEM, LOOK, SCREENSAVER.

| Row | What it does |
|---|---|
| SCREENSAVER STYLE | CLOCK (clock on a plain dark background), CLOCK AND WALLPAPER (the default), WALLPAPER ONLY |
| SCREENSAVER DIM | 30 to 95 percent, default 75. Higher is darker |
| SCREENSAVER MOTION | ON: the background pans slowly and the clock glides to its next place over 10 seconds. OFF: the picture is still and the clock jumps at each minute |
| SCREENSAVER STATS | OFF by default. ON adds a line with the network link and memory use under the clock, refreshed every 5 seconds |
| SCREENSAVER EXIT | CROSS FADE (default): the screensaver melts into the screen that appears. VIA BLACK: the 2.32 exit, it fades to black first. CUT: it jumps. Reduce effects always cuts |
| PREVIEW SCREENSAVER | Starts it now inside Visor |
| SCREENSAVER STATUS | Reads the Android settings and says what the TV will use. OK reads them again |
| OPEN ANDROID SCREENSAVER SETTINGS | Tries the TV's own screensaver page |
| SET AS SYSTEM SCREENSAVER | Shows the adb commands |
| MUSIC SCREEN, ADVANCED | The music screen, see above |
| PHONE MUSIC | ON by default. Music from a paired phone with Visor Link 1.7, see above |

The clock follows CLOCK (12 or 24 hour), CLOCK SECONDS and SECOND CLOCK ZONE from the LOOK tab. The wallpaper behind it is the one chosen in WALLPAPER, with that wallpaper's tint and animation options. The screensaver uses its own dim, not the wallpaper's DIM option. Reduce effects turns off the pan and the glide (the clock jumps) and shows an animated wallpaper as its first frame.

## How it wakes

Any key, any touch, any pointer movement and any gamepad button, trigger, D-pad or stick push beyond a deadzone of 0.30 wakes it. Nothing wakes it in the first 600 ms, so the OK press that started a preview cannot end it. A stick that rests a little off centre does not wake it.

The Android base class cannot do this on its own. A non interactive DreamService wakes on every generic motion event (DreamService.dispatchGenericMotionEvent), and a resting stick sends those all the time. So DeckDream is interactive and applies Visor's own rules (DreamRules), and handles Back and every other key itself.

It also finishes by itself if another app comes to the front. Android 14 does that itself: DreamManagerService stops a dream when an activity other than a home, dream or assistant one launches. As a second layer, if the dream's window stays hidden for 1.5 seconds Visor wakes it too. The second layer is there for other Android versions and has not been tried.

## Leaving the screensaver
Since 2.33 this is the VIA BLACK value of SCREENSAVER EXIT, and the fallback of the cross fade (next section). The default is the cross fade.

Before 2.32 the first key called `wakeUp()` and the picture cut to the home screen. Now the first key starts an exit. The screensaver fades its own content to black in the chosen TRANSITION style (FADE 350 ms by default, CRT 450, TILES 500, GLITCH 400, MATRIX 700, and TRANSITION OUT applies as it does for sleep). When it is dark, Visor calls `wakeUp()`. Visor's home then fades in from black over 300 ms. A second fresh key press during the exit finishes it at once, and a timer ends it by time so it can never hang on a missing frame. Reduce effects skips all of it. The key that wakes it is still consumed, and the first 600 ms still wake nothing.

The screensaver also fades in from black over 700 ms when it starts. The preview inside Visor uses the same exit and the same fade in. If the system shows another app after the screensaver, only the screensaver's own fade out happens. The order in code and the hypotheses about the Android 14 dream window are in [transitions.md](transitions.md).

## Leaving the screensaver, the cross fade
Android owns the screensaver window and Visor's home is stopped behind it, so Visor cannot fade the real window. It hands over a picture instead.

How it works now (SCREENSAVER EXIT: CROSS FADE, the default):

1. The first wake event. The dream draws its own views (wallpaper, clock block, cards, dim) to ONE bitmap at the window size, 1920 by 1080 ARGB_8888 is 8.3 MB. If memory runs out it tries half size (2.1 MB). The bitmap is published in a static slot (`DreamShot`, a `HandoffSlot`). The dream's own alpha is applied, so a wake in the first 700 ms matches what was on screen.
2. The dream calls `wakeUp()` in the same call. No black phase, no wait, no timer before the wake.
3. Visor's home comes back (`onStart`, or `onResume` if it was only paused). It claims the picture once, inside 4 seconds, and puts it in a full screen view (`ShotView`) above all its content, on the first frame. Visor draws its own screen under it.
4. When Visor has drawn a frame, has the window focus and its wallpaper is ready, the picture leaves over about 350 ms (FADE). If these are not all there after 700 ms, it leaves anyway. After 2.5 seconds it is gone whatever happens.
5. The picture leaves in the TRANSITION style (TRANSITION OUT applies as it does for sleep). The other four styles (CRT, TILES, GLITCH, MATRIX) work the same way: the picture is the outgoing image and the surround is clear, so Visor shows through. This costs nothing extra, because the drawing code already did it for Back out of the wake scene (the LEAVE kind). FADE 350 ms, CRT 450, TILES 500, GLITCH 400, MATRIX 700.
6. The view is removed and the bitmap recycled the moment the fade ends. A fresh key press finishes it at once. Reduce effects never starts it (the screensaver cuts, as before).

The preview inside Visor uses the same path, so the return to Setup is a cross fade from the preview's last picture.

Fallbacks, in order:

- No picture could be made (out of memory at both sizes, or a drawing error): the dream uses the 2.32 exit (fade to black, `wakeUp()`, Visor fades in from black). LINK LOG says `EXIT CROSS FADE PICTURE FAILED, USING VIA BLACK`.
- A picture nobody claims (another app came to the front): a timer frees it 4.5 seconds after it was published. Visor cannot animate another app's window. What is gone is the dip to black: before the other app appears the screensaver stays as it is, and then the system shows the app. With CROSS FADE the screensaver itself is not faded.
- SCREENSAVER EXIT set to VIA BLACK or CUT: the 2.32 exit, or a plain `wakeUp()`.

LINK LOG lines: `SCREENSAVER EXIT CROSS FADE FADE 1920X1080 TOOK 23 MS` (the style, the picture size and how long drawing it blocked the key press), and in Visor `HOME PICTURE COVERS VISOR FADE 350 MS` and `HOME PICTURE STARTED READY AFTER 180 MS` (or `FALLBACK`). Read them after one test: they say whether the picture was made, how long it took, and what started the fade.

Unit tested: the mode and its fallback rule, the handoff slot, the sizes and times, the overlay run with a fake clock (the wait, the focus, the wallpaper, the 700 ms fallback, the 2.5 s end, a key, Reduce effects), and source guards for the order (picture, publish, wake) and the cleanup. Not run on a TV, so these are hypotheses: that drawing the tree to a bitmap with a software canvas takes only a few frames of time on the box and looks like the dream window, that `onStart` and the window focus of Visor arrive soon after `wakeUp()`, that the system shows no frame of its own (a task snapshot of Visor) before Visor's first frame with the overlay, and that the wallpaper pack is decoded soon enough. A video wallpaper is not in the screensaver, so there is no video to miss in the picture.

## Notifications in the screensaver (2.23, handoff in 2.32)

A note that arrives while the screensaver shows switches it to the NOTE SCENE: the filled clock on the left, the cards on the right, over the screensaver's own picture. The TV is not woken because it is already on. Since 2.32 the switch is a transition. The scene comes in in the TRANSITION style while the screensaver's own clock fades out, so there is one clock on screen. When the cards are done the scene leaves in the TRANSITION OUT style and the clock fades back. A card that is still being cleared keeps the scene up until its animation ends. The card takes its own keys first, and a key it takes does not end the screensaver. Any other key still does. With no overlay service the cards still work here, because they are drawn in the screensaver's own window. See [notifications.md](notifications.md) for the decision, the LINK LOG lines and DREAM NOTE TEST.

The preview inside Visor shows the scene too since 2.32. In 2.31 the preview showed a toast over it, which could be mistaken for a missing scene.

## Memory and battery

The screen is built when the dream starts and everything is dropped when it stops: the skyline bitmaps, the decoded wallpaper, the worker thread and every callback. Visor's own wallpaper is released before the preview loads its copy, so one decoded wallpaper exists at a time. The frame loop runs at about 15 frames a second and only while the background pans or the clock glides. The clock ticks once a second with CLOCK SECONDS on, once a minute otherwise. The drawing allocates nothing per frame (the time is drawn from a char array).

## If it does not start

Work down this list. Each step is something you can read from adb.

1. `settings get secure screensaver_components` should print the Visor component. If it prints another screensaver, Visor is not the current one.
2. `settings get secure screensaver_enabled` should print 1.
3. `settings get secure screensaver_activate_on_sleep` should print 1.
4. `settings get system screen_off_timeout` is the idle time in milliseconds. Wait that long with no button press. Playing video or an app that keeps the screen on stops the idle clock.
5. Setup, SYSTEM, LOOK, SCREENSAVER, PREVIEW SCREENSAVER. If the preview works and the real one never starts, the problem is on Android's side (steps 1 to 4 or a box that ignores these settings), not in Visor's screen.
6. `adb shell dumpsys dreams` prints the dream manager's state, including the component it would start and whether dreams are enabled. Its output was not read on a real box for this release.

## What could not be checked

This was built on a machine with no Android device and no emulator. What was read: the Android 14 source for DreamService, DreamManagerService, PowerManagerService, DreamBackend and TvSettings. What was not run:

- Whether your onn box starts a third party dream at all. Google TV builds can differ from the AOSP code that was read, for example in what `screensaver_default_component` points at, in whether the idle timer is the AOSP one, and in whether a Google service overrides the choice.
- Whether `Settings.ACTION_DREAM_SETTINGS` or the TV settings screensaver page exist on Google TV. The AOSP TV settings manifest does not declare an intent filter for DREAM_SETTINGS. Visor tries it and reports.
- Whether an app may read `screensaver_components` and the other secure settings on the box. SCREENSAVER STATUS says so on screen if the box refuses.
- Whether the first 600 ms of ignored input is long enough for every remote, and whether the dream window gets key events the way the source says.
- How the clock block looks from the couch, and how smooth the 15 frame pan is on this GPU.
- Whether the system wakes the dream by itself on user activity in addition to Visor's rules. Both exist, so the dream should end either way.

## Sources read

- DreamService.java, DreamManagerService.java, DreamShellCommand.java and PowerManagerService.java, android14-release, https://android.googlesource.com/platform/frameworks/base/
- DreamBackend.java (SettingsLib), android14-release, same repository, packages/SettingsLib
- TvSettings DaydreamFragment.java, daydream.xml, arrays.xml and AndroidManifest.xml, android14-release, https://android.googlesource.com/platform/packages/apps/TvSettings/
- Aerial Views setup guide, https://github.com/theothernt/AerialViews/wiki/Setup-guide, for the Google TV points and the restore command. That page is a third party source and was not checked against a box.
