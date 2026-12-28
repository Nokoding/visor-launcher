# The control center (PS menu)

New in 2.8. The PS button menu used to be one list: recent apps, volume, Setup. It is now a control center with a strip of sections and a page of tiles under each one. It looks the same inside Visor and over other apps (the overlay needs the one adb step in [ps-menu.md](ps-menu.md)).

![The QUICK page. A drawing of the screen, not a photo.](images/tv-control-center.webp)

The image is a design mock of the 2.8 menu, not a screenshot, and it still shows the old sections and tiles. Nothing new in 2.37 has run on a TV yet.

## Moving around

- The menu opens on the section strip (2.37). Left and right change the section at once, Down goes into the tiles. Setup and the panel screens with tabs open the same way.
- Up from the top row goes back to the strip.
- Left and right move between two tiles in a row. A volume or brightness box takes the arrows only after OK grabbed it (2.39).
- L1 and R1 (LB and RB) change the section from anywhere on the page. A pointer can click a section tab.
- A or OK runs a tile, or grabs a box. B or Back closes the menu (on a grabbed box it only lets go, and on the app actions page it leaves that page first). Menu or Start opens Setup.

A toggle that is on is lit. A greyed tile needs the overlay service when you are outside Visor, and its help line says so.

## One control center, and the mirror behind it
There is only ever one menu. While the PS menu service is on, Visor's home uses the same overlay menu as other apps, so holding the menu key twice cannot stack a second one. With the service off, home draws its own menu as before. If an AirPlay or Miracast sender connects while the menu, a note card or its flyout is open, it stays open where it is and the picture fades in from black behind it (no fade with Reduce effects). With the service off the sound starts and the picture waits until you close the menu.

## The meters
The top of the menu has four small meters: processor, memory, storage and temperature. The APPS section starts with two larger ones for processor and memory, with percent and used of total. A value that cannot be read is left out. Android 8 and newer often block the whole processor reading, and then the meter shows only Visor's own share and is labelled VISOR. Many TV boxes give apps no temperature, so that meter may never show. Since 2.40 they update every 5 seconds, and right away after an app close finishes. A new value glides from the old one in about 0.4 seconds (with Reduce effects it swaps at once). In 2.39 the meters blinked because every reading restarted their fade in; that is fixed. They are read on a background thread, only while the menu is open. The home stats panel reads RAM, storage and CPU at the same 5 second pace, and network speed and FPS once a second as before.

## The sections

| Section | Tiles |
|---|---|
| QUICK | Controller battery, the volume box and the brightness box, NIGHT LIGHT (2.59.1), screensaver now, game profile, sleep (the power menu), EXIT GAME, Visor home (only when Visor is not the home app), CAST (only when AirPlay or Miracast is set to CONTROL CENTER TOGGLE in Setup, SYSTEM, CASTING, full build, see [airplay.md](airplay.md) and [miracast.md](miracast.md)) |
| APPS | The two meters, CLOSE ALL BACKGROUND, performance mode, then the recent apps, see [task-manager.md](task-manager.md) |
| SYSTEM | Visor Setup, WIFI, BLUETOOTH, screenshot, restore display, Android settings, power menu, restart Visor, Google TV launcher status |
| NOTIFICATIONS | DO NOT DISTURB, CLEAR ALL and the list of notes, see [notifications.md](notifications.md) |

2.37 removed the media tile and the mute tile. The remote has its own mute key.

## The AIRPLAY or MIRACAST section

A fifth section that is there only while a sender is connected over AirPlay or Miracast ([airplay.md](airplay.md), [miracast.md](miracast.md)). The control center opens on it during a session, and the other sections stay one press of Left or Right away. When the session ends the tab shrinks away and you are on QUICK. CONTROL CENTER TILES does not hide or move these tiles.

| Tile | What it does |
|---|---|
| The sender's name | Shows the picture size, or SOUND ONLY |
| PICTURE FIT | OK steps through FIT, STRETCH and ZOOM. A portrait picture always uses FIT |
| OVERSCAN SIZE, WIDTH, HEIGHT | OK grabs the row, Left and Right change it by 1 percent from 80 to 120, OK or Back lets go. The picture behind changes live |
| RESET OVERSCAN | All three back to 100 |
| DISCONNECT | Drops the sender. Press twice |

The overscan values are saved for later sessions. The dimming is lighter on this section so the edges of the picture stay visible.

Over the mirror screen, the PS button, a held remote menu key and a gamepad open this menu through the PS menu service. Without that service there is no control center over the mirror.

## The volume and brightness boxes (2.37, grabbing 2.39)

Two square boxes side by side. Each is drawn as a KNOB (the default), a BAR or a VERTICAL bar. Setup, SYSTEM, LOOK, ADVANCED has CONTROL CENTER VOLUME STYLE, CONTROL CENTER BRIGHTNESS STYLE and KNOB DIRECTION (CLOCKWISE UP or COUNTERCLOCKWISE UP).

- With the focus on a box, the arrows move between tiles like on any other tile (2.39).
- OK (A on a gamepad) grabs the box. It gets a glowing ring and says OK OR BACK TO LET GO. The ring fades and closes in, and runs backwards on the way out. Reduce effects makes it instant.
- While grabbed, the arrows change the value. A knob takes all four: Up and Right raise, Down and Left lower. A bar takes Left and Right. An upright bar takes Up and Down. The other arrows do nothing.
- OK or Back lets go. Back then only lets go and the menu stays open.
- Changing section, or moving the focus away with a pointer, the pointer wheel or the stick dial, also lets go. The shoulder buttons, the stick dial and the pointer wheel never turn a box.
- A pointer click on a box grabs it or lets go. Boxes have no drag.
- OK no longer mutes on the volume box or switches night light on the brightness box. Mute with the remote's mute key. Night light has its own tile in QUICK (2.59.1), and is on R1 and R3, a remapped button or Setup, see [brightness.md](brightness.md).

