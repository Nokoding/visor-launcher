# Play on TV

Send a video link from a paired phone and Visor opens it in a player app on the TV. The video itself is not recorded or shrunk. This is the TV side (Visor 2.63). The phone apps do not have it yet.

Nothing here has run on a TV.

## What you need

- A paired phone, with PHONE LINK on.
- A video player on the TV: VLC, MX Player, Nova, or another app that opens video links.
- Visor's overlay service (the PS menu one) on. Without it Android only lets Visor open a player while Visor itself is on screen.

## What happens

- The first time, the TV shows your players. OK picks one and Visor remembers it.
- YouTube and Twitch links open in their TV app. Only the address is rewritten, no page is read.
- More than one app for YouTube, SmartTube beside YouTube for one: the TV asks once and remembers (2.67).
- Cancel on the phone closes the TV's card (2.67). It also closes when the phone stops asking for 15 seconds.
- STOP on the phone stops what that phone started (2.67). First the player's own stop, then Home, then a force stop through Visor's adb if the first two were not enough. A game in front stays.
- A small mark says PLAYING FROM and the phone's name.
- When a game, a call or a cast is in front, the TV asks first. NOT NOW has the focus, and only a real remote or gamepad answers. Saying PLAY IT ends a cast.
- With no player at all, the TV offers the stores that can get VLC.
- Visor never writes a title or an address to a log.

## Setup, under SYSTEM, PHONE LINK

Under PLAY ON TV:

- PLAY ON TV PLAYER: the app that plays, NOT PICKED YET, or ASK EVERY TIME.
- YOUTUBE APP: the same for YouTube links. TWITCH APP shows when there is more than one.

And below it:

- DIAGNOSTICS → PLAY TEST: plays a 10 second clip from the TV itself in a player you pick, so you can try each player without a phone. It does not change your choice.

The test line comes 20 seconds after the player opens:

| Line | Meaning |
|---|---|
| `VLC: READ THE WHOLE CLIP. DID YOU SEE A PICTURE?` | The player fetched everything. If you saw the moving test picture, this player works. |
| `VLC: READ 40% OF THE CLIP. ...` | It fetched part. Fine if it was still playing, not if it stopped with an error. |
| `VLC: OPENED, BUT IT NEVER ASKED FOR THE CLIP` | The app opened and did not load the address. |
| `VLC: ASKED FOR THE CLIP BUT READ NONE OF IT` | It connected and gave up. |
| `VLC: ANDROID DID NOT OPEN IT` | The app could not be started. |
| `NO PLAYER PICKED` | The list was closed or ran out. |
| `THE CARD DID NOT COME UP` | Android did not show the list. |
| `NO PLAYER ON THIS TV` | Install one. |

The clip has no sound. A player that did not get the clip says FAILED PLAY TEST in the list (2.67). The list shows MX Player first, then Nova, then VLC.

VLC stayed black on the test box in 2.66. VLC's front screen waits for the storage permission before it loads even a network address (read in its source). Visor now starts VLC's player screen itself. Not tried on the box yet.

## Honest limits

- What each player takes for the title and the start position comes from its own documents or source (see `PtvList.java`). Players other than VLC, MX Player and Nova get the same names, which is a guess.
- Visor cannot see whether a picture appeared. `opened` only means Android accepted the start.
- An `http` address inside the home network is only accepted when it is the phone that sends it. A link to your own media server over `http` is refused.
- STOP without ADB LAB connected depends on the player obeying. It says so when it cannot stop.
- Extra request headers are not passed on, so links that need a login or a referrer will not play.
