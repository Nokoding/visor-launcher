# Miracast for Windows
Windows 10 and 11 can project their screen and sound to the TV over your home Wi-Fi, with Win+K. Visor does this with Microsoft's Miracast over Infrastructure ([MS-MICE]). A `VISOR_NET=0` build does not have it.

**Tried on one box:** a Windows PC connected over Wi-Fi Direct and showed its screen. It was slow at first, and ran smoothly at 720P.

## The one thing to know first

Windows does not find a screen by looking on your Wi-Fi alone. It finds it through a Wi-Fi Direct signal (a "probe response") that says "you can also reach me over the network". Android does not let apps add that to the signal. The adb shell is allowed to, so Visor starts a small helper through its own adb client.

So you need both:

- Visor's ADB set up (Setup, SYSTEM, ADB LAB, START PAIRING). After a restart of the box Wireless debugging may need to be turned on again.
- A box whose Wi-Fi chip and Android build accept that extra signal. The onn box does (2.50, 24 December). STATUS tells you.

There is no box in Windows for typing an IP address or a name, so there is no manual way in if Windows does not list the TV.

## Turn it on

1. On the TV: Setup, SYSTEM, CASTING, MIRACAST (WINDOWS). Pick ALWAYS ON or CONTROL CENTER TOGGLE (then press CAST in the control center's QUICK section).
2. Look at STATUS on the same screen. It should say WIN+K CAN SEE IT. It also shows the TV's IP address.

| STATUS says | What to do |
|---|---|
| SET UP ADB LAB FIRST | Pair Visor's adb client, or turn Wireless debugging on again, then switch MIRACAST off and on |
| THIS TV'S WI-FI CANNOT SEND THE WINDOWS BEACON | This box can't be listed by Windows. There is no way round it from inside Visor |
| THE TV REFUSED THE WINDOWS BEACON | Android said no. The log has a `beacon: failed ...` line with the step and its code |
| WI-FI DIRECT IS BUSY OR OFF | Turn Wi-Fi on. A box on a cable only still needs its Wi-Fi switched on |

## On the Windows computer

1. Put the computer on the same network as the TV. It must be a private (trusted) Wi-Fi with a password, or a cable.
2. Keep the computer's Wi-Fi switched on even if it uses a cable. The search uses it.
3. Press **Windows logo key + K**.
4. Pick the TV's name (Visor, or the RECEIVER NAME you chose).
5. To stop, use the Disconnect button Windows shows, or press Back (or B) on the TV remote.

If Windows tries and fails, look at Setup, SYSTEM, CASTING, ADVANCED, LOG. The first time, the TV may ask you to accept the computer. Windows' firewall on the computer must also let the TV connect back to it (TCP 7236).

## What it takes and gives

- H.264 picture. ADVANCED, RESOLUTION (the same row AirPlay uses) picks 720P 60 (default), 1080P 30 or 1080P 60. The computer still chooses from what the TV offers.
- LPCM or AAC sound.
- No HDCP, so protected video (Netflix and the like) may show black or refuse.
- The TV's mouse, keyboard and gamepad do not control the computer.
- One cast at a time, AirPlay or Miracast.
- No PIN and no encryption. Anyone on your network can project to the TV while Miracast is on. Turn it off on a shared network.

While Miracast is on, the TV's Wi-Fi Direct name is the receiver name. Visor puts the old name back when you switch it off. If the box loses power first, the new name may stay.

## How it works

| Step | What happens |
|---|---|
| Find | The helper (`MiceBeacon`, run by adb as the shell user) sets the Wi-Fi Display sink element and the [MS-MICE] vendor element (host name, IP address), then keeps a Wi-Fi Direct search running. It stops while a computer is casting |
| Announce | Visor also announces `<name>._display._tcp` with `container_id`, and answers mDNS for the host name |
| Start | Windows connects to TCP 7250 and sends SOURCE_READY with its RTSP port |
| Set up | Visor connects back and runs the Wi-Fi Display RTSP steps M1 to M7, then answers the keep alive |
| Play | RTP on UDP 19000, MPEG transport stream, H.264 to the video decoder and sound to AudioTrack |

The receiver runs in the `:cast` process with AirPlay. Nothing runs while both are off.

## Two faults fixed in 2.50

Both were found by reading Android 14's source code. On the test box Android took the signal and Windows listed the TV.

1. The helper gave the Wi-Fi service the wrong caller name. It runs as the shell user, but its context still carried the system's package name, so the service refused with code 0. It now says `com.android.shell` everywhere the service asks.
2. The extra signal never reached the Wi-Fi chip. Setting it only stores it. Android hands it to the chip when a peer search starts, and takes it off again when the search stops, which starting to listen does. So listening alone never sent it, and a single search followed by listening would send it for a few seconds only. The helper now searches again and again while it waits.

## The fault fixed in 2.50.2

2.50 searched for 10 seconds and then listened for 5. While it listened the TV still answered as a Wi-Fi Direct screen, but without the network part of the signal. Windows listed the TV, tried to connect, and never reached Visor's port. The likely reason is that Windows had the answer without the network part and tried plain Wi-Fi Direct, which Visor could not receive then. That is a conclusion from the log and the code, not something seen on the air. 2.50.2 never listens on its own. One search runs all the time, and the next starts when Android ends it after two minutes.

The log now also says when a computer connects or asks for the host name.

## Wi-Fi Direct
Windows may not use the network at all. It can start a Wi-Fi Direct group, the TV joined it within a second, and Windows gave up after a minute because nothing connected to it. In plain Miracast the screen has to connect to the computer, and Visor did not know it had joined.

Now the helper looks for a group every two seconds. When a computer has joined, it gives the receiver the computer's address, and Visor connects to it (TCP 7236) and runs the same session as over the network. When the session ends, Visor leaves the group.

- Why Windows picks Wi-Fi Direct over the network is not known. Both ways work side by side.
- Android asks on the TV before a new computer may join, and remembers the ones you accept.
- The TV's Wi-Fi keeps its home network and talks to the computer at the same time, on one radio. If the two use different channels, the picture may stutter.


A search uses some Wi-Fi air time. That is why it stops while a computer is casting. If AirPlay or other streaming on the box gets worse with MIRACAST set to ALWAYS ON, use CONTROL CENTER TOGGLE.

The log names the step that failed, once each, with Android's code: `name`, `sink info`, `vendor element`, `search`.

## Less lag
If a cast lags, the network is not always the cause. What Visor does about it:

- UNDIM ON MOVEMENT copied the picture twice a second, and one copy took 580 ms on the test box. It now looks every 3 to 15 seconds, less often when a look is slow. This also helps AirPlay.
- The decoder is told that no picture comes out of order, so it does not hold any back, and is asked for its low delay mode.
- At most 160 ms of sound and 30 pictures can wait. It was about half a second and 96 pictures.
- 720P now takes 60 pictures a second. 1080P stays at 30, so 720P is the one with less lag.
- The TV is asked for its game mode while a cast shows.
- The search for computers stays on three channels. The full search made the box's own Wi-Fi stand still for up to two seconds.

The casting LOG has a line every ten seconds of the first minute, then every minute: pictures in and out, Mbit, gaps, how many waited, and how long the decoder kept a picture.

## 1080p 60
RESOLUTION has three values. A saved 720P or 1080P means 720P 60 or 1080P 30, as before. 1080P 60 offers 1920x1080 at 60 (CEA mode 8, H.264 level 4.2) as the preferred mode, besides everything 1080P 30 offers. Nothing locks it: it can be picked whatever CAST CHECK says. Whether the onn box keeps up with it is not known.

## CAST CHECK
Setup, SYSTEM, CASTING, CAST CHECK, then RUN THE CHECK. It is also offered once, the first time AIRPLAY or MIRACAST is turned on. It takes about 15 seconds, Back stops it, and it does not start while a cast, music or a video runs.

It decodes three test clips of one second each, over and over, with the same decoder settings a cast uses:

- **Flat out:** how many pictures a second the decoder manages with nothing drawn.
- **At real speed:** pictures go in at the mode's rate and are shown. It measures how long the decoder keeps a picture, and how many come out late (more than one picture time later than usual).

A mode is **OK** when flat out is at least 1.5 times its rate and at most 1 percent of pictures are late. **TIGHT** is at least its rate with at most 5 percent late. Anything else is **TOO MUCH**. USE IT sets RESOLUTION to the best one: 1080P 60, else 720P 60, else 1080P 30. On a screen under 60 Hz, 1080P 30 comes first. The screen also shows the decoder's name, its low delay mode, the screen's size and rate, and the Wi-Fi band and link speed where Android tells them.

The check does not test the Wi-Fi or the computer. It has a quiet box to itself, so a real cast, which also receives and plays sound, can do worse.

**LAST CAST** on the same screen is about the sender and the network, from the last Miracast session of at least 100 pictures:

| It says | When |
|---|---|
| THE COMPUTER SENT n OF 60 PICTURES | Judged only over seconds with at least 20 pictures. A video made at 30 pictures a second also sends about 30 |
| THE WI-FI LOST PICTURES | More than 2 times something was missing from the network |
| THIS TV'S DECODER COULD NOT KEEP UP | The queue for the decoder filled up at least 3 times while the decoder kept each picture for more than two picture times |
| PICTURES PILED UP | The queue filled up, but the decoder was quick, so the numbers cannot tell why |
| THE SCREEN WAS MOSTLY STILL | Under 5 seconds of moving picture, so the rate says nothing |

When the decoder kept losing pictures, STATUS also says which RESOLUTION to step down to. Visor never changes it by itself. AirPlay sessions are not counted here.

### The test clips

Visor's own, made from ffmpeg's test picture with noise added, Constrained Baseline with no picture out of order, about 600 KB together. They are in `deck/assets/castcheck` and only in the full build.

```sh
mk() { # name width height rate level kbit
  ffmpeg -y -f lavfi -i "testsrc2=size=$2x$3:rate=$4:duration=1,noise=alls=14:allf=t:all_seed=252" -pix_fmt yuv420p \
    -c:v libx264 -preset slow -profile:v baseline -level:v $5 -b:v ${6}k -maxrate ${6}k -bufsize $(($6/2))k \
    -x264-params "bframes=0:ref=1:keyint=$4:min-keyint=$4:scenecut=0:aud=1:sliced-threads=0:threads=1" -f h264 $1
}
mk 720p60.h264 1280 720 60 3.2 1400
mk 1080p30.h264 1920 1080 30 4.0 1500
mk 1080p60.h264 1920 1080 60 4.2 2300
```

## PICTURE TIMING
Setup, SYSTEM, CASTING, ADVANCED, PICTURE TIMING. Miracast, and AirPlay mirroring since 2.52.1.

- **QUICK** (default) shows each picture the moment the decoder is done with it, as 2.51.1 did.
- **SMOOTH** is for pictures that arrive in clumps and then jitter. Each one is shown at the time its own stamp says, held about 70 ms so late ones can catch up, and never more than 150 ms. Sound waits the same 70 ms. A picture that is too late is left off the screen (it is still decoded), with at least one shown every tenth of a second. The LOG line then ends with how many were late and skipped.

It can be changed during a session. For AirPlay see [airplay.md](airplay.md).

## What was checked

- Unit tests on a computer (2.50 adds the order of the helper's steps, not the calls into Android): the MICE messages and the vendor element against the examples in Microsoft's spec, and a handmade RTSP exchange and transport stream through Visor's own parser. None of it was recorded from a real Windows computer.
- The build compiles, passes lint and is signed.
- Seen on the test box: the box accepts the beacon, the helper starts through adb, and Windows lists the TV.
- Seen on the test box: a Wi-Fi Direct connection, 1080p30 with AAC sound.
- 2.52: the verdict, the pacing (steady, clumps, gaps, drifting clocks, jumps), the offered modes and the clips are tested on a computer. CAST CHECK, 1080p60 and SMOOTH have not run on a TV.
- Not checked: a connection over the home network, picture, sound, lip sync, delay and memory use.

Sources: [[MS-MICE]](https://learn.microsoft.com/en-us/openspecs/windows_protocols/ms-mice/9598ca72-d937-466c-95f6-70401bb10bdb), [Implementing wireless projection over an existing Wi-Fi network](https://learn.microsoft.com/en-us/windows-hardware/design/device-experiences/wireless-projection-implementing-over-existing-network).

[MS-MICE]: https://learn.microsoft.com/en-us/openspecs/windows_protocols/ms-mice/9598ca72-d937-466c-95f6-70401bb10bdb
