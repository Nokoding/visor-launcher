# Packs over Visor Link
Visor Link (the phone app) can keep your sound, icon, theme, wallpaper and 3D model choices as named presets, send them to Visor over the home network, and switch between them. No adb and no Termux. The old install scripts (`install-soundpack.sh`, `install-iconpack.sh`, `install-theme.sh`, `install-wallpaper.sh`, `install-model.sh`) still work and are untouched.

This file is the contract. Visor (the receiver) and Visor Link (the client) are both written to it.

Nothing here has run on a TV or a phone. The unit tests cover the logic and a real HTTP round trip on a computer. The last section lists what is unverified.

## Words

- **Preset**: one named set of files, the slots below. The phone keeps every preset it ever made (the library). The TV keeps a few of them (the TV set).
- **Slot**: one place a file goes, for example `sound.note` or `icon.com.netflix.ninja`.
- **Favorite**: a preset the TV keeps first. When the TV is full, only a favorite swap needs a clear yes from you.
- **Active**: the preset Visor uses right now. At most one.
- **Budget**: the most bytes all presets together may take on the TV. Default 64 MB, set in Setup, PACKS, BUDGET (16, 32, 64, 128 or 256 MB).

## Auth and transport

Same receiver, same port, same pairing as notes (see [notifications.md](notifications.md)). Every request carries `X-Visor-Token`. A missing or unknown token gets 401. The sender must be on a private address (403 otherwise). More than 10 requests a second from one sender get 429. It is plain HTTP, so use it at home only.

PHONE LINK must be on, as for notes. Bodies of at most 8 KB (JSON) are read as before. File bodies are streamed to disk with a required `Content-Length`, nothing is buffered whole.

All answers are JSON with `Content-Type: application/json`. Errors look like this:

```
{"error":"plain words for a person","code":"budget", ...extra members for that code}
```

`code` is for programs, `error` is for people. The phone shows `error` when it has nothing better.

## Names

- Preset id: 8 to 16 lowercase hex characters (`[0-9a-f]{8,16}`). The phone makes it (12 random hex characters). The same id is used on the phone and on the TV, so the lists can be matched.
- Preset name: 1 to 24 characters, letters, digits, space, dot, dash and underscore, starting with a letter or digit. No other characters, no `..`.
- Slot names: exactly the list below, nothing else. A slot name never contains a slash or `%`.

## Slots, types and size caps

| Slot | File types (`X-Pack-Ext`) | Cap | Notes |
|---|---|---|---|
| `sound.move`, `sound.wheel_tick`, `sound.select`, `sound.back`, `sound.menu_open`, `sound.menu_close`, `sound.lock_on`, `sound.launch`, `sound.error`, `sound.mode_gamepad`, `sound.mode_remote`, `sound.toggle`, `sound.pack_loaded`, `sound.test_complete`, `sound.type_tick`, `sound.flyout_open`, `sound.flyout_close`, `sound.listen_start`, `sound.listen_stop`, `sound.slider_up`, `sound.slider_down` | wav, ogg, mp3, m4a | 1 MiB | The events of Visor's sound pack loader (`SoundMap.EVENTS`). |
| `sound.note` | wav, ogg, mp3, m4a | 1 MiB | The tone for a new notification. Visor's NOTE SOUND row must be ON. |
| `sound.call` | wav, ogg, mp3, m4a | 2 MiB | The ringtone for a call. Plays once, at most 30 seconds. |
| `icon.<package>` | png, webp | 512 KiB | `<package>` is an Android package name (letters, digits, dot, underscore, at most 200 characters). Up to 200 icons per preset. |
| `theme` | json | 8 KiB | A Visor theme file (see [themes.md](themes.md)). The TV parses it and refuses one it cannot read. |
| `wallpaper.image` | png, jpg, webp | 8 MiB | One plain image wallpaper. Video and layered wallpapers are not sent over the link in this version. |
| `model.dualsense`, `model.xbox` | obj | 1.5 MiB | The gyro test models. The TV checks they look like OBJ text. |

The cap list is also in the `GET /packs` answer (`caps`), so a client can follow a TV that changes them. A client must still work with the numbers above when `caps` is missing.

