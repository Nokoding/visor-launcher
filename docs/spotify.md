# Spotify (Visor 2.58, with Visor Link 1.9)

A row at the bottom of the control center's SYSTEM page shows what Spotify plays on your computer, phone or any other device on your account. The TV works as the remote, and since 2.58 it can also be the speaker.

**Not tried on a TV or a phone, and not tried with a real Spotify account.** It was tested against a stand in server on a computer. The pictures below are computer renders with an invented song and a made up cover.

## Setup, once

You need Spotify Premium, Visor Link 1.9 paired with the TV, and PHONE LINK on. All of it can be done from the phone.

**Start on the TV.** Open the control center, SYSTEM, go to the bottom row and press OK. The row says CHECK YOUR PHONE. Tap the "Sign in to Spotify on your TV" notification, or open Visor Link and tap SPOTIFY.

On the phone, the first time (the screen HOW TO GET A CLIENT ID lists the same steps):

1. Tap OPEN SPOTIFY DASHBOARD and sign in. If the page looks cramped, switch on Desktop site in the browser's menu.
2. Tap Create app. Any name and description.
3. Under Redirect URIs add `visorlink-spotify://callback` (COPY REDIRECT ADDRESS copies it). Pick Web API and save.
4. Open the app's settings and copy the **Client ID**. The client secret is not needed, never paste it anywhere.
5. In Visor Link tap PASTE CLIENT ID, then SIGN IN TO SPOTIFY, and agree in the browser.
6. The TV shows a card with a check code and the phone shows one too. If they are the same, tap CODES MATCH, SEND on the phone and press OK on the TV remote. If they differ, press Back on the TV and tap CANCEL.

Visor Link keeps the client id. The next time the TV asks, it goes straight to the browser.

Play something in Spotify, then open the control center, SYSTEM, and go to the bottom row.

## OK on a signed out row

Visor sends your phone a knock (see [visor-link.md](visor-link.md)) and the phone asks the TV what it wants. An ask is handled once, lasts 2 minutes, and never signs anything in by itself.

| The row says | Meaning |
|---|---|
| CHECK YOUR PHONE | The knock is on its way |
| FINISH ON YOUR PHONE | The phone has the ask |
| NO ANSWER YET | About 10 seconds passed. Open Visor Link and tap SPOTIFY |
| PAIR YOUR PHONE FIRST | Setup, SYSTEM, PHONE LINK |
| PHONE LINK IS OFF | Turn it on in the same place |
| UPDATE VISOR LINK ON YOUR PHONE | It is older than 1.9. The row names both versions |

OK again starts over.

## Using it

- The row opens by itself after a short moment on it and closes when you move off. With Reduce effects it opens without sliding.
- OK on the row is play or pause. Down goes to PLAY or PAUSE, Up comes back. Left and Right walk across PREVIOUS, PLAY or PAUSE, NEXT, SWITCH DEVICE and the volume.
- PREVIOUS and NEXT: the old song stays up until Spotify answers with the new one. Fast presses are sent one after another, five at most.
- Volume: OK grabs it, Left and Right change it by 5, OK or Back lets go. It is the volume of the device that is playing, not of the TV. It is sent about three times a second at most, and the last value always goes.
- A grey control can still be highlighted, and the row says why: nothing playing, no active device, Spotify not allowing it just now, or a device with no volume control.
- SWITCH DEVICE lists your devices. OK moves the music there. Back closes the list. Nothing else moves the music.
- A device shows in the list only while Spotify is open on it.

## Play on this TV
SWITCH DEVICE starts with one extra row, PLAY ON THIS TV. It needs Spotify's own TV app (`com.spotify.tv.android`), signed in on the TV. If that app is already in Spotify's list, the row stands for it and it is not listed twice. That happens only when the device is of type TV and has the same name as this box. Anything else keeps both rows.

| The TV's Spotify is | OK does |
|---|---|
| there and on | OPENING SPOTIFY, then WAITING FOR SPOTIFY. Visor asks for the device list every 2 seconds for up to 30 seconds, then moves playback there: PLAYING ON THIS TV, or MOVED TO THIS TV. PRESS PLAY when nothing was playing |
| not showing up | OPEN SPOTIFY ON THE TV AND SIGN IN ONCE, THEN TRY AGAIN |
| turned off | Asks first. OK runs `pm enable com.spotify.tv.android` through Visor's own adb link. Without a link the tile shows that command for the phone's ADB TERMINAL |
| not installed | INSTALL SPOTIFY, below |

