<p align="center">
  <img src="docs/brand/visor-wordmark.png" alt="Visor Launcher logo: a visor slit inside lock-on corner brackets, with the words VISOR LAUNCHER" width="560">
</p>

<h1 align="center">Visor Launcher</h1>

<p align="center"><b>The Android launcher for gamers</b></p>

<p align="center">
  <img src="https://img.shields.io/badge/version-2.67-ff2e97" alt="Version 2.67">
  <img src="https://img.shields.io/badge/licence-GPL--3.0-a855f7" alt="Licence: GPL-3.0">
  <img src="https://img.shields.io/badge/ads%20and%20analytics-none-22c55e" alt="Ads and analytics: none">
  <img src="https://img.shields.io/badge/Android-9%2B%20(minSdk%2028)-3b82f6" alt="Android 9 and newer">
</p>

## Download

| Device | App | File |
|---|---|---|
| Android TV, Google TV | Visor Launcher 2.67 | [visor-launcher-v2.67.apk](https://github.com/Nokoding/visor-launcher/releases/download/v2.67/visor-launcher-v2.67.apk) |
| Android phone | Visor Link 1.17 | [visor-link-v1.17.apk](https://github.com/Nokoding/visor-launcher/releases/download/v2.67/visor-link-v1.17.apk) |
| iPhone, iPad (iOS 26) | Visor Link 1.17 | [visor-link-v1.17.ipa](https://github.com/Nokoding/visor-launcher/releases/download/v2.67/visor-link-v1.17.ipa) |

How to put them on: [the TV app](#install), [Visor Link](docs/visor-link.md). Older versions are on the [Releases page](https://github.com/Nokoding/visor-launcher/releases).

![The Visor home wheel](docs/images/tv-home-wheel.webp)

*The pictures on this page are drawings of the screens, not photos of a TV. Real screenshots are welcome, see [docs/screenshots.md](docs/screenshots.md).*

## What it is

Visor Launcher is a home screen for Android TV and Google TV boxes, made for people who play on a TV with a controller. It has a wheel and a grid for your apps and a PS style menu that you can open over a running game. **Visor Link**, the companion app for Android, iPhone and iPad, puts your phone to work with the TV: notifications, mouse and keyboard, playing a link on the TV, and packs.

No account is needed. There are no ads and no analytics. What Visor connects to is listed under [Privacy](#privacy).

It was tried on one onn. Full HD Streaming Device with a DualSense, with an iPad Air and with one Android phone. Many features have only been tested on a computer. Read [KNOWN-ISSUES.md](KNOWN-ISSUES.md) before you rely on it.

![The grid](docs/images/tv-home-grid.webp)

## Features

**The control center over your game.** Press the PS button on a controller while a game runs and a menu opens over it: volume, media keys, screenshot, a task manager, display and sound tiles. The game keeps running underneath. It needs one optional setting that you switch on once with adb. [docs/control-center.md](docs/control-center.md), [docs/ps-menu.md](docs/ps-menu.md), [docs/task-manager.md](docs/task-manager.md).

![The control center](docs/images/tv-control-center.webp)

**Notifications on the TV.** Cards for the TV's own apps and for your phone, with voice reply, and a full screen scene that can wake the TV for the ones you care about. [docs/notifications.md](docs/notifications.md), [docs/voice-reply.md](docs/voice-reply.md), [docs/iphone-alerts.md](docs/iphone-alerts.md).

![A notification card](docs/images/tv-notification.webp)

![The notifications list](docs/images/tv-notifications-list.webp)

**Your phone with the TV.** A trackpad, gyro pointer and keyboard, and links and videos played on the TV. [docs/visor-link.md](docs/visor-link.md), [docs/mouse-keyboard.md](docs/mouse-keyboard.md), [docs/play-on-tv.md](docs/play-on-tv.md).

![The play on TV card](docs/images/tv-play-card.webp)

**AirPlay and Miracast.** The TV can receive an iPhone, iPad or Mac screen over AirPlay, or a Windows screen with Win+K. Both are off until you turn them on. AirPlay is not from Apple and not endorsed by Apple. [docs/airplay.md](docs/airplay.md), [docs/miracast.md](docs/miracast.md).

**Music.** A now playing screen, and a Spotify row in the control center that you sign in with your own Spotify app. [docs/spotify.md](docs/spotify.md).

![The now playing screen](docs/images/tv-now-playing.webp)

**Brightness and night light.** Dim the picture when idle, a night light over everything, and gestures for both. [docs/brightness.md](docs/brightness.md).

**Performance mode, EXIT GAME and game profiles.** Close other apps' background processes when a game starts, and lower the display scale for one game. On boxes that refuse the in-app method (the test box does) a phone helper script does it with adb. [docs/performance-mode.md](docs/performance-mode.md), [docs/game-profiles.md](docs/game-profiles.md).

**Stick volume and touchpad volume.** [docs/stick-volume.md](docs/stick-volume.md), [docs/touchpad-volume.md](docs/touchpad-volume.md).

**The gamepad test and the gyro test.** Check every button, stick, trigger and the rumble of a controller. The gyro test shows a 3D controller that turns with yours and accepts your own models. [docs/gamepad-test.md](docs/gamepad-test.md), [docs/gyro-models.md](docs/gyro-models.md).

![The gamepad test](docs/images/tv-gamepad-test.webp)

**Button remap and combos.** Make spare remote buttons run actions, and make two-button combos on a controller. Hold Back for 6 seconds to clear it. [docs/button-remap.md](docs/button-remap.md), [docs/combos.md](docs/combos.md).

![Button remap](docs/images/tv-remap.webp)

**Themes, wallpapers, a screensaver, sound and icon packs.** A theme editor with a readability check, layered and animated wallpapers (video is experimental), a screensaver, and packs you send from your phone or push with adb.

![The theme editor](docs/images/tv-theme-editor.webp)

![The screensaver](docs/images/tv-screensaver.webp)

**Updates.** Visor can look for a newer version on GitHub, check it and install it. [docs/updates.md](docs/updates.md).

**Setup.** One line of help for every row, and a tutorial that teaches the controls. [docs/tutorial.md](docs/tutorial.md).

![Setup](docs/images/tv-setup.webp)

### Setup rows worth knowing

| Where in Setup | Rows | What they do |
|---|---|---|
| ADB LAB | START PAIRING, SETUP MYSELF | Visor pairs with the TV's own Wireless debugging and runs its setup lines itself (ADB on the TV itself). [docs/adb-on-tv.md](docs/adb-on-tv.md) |
| PHONE LINK | LINK KEEP ALIVE, LINK LOG | Keep the phone link answering after hours of idle, and see what happened. [docs/link-keepalive.md](docs/link-keepalive.md) |
| NOTIFICATIONS | CLEAR ANIMATION | How cards leave the screen |
| BRIGHTNESS AND NIGHT LIGHT | Idle dim and night light | [docs/brightness.md](docs/brightness.md) |
| NOTIFICATIONS | WAKE PANEL DELAY, SLEEP SETTLE | Tune the wake scene for your TV panel. [docs/transitions.md](docs/transitions.md) |

## Visor Link

One app for Android phones, one for iPhone and iPad. Both are in the same [release](https://github.com/Nokoding/visor-launcher/releases) as the TV app. How to install and pair them: **[docs/visor-link.md](docs/visor-link.md)**.

| Android | iPhone and iPad |
|---|---|
| ![Visor Link on Android, the home tab](docs/images/android-home.webp) | ![Visor Link on iPad, the home tab](docs/images/ios-home.webp) |
| ![Play on TV on Android](docs/images/android-play.webp) | ![Play on TV on iOS](docs/images/ios-play.webp) |
| ![Mouse and keyboard on Android](docs/images/android-mouse.webp) | ![Mouse and keyboard on iOS](docs/images/ios-mouse.webp) |
| ![Packs on Android](docs/images/android-packs.webp) | ![Packs on iOS](docs/images/ios-packs.webp) |
| ![Notifications on Android](docs/images/android-notifications.webp) | ![The browser on iOS](docs/images/ios-browser.webp) |

## Who it is for

People with an Android TV or Google TV box who use a controller, and who do not mind running a few adb commands once. It also works with just a remote, with fewer features. If you want something that installs from a store with one tap, this is not that.

## Requirements

- An Android TV or Google TV box with Android 9 or newer. It was tried on one onn. Full HD Streaming Device (Android 14, 1.4 GB RAM). Other boxes are unknown.
- The AirPlay receiver is built for 32 bit ARM.
- A way to run adb: a computer, or only an Android phone with Termux.
- A controller is optional. A DualSense or an Xbox style pad is what it was built around.

## Install

Pick the guide that matches what you have. They do the same steps.

- **[I use a laptop](docs/guide-laptop.md)** (Windows, macOS or Linux)
- **[I use only my phone](docs/guide-termux.md)** (Termux)

The short version: turn on Wireless debugging on the TV, pair and connect with adb, then run `adb install -r visor-launcher-v2.67.apk` with the file from the [Releases page](https://github.com/Nokoding/visor-launcher/releases). From a phone, `bash deck/tools/install-all.sh` does the whole first setup, one question after the other.

**Check the download.** The release notes and `SHA256SUMS.txt` list the SHA-256 of every file. Compare it with yours: `sha256sum visor-launcher-v2.67.apk` on Linux and Termux, `shasum -a 256` on macOS, `certutil -hashfile visor-launcher-v2.67.apk SHA256` on Windows. If they differ, do not install.

Questions: [docs/faq.md](docs/faq.md).

## Privacy

There is no account, no ads and no analytics, and there is no server of ours. The TV app connects to these:

- **GitHub** (`api.github.com`, `github.com` and its download hosts), to look for a new version. By default once a day. Setup → SYSTEM → UPDATES → AUTO CHECK can turn it off. The updater connects only to GitHub for updates. See [docs/updates.md](docs/updates.md).
- **Your phone and other devices on your own network**: Visor Link, AirPlay and Miracast. The phone link is plain HTTP, so someone on the same Wi-Fi could read the notes. Mouse and keyboard traffic and the ADB terminal are encrypted.
- **Spotify** (`api.spotify.com`, `accounts.spotify.com` and its picture hosts), only after you sign the TV in.
- **Aptoide and APKPure**, only if you press INSTALL IT FOR ME to get Spotify's TV app. Visor installs the file only when Spotify's own signature is on it.
- **Play on TV**: when your phone sends a link, the TV or the player app it opens fetches that video from where it is hosted.
- **AirPlay video**: when an Apple device hands the TV a video link, the TV fetches that video from where it is hosted.
- **The TV's own adb**, on the box itself, if you pair it.

Apps you open from Visor (a video player, a store, a browser) have their own rules.

### Permissions

| Permission | Why |
|---|---|
| Internet, network state, Wi-Fi multicast | The connections above, and being found on your network |
| Wake lock, turn screen on | Wake the TV for a note, and keep the link answering |
| Foreground service, start at boot | The phone link and casting keep running |
| Install packages, update without asking, delete packages | Visor's own updates, installing Spotify if you ask, and uninstalling apps you pick |
| Microphone | Voice reply only, after you allow it |
| Change audio settings | Volume and casting sound |
| Bluetooth connect, scan, advertise | iPhone and iPad alerts, and naming what is connected |
| List all apps | It is a launcher |
| Usage access (you grant it) | The task manager and recent apps |
| Kill background processes | Performance mode and EXIT GAME |
| Vibrate | The gamepad test |
| Notification access (you grant it) | Showing the TV's own notifications as cards, and knowing what is playing |
| Write secure settings (you grant it) | The experimental display method and SETUP MYSELF |

### What the accessibility service can see

The service is off until you switch it on. While it is on it sees key presses and controller movement (for the PS button, the menu, remaps and volume gestures) and which app is in front. It can read the text on screen, and it does so for jobs you start: the task manager's Force stop, and Visor's ADB pairing, which reads the code and port from Wireless debugging. While your phone is the keyboard it tells the phone that a text field has focus, never what is in it. It can take a screenshot: for UNDIM ON MOVEMENT set to ALL APPS (nothing is kept), and when your paired phone asks for a picture of the TV or a report. It can press Home, Back and Recents.

## Safety

- Everything has an undo. Hold Back for 6 seconds to clear remaps. `adb shell wm size reset` and `wm density reset` fix the picture. `adb uninstall com.nokoding.deck` removes Visor.
- Turning off Google TV's own launcher is optional, it is the last step in the guides, and it comes with its undo. Do not do it until Visor has worked for you for a day.
- A phone you allow can control the TV. Allow only phones you trust.

## Commands

All adb commands, in one list: [docs/adb-commands.md](docs/adb-commands.md). One script runs the setup steps in one go: `deck/tools/setup-all.sh`.

| Group | What it does |
|---|---|
| update | Lets Visor install its own update |
| power | Keeps the phone link answering after hours of idle |

`bash deck/tools/setup-all.sh TVIP:PORT run --only update` runs one group.

Notifications, once:

```
adb shell cmd notification allow_listener com.nokoding.deck/com.nokoding.deck.DeckNoteService
adb shell appops set com.nokoding.deck TURN_SCREEN_ON allow
```

Updates, once: `adb shell appops set com.nokoding.deck REQUEST_INSTALL_PACKAGES allow`. Undo: `adb shell appops set com.nokoding.deck REQUEST_INSTALL_PACKAGES default`.

### Power state

For a box that stops answering the phone after hours of being off:

```
adb shell dumpsys deviceidle whitelist +com.nokoding.deck
adb shell cmd appops set com.nokoding.deck RUN_ANY_IN_BACKGROUND allow
adb shell am set-standby-bucket com.nokoding.deck active
```

Whether the test box honours them is not known.

### deck_cmd

Commands you can send to Visor (`adb shell am start -n com.nokoding.deck/.HomeActivity --es deck_cmd NAME`):

| NAME | What it does |
|---|---|
| reload_packs | Unpacks new sound pack zips and reloads the sound pack |
| reload_icons | Reloads custom icons and icon packs |
| open_setup | Opens Visor's Setup |
| reset_remap | Clears every button remap and combo and turns the advanced switches off, even with the D-pad broken or in the safe screen |
| open_inputs | Opens the list of TV inputs |
| reload_wallpapers | Unpacks new wallpaper pack zips and reloads the wallpaper |
| preview_screensaver | Starts the screensaver preview inside Visor |
| restore_display | Puts the display size and density back to the panel's own values |
| open_tutorial | Opens the tutorial |
| exit_game | Brings Visor to the front and closes the game performance mode remembers, like EXIT GAME in the control center. Run it with the game on screen |
| reload_themes | Rescans the themes folder after a theme file was pushed, and says how many it found |
| open_updates | Opens Setup with the UPDATES menu |
| export_settings | Writes Visor's settings to files/backup/deck-settings.json, without tokens or pairing |
| import_settings | Reads that file back and restarts Visor |

## Build it yourself

The source is in `deck/` (TV app), `link/` (Android app) and `link-ios/` (iPhone and iPad app). See [CONTRIBUTING.md](CONTRIBUTING.md). The released TV app is the full build. `VISOR_NET=0 bash deck/tools/build.sh ...` makes one without the INTERNET permission: no phone link, casting, updater or Spotify, and no ADB client of its own (`AdbBridgeReal`), so ADB client and SETUP MYSELF are limited.

## Documents

Guides: [docs/guide-laptop.md](docs/guide-laptop.md), [docs/guide-termux.md](docs/guide-termux.md), [docs/controller-switching.md](docs/controller-switching.md), [docs/faq.md](docs/faq.md), [docs/adb-commands.md](docs/adb-commands.md), [docs/adb-on-tv.md](docs/adb-on-tv.md), [docs/updates.md](docs/updates.md).

Phone and casting: [docs/visor-link.md](docs/visor-link.md), [docs/packs-protocol.md](docs/packs-protocol.md), [docs/notifications.md](docs/notifications.md), [docs/voice-reply.md](docs/voice-reply.md), [docs/iphone-alerts.md](docs/iphone-alerts.md), [docs/mouse-keyboard.md](docs/mouse-keyboard.md), [docs/play-on-tv.md](docs/play-on-tv.md), [docs/remote-mode.md](docs/remote-mode.md), [docs/airplay.md](docs/airplay.md), [docs/miracast.md](docs/miracast.md), [docs/spotify.md](docs/spotify.md), [docs/link-keepalive.md](docs/link-keepalive.md).

Features:
- [docs/tutorial.md](docs/tutorial.md): the tutorial and TRY IT steps.
- [docs/control-center.md](docs/control-center.md): the PS style menu as a control center.
- [docs/ps-menu.md](docs/ps-menu.md): the menu over other apps.
- [docs/task-manager.md](docs/task-manager.md): the task manager.
- [docs/performance-mode.md](docs/performance-mode.md): performance mode and EXIT GAME.
- [docs/game-profiles.md](docs/game-profiles.md): game profiles.
- [docs/button-remap.md](docs/button-remap.md): button remap, with the list of button codes.
- [docs/combos.md](docs/combos.md): combos.
- [docs/touchpad-volume.md](docs/touchpad-volume.md): touchpad volume.
- [docs/stick-volume.md](docs/stick-volume.md): stick volume.
- [docs/gamepad-test.md](docs/gamepad-test.md): the gamepad and gyro tests.
- [docs/gyro-models.md](docs/gyro-models.md): the 3D controller models.
- [docs/animations.md](docs/animations.md): animations.
- [docs/transitions.md](docs/transitions.md): wake and sleep transitions.
- [docs/brightness.md](docs/brightness.md): brightness and night light.
- [docs/flyout-arrows.md](docs/flyout-arrows.md): the arrows of the card flyout.
- [docs/screensaver.md](docs/screensaver.md): the screensaver.

Packs and looks:
- [docs/themes.md](docs/themes.md): the theme editor and theme files.
- [docs/wallpapers.md](docs/wallpapers.md): wallpapers, video, and the phone upload page.
- [docs/sound-packs.md](docs/sound-packs.md): sound packs.
- [docs/icon-packs.md](docs/icon-packs.md): icon packs.

Project: [docs/screenshots.md](docs/screenshots.md), [KNOWN-ISSUES.md](KNOWN-ISSUES.md), [CHANGELOG.md](CHANGELOG.md), [CONTRIBUTING.md](CONTRIBUTING.md), [SECURITY.md](SECURITY.md), [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).

Website: https://nokoding.github.io/visor-launcher/

## Contributing

Bug reports with your TV, controller and steps are the most useful thing, because most features were tried on one box. Code and docs are welcome, see [CONTRIBUTING.md](CONTRIBUTING.md). Build and tests need no device.

## Credits

- AirPlay uses [UxPlay](https://github.com/FDH2/UxPlay) (GPLv3) with libplist, Mbed TLS, Monocypher and Apple's ALAC decoder.
- The 3D controller models in the gyro test: "Playstation 5 Dualsense" by AHarmlessPotato (https://skfb.ly/opKOx) and "Xbox Inalambric Controller (White)" by Chistodrako._. (https://skfb.ly/o6Kox), both under Creative Commons Attribution 4.0 (https://creativecommons.org/licenses/by/4.0/). Changed for this project.
- Icons: Google's Material Symbols (Apache License 2.0).
- Fonts: Orbitron, Rajdhani, Share Tech Mono, Barlow Condensed, Big Shoulders Display, Oswald and Saira Extra Condensed, SIL Open Font License.

The full list with licences is in [NOTICE](NOTICE).

## Licence

Code: GNU General Public License version 3 ([LICENSE](LICENSE)). Documentation and images: CC BY 4.0 ([LICENSE-DOCS.md](LICENSE-DOCS.md)). Fonts and third party parts keep their own licences ([NOTICE](NOTICE)).

## Trademarks

Visor Launcher is not affiliated with or endorsed by Apple, Google, Sony, Microsoft, Valve, Spotify or Discord. AirPlay, iPhone, iPad, Android, Android TV, Google TV, PlayStation, DualSense, Xbox, Steam Deck, Spotify, Discord and Miracast are trademarks of their owners and are used here as plain text names only. Visor is not related to the Steam Deck or to any hardware or software that is also called Visor.