The TV checks that the file starts like its type (PNG, JPEG, WebP, RIFF/WAVE, Ogg, MP3 or ID3, an MP4 `ftyp` box, a JSON object, OBJ text). A mismatch is 415. That is a sanity check, not a security scan.

## Requests

### GET /packs

State of the TV set.

```
200 {"v":1,"budget":67108864,"used":1234567,"free":65874297,"maxPresets":8,"active":"a1b2c3d4e5f6",
     "caps":{"sound":1048576,"call":2097152,"icon":524288,"theme":8192,"wallpaper":8388608,"model":1572864,"icons":200},
     "presets":[{"id":"a1b2c3d4e5f6","name":"Night Drive","bytes":900123,"used":1732600000000,"favorite":true,"active":true,
                 "slots":["sound.note","sound.select","icon.com.netflix.ninja","theme"]}]}
```

`active` is an empty string when no preset is active. `slots` lists the slots that are filled. `used` is the time (milliseconds since 1970) the preset was last made active, or made, so the phone can order presets the way the TV does when it suggests what to give up.

### PUT /packs/{id}

Creates a preset, or renames it. Body `{"v":1,"name":"Night Drive"}`.

```
200 {"ok":true,"created":true}
400 bad_id, bad_name, bad_body
507 count   (the TV already holds maxPresets presets, see "When the TV is full")
```

### PUT /packs/{id}/{slot}

Writes one file into a slot of an existing preset. Headers: `Content-Length` (required, more than 0), `X-Pack-Ext` (required for sounds, icons and wallpaper, optional for `theme` and `model.*`, where it must be `json` or `obj` when sent). The body is the file bytes. An old file in the slot is replaced.

```
200 {"ok":true,"bytes":48211,"used":1282778,"free":65826086}
400 bad_id, bad_slot, bad_ext
404 not_found      (no such preset: PUT /packs/{id} first)
411 no_length
413 too_big        {"max":1048576}
415 bad_type       (the bytes do not look like the declared type, or a theme or model the TV cannot read)
507 budget         (see below)
```

The TV writes into a hidden part file and renames it into place when all bytes arrived, so a cut connection never leaves a half file in the slot. The body is never read past `Content-Length`.

### DELETE /packs/{id}/{slot}

```
200 {"ok":true,"used":...,"free":...}
404 not_found
```

### DELETE /packs/{id}

Removes a preset and all its files. A favorite is refused unless the request has the header `X-Pack-Force: 1`.

```
200 {"ok":true,"used":...,"free":...}
404 not_found
409 favorite       (add X-Pack-Force: 1 to remove it anyway)
```

If the preset was active, the TV goes back to what you had before the first preset (see Activation).

### POST /packs/{id}/favorite

Body `{"v":1,"favorite":true}`.

```
200 {"ok":true,"favorite":true}
404 not_found
400 bad_body
```

### POST /packs/{id}/activate and POST /packs/deactivate

Makes a preset the active one, or none. No body needed.

```
200 {"ok":true,"active":"a1b2c3d4e5f6"}    (active is "" after deactivate)
404 not_found
```

## When the TV is full

Before it sends a preset, the phone reads `GET /packs` and works out whether the preset fits: its bytes (after compression), minus what the same id already holds on the TV, must be at most `free`, and the TV must have a spare place (`presets` shorter than `maxPresets`, or the same id is already there).

The TV also protects itself. A `PUT` that would go over the budget, or create a preset past `maxPresets`, gets 507:

```
507 {"error":"the TV is full","code":"budget","need":1200000,"free":300000,"budget":67108864,"used":66808864,
     "evict":["0f1e2d3c4b5a"],"swap":["a1b2c3d4e5f6"]}
```

(`code` is `count` when the problem is the number of presets, and then `need` and `free` are 0.)

- `evict`: presets that are not favorites, never the active one unless nothing else is left, oldest use first, as many as it takes to make room. Empty when the non favorites cannot make enough room.
- `swap`: every favorite, oldest use first. The phone asks you which one to give up, then calls `DELETE` with `X-Pack-Force: 1`, then tries again.

