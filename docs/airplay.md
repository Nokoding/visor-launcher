# AirPlay receiver
Since 2.45 the Setup menu is called CASTING and also holds [Miracast for Windows](miracast.md). One cast runs at a time.

Visor can receive AirPlay, so an iPhone, iPad or Mac can show its screen, play sound or send a YouTube video to the TV. A `VISOR_NET=0` build does not have it.

Mirroring from an iPad was seen working on one box. Much of the rest has not run on a TV. See "What was checked" at the end.

## Turn it on

Setup, SYSTEM, CASTING, then the AIRPLAY row:

| Choice | What it does |
|---|---|
| OFF | Nothing runs. This is the default |
| ALWAYS ON | The receiver runs in the background and starts again after a restart of the box |
| CONTROL CENTER TOGGLE | A CAST tile appears in the control center's QUICK section. The receiver runs only while the tile is on, and the tile is off again after a restart |

The tutorial has a step that asks the same question. If you finished the tutorial before 2.44, use Setup.

On your phone or Mac, stay on the same network as the TV, open Screen Mirroring (or the AirPlay button in an app) and pick **Visor**.

## The other rows

| Row | What it does |
|---|---|
| MIRACAST (WINDOWS) | [Miracast for Windows](miracast.md) (2.45) |
| RECEIVER NAME | Steps through Visor, Living Room, Bedroom, Office and TV, plus a name you typed |
| TYPE A NAME | Your own name, up to 40 characters (2.46). Type with the TV's keyboard, the Google TV phone app or a Bluetooth keyboard. Done saves, Back cancels. AirPlay and Miracast both use it and restart |
| REQUIRE CODE | Off by default. When on, a new phone has to type the 4 digit code that shows on the TV. Visor remembers up to 16 phones. It says ON (VISOR HOME ONLY) while the PS menu service is off |
| STATUS | What the receiver is doing. OK reads it again |
| CAST CHECK | Tests what the video decoder can do (2.52, see [miracast.md](miracast.md#cast-check-252)). The mirror uses the same decoder |
| ADVANCED, RESOLUTION | 720P 60 (default), 1080P 30 or 1080P 60 (2.52). AirPlay is told the same number of pictures a second (2.52 asked for 30 at 720P). What an Apple device then sends has not been tried |
| ADVANCED, H.265 | Off by default. Lets a phone send HEVC, which only helps if the box decodes it |
| ADVANCED, AUDIO LATENCY | 0 to 1000 ms, 250 by default. Raise it if sound stutters |
| ADVANCED, PICTURE FIT | FIT (default, the whole picture with black bars), STRETCH (fills the TV, changes proportions) or ZOOM (fills the TV, cuts the edges). STRETCH and ZOOM only act on a landscape picture. Also works for Miracast. AirPlay video always uses FIT |
| ADVANCED, OVERSCAN SIZE, WIDTH, HEIGHT | 80 to 120 percent, 100 is normal (2.46). Lower pulls the picture in from the TV's edges, higher pushes it past them. RESET OVERSCAN puts all three back |
| ADVANCED, LOG | The receiver's log, with DETAILED LOG for more. It can hold the names and network addresses of phones that connected |

## The code
A new phone that has to type a code gets one of two looks.

- **On Visor's home screen:** a full screen with the four digits large in the middle, the sender's name if it gave one, and "Type this code on your device".
- **Anywhere else:** a large card in the flyout look, with the digits in the middle and a Down arrow. Press Down once to preview DISMISS and again to do it. This needs the PS menu service ([ps-menu.md](ps-menu.md)), and uses the same overlay as the notification cards. It starts no activity, so the app underneath stays where it is.

Each digit draws itself as neon strokes: the 6 swirls in and closes, the 1 goes up at 45 degrees, comes down and splits into its base, the 0 closes its orbit, the 8 is one figure eight. Leaving runs the strokes backwards. Reduce effects shows the digits at once.

The code stays until the phone is accepted, you dismiss it, a newer code replaces it, or 2 minutes pass. Do not disturb does not hide it. Dismissing hides the code and leaves AirPlay on. The digits are never written to the log, the notes list or the phone link. The log says when a code was asked for, where it showed or why it did not, and how it ended.

Without the PS menu service the code shows only on Visor's home screen, so open Visor to read it.

**Why it used to not show:** an iPhone closes its connection while its user types the code, then opens a new one (UxPlay's logs in issues [418](https://github.com/FDH2/UxPlay/issues/418) and [33](https://github.com/FDH2/UxPlay/issues/33) show this). Visor counted that as the end of the session and took the code down before anyone could read it.

## While it plays

- **Screen mirroring** fills the screen, with the phone's name in a small badge. Back (or B) ends it.
- **Turning the phone or iPad** (2.46) changes the picture's shape on the TV too. The picture goes black for a moment and comes back in the new shape, without ending the session.
- **The control center** (2.46) has an AIRPLAY section while a sender is connected (MIRACAST for a Windows computer), and opens on it. It has PICTURE FIT, the three OVERSCAN sliders, RESET and DISCONNECT. The picture keeps playing behind it. See [control-center.md](control-center.md).
- **Already in the control center or on a note** when a sender connects (2.47): it stays open and on top, and the picture fades in from black behind it. The AIRPLAY section joins the strip without moving you. With the PS menu service off, the sound plays and the picture waits until you close the menu.
- **Sound only** shows a NOW PLAYING card with the cover, title and time, when the phone sends them.
- **YouTube video** (the AirPlay button in the player) is played by Android's own player. Pause, seek and stop from the phone. OK or play/pause on the remote pauses too.
- When it ends, you are back in the app that was open before.

## A moving picture keeps the TV bright
While an iPad or iPhone is in use, the idle dim no longer takes over: movement in the mirrored picture resets the idle clock, and undims a screen that already dimmed. A picture that stands still dims after the usual time. The same goes for Miracast. It is on by default (Setup, SYSTEM, LOOK, BRIGHTNESS AND NIGHT LIGHT, ADVANCED, UNDIM ON MOVEMENT) and is described in [brightness.md](brightness.md#movement-brings-the-picture-back-248). No picture is saved or sent. It has not run on a TV. The AirPlay LOG says whether Visor could read the picture ("movement looks work" or "cannot look at the picture").

## Limits

- **Apps with copy protection can't be received.** The Apple TV app, Netflix and others like them refuse every receiver.
- One phone at a time.
- To open its screen over another app, Android needs Visor's PS menu service turned on ([ps-menu.md](ps-menu.md)). Visor asks that service to open it at once (2.46). Without it, a connection made while another app is in front may play sound and show nothing until you open Visor. STATUS says so while the service is off.
- Going to Setup or Visor home from the control center leaves the mirror screen, which ends a mirroring session.
- YouTube video depends on Android's built in HLS player. Some streams may not play on it.
- A video link that is plain http on another machine is refused.
- The receiver is one 32 bit ARM library. A box that only runs 64 bit code would not load it.

## How it works

The receiver is UxPlay's library ([FDH2/UxPlay](https://github.com/FDH2/UxPlay), GPLv3) built with mbedTLS and Monocypher for cryptography, with Visor's own bridge to Java. It runs in a separate process (`:cast`, shared with Miracast since 2.45), so a crash there leaves the home screen alone, and nothing runs while both are off. Sources and licences are in [deck/native](../deck/native/README.md).

Security: the receiver listens on your home network. With REQUIRE CODE off, anyone on that network can send their screen or sound to the TV. Turn the code on for a shared network.

## What was checked

- Seen on one box: an iPad finds the TV and mirrors its picture to it.
- On a computer, with a test client against the real receiver library: pairing, the code, the code staying while the client closes its connection and then pairing with it, the FairPlay messages, stream setup, a change of picture size in both directions without a reset, volume, song details and the video controls. It did not send real encrypted picture or sound.
- The code digits and the card layout were drawn to pictures on a computer. They are not TV screenshots.
- The Android side compiles and passes lint and the unit tests.
- 2.48: the compare is tested on made up pictures only. Reading the real mirror surface has not been tried on any device.
- Not checked: the code with a real iPhone or iPad, how the code screen and card look on the TV, turning a real iPad (and whether this box's decoder switches size in place), PICTURE FIT and OVERSCAN on the TV, the control center over the mirror, typing a name with the remote, lip sync, memory use, YouTube video.

## Smoother video
AirPlay video can jitter, and an iPad may not list the TV for a while. While AirPlay ran, the Miracast helper kept searching for computers on the same Wi-Fi radio. Pings to the box took up to two seconds during that search.

- The search now stops while AirPlay has the screen, as it did for Miracast, and starts again afterwards. So Windows cannot find the TV while AirPlay is in use.
- PICTURE TIMING SMOOTH works for mirroring too. The mirror's sound waits the same 70 ms. Changed during a mirror, the sound follows at the next pause or start.
- The LOG says every ten seconds for the first minute, then every minute, how a mirror runs: pictures in and out, Mbit, the longest wait for one, and the decoder's delay.

A video an app sends as a link (PLAYING VIDEO) is played by Android's own player, so PICTURE TIMING does not touch it.

None of this has run on a TV. With nobody casting, the search still runs while MIRACAST is on. Whether it hides the TV from an iPad then is not settled.
