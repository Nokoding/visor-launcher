# Voice reply and the DISCORD note style (2.38, changed in 2.43)

Nothing here has run on a TV. The state machine, the key rules, the hint timing, the card layout, the reply queue and the JSON have unit tests. Recording, the beep muting, the RemoteInput send and everything drawn on screen are untested.

## NOTE STYLE

Setup, SYSTEM, NOTIFICATIONS, NOTE STYLE. VISOR (the default) is the card Visor has had. DISCORD is a copy of the 2025 Discord overlay notification:

- a dark rounded card, about 90 percent solid, with a faint 1 px lighter border
- a round picture on the left (the sender's picture from the notification, else the large icon, else the app icon) with a small app badge
- the sender's name in bold white, then the server or channel line in grey (from the notification's subtext or conversation title, or `sub` from a phone), then up to two lines of the message
- top left by default, sliding in from the left edge, newest on top. TOAST POSITION still picks top or bottom, and names the left side while DISCORD is picked

Cards leave with the usual clear animations. The flyout works the same on both styles. An expanded card in this style takes the DISCORD colors and sits on the left.

## Which notes can take a reply

- A TV note: its notification has an action with a free text RemoteInput (also looked for in the wearable actions, and since 2.43 in the Android Auto reply of the notification). Visor prefers the action marked as reply. An update of the same note that leaves the action out keeps it.
- A phone note: it carries `canReply`, `replyKey` and `id` (below). Visor Link 1.3 and newer send them for every notification that has a free text reply action, while VOICE REPLY is on in the phone app. Visor Link 1.2 and older send none of them, so their notes can never be answered.

NOTIFICATION LAB has a REPLY line for every note: `canReply`, where it came from, whether the hint shows and whether Visor has the microphone. For a phone note with no reply fields it says which case it is. Whether the Discord, TikTok or Messages apps post a reply action has not been checked.

Since 2.43 a repliable card shows a small microphone icon next to ACTIONS, before you open it.

## How to reply

Since 2.40 the flyout is the only action style, so voice reply is there for everyone.

1. Press OK on the card to open the flyout. On a note that can take a reply the middle of the card reads HOLD OK TO REPLY, the whole time. When you preview a direction, the action name takes the middle and the hint moves under it.
2. Hold OK for 0.6 seconds and speak. Visor shows its own listening panel in the card: a pulsing microphone and the words as they arrive. The Google voice pop up is never used. A short press of OK still opens the app. On a gamepad, hold A or CROSS.
3. Let go. The words show for review. A short OK sends, Back cancels, holding OK again records again.

The default changed in 2.43 because on the test box the remote's microphone button opens the Google Assistant, so Visor never receives it. REPLY KEY can still learn another key. If a box does pass the voice or search key on (codes 84, 219, 231), it still works.

Speech uses Android's SpeechRecognizer with no Google screen. It hears whatever microphone the box's speech service uses. That may be the remote's microphone, or none at all, and it has not been tried. When the recognizer reports an audio error (3), refused access (9), or a speech timeout without ever reporting a sound, the card says NO MIC FOUND.

The flyout still closes by itself after 12 seconds without a key, and the hint goes with it.

Since 2.47 the same works from the control center's NOTIFICATIONS list: OK on the note, then hold OK. Visor does not ask for the microphone from the list. It says NO MICROPHONE ACCESS there, so allow it from a card or from Setup first. If the app has taken its reply action away, Visor says THE REPLY ACTION IS GONE.

## Setup rows

Setup, SYSTEM, NOTIFICATIONS:

| Row | What it does |
|---|---|
| VOICE REPLY | ON by default |
| ADVANCED, REPLY KEY | HOLD OK by default (2.43) unless you learn another key |
| ADVANCED, MUTE GOOGLE BEEP | ON by default. Mutes the media sound briefly when listening starts and stops |
| ADVANCED, REPLY LANGUAGE | System default, English (US), Spanish (US), French, Portuguese (BR), German |
| ADVANCED, SEND WITHOUT REVIEW | OFF by default. ON sends as soon as you let go. A recording that ended in an error is still shown first |
| ADVANCED, MICROPHONE ACCESS | Shows ON or OFF, and OK asks Android |

Setup, SYSTEM, TESTS, REPLY TEST NOTE posts a note with a mic that sends nothing.

## The microphone permission

A `VISOR_NET=0` build does not ask for `RECORD_AUDIO`. Since 2.43 Visor asks at three moments: when you switch VOICE REPLY on, the first time the flyout of a repliable note opens, and when you hold OK without access. During the question the cards step aside so the remote can answer it, then come back. If you refuse, the card says NO MICROPHONE ACCESS and a message names the Setup row. In the wake scene and the screensaver Visor does not ask. If the box shows no dialog:

