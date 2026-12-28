# The phone as mouse and keyboard

Your phone or tablet becomes a trackpad and a keyboard for the TV. This is the TV side. The screens in Visor Link for Android and iOS come after it, so there is nothing to tap on a phone yet.

Nothing here has run on a TV. Nobody knows yet whether the box lets adb's shell user open `/dev/uhid`. The CHECK below answers that.

## The phone's keyboard comes up by itself
With a newer Visor Link: while the trackpad screen is open, a text field getting focus on the TV brings up the phone's keyboard. It needs Visor's overlay service. The phone only learns that there is a field and what kind, never what is in it. Some TV apps draw their own keyboard and have no real text field, YouTube's TV app may be one. Those give no signal. Not tried on a TV.

## Run the check first
1. Install Visor 2.62.
2. Make sure ADB LAB is connected (Setup, SYSTEM, ADB LAB, CONNECT). Wireless debugging must be on.
3. Setup → SYSTEM → PHONE LINK → DIAGNOSTICS → MOUSE AND KEYBOARD CHECK, press OK. It takes a few seconds. The pointer may show and the screen may flicker once while devices are plugged in.
4. Read the line on the row and report it, for example `CODE VM0`.

| Code | What it means |
|---|---|
| VM0 | Everything worked: `/dev/uhid` opened, Android saw the mouse, the media keys and the keyboard, the keyboard came and went, the setting and the clipboard work |
| VM1 | Visor's own adb is not connected. Connect it in ADB LAB and run the check again |
| VM2 | adb ran but the helper never answered |
| VM3 | The TV refused `/dev/uhid`. A word after the code says why, EACCES means no permission. The feature cannot work on this box this way |
| VM4 | `/dev/uhid` opened but a device could not be made |
| VM5 | The mouse or the media keys did not show up in Android |
| VM6 | The keyboard did not show up in Android |
| VM7 | The keyboard showed up but Android did not count it as a keyboard, so the TV's on-screen keyboard may stay up |
| VM8 | The keyboard did not go away when unplugged |
| VM9 | The setting `show_ime_with_hard_keyboard` could not be read, changed or put back |
| VM10 | Android counts the mouse or the media keys as a letter keyboard, so the on-screen keyboard may stay away all the time |
| VM11 | The shell's clipboard does not work, so text that has no key on a US keyboard cannot be typed |

More than one code can show at once.

## How you use it
1. Turn PHONE LINK on and pair the phone, as for notes.
2. Open MOUSE AND KEYBOARD on the phone (once Visor Link has it).
3. The first time, the TV asks: LET (phone) CONTROL THIS TV? OK on the remote allows, Back refuses. Only a Bluetooth or USB remote or gamepad answers, the same rule as the ADB terminal card.
4. A small mark names the phone for a few seconds.

Visor remembers the yes for that phone. PAIRED DEVICES shows MAY CONTROL THE TV under it, and OK twice takes that away and ends the control. Removing the phone removes it too. While a phone is in control the top of that screen shows IN CONTROL NOW.

## What to expect
- A phone in control can do what you could do with a mouse and a keyboard, including opening any setting. Allow only phones you trust.
- TV apps are made for a remote and some ignore a mouse. The arrows, OK, Back, Home, play and volume on the phone are for those.
- The TV's on-screen keyboard stays away while the phone's keyboard is open. Visor sets `secure show_ime_with_hard_keyboard` to 0 for that time and puts the old value back after. If something died in between, Visor puts it back at its next start. The TV's keyboard app can ignore all this.
- Text with no key on a US keyboard is pasted with Ctrl and V through the TV's clipboard, and the old clipboard comes back. An app that takes no paste takes no such text. Android may show a note that something was pasted.
- One phone at a time. A second one is told the TV is busy.
- After 15 seconds without a word from the phone, or when the connection ends, every key and button is let go and the devices are removed.

## How it works
`POST /control/open` over the paired link, then one TCP connection with AES-256-GCM frames. Visor decrypts the frames and passes them to a small helper it starts through its own adb connection as the shell user. The helper makes the devices through `/dev/uhid`: a mouse, a media key device that also holds the arrows, Enter and Escape, and a keyboard that is plugged in only while the phone's keyboard is open.

A `VISOR_NET=0` build has none of this.

## Privacy
The link log gets lines such as asked, allowed, ended after N messages. Typed text, keys, the token and the connection key are never written anywhere.

## Not verified
- Everything on a real TV: `/dev/uhid`, whether Android shows a cursor, how apps take the keys, the card, the mark, the on-screen keyboard, the clipboard.
- The phone apps have had little testing against a real TV.
