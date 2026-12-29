# Visor Link: your phone with the TV

Visor Link is the companion app of Visor Launcher. There is one for Android and one for iPhone and iPad. Both talk to the TV over your own Wi-Fi. There is no account and no server of ours. Without Visor on a TV they do nothing.

**What was tried:** one Android phone, one iPad Air and one onn. Full HD Streaming Device, mostly with earlier builds. Many parts have only been tested on a computer. Expect bugs.

## What it does

| | Android | iPhone and iPad |
|---|---|---|
| Phone notifications on the TV | Yes, from the apps you pick | No. iOS lets no app read them. The TV can get them itself over Bluetooth, see [iphone-alerts.md](iphone-alerts.md) |
| Voice reply from the TV | Yes | No |
| Song on your phone shown on the TV | Yes | No |
| Mouse and keyboard (trackpad, gyro pointer, typing) | Yes | Yes |
| Play a video or link on the TV, with a browser | Yes | Yes |
| Packs (sounds, icons, wallpaper, theme, 3D model) | Yes | Yes |
| Sign the TV in to your Spotify | Yes | Yes |
| Setup steps, checks, a picture of the TV, ADB terminal | Yes | Yes |
| Tell Alexa about Discord messages (Voice Monkey, optional) | Yes | No |

## You need

- Visor 2.67 or newer on the TV.
- Android 9 or newer, or iOS or iPadOS 26 or newer.
- The phone and the TV on the same network.

## Install on Android

1. On your phone, open the [releases page](https://github.com/Nokoding/visor-launcher/releases) and download `visor-link-v1.17.apk`.
2. Check it if you like: its SHA-256 is in the release notes.
3. Open the file. Android asks you to allow installs from your browser or file app.
4. For notifications, allow notification access when the app asks, then pick the apps.

The app can look for newer versions and install them.

## Install on iPhone and iPad

The app is not in the App Store. The file `visor-link-v1.17.ipa` on the [releases page](https://github.com/Nokoding/visor-launcher/releases) is not signed. A sideloading tool signs it with your Apple ID and installs it. Pick one way.

### With no computer: SideInstaller

This needs iOS or iPadOS 27 or newer. SideInstaller is a free app by FrizzleM that does it all on the iPhone or iPad.

1. **Get SideInstaller.** Follow its own guide on the device: **[How to install SideInstaller](https://sideinstaller.net/install.html)**. Use the a-Shell way at the top. Skip the "Legacy" certificates further down: they belong to other companies and can stop working any day.
2. Open SideInstaller, sign in with your Apple ID and choose **Custom .ipa**.
3. Paste this link, or pick the file if you downloaded it:

```
https://github.com/Nokoding/visor-launcher/releases/download/v2.67/visor-link-v1.17.ipa
```

4. Install it, then open Visor Link and pair it with the TV.

Only get SideInstaller from [sideinstaller.net](https://sideinstaller.net) or [its GitHub page](https://github.com/FrizzleM/SideInstaller). Its maker warns that sideinstaller.com is a fake. Stuck? See [its help page](https://sideinstaller.net/help.html).

On iOS 26 it works too, but you need a pairing file made once on a computer. [Its guide](https://github.com/FrizzleM/SideInstaller#requirements) explains how.

### With a computer: iloader

Get **[iloader](https://iloader.app)**, connect the device, sign in, and import the .ipa.

### With SideStore or AltStore

If you already have **[SideStore](https://sidestore.io)** or **[AltStore](https://altstore.io)**, open the .ipa there, or add this source so updates show in the store:

```
https://raw.githubusercontent.com/Nokoding/visor-launcher/main/link-ios/apps.json
```

SideInstaller can put SideStore on your device too.

### Good to know

**The 7 day limit.** With a free Apple ID, Apple lets a sideloaded app run for 7 days. After that it does not open until you refresh it in SideStore or AltStore, or install it again with SideInstaller or iloader. Your settings stay. A free Apple ID also allows three such apps on a device at a time and ten new App IDs in seven days. A paid developer account gives a year.

The app has one extension, Play on TV for the share sheet. If the tool asks, keep it.

## Pair

1. On the TV: Setup → SYSTEM → PHONE LINK, and turn PHONE LINK on. Give Visor notification access if you have not (see [notifications.md](notifications.md)), then open PAIRED DEVICES → PAIR NEW DEVICE.
2. The TV shows a QR code and a six digit code.
3. In Visor Link tap Pair (on Android, PAIR WITH YOUR TV), choose the TV and type the code. Or point the phone's camera at the QR code.

The phone stays paired. To remove it, forget it on the TV under PAIRED DEVICES, or unpair in the app.

Some things ask once on the TV before a phone may do them (control the TV, run commands, sign in to Spotify). Only the remote or a gamepad can say yes.

## Spotify

Visor Link has no Spotify Client ID built in, so you make your own app once. You need Spotify Premium.

1. Open the [Spotify developer dashboard](https://developer.spotify.com/dashboard) and tap Create app.
2. Add the redirect URI `visorlink-spotify://callback`, pick Web API and save.
3. Copy the Client ID. The client secret is not needed, never paste it anywhere.
4. In Visor Link open SPOTIFY, paste it and sign in.

More: [spotify.md](spotify.md).

## Privacy and safety

- Notes, song titles and covers and packs travel as plain HTTP inside your home network. Someone on the same Wi-Fi could read them. Mouse and keyboard and the ADB terminal are encrypted.
- The apps also connect to GitHub to look for updates, to Spotify when you sign in, to websites you open in the built in browser, and on Android to Voice Monkey if you set up Alexa.
- A paired phone that you allow can control the TV. Allow only phones you trust.

The permissions of each app, one by one: [Android](../link/README.md), [iPhone and iPad](../link-ios/README.md).

## When it does not work

| What you see | Try |
|---|---|
| The app does not find the TV | Same Wi-Fi? Is PHONE LINK on? Type the TV's address, which the pairing screen shows |
| The TV only shows a message instead of pairing | Turn PHONE LINK on first, and grant notification access |
| Works, then stops after hours | [link-keepalive.md](link-keepalive.md) |
| A message says the TV has an older version | Update Visor on the TV |

The messages between phone and TV are described in [packs-protocol.md](packs-protocol.md), [voice-reply.md](voice-reply.md) and [play-on-tv.md](play-on-tv.md).