```
adb shell pm grant com.nokoding.deck android.permission.RECORD_AUDIO
```

Undo: `adb shell pm revoke com.nokoding.deck android.permission.RECORD_AUDIO`. The line is also in SETUP MYSELF and in setup-all.sh (`--only notify`).

## Sounds

Two new sound events play when listening starts and stops: `listen_start` and `listen_stop`. Visor has its own built in tones. A sound pack replaces them with `listen_start.wav` and `listen_stop.wav` (or `.ogg`, `.mp3`), like any other event in [sound-packs.md](sound-packs.md). Keep them short. The start sound plays before the media sound is muted, and the stop sound after it is back.

MUTE GOOGLE BEEP only mutes the media stream, never touches a stream you muted yourself or a fixed volume, unmutes after 2.5 seconds at the latest, and unmutes at the next start if Visor was killed in between.

## Sending

- TV note: Visor fills the RemoteInput and fires the notification's own action. SENT means Android accepted the action, not that the app delivered the message.
- Phone note: the phone is the client and the TV cannot call it, so the reply waits in a queue on the TV until the phone fetches it.
- If the phone did not say it collects replies, the card says UPDATE VISOR LINK TO REPLY. The text stays queued for 1 hour. The queue holds 20 replies, lives in memory only and is lost when Visor restarts.

## Link protocol (additions)

All additions are optional. A phone app that sends none of them works as before. An old TV ignores the new note fields.

Fields of `POST /note`:

| Field | Type | Meaning |
|---|---|---|
| `sub` | string, up to 120 | Server or channel line for the card |
| `canReply` | boolean | The phone can answer this note |
| `replyKey` | string, up to 200 | The phone's name for the reply action. `canReply` counts only with a `replyKey` and an `id` |
| `replyV` | 1 | The phone app fetches replies with the calls below |
| `linkV` | number | 2.43. Visor Link's version code (5 for 1.4) |
| `openV` | 1 | 2.43. The phone app can open an app when the TV asks |
| `noReply` | `"off"` or `"none"` | 2.43. Why a note has no reply: VOICE REPLY is off on the phone, or the notification has no reply action |

When replies wait for a phone, the answers of `POST /note` and `GET /ping` also carry `"replies": n`.

`GET /replies`, with `X-Visor-Token`, lists this phone's waiting replies:

```
{"replies":[{"type":"reply","id":"r1765000000000-1","key":"the note id","action":"the replyKey","text":"on my way","when":1765000000000}]}
```

`POST /replies/ack`, with `X-Visor-Token`:

```
{"v":1,"id":"r1765000000000-1","ok":true}
```

`ok` false means the phone could not send it. Either way the reply leaves the queue. The phone should skip an `id` it already handled.

The card waits 20 seconds for the ack.

### Open requests
Since 2.43.2, when OPEN APP is confirmed and the app can be opened on both sides, the card shows ON PHONE on the left, ON TV on the right and a marker in the middle. It works like a tug of rope: Left moves the marker one step left, Right one step right, and two steps from the middle picks that side. After one Left it takes three Rights to get the TV. Back returns to the flyout. Each step ticks, and pulses a gamepad when HAPTICS is on. Reduce effects moves the marker without easing.

"Both sides" means the app is installed on the TV, and either the note came from a phone with `openV` 1 or a phone has sent a note of the same app with `openV` 1 since Visor started. For a TV note the open request carries the id of that latest phone note, so the phone may open that older chat, or say it could not. This has not been tried. With one side only, OPEN APP opens it directly.

When OPEN APP is used on a phone note whose app is not on the TV, and the note came with `openV` 1, the same queue carries an open request:

```
{"replies":[{"type":"open","v":1,"id":"o1765000000000-2","key":"the note id","pkg":"com.discord","when":1765000000000}]}
```

The phone acks it on `POST /replies/ack` like a reply. `"tap":true` in the ack means the phone did not open the app itself and posted a notification to tap. An open request is dropped after 1 minute. The TV never queues one for a phone that did not send `openV`, so Visor Link 1.3 never sees the new type. The phone side should therefore poll `GET /replies` every second or two for a while after it sends a repliable note.

## Not verified

- Whether a long press of OK reaches Visor as a down and a later up on your remote. If the remote only sends a quick press, it opens the app instead.
- Whether the permission question appears when it is started from the flyout.
- Whether Android 14 lets Visor record while another app is in front and Visor only draws an overlay.
- Whether the box has a speech service, whether it hears the remote's mic, and whether it needs the internet.
- Whether the beep is on the media stream, and what muting it does to a TV volume controlled over HDMI CEC.
- Whether the TV apps post a reply action, and whether they accept the text.
- How the DISCORD card and the listening panel look on a TV, and their frame cost.
- The phone side of the replies. It does not exist yet.