The TV never deletes anything by itself. Favorites are the last to be offered, and are never deleted without the force header.

The small files the TV makes itself (`pack.json` for sounds, `preset.json`) are not counted in the budget.

## A whole pack zip (Visor 2.50, Visor Link 1.5)

The phone can send one sound, icon or wallpaper pack as a zip, the same zip you would drop into Visor's folder. Same receiver, same token, same home network rule and request pace as `/packs`. A `VISOR_NET=0` build does not have it.

`GET /packs` carries `"zip":1` on a Visor that takes zips. A phone that does not see it asks you to update Visor and sends nothing. Since 2.66 it also lists the packs that came from zips.

### PUT /zip

The body is the zip.

| Header | Meaning |
|---|---|
| `Content-Length` | Required. |
| `X-Zip-Name` | The file name, URL encoded. Cleaned before it is used as a file or folder name. |
| `X-Zip-Kind` | `sound`, `icon`, `wallpaper`, or `auto` (the default). |
| `X-Zip-Use` | `1` makes the pack the current one. |

Answer:

```
200 {"ok":true,"kind":"sound","name":"Steam-Visor-UI","files":23,"used":true,"review":0}
```

`name` is the folder the pack is in, which is how Visor lists it. `review` is how many sounds still need picking on the TV.

| Status | `code` | When |
|---|---|---|
| 400 | `bad_kind`, `cut`, `slow` | Unknown kind, the upload stopped, or it took over 10 minutes |
| 401 | | Wrong or missing token |
| 405 | `method` | Not PUT |
| 409 | `busy` | Another zip is being taken. One at a time |
| 411 | `no_length` | No Content-Length |
| 413 | `too_big` | Over the cap: sound 32 MB, icon 64 MB, wallpaper 49 MB |
| 415 | `not_zip`, `install` | Not a zip, or it cannot be installed (empty, password, zips inside, no files of that kind, an unsafe path, a name starting with `vl-`). `error` says which |
| 422 | `kind` | `auto` and the names inside do not say. Send again with a kind |
| 507 | `space` | The TV is short of space |

The body goes to a hidden part file in `files/.incoming/`. It must start like a zip. A cut connection leaves nothing behind. It is then installed by the same code as a zip dropped into the folder, and the sent zip is deleted. A zip dropped into the folder earlier that made the same pack is marked as replaced, so the next look at the folder does not bring the old one back. Sending the same bytes again keeps the sounds you picked on the TV.

With `auto` the names inside decide: `pack.json` or mostly audio is a sound pack, `wallpaper.json` or a video is a wallpaper pack, images named like Android packages are icons. Visor Link uses the same rules to say what is inside before it sends.

Tested on a computer only: the route, the refusals, a real socket round trip, and the Steam Deck sound pack sent by the phone's client code to the TV's route code (23 files, all 22 sounds mapped). The receiver thread on the box, the reload after an install and the toast have not run on a TV.

## Activation

Visor stores each preset's files in its own folders and points its existing loaders at them. Activation writes the same saved choices the Setup rows write (sound pack, icon pack, wallpaper, theme) and the loaders do the rest. Only the categories a preset holds are changed.

| Category | Slots | What activation does | When the preset is deactivated |
|---|---|---|---|
| Sound | `sound.*` | Sets the sound pack to the preset's folder. Slots the preset lacks keep Visor's built in tones. | The sound pack you had before comes back. |
| Icons | `icon.*` | Sets the icon pack to the preset's folder. | The icon pack you had before comes back. |
| Wallpaper | `wallpaper.image` | Picks the image as the wallpaper. | The wallpaper you had before comes back. |
| Theme | `theme` | Loads it into the CUSTOM theme and selects CUSTOM. | Stays as it is (a theme is applied once). |
| Model | `model.*` | The gyro test reads the preset's models. A model the preset lacks is Visor's built in one. | Back to the models folder. |

"What you had before" is saved when you go from no preset to a preset, and restored when you go back to none. Switching between two presets does not overwrite it.