Visor takes a new device only when it is the one new TV in the list. Two new TVs and it takes neither. Two boxes with the same name keep both rows. If only the other box is in the list and has this box's name, Visor cannot tell them apart.

**Going back.** About 2.5 seconds after playback has moved, Visor brings back what was in front, but only while Spotify is still on screen. If the app before was playing sound, Visor goes to its own home instead, so that app does not take the sound back. Without the overlay service you press Home yourself. Spotify's app declares a media playback service, so it likely keeps playing after you leave it. **Nobody has tried it.**

## Install Spotify
- INSTALL IT FOR ME: Visor downloads Spotify's TV app and installs it. Android asks you to confirm.
- Every app store on the TV, with its own icon: the Play Store first (it keeps Spotify updated by itself), then whatever else answers the store link, then known stores that do not (those open on their front page).
- Downloader, if it is installed. You look for Spotify there yourself. Visor does not check what you get there or from a store.

With no store at all, you can still use a phone: open Spotify in the Play Store and use Install on more devices.

### Where Visor's file comes from

None of these is Spotify. Visor tries them in this order:

1. Aptoide's public API (`ws75.aptoide.com`, files from `*.aptoide.com`). Its copy is split into parts, and it may list only the 64 bit part. On a 32 bit box Visor skips it.
2. APKPure's version list (`api.pureapk.com`), asked the way EFF's apkeep asks.
3. APKPure's direct download links (`d.apkpure.com`).

Only HTTPS, at most 5 redirects, only to each source's own hosts, 150 MB at most. The requests carry no account, no token and no name. The list request to APKPure says which processor types the TV has.

Visor installs a file **only when Spotify's own signature is on it**: package name `com.spotify.tv.android`, one signer, certificate SHA-256 `fd450f5f94b9dba0ae7f6b19e0b512e041ea7fc2cc291b71737b319ba7f4b3d4`. Android cannot read the signature of a split part by itself, so Visor reads the signature of the base file, checks the package name of every part, and Android's installer refuses parts signed by anyone else. After the install Visor reads the signature of the installed app again. If it is wrong, Visor does not open it and offers to remove it. There is no way to skip the check.

The download sits in Visor's cache and is deleted afterwards, whether it worked or not. The LINK LOG gets one line: source, version, size, result.

An app installed this way does not update by itself unless the Play Store takes it over. INSTALL is not offered again once it is installed.

Visor may first need the right to install apps. The tile opens that setting. If the TV has no such screen: `appops set com.nokoding.deck REQUEST_INSTALL_PACKAGES allow`.

**Not tried.** No source was reached from the computer this was built on. The downloads and checks ran against a stand in server with made up APKs. Nothing was installed on a TV.

### A `VISOR_NET=0` build

It has no INTERNET permission and no Spotify tile, so it has none of this.

## Where the sign in lives

- The phone trades Spotify's answer for a refresh token (PKCE, no client secret), locks it to a key the TV made for this one hand over (RSA OAEP and AES-GCM), sends it, and forgets it. It never crosses the network readable. The client id stays on the phone.
- The TV keeps the client id and token in Visor's private storage, left out of backups and out of every log. When Spotify gives a new token it replaces the old one at once.
- Only two permissions are asked: read what plays, and control it.
- To remove it: Setup, SYSTEM, PHONE LINK, SPOTIFY, SPOTIFY SIGN OUT on the TV, then remove the app on your [Spotify account page](https://www.spotify.com/account/apps/).

## When it says no

| On the row | What to do |
|---|---|
| NOT SIGNED IN | Press OK, then follow the phone |
| NOTHING PLAYING | Start something, or press OK to resume |
| NO ACTIVE DEVICE | Pick one with SWITCH DEVICE |
| SPOTIFY SAID NO | Needs Premium, and your account on the app's user list in the dashboard |
| SPOTIFY ASKED TO WAIT | Visor waits as long as asked |
| NO INTERNET | Check the TV's network |
| SPOTIFY SIGNED THIS TV OUT | Sign in again |

Visor asks Spotify only while the row is on screen: about every 5 seconds while open, every 20 while closed, and once after a key. After PREVIOUS or NEXT, if Spotify still names the old song, it asks once more a moment later.

## Open

- The knock and the sign in from the row have run between the two apps' code on a computer only, not between a TV and a phone.

- Spotify's logo is not in the repo, so the name is written as text. Put their white logo at `deck/assets/spotify/logo-white.png` and it is drawn there instead. Follow Spotify's design rules for it.
- The row cannot be moved. Setup, SYSTEM, PHONE LINK, SPOTIFY, SPOTIFY TILE turns it off, and then nothing is asked.
