# Known issues and what is not verified

Visor has automatic tests for its logic (about 89,000 checks on a computer). On real hardware it was tried on one onn. Full HD Streaming Device (Android 14, 1.4 GB RAM) with a DualSense, with an iPad Air and with one Android phone, mostly with earlier builds. The 2.67 release build itself has had little testing on a device. Other boxes, TVs, controllers and phones are unknown, including Fire TV and Nvidia Shield. If something works or fails on yours, please open an issue.

## Seen working on the test box

- The control center (PS style menu) with the PS button over a game.
- Stick volume.
- AirPlay mirroring from an iPad, and a Windows screen over Miracast (smooth at 720P).
- The iPhone and iPad alerts over Bluetooth.
- The phone or iPad as a mouse and keyboard, with an earlier build. The gyro pointer was right only upright there; the fix for other directions is new.
- Playing a video file from the phone or iPad on the TV, with an earlier build. MX Player and Nova worked, VLC stayed black; the fix for VLC is new.

## Found not to work on the test box

- The DISPLAY and GAME MODE game profile methods are refused by the box. Use PHONE HELPER, or set up ADB on the TV.
- Performance mode closes background apps, but no clear change in free memory was seen.
- Some night light methods turned the picture nearly black. Setup has other methods, and the SAFE MENU has NORMAL COLORS.

## Little or no testing on a real device

- The updater: install, restart and roll back.
- Much of Visor Link with the TV: Cancel and Stop for play on TV, the keyboard that opens by itself, ADB pairing from the phone or iPad, the built in browser, packs, the one tap TV steps, Spotify.
- Many AirPlay options, AirPlay video, and Miracast on any PC but the one tried.
- Voice reply, the TV wake timing and the transitions.
- Remapping Home. It only works if your box lets the overlay service see the key.
- The FULL 3D controller model on a small box. LIGHT is the default.
- Video wallpapers (experimental), and large packs.
- The helper scripts in `deck/tools` on a real TV.

## Limits by design

- The phone link is plain HTTP on your home network (mouse and keyboard and the ADB terminal are encrypted). Use it only on a network you trust.
- Android lets no app press another app's buttons, so a remap can only run an action.
- Home belongs to the system. Android may still open the stock home screen, see the [FAQ](docs/faq.md).
- The AirPlay receiver is built for 32 bit ARM. Apps that protect their video (DRM) will not show over AirPlay.
- AirPlay and Spotify rely on behaviour those companies can change at any time.
- A free Apple ID lets the iPhone and iPad app run for 7 days before it needs a refresh.
