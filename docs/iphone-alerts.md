# iPhone and iPad alerts on the TV

An app on an iPhone or iPad cannot read other apps' notifications, so Visor Link cannot send them the way it does on Android. A watch can: Apple lets a paired Bluetooth accessory read them (Apple Notification Center Service, ANCS). Since 2.64 Visor can be that accessory and show the alerts as ordinary Visor notes. Full build only, Android 12 and newer.

Alerts were seen working on one box with an iPad. The setup screen, the background link and reconnecting have had little testing.

## Set it up

On the TV: Setup → SYSTEM → PHONE LINK → IPHONE AND IPAD ALERTS → PAIR AN IPHONE OR IPAD.

The screen shows one step at a time, with a drawing of what to tap, and moves on by itself:

1. Let Visor use Bluetooth (only if it has not been allowed yet).
2. Turn Bluetooth on (only if it is off).
3. On the iPhone or iPad, open Settings → Bluetooth and tap the TV's name.
4. Check the numbers match and tap Pair on both.
5. Switch on Share System Notifications behind the i next to the TV, or tap Allow if it asks.
6. Get any notification, such as a message or an email to yourself. Newer iPhones do not send clock alerts over Bluetooth, so a timer proves nothing. When the alert shows on the TV, the alerts are on.

PICK FROM A LIST INSTEAD is the other way: the TV searches for the iPhone or iPad while its Bluetooth settings are open. On the test TV this made a classic Bluetooth pairing where Apple's alert service was missing, so use it only if the first way fails. A classic link cannot stay on in the background, and the screen says to pair again.

### Old pairing

If the TV already holds a pairing with a device that has iPhone or iPad in its name, and it is not the one this feature uses, the screen says to forget it first:

- iPad or iPhone: Settings → Bluetooth → i → Forget This Device.
- TV: Settings → Remotes & Accessories.

## How it behaves

- New alerts only. iOS sends its old alerts again on every connect, and the TV leaves them out. An alert that arrives while the link is down is not shown later.
- They are ordinary notes: the same cards, sounds, DO NOT DISTURB, per app rules, list and flyout. An app from the iPhone has its own rule, and starts with NEVER WAKE.
- A silent alert shows with no sound and does not wake the TV.
- When the alert is cleared on the iPhone, the card goes on the TV too.
- An incoming call shows as a card that stays until the call ends. It cannot be answered from the TV.
- OPEN APP and voice reply do not work for these.
- If the same title and text, or the same app with the same words, came from the Android phone or the TV in the last 15 seconds, the second one is dropped. This only applies where one of the two is the iPhone or iPad.

## The link

- Only the paired device may connect. Controllers and the remote are ignored.
- While it is not connected, the TV advertises over Bluetooth LE: often for the first minute, then in low power. It also leaves one quiet connect request open. Failed tries wait 2, 5, 15, 30 and then 60 seconds.
- It comes back after a reboot, after Bluetooth goes off and on, and when the phone comes back in range.
- No searching, no polling and no wake lock. Visor's quiet keep alive service runs while the alerts are on, with or without PHONE LINK.
- The setup screen and the background link never run at the same time.
- While advertising, the TV shows in other people's Bluetooth lists. It says it is a keyboard, because iOS lists few other kinds. It never types.

## The test

Setup → SYSTEM → PHONE LINK → DIAGNOSTICS → IPHONE ALERTS TEST runs the same steps and keeps a result line, for example WORKS OVER BLUETOOTH LE, 3 ALERTS, or NOT FOUND: APPLE'S ALERT SERVICE, OVER CLASSIC BLUETOOTH, CODE 3. The same line goes to LINK LOG. It does not switch the alerts on by itself.

| Code | Meaning |
|---|---|
| 1 | Pairing did not finish |
| 2 | Paired, but no link opened, neither Bluetooth LE nor classic |
| 3 | Connected, but Apple's alert service is not there. The share switch is off, or this device does not offer it |
| 4 | The service is there, but reading was refused |
| 5 | The link broke |
| 6 | Bluetooth is off on the TV |

## Privacy

What an alert says goes into the same memory only list as every other note. It is never written to a log, a setting or a file, and NOTIFICATION LAB shows where an alert came from without its words. Device names are not logged. Visor keeps the paired device's Bluetooth address so only it may connect.

## Permissions over adb

The setup screen asks for them itself. If that window does not show:

```
adb shell pm grant com.nokoding.deck android.permission.BLUETOOTH_CONNECT
adb shell pm grant com.nokoding.deck android.permission.BLUETOOTH_SCAN
adb shell pm grant com.nokoding.deck android.permission.BLUETOOTH_ADVERTISE
```

Written from Apple's specification. CatConnect (kmod-midori, MIT) showed that the way over an ordinary pairing works on Android phones. None of its code is used.

## Visor Link's own test alert
Visor's rules drop nothing about it: a team id on the app id, an empty app name and the twin filter are all fine. One thing could lose it. Visor Link sends the test under the same name every time, so from the second time on the iPhone or iPad may report it as "changed" and not as "new", and Visor left changes out. Visor 2.67 shows changes from Visor Link. This is read from the code, not seen on the device. LINK LOG now says AN ALERT FROM VISOR LINK ARRIVED. No such line means the iPad never sent it, most likely because Visor Link was the app on screen.
