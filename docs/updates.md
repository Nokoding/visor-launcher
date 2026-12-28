# Updates from GitHub

Visor can look for a newer version of itself on GitHub, download it, check it and install it from the TV. No phone and no adb once it is set up.

What was tried: the pure parts (reading the release list, comparing versions, the SHA-256 and size checks, downloads against a local test server) have automatic tests. The parts that touch Android (installing, restarting, the card, the Setup screen) have had little or no testing on a real TV.

## What it talks to

Only GitHub: `api.github.com` (the release list), `github.com` (the download) and the `githubusercontent.com` address that GitHub redirects the download to. Anything else is refused, and so is plain http. No account and no token.

GitHub allows 60 requests an hour without signing in. One check a day is far below that. If the limit is hit, the status says so.

## Which file it takes

Releases are read from [Nokoding/visor-launcher](https://github.com/Nokoding/visor-launcher/releases). One release holds the TV app and both Visor Link apps. The TV takes only `visor-launcher-vX.Y.apk`. Drafts are skipped. Releases marked as prereleases count only with BETAS on. The newest is the highest version, not the first in the list.

The SHA-256 comes from the line in the release notes that names the file (`64 hex characters  visor-launcher-v2.67.apk`), or from the `SHA256SUMS.txt` file of the release. Without it nothing is installed.

## The flow

1. Check. Once a day by default (AUTO CHECK: OFF, HOURLY, DAILY or WEEKLY). CHECK NOW does it at once. A failed check waits an hour before the next try.
2. Compare. A higher version than the installed one is an update.
3. Download to Visor's private storage, 20 MB at most.
4. Verify the SHA-256, then the package name, a higher version code and the same signing certificate as the installed app. A file that fails is deleted.
5. Install, asking Android for no confirm screen. If Android wants one anyway, Visor opens it.

Android installs an update only if it is signed with the same key as the installed app.

## Never over a game or a video

An install starts only when you press INSTALL NOW (or OK on the UPDATE READY card), or by itself when AUTO INSTALL is on and Visor's home screen or screensaver is showing. AUTO INSTALL is off by default. The card never wakes the TV. It needs the overlay service like other cards, see [notifications.md](notifications.md).

## Setup rows

Setup → SYSTEM → UPDATES. Status, check now, install now and auto check are on the first screen, the rest is under ADVANCED.

When a check finds a newer version, Visor also posts one note that says which version is out. OK on it opens UPDATES.

| Row | What it does |
|---|---|
| UPDATE STATUS | The installed version, the new one with its size and what is new, and when the last check worked |
| INSTALL NOW | Only when an update is ready. Press OK twice |
| CHECK NOW | Checks and downloads now |
| AUTO CHECK | OFF, HOURLY, DAILY (default), WEEKLY |
| BETAS | OFF (default) or ON |
| AUTO INSTALL | OFF (default) or ON |
| INSTALL PERMISSION | ALLOWED or NOT ALLOWED YET |
| ALLOW INSTALLS WITH ADB | Shows the adb line |

A build made with `VISOR_NET=0` has no internet permission and no updater. The rows say NOT IN THIS BUILD.

## Allow installs once

Android keeps the install permission of a sideloaded app off by default. Allow it once:

```
adb shell appops set com.nokoding.deck REQUEST_INSTALL_PACKAGES allow
```

Undo: `adb shell appops set com.nokoding.deck REQUEST_INSTALL_PACKAGES default`. Or by script: `bash deck/tools/setup-all.sh TVIP:PORT run --only update` (the group `update`, which also runs in the default full setup). The same line is in [adb-commands.md](adb-commands.md) and the README. Whether a given box needs it is not known. INSTALL PERMISSION in Setup shows it.

## Restart after the update

When the new APK replaces Visor, Android kills the old process. Two things bring the home screen back:

- The reliable one: the stock Google TV launcher is turned OFF (Setup shows it as TURNED OFF or ON, see [adb-commands.md](adb-commands.md), Home screen). Then Visor is the only home app and Android starts it again by itself.
- A backup: UpdateReceiver listens for MY_PACKAGE_REPLACED and starts the home screen, but only when the updater itself started that install in the last 20 minutes. An install by adb does not pull Visor over a game. Android limits starting an activity from the background and reports say this broadcast does not always restart an app, so do not rely on it.

If the stock launcher is ON, the Google TV home may show for a moment after an update. Turn it off with the existing step if that bothers you.

## Going back a version

Visor keeps a copy of the installed APK and exactly one older one in `files/update` in its own folder on shared storage. UPDATES shows PREVIOUS VERSION. The first previous copy appears after the first update Visor installs itself.

ROLL BACK is a row in UPDATES and in the SAFE MENU. It asks twice. What Android 14 allows was read in the Android source and has not been run on the TV:

| Route | Works? | Why |
|---|---|---|
| `pm install -r -d old.apk` over adb | No | On a normal box only the system may downgrade an app that is not debuggable. Visor is not debuggable |
| `pm rollback-app com.nokoding.deck` | Yes, in the source | Needs the update to have been installed with `--enable-rollback`. Android keeps the old version for 14 days. Settings stay |
| Uninstall, then install the old APK | Yes | Clears settings, permissions and pairing |

Visor turns rollback on when it installs an update through its own ADB connection (pair it once in ADB LAB). Without that connection the update installs the usual way and has no rollback. From a phone, `adb install -r --enable-rollback file.apk` turns it on too. Rolling back turns AUTO INSTALL off, so Visor does not update itself again at once.

If ROLL BACK cannot do it, it shows these commands. Run them in Termux after `adb connect`:

```
adb pull /sdcard/Android/data/com.nokoding.deck/files deck-files
adb shell pm enable com.google.android.apps.tv.launcherx
adb uninstall com.nokoding.deck
adb install deck-files/update/deck-X.Y-cN.apk
```

Then open Visor once, run `adb push deck-files/. /sdcard/Android/data/com.nokoding.deck/files/`, and `adb shell am start -n com.nokoding.deck/.HomeActivity --es deck_cmd import_settings`. Do the `pm enable` step first, so the box still has a home screen while Visor is gone.

Visor writes the settings file before every install it makes. Tokens and phone pairing are never in it.

## The SAFE MENU

It has ROLL BACK, OPEN ANDROID SETTINGS, OPEN GOOGLE TV HOME, NORMAL COLORS (night light off) and RESTART VISOR. It is a separate plain screen, so a broken home screen does not take it with it. Ways in:

- Remote: hold Back and Down together for 5 seconds.
- Gamepad: hold Select, Start and L1 together for 5 seconds.
- A remote that cannot send two keys at once: press Back 8 times within 5 seconds, inside Visor.
- From a phone: `adb shell am start -n com.nokoding.deck/.SafeActivity`.
- By itself: when Visor crashes within 15 seconds of starting, twice in a row.

The held chords also work over other apps when the overlay service is on. None of this was tried on a TV. Whether the box's remote can send Back and Down together is unknown. A crash that stops Visor's process before any code runs cannot be caught.

## Not checked on a TV

- Whether Android installs the update without its own confirm screen.
- Whether your box needs the install permission line above.
- Whether Visor comes back as the home screen after the install, with the stock launcher on or off.
- The UPDATE READY card and its keys.
- Roll back.
