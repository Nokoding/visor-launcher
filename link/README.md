# Visor Link for Android

The phone app that goes with Visor Launcher on your Android TV or Google TV box. The two talk over your home network. There is no account and no server of ours.

Current version: 1.17. It needs Android 9 or newer and Visor Launcher 2.67 or newer on the TV.

## What it can do

- Show notifications from the apps you pick on the TV, with a per app choice.
- Send a voice reply from the TV back to the app the message came from.
- Work as a trackpad, gyro pointer and keyboard for the TV.
- Play on TV: share a video or a link, or find a video in the built in browser.
- Show the song playing on your phone on the TV, and take play, skip and volume from the TV remote.
- Send sound, icon, theme, wallpaper and 3D model packs to the TV.
- Run checks and setup steps on the TV, and send ADB commands to it.
- Sign the TV in to your Spotify, with a Spotify app that you make.
- Send Discord messages to Alexa through Voice Monkey, if you set it up.
- Update itself from the releases of this repository.

## Install

1. Open the [releases page](https://github.com/Nokoding/visor-launcher/releases) on your phone and download the file named `visor-link-v1.17.apk`.
2. Open the file. Android asks you to allow installs from your browser or file app.
3. On the TV, open Visor and go to Setup → SYSTEM → PHONE LINK and switch it on.
4. Still on the TV, open PAIRED DEVICES → PAIR NEW DEVICE.
5. In Visor Link, tap PAIR WITH YOUR TV. You can also scan the TV's QR code with the phone camera.
6. For notifications, allow notification access when the app asks, then pick the apps.

The iPhone and iPad app is a different file in the same release.

### Spotify

The app holds no Spotify client ID, so you make your own app once. You need Spotify Premium.

1. Open the [Spotify developer dashboard](https://developer.spotify.com/dashboard) and tap Create app.
2. Add this redirect URI: `visorlink-spotify://callback`. Tick Web API and save.
3. Copy the client ID. You do not need the client secret.
4. In Visor Link, open SPOTIFY, tap PASTE CLIENT ID, then SIGN IN TO SPOTIFY.

The same steps are on that screen.

## What has been tried

Earlier builds were used on one Android phone with one onn. Full HD Streaming Device. Many features have only been tested on a computer. This public build has not run on a phone: in it the update check, the Spotify screen without a built in client ID and the new wording are untried. Alexa was written from public documentation and not tried with a real account. Expect bugs and please report them.

## Build

No Gradle and no libraries. You need JDK 17 or newer, `zip`, and the Android SDK with `platforms;android-34`, `build-tools;34.0.0` and the command line tools. Run these from the repository root.

```
bash link/tools/test.sh <org.json jar>
bash link/build.sh <sdk root> <keystore> <password file> <out apk>
```

`link/tools/relay-e2e.sh <org.json jar>` tests the video relay and also needs python3, ffmpeg and openssl.

An APK you build is signed with your key, so it will not install over the released one. Uninstall that first.

## Permissions

| Permission | Why |
| --- | --- |
| Notification access (you switch it on in Android settings) | Read notifications from the apps you pick, send voice replies, and read what music plays. |
| Internet | Talk to the TV, check for updates, the browser, Spotify and Voice Monkey. |
| Network state | The "only on wifi" switch. |
| Wi-Fi multicast | Find the TV on your network. |
| Wake lock | Keep Wi-Fi responsive while a TV is paired. |
| Foreground service, connected device | Keep serving a video while the TV plays it. |
| Install packages, update without a prompt | Install a newer Visor Link from this repository. |
| Display over other apps | Open an app on the phone when the TV asks. Off until you allow it. |
| Post notifications | Tell you about a new version and other things that need you. |

## Privacy

This is what the code connects to.

- **Your TV**, on your home network. Notifications, song titles and covers, replies and packs travel as plain HTTP, so someone on the same Wi-Fi could read them. Pairing stops other devices from posting to the TV. Mouse and keyboard traffic is encrypted.
- **GitHub** (`api.github.com` and its download hosts), to look for a new version of this app. No account or token. It is on at first, once a day. The switch is under UPDATES.
- **Spotify** (`accounts.spotify.com`), only when you sign in. The sign in goes to your TV, locked to a key the TV made, and the phone then forgets it.
- **Voice Monkey** (`api-v3.voicemonkey.io`), only if you set up Alexa. It gets the sender's name and the text of the Discord messages you chose to announce.
- **Websites** you open in the built in browser or share to Play on TV. Words typed in the address box go to DuckDuckGo. The browser is Android System WebView with Google Safe Browsing on, and it accepts cookies, including third party ones.

There are no ads and no analytics in the app. The link log records that something was sent, not what it said. Android backup is off for the app's data.

## Licence

The code is under the GNU General Public License version 3, see [LICENSE](../LICENSE). This README is under CC BY 4.0. The button icons are Google's Material Symbols Rounded, [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).

Spotify, Alexa, Discord and Android are trademarks of their owners. Visor is not affiliated with them.
