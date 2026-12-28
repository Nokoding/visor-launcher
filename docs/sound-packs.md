# Visor sound packs

Visor ships with a built-in sound set. It's made by code when Visor starts, so the APK has no audio files. You can replace any of the sounds with your own files.

Since 2.40 the pack format is the one Steam Deck sound packs use (DeckThemes, [SDH-AudioLoader](https://github.com/DeckThemes/SDH-AudioLoader)): a folder or zip with a `pack.json` and its sound files. Such a pack installs as it is.

## Use any DeckThemes pack

1. Get a sound pack as a zip (from deckthemes.com or the pack's GitHub page). Do not unzip or rename anything.
2. Put the zip in Visor's `soundpacks` folder, or from Termux: `bash install-soundpack.sh TVIP:PORT ~/storage/downloads/PackName.zip`.
3. Setup, SYSTEM, SOUND AND FEEL, SOUND PACK picks it. TEST SOUNDS plays every event and shows which file each one uses.

Packs without a `pack.json`, or with names Visor does not know, go through [smart import](#smart-import-242).

Sounds Visor has no use for are ignored. Sounds the pack lacks keep Visor's own. Music packs install but play nothing, because Visor has no menu music. No real DeckThemes pack has been tried on the TV.

Icon packs work the same way: a zip or a folder, the same safety rules, a Termux script and a reload command. See [icon-packs.md](icon-packs.md).

## Smart import
A folder of sounds from another system (Android, Windows, a game) has names Visor does not know. Visor guesses from the words in each name, shows you the guesses, and saves your choices as a `pack.json`. There is no AI in it.

### When it starts

- The pack has no `pack.json` and at least one file name is not a Visor or Steam Deck name.
- The pack has a `pack.json` that gives Visor no sound at all (an unknown format, or a broken file). Saving keeps the old one as `pack.json.orig`.

A working `pack.json`, a folder with only known names, a music pack and a Visor Link preset load as before.

### Where it opens

| How the pack came in | What happens |
|---|---|
| Install pack, OK on a zip | Unpacks it, then opens the review |
| Install pack, OK on a pack marked OK TO MATCH SOUNDS | Opens the review |
| Reload packs, or `reload_packs` from `install-soundpack.sh` (zip or folder) | Opens the review for the new pack |
| Visor finds a new zip by itself when it starts | Shows a message, and Install pack has the review |
| SOUND PACK row | Shows a message, and Install pack has the review |

Visor opens the review by itself once per install. After that it stays on the Install pack screen.

### The review screen

Four tabs: MOVING, MENUS, ALERTS and OTHER. Each row is one Visor sound with its file and a mark.

- **HIGH**: a name Visor knows, or a clear word match.
- **LOW**: a weak word, two files that scored the same, or a file you picked that did not match.
- **NONE**: Visor's own sound.

Left and Right step through BUILT-IN, then the files that matched (best first), then every other file in the pack. OK plays the choice, even with MUTE on. **PUT IT BACK** returns every sound to how it was when the screen opened. **SAVE** writes `pack.json` into the pack folder and switches to the pack. Back leaves without saving. A saved pack gets a MATCH row on the Install pack screen so you can change it later.

Unpacking the same zip again keeps your choices. A changed zip starts over.

### How a name is scored

The name is split on `_`, `-`, `.`, spaces, camelCase and numbers, so `KeypressDelete.ogg` is keypress and delete. Each word adds points to the sounds it suggests and the highest total wins. A tie between two sounds, or no known word, leaves the file out. One exception: a slider, volume or knob file that says neither up nor down fills both knobs.

| Visor sound | Words |
|---|---|
| move | navigation, navigate, move, nav, cursor, hover, focus, scroll, tick, arrow |
| wheel_tick | wheel, detent, scroll, dial, tile |
| select | select, ok, confirm, accept, activate, enter, return, decide, choose, click |
| back | back, cancel, delete, exit, dismiss, close, previous |
| menu_open | open, popup, show, modal, menu |
| menu_close | menu, modal or popup with close or hide |
| lock_on | lockon, reticle, target, lock |
| launch | launch, boot, startup, start |
| error | error, deny, negative, fail, invalid, reject, wrong, bumper, critical, warning |
| mode_gamepad, mode_remote | gamepad, controller, joystick / remote |
| toggle | toggle, switch, checkbox, tab |
| pack_loaded, test_complete | loaded, positive, success / achievement, trophy, fanfare, complete |
| type_tick | typing, type, keyboard, spacebar, keypress |
| flyout_open, flyout_close | flyout, drawer, fly, side, panel, with open or in / close or out |
| note | toast, notification, notify, note, message, ping, alert, mention, chime, bell, ding |
| listen_start, listen_stop | listen, mic, microphone, voice, record, with start or on / stop, off or end |
| slider_up, slider_down | slider, volume, vol, knob, brightness, with up or down |

A zip without a `pack.json` still needs its files at the root or in one folder, under the usual size and count limits.

## Where packs go

Each pack is its own folder here, or a .zip dropped into the same place:

```
/sdcard/Android/data/com.nokoding.deck/files/soundpacks/<packname>/
/sdcard/Android/data/com.nokoding.deck/files/soundpacks/<packname>.zip
```

Visor creates the `soundpacks` folder the first time it runs and puts a short README.txt in it. Open Visor once before you push a pack.

## Zips

The easy way is a zip. Visor unpacks it by itself when it starts and when you pick Reload packs.

- A zip with one `pack.json` (up to two folders down) installs the folder that holds it, with up to two levels of sub folders. That covers a zip downloaded from GitHub.
- A zip without a `pack.json` needs its files at the root or all inside one folder. Root files make a pack named after the zip.
- Two `pack.json` files in one zip are refused. One pack per zip.
- Only `.wav`, `.ogg`, `.mp3`, `.m4a` and `pack.json` are copied. Everything else is skipped, including `__MACOSX` and dot files.
- Limits: 64 files, 1 MB per sound, 64 KB for pack.json, 16 MB unpacked in total, 32 MB for the zip itself. A big DeckThemes pack can go over these. ZIP STATUS says which.
- A zip with a path that tries to leave the folder (`../`, a leading `/`, a drive letter) is refused as a whole. Nothing from it is written.
- Visor unpacks into a hidden temp folder and renames it into place at the end, so a failed install never leaves half a pack behind.
- Visor keeps the zip and writes a small `.deck-source` file into the pack folder, so it does not unpack the same zip again. Push a changed zip with the same name and Visor installs it over the old folder.

If a zip fails, Setup shows why under SOUND > Zip status and on the Install pack screen.

## Install pack screen

Setup > SOUND > Install pack lists every zip and every pack folder Visor can see. Pick one with OK or A:

- a zip that is new (or changed) gets unpacked and selected
- a pack folder, or BUILT-IN, gets selected right away

## Install from your phone (Termux, one command)

`deck/tools/install-soundpack.sh` does the connect, the push and the reload in one go:

```
pkg install -y android-tools
bash install-soundpack.sh TVIP:PORT ~/storage/downloads/Arcade.zip
```

A folder works too: `bash install-soundpack.sh TVIP:PORT mypack/`. The script checks the address and the name, connects, pushes to Visor's folder, then runs:

```
adb shell am start -n com.nokoding.deck/.HomeActivity --es deck_cmd reload_packs
```

That brings Visor to the front and tells it to unpack and reload. When exactly one new pack comes in this way, Visor also switches to it. Visor only accepts `reload_packs` and `reload_icons` in that extra and ignores anything else. There is no broadcast receiver for it. The icon pack script, `install-iconpack.sh`, is the same with `reload_icons`.

## The format

```json
{
  "name": "Arcade",
  "author": "you",
  "version": "v1.0",
  "manifest_version": 2,
  "mappings": {
    "deck_ui_navigation.wav": ["blip1.wav", "blip2.wav"],
    "listen_start.wav": ["voice/on.ogg"]
  },
  "ignore": ["deck_ui_toast.wav"]
}
```

- A file named like a Steam Deck sound (`deck_ui_navigation.wav`) just works, no `pack.json` entry needed. Another audio ending works too (`deck_ui_navigation.ogg`).
- `mappings` names a sound and lists the files for it. With several files Visor picks one at random each time (the first four count). An empty list keeps Visor's own sound.
- `ignore` lists sounds that keep Visor's own sound even if the pack has a file.
- Visor's own event names (`move`, `listen_start.ogg` and so on) work as file names or as mapping keys, and win over the Steam names.

## Which sound plays when

The first Steam name in a row that the pack has is used.

| Visor event | When it plays | Steam Deck names |
|---|---|---|
| move | focus moves | deck_ui_navigation, deck_ui_misc_10 |
| wheel_tick | each wheel step | deck_ui_tile_scroll, deck_ui_navigation |
| select | OK or A | deck_ui_default_activation |
| back | Back or B | deck_ui_out_of_game_detail, deck_ui_hide_modal |
| menu_open | a menu opens | deck_ui_show_modal |
| menu_close | a menu closes | deck_ui_hide_modal |
| lock_on | the reticle locks on | (Visor only) |
| launch | an app opens | deck_ui_launch_game, deck_ui_into_game_detail |
| error | something failed | confirmation_negative, deck_ui_bumper_end_02, bumper_end |
| mode_gamepad, mode_remote | input changes | (Visor only) |
| toggle | a setting changes | deck_ui_switch_toggle_on, deck_ui_switch_toggle_off, deck_ui_tab_transition_01 |
| pack_loaded | a pack loaded | confirmation_positive |
| test_complete | the gamepad test finished | deck_ui_achievement_toast, confirmation_positive |
| type_tick | menu text types in (keep under 15 ms) | deck_ui_typing |
| flyout_open | the control center or options flyout opens | deck_ui_side_menu_fly_in, deck_ui_show_modal |
| flyout_close | it closes | deck_ui_side_menu_fly_out, deck_ui_hide_modal |
| note | a new notification | deck_ui_message_toast, deck_ui_toast, ui_steam_message_old_smooth.m4a, steam_chatroom_notification.m4a, steam_at_mention.m4a, pop_sound |
| listen_start, listen_stop | voice reply starts and stops | (Visor only) |
| slider_up | volume or brightness goes up | deck_ui_slider_up, deck_ui_volume, deck_ui_switch_toggle_on |
| slider_down | it goes down | deck_ui_slider_down, deck_ui_volume, deck_ui_switch_toggle_off |

The flyout sounds still follow SOUND in the OPTIONS FLYOUT menu, as well as Mute and Volume.

## Audio files

Visor plays packs with Android's SoundPool, which handles `.wav`, `.ogg` (Vorbis), `.mp3` and `.m4a` (AAC). None of the four was checked on the TV for this format. Keep each file under 1 MB, because Visor skips bigger ones. SoundPool also cuts a very long sound short. Short clips feel best.

## Old Visor packs

Packs made before 2.40 load as before and need no change. Visor sees the old form (a `pack.json` with `map` or `volume` and no `mappings`, `ignore` or `manifest_version`, or files named after events) and reads it the old way.

To move one to the new form, replace `"map": { "move": "blip.wav" }` with `"mappings": { "move.wav": ["blip.wav"] }` and add `"manifest_version": 2`. `volume` (0.0 to 1.0 per event) is a Visor extra and still works.

## Install by hand with adb

```
adb connect TV_IP:PORT
adb shell mkdir -p /sdcard/Android/data/com.nokoding.deck/files/soundpacks
adb push mypack /sdcard/Android/data/com.nokoding.deck/files/soundpacks/
```

That copies the local folder `mypack` to `.../soundpacks/mypack/`. To check it landed:

```
adb shell ls /sdcard/Android/data/com.nokoding.deck/files/soundpacks/mypack
```

## Choose it and reload in Setup

Open Setup (Menu, hold Back, or Start/Options on a gamepad) and go to the SOUND tab:

- **Sound pack**: left or right picks a pack folder, or BUILT-IN.
- **Volume** and **Mute**
- **Install pack**: the list of zips and packs described above.
- **Reload packs**: run this after you push new files. It also unpacks new zips.
- **Test sounds**: plays every event so you can check the mapping. Each row shows which file it uses, or BUILT-IN.
- **Pack status**: shows the pack name and how many of the 22 events it found.
- **Zip status**: the result of the last zip install.

## Removing a pack

Pick BUILT-IN or another pack in Setup first, then delete the folder and the zip:

```
adb shell rm -r "/sdcard/Android/data/com.nokoding.deck/files/soundpacks/Arcade"
adb shell rm "/sdcard/Android/data/com.nokoding.deck/files/soundpacks/Arcade.zip"
```

Delete both. If the zip stays, Visor unpacks it again on the next scan. If the active pack is gone, Visor plays the built-in sounds and Pack status says MISSING.

Uninstalling Visor deletes this folder along with the app's other data.

## Troubleshooting

- **A sound didn't change.** The file name doesn't match a name in the table, or the file is over 1 MB. Test sounds shows which file each event uses.
- **The pack isn't in the list.** Pick Reload packs, then look at Zip status for the error.
- **"NO SOUND FILES", "PUT FILES AT THE ROOT OR IN ONE FOLDER", "UNSAFE PATH IN ZIP".** Same meaning as for icon packs. Re-zip with one pack per zip.
- **No sound at all.** Check Mute and Volume in Setup, and the TV volume.

## Why not read the Downloads folder?

It would be nice to drop a zip into Downloads on the TV and have Visor find it. On Android 11 and newer an app can only list other apps' files in Downloads with the all files permission (MANAGE_EXTERNAL_STORAGE), or by asking the user to pick a file through the system picker. The all files permission gives Visor far more access than a launcher should have, so 2.1 does not ask for it. A system picker button could come later. Its catch: many Android TV builds ship a limited document picker or none at all, and nobody has checked the onn box yet. So adb push stays the main route.