## Details

- The controller battery line shows the lowest level of the connected controllers. With no controller, or a level Android cannot read, the line is left out. It needs Android 12 or newer.
- WIFI and BLUETOOTH show whether the radio is on and what is connected (2.47). With Visor's ADB client connected, a short OK switches the radio (`svc wifi`, and `cmd bluetooth_manager` with `svc bluetooth` as the fallback). Turning one off asks for a second press. Without ADB, or when the state cannot be read, OK opens the Android settings page. Since 2.36 a paired Visor reconnects its ADB client by itself first, with at most 3 tries. Switching Wi-Fi off also drops the ADB connection, so switch it back in Android's settings.
- SCREENSAVER NOW works only inside Visor and is greyed over other apps.
- Screenshot and the power menu are Android global actions. Only the accessibility service can press them, so they work outside Visor only when the overlay service is on. Screenshot closes the menu first.
- NOTIFICATIONS lists the newest notes. OK opens the note's flyout with its four actions (2.47, see [flyout-arrows.md](flyout-arrows.md)). Left or right deletes the note, and so does Square on a gamepad. Options (Start or Menu) clears the list after a second press.
- Volume uses AudioManager. If the box has fixed volume (HDMI-CEC), Visor sends the volume key action instead.

## The Wi-Fi tile and list
The tile names the connected network. The name is read through Visor's ADB client, so without it the tile only says CONNECTED. The Wi Fi button on Visor's home shows the name too.

Hold OK on the tile for a list of up to eight networks nearby, with the current one and saved ones marked, then SCAN AGAIN and ANDROID WI FI SETTINGS. Visor warns first and asks you to confirm before switching, because switching can turn Wireless debugging off and Visor loses ADB until you turn it on again.

| Network | What Visor does |
|---|---|
| Open | Joins it |
| New, with a WPA2 or WPA3 password | Asks for the password, then joins |
| Already saved and locked | Opens Android's Wi-Fi page, so the saved password is not overwritten |
| Work or school sign in, or WEP | Opens Android's Wi-Fi page |

The catch: in the Android 14 source, the command that joins a network (`cmd wifi connect-network`) is refused to the ADB shell. Android 15 allows it. A box can get newer Wi-Fi code through updates, so Visor tries it. If the TV refuses, Visor says so and opens Android's Wi-Fi page. It is not known which of the two the onn box does. The password is never saved, logged or shown by Visor. Without ADB, holding OK opens Android's Wi-Fi settings.

## The Bluetooth tile (2.47, names in the full build)

With one device connected the tile shows its name, cut short if it is long. With several it shows up to four icons: headphones, speaker, gamepad, remote, keyboard or other. With none it says NOTHING CONNECTED. Android only hands out names with the BLUETOOTH_CONNECT permission. Visor asks when you hold OK on the tile, and SETUP MYSELF grants it too. Without it Visor sees only gamepads, remotes, keyboards (wired ones may show up as well) and audio outputs, and says HOLD OK FOR NAMES when it sees none. Once allowed, holding OK opens Android's Bluetooth page. Visor reads which devices are connected through a hidden Android call that may not work on every box.

## Low battery note
A connected controller at 20 percent or below gets one Visor note, "CONTROLLER BATTERY 18%, CHARGE IT SOON", and another at 10 percent or below. Each comes once per discharge. It comes back after the level has climbed to 23 (or 13 for the second one). Visor checks once a minute. There is no note while the pad says it is charging, and none if Android cannot report the level. Do not disturb and the notifications switch apply. Setup, SYSTEM, SOUND AND FEEL, LOW BATTERY NOTE turns it off (on by default).

## Choosing what shows

Setup, APPS AND GAMES, CONTROL CENTER TILES lists the four sections. Open one to hide a tile, show it again, or move it up or down inside its section. RESET PS MENU brings everything back. Visor Setup can never be hidden, and neither can the status lines, so the menu is never empty.

A saved layout carries over to 2.37: removed tiles are ignored, the tiles that moved to SYSTEM take their default places there and stay hidden if you hid them, and the boxes and meters start at the top.

Each page remembers which tile had focus.

## Cost

One overlay window, as in 2.4. The views and text pieces are built when a page opens and reused, nothing is allocated per frame, the panel opens with the same flyout as the other menus and respects Reduce effects. The cost on a box with 1.4 GB of RAM has not been measured.

## What could not be checked

- How the pages look from the couch. Only design mocks exist.
- Whether the overlay stays smooth on the weak GPU with nine rows of tiles.
- Which of the global actions work on the onn box. Android decides.
- The AIRPLAY section over a live mirror, and the live OVERSCAN change behind it (2.46).

- The Wi-Fi list, joining a network and the Bluetooth names on a real box (2.47).

## Spotify

The last row of SYSTEM shows what Spotify plays on your computer, phone or any other device. Signed out, OK asks your phone to sign in (2.57). It opens by itself while highlighted and closes when you move off, with previous, play or pause, next, switch device and the volume of the playing device (2.56). It is not one of the tiles above, so it cannot be moved. SWITCH DEVICE starts with PLAY ON THIS TV (2.58), which can also turn on or install Spotify's TV app. Setup, SYSTEM, PHONE LINK, SPOTIFY TILE turns it off. See [spotify.md](spotify.md). Not tried on a TV.
