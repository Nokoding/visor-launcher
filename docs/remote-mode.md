# Remote mode
Visor follows the last input device. While that device is a TV remote, the screens adapt so a D-pad remote is enough. The moment a gamepad button or stick is used, the gamepad screens come back, and the next remote press switches again. The gamepad screens are not changed.

## What changes in remote mode

- The hint bar at the bottom shows key caps with the keys a remote has, for the part of the screen that has focus. The home screen says OK OPEN, HOLD OK OPTIONS, LEFT RIGHT BROWSE, MENU SETUP and the control center key. Setup says LEFT RIGHT CHANGE or OK SELECT, UP DOWN MOVE, CH UP DOWN SECTIONS and BACK CLOSE. Gamepad glyphs never show.
- The focus is bigger: a thicker outline and brighter glow on the home screen, a filled row with a bar in Setup, a bold ring on the section strip, and a bold ring on a control center tile. Nothing moves, so Reduce effects needs no change.
- Channel up and down and Page up and down switch sections in Setup and the control center. On the home screen they jump a few apps. Rewind and fast forward are not used, they stay media keys.
- Setup rows that only a gamepad can use are greyed and show GAMEPAD ONLY: the controller rows (rumble, light bar, player LEDs, gyro, sticks, touchpad, PS button and the pad tests) and RUMBLE ON NEW NOTE. The control center tiles GYRO SWAY, RUMBLE TEST, PLAYER LEDS and CONTROLLER BATTERY are greyed the same way. Rows are greyed, not hidden, so you can still read their help line.
- Back always works. Every full screen test already leaves on the remote's Back key.

## Open the control center from a remote

A remote has no PS button. Hold the remote menu key for 0.7 seconds. The default is Menu. Setup, CONTROLS, REMOTE MENU KEY lets you pick HOLD MENU, HOLD ASSISTANT, HOLD SETTINGS KEY, HOLD INFO KEY, PRESS A KEY or OFF. A short press of Menu still opens Setup.

Since 2.28 this key is also the PS menu key of a notification toast: a short press expands the toast, a hold still opens the control center (see notifications.md).

It works in Visor's window and over other apps when the overlay service is on. The app in front still gets the key, the control center opens on top.

If the remote has no free key, or the system takes it first, give any other button the action OPEN VISOR PS MENU in the remap rows. That route already existed and works from any button.

### PRESS A KEY and the key check
If holding Menu does nothing, your remote may not send Android's Menu key code (82). Use PRESS A KEY to teach Visor the key it does send. Visor also opens the control center on the first press of BUTTON_MODE (110) from any device.

2.28 does three things so one log settles it:

- PRESS A KEY (a REMOTE MENU KEY choice): pick it, then press the key you want. Visor saves the key code, or the scan code with the vendor and product ids when Android reports no key code. A short press of that key opens Setup, a hold opens the control center. Arrows, OK, Back, Home, power, volume and pad buttons cannot be learned. CLEAR forgets the key.
- INPUT LAB, LOG: the log now ends with a KEY TRACE. One line per key press and release with the key code, scan code, device name and which Visor handler took it (the overlay service filter, a REMAP rule, a combo, the card gate, the hold timer, Visor's window). Memory only, the last 40 keys, 25 lines in the log.
- INPUT LAB (the REMOTE MENU KEY line, a Setup row of its own before 2.36): shows the key in use and whether a REMAP rule takes the same key.

A REMAP rule on the same key wins over REMOTE MENU KEY, with one exception: a rule that only opens the PS menu on a short press (nothing on the long press) gives way, so the short press opens Setup and the hold opens the control center. REMOTE KEY CHECK and the log say when a rule takes the key. The overlay service (PsService) follows the same rules as Visor's window.

## Samsung style Left and Right
Only while a remote is the last input. A gamepad is not changed.

- Right on a row that opens a deeper page (a sub page row in Setup, an app tile in the control center) enters it, like OK.
- Right on a row with a value or a slider still steps the value. Right on any other row does what it did before.
- Left on a row with a value or slider still steps the value.
- Left on any other row goes back, like Back, when it is on a sub page or in the leftmost column (the first Setup section, the first column of tiles, the first section on the strip).
- A held key does not repeat it, so it cannot walk through pages.

The decision is a pure class (RemoteSideNav) with tests. Which rows count as deeper is decided in Panel and QuickMenu. Not seen on a TV.

### Section strips are exempt
On a section strip (Setup and the control center) Left and Right only move between sections and wrap at both ends, with a remote and with a gamepad.

## Setup rows

- REMOTE MODE UI: AUTO or OFF. OFF keeps the old look for a remote too.
- REMOTE MENU KEY: the key above.
- INPUT LAB, REMOTE MENU KEY line: the key in use and whether a REMAP rule takes it (2.28).

## Honest limits

Nothing here has run on a TV. The unit tests cover the decisions: which hints show, which rows are greyed, the section keys, the hold timing and that the gamepad hints and footers are still in the source. The drawing, the key caps fitting the screen and the focus look are not verified. Not known yet: whether the overlay service's key filter sees a held Menu, Assistant, Settings or Info key on the onn box, and whether the remote sends Channel or Page keys at all. The hold uses a timer because the filter does not get key repeats.
