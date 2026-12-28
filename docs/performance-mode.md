# Performance mode and EXIT GAME

New in 2.12. When a game starts, Visor closes what runs in the background, so the game has more RAM and CPU. The control center has an EXIT GAME tile to leave the game and close it.

## What it does

Since 2.36 performance mode, CLOSE BACKGROUND NOW and EXIT GAME use the same close as CLOSE ALL BACKGROUND in the control center ([task-manager.md](task-manager.md)). With Visor's ADB client connected, or able to reconnect, the running apps are force stopped and only the ones that are really gone are counted. Without it Android is only asked to end background processes (`killBackgroundProcesses`) and no number is claimed.

A force stopped app sends no notifications, plays nothing and runs no alarms until you open it again. Put apps you want to keep alive, such as a chat or music app, on the protect list.

Never closed: Visor, the home app, the game itself, and the apps on the protect list (Setup, APPS AND GAMES, ADVANCED, PROTECTED APPS, and an app's PROTECT FROM CLOSE ALL).

It runs when:

- you start the app from Visor, or
- the overlay service sees it come to the front (a game started another way), if the overlay service is on ([ps-menu.md](ps-menu.md)).

The same app starting again within 30 seconds does not close everything a second time.

## Settings

Setup, APPS AND GAMES, PERFORMANCE MODE.

| Row | What it does |
|---|---|
| MODE | OFF (default). GAMES acts for apps that Android marks as games. CHOSEN APPS acts only for apps you pick |
| CHOSEN APPS | Turn it on for single apps, for games that Android does not mark as games |
| CLOSE BACKGROUND NOW | Does the same close right away, after you press OK again |
| ABOUT PERFORMANCE MODE | The short explanation |

The control center's APPS section has a PERFORMANCE MODE toggle that switches between OFF and GAMES.

## EXIT GAME

The control center's QUICK section has an EXIT GAME tile. Press the PS button over the game, pick EXIT GAME: Visor's home comes to the front, which sends the game to the background, and about a second and a half later it is closed. Inside Visor the tile closes the game that performance mode remembers. The tile is greyed when no game is known.

From your phone, when a game is on screen: `adb shell am start -n com.nokoding.deck/.HomeActivity --es deck_cmd exit_game`.

## What you see afterwards
Visor reads the free RAM before it closes the apps and again about two seconds later, and shows a line such as FREE RAM 410 -> 560 MB (+150 MB). The same line stays in Setup, APPS AND GAMES, PERFORMANCE MODE, LAST RESULT. If nothing big was running, it says NO REAL CHANGE. If Android starts apps again by itself, it says so. This is the honest answer to "did it help": on a box with 1.4 GB, a few apps may free only a little, and Android keeps some apps alive on purpose. 2.16 also tries every launchable app, not only the recent ones.

## Remap actions

EXIT GAME and TOGGLE PERFORMANCE MODE can be given to a button or a combo (Setup, CONTROLS). EXIT GAME needs the overlay service when a game is in front, so Visor knows which app it is.

## The apps it closes

The list comes from Android's usage history, so it needs the usage access grant ([adb-commands.md](adb-commands.md), Usage access). Without it, Visor uses its own list of recent launches, which is shorter.

## What it cannot do

- It leaves the app on screen and the parts the box needs alone (keyboard, accessibility services, notification readers, the screensaver). Without the ADB client it only ends background and cached processes.
- Android may start some of them again by itself, so the gain varies. Apps that were closed start again when you open them, which takes a moment. That is the price of the free memory.
- It does not help a game that is slow because of the GPU. For that see [game-profiles.md](game-profiles.md).

## What could not be checked

Nothing in 2.12 has run on a TV. In particular: whether the overlay service sees a game come to the front fast enough, how much memory the close frees on a 1.4 GB box, whether Android restarts the closed apps at once, and whether the game really is gone after EXIT GAME.
