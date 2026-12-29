# Visor Link for iPhone and iPad

The companion app of [Visor Launcher](../README.md), the home screen for Android TV and Google TV boxes. It talks to Visor on your TV over your own Wi-Fi. Without Visor on a TV it does nothing.

You need:

- an iPhone or iPad with iOS or iPadOS 26 or newer
- a TV box with Visor 2.67 or newer

## What it does

- **Mouse and Keyboard.** A trackpad, arrow keys, typing, and a pointer that follows the gyro while you hold a button. When you pick a text field on the TV, the keyboard opens here.
- **Play on TV.** Sends a video from Photos or Files, or a link, to a video player on the TV. The TV needs one, for example VLC, MX Player or Nova.
- **A browser** inside Play on TV. Open a site, start its video, and send it. Videos that a site locks cannot be sent, and neither can DASH only videos.
- **The share sheet.** Share → Play on TV in Safari, Photos and other apps.
- **Packs.** Make a set of sounds, app icons, a wallpaper and a theme, and send it to the TV. Pack zips work too.
- **Notifications.** A guide pairs the TV over Bluetooth, and then the TV itself shows this device's alerts. No app on iOS can read notifications, so the app cannot send them.
- **Spotify.** Signs the TV in, so it shows what plays and can control it. You bring your own Client ID (see below). Needs Spotify Premium.
- **Visor Setup and Diagnostics.** Runs Visor's setup lines and checks on the TV, takes a picture of the TV, makes a report, and has an ADB terminal.

## What was tried

One iPad Air with one onn. Full HD Streaming Device. The browser, the share sheet and the keyboard that opens by itself are new in 1.17. They were tested on a computer and have not run on a real device yet. Browser add-ons are an experiment, and nobody has seen one work here.

## Install

The app is not in the App Store. The file `visor-link-v1.17.ipa` on the [Releases page](https://github.com/Nokoding/visor-launcher/releases) is not signed. A sideloading tool signs it with your Apple ID and installs it:

- **[SideInstaller](https://sideinstaller.net/install.html)** on the device, with no computer (iOS or iPadOS 27 or newer): follow its guide, then choose Custom .ipa and paste the link of the .ipa. More in [visor-link.md](../docs/visor-link.md).
- **[iloader](https://iloader.app)** on a computer: connect the device, sign in, and import the .ipa.
- **[SideStore](https://sidestore.io)** or **[AltStore](https://altstore.io)** on the device: open the .ipa there, or add this source and get updates in the store itself:

  `https://raw.githubusercontent.com/Nokoding/visor-launcher/main/link-ios/apps.json`

**The 7 day limit.** With a free Apple ID, Apple lets a sideloaded app run for 7 days. After that it does not open until you refresh it in SideStore or AltStore, or install it again with SideInstaller or iloader. Your settings stay. A free Apple ID also allows three such apps on a device at a time and ten new App IDs in seven days. A paid developer account gives a year.

**App extensions.** The app comes with one, Play on TV for the share sheet. If the tool asks, keep it. It can take one more App ID. How well it works depends on the tool: the extension has to share a folder and the Keychain with the app, and the tool grants that. If a shared video says "Pick Visor Link Instead", tap Visor Link in the share sheet.

**Updates.** Settings → Updates says when a new version is out and opens its page. Install it over the old one with the same Apple ID and the TV stays paired.

## Pair

1. On the TV: Visor Setup → System → Phone Link, and turn it on. Then Paired Devices → Pair New Device.
2. In Visor Link tap Pair, choose the TV and type the six digits. Or point the Camera app at the QR code on the TV.

## Your own Spotify app

Visor Link has no Client ID built in, because a Spotify app of this size may only sign in a few people. Make a free one:

1. Open the [Spotify dashboard](https://developer.spotify.com/dashboard) and tap Create App.
2. Paste `visorlink-spotify://callback` as the Redirect URI, pick Web API and save.
3. Copy the Client ID into Visor Link under Spotify. The client secret is not needed. Never paste it anywhere.

## What it asks for

| iOS asks about | Why |
|---|---|
| Local Network | To find your TV and talk to it. Nothing works without it. |
| Motion | Hold for Gyro moves the pointer on the TV. |
| Notifications | Only for the test alert in the notifications guide. |
| Adding to Photos | Only when you tap Save Image on a picture. |

Videos come through Apple's own picker, so the app sees the one you pick and not your library. It asks for no location, camera, microphone or contacts, and web pages in the browser do not get them either. It allows plain http, because the TV and some web sites use it.

## Privacy

This is what the code does. You can check it: the places are named.

- **No account, no ads, no tracking, no analytics.** There is no server of ours and no third party code.
- **The TV:** plain HTTP inside your home network, without encryption, over a socket that skips the Wi-Fi proxy (`VisorCore/Sources/VisorCore/Wire.swift`). It only takes addresses of a home network. Someone else on your Wi-Fi could read along, so use it on a network you trust.
- **GitHub:** once a day, and when you tap Check Now, it asks for the list of Visor's releases (`VisorLink/Updates.swift`). GitHub sees your IP address, as with any visit. Nothing about you or the TV is sent.
- **Spotify:** only when you sign the TV in (`VisorLink/SpotifyView.swift`). The sign-in is encrypted for the TV, handed over and not kept here.
- **The browser:** the sites you open, and DuckDuckGo when you type a search. Cookies, favorites and recent sites stay on the device, and Clear Browser Data deletes them. The Test button on the Proxy page asks api.ipify.org which address it sees.
- **A pasted or shared link** is asked once what kind of file it is, before it goes to the TV.
- **On the device:** the pairing token, the ADB key and a proxy password are in the Keychain of this device only. Activity, under Diagnostics, lists what was sent to the TV and how long it took, never a message, a name, a code or a token.

## Build

It is Swift 6 and SwiftUI. You need Xcode 27, or no Mac at all: fork the repo and run the workflow "Visor Link for iOS" under Actions. The .ipa is an artifact of the run.

    cd link-ios
    xcodebuild -project VisorLink.xcodeproj -scheme VisorLink -configuration Release \
      -destination 'generic/platform=iOS' -derivedDataPath build CODE_SIGNING_ALLOWED=NO build

- `VisorLink/` is the app, `VisorShare/` the share extension, `Shared/` is in both.
- `VisorCore/` is everything without a screen. Its tests also run on Linux: `swift test --package-path link-ios/VisorCore`. On Linux, Foundation itself crashes now and then in a test with a redirect. Run it again.
- `tools/screenshots.sh` takes pictures in the simulator with made up data (`--demo`, debug builds only).
- `tools/source.py` fills in `apps.json` for a release.
- To build your Client ID in, put it in `VisorLink/SpotifyApp.swift`. Leave it empty in anything you publish.

## Licence

The code is under the GPL-3.0, like the rest of this repository, see [LICENSE](../LICENSE). This text and the images are CC BY 4.0. Visor Link is not made or endorsed by Apple, Google or Spotify.