The sound for a note is chosen by the active preset's `sound.note`. If the preset has none, Visor's built in note tone plays. A call notification plays `sound.call` when the preset has one, else nothing extra.

## Where the files go on the TV

Only inside `Android/data/com.nokoding.deck/files/`. Sound, icon and wallpaper files go into the folders the old scripts use, under a name that starts with `vl-` and the preset id, so the existing loaders read them with no changes. The `vl-` names are reserved for presets: do not name your own pack like that.

| What | Path |
|---|---|
| Preset record | `packs/<id>/preset.json` |
| Sounds and the generated `pack.json` | `soundpacks/vl-<id>/<event>.<ext>` |
| Icons | `icons/vl-<id>/<package>.<ext>` |
| Wallpaper | `wallpapers/vl-<id>/wallpaper.<ext>` |
| Theme | `packs/<id>/theme.json` |
| Models | `packs/<id>/models/dualsense.obj`, `xbox-one.obj` |

File names are made by Visor from the checked id, slot and extension. Nothing the phone sends is used as a path. A test tries path tricks (`..`, slashes, backslashes, `%2e`, NUL, long names) against every route.

## What the phone does before it sends

The phone (Visor Link, PACKS) prepares each file so it fits the caps and the TV's screen. These are the numbers it uses.

| File | Rule |
|---|---|
| Sound, up to 512 KiB, wav, ogg, mp3 or m4a | Sent as it is. |
| Sound, over 512 KiB, or any other audio format (aac, flac, opus, 3gp, ...) | Re-encoded to AAC in an m4a file with MediaCodec. At most 10 seconds for an event sound. The bitrate aims at a file of about 384 KiB (event sound) or 1.5 MiB (CALL), clamped to 48 to 128 kbit/s for stereo (32 to 96 for mono). With the 10 and 30 second limits the aim is always above the clamp, so in practice stereo is 128 kbit/s and mono 96 kbit/s, which gives a file of about 160 KiB for 10 seconds. Sample rates above 44.1 kHz are lowered to 44.1 kHz. If even the lowest bitrate is over the cap, it says so and does not send. |
| Ringtone (`sound.call`) | Same, with 1 MiB as the "send as it is" limit, at most 30 seconds, about 1.5 MiB target, 2 MiB cap. |
| Icon | Scaled down so the long side is at most 384 px, saved as PNG. If it is still over 512 KiB it goes down to 256 px. A small PNG or WebP that already fits is sent as it is. |
| Wallpaper | Scaled down to fit 1920 by 1080, saved as JPEG (quality 88), or PNG when it has transparency. Sent as it is when it already fits, is at most 2 MiB and is png, jpg or webp. Over 8 MiB after that is refused. |
| Theme | Must be a JSON object with `format` and `colors`, at most 8 KiB. |
| Model | `.obj` only, at most 1.5 MiB. Not changed. A bigger one is refused with a hint to reduce it. |

These numbers are guesses made without real numbers from the TV. Change them in `link/src/com/nokoding/visorlink/PackLimits.java`.

## What is unit tested, and what is not

Tested on a computer (JVM tests in both repos): the id, name, slot and extension rules, path tricks, size caps, the budget and the reservation, favorites eviction order and suggestions, the preset store on a temporary folder, the activation plan (what is saved, what comes back), protocol parsing and the answers for every route, and real HTTP round trips (phone client against a test server, TV routes against a test socket server). The audio plan (which bitrate, which duration) and the image scaling math are tested too.

Not tested, because nothing ran on a phone or a TV:

- The Android parts of Visor: the Setup rows, the receiver thread on the box, the shared preferences write, the reload of sounds, icons, wallpaper and theme after a preset changes, the `sound.call` ringtone player, the gyro test reading the preset's models.
- The Android parts of Visor Link: the PACKS screen, the file picker, the sound preview, the MediaCodec re-encode of audio, the bitmap scaling.
- Whether a SoundPool on the TV decodes `.m4a` (it should, it uses the same decoders as MediaPlayer).
- Speed. A 60 MB send over wifi has not been timed.
- That the receiver's 8 second body read timeout is long enough on a weak wifi link.
