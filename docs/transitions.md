# Transitions: what plays, when, and in which order

Visor draws these itself on its own screens and overlay window. It never captures what is behind it, with one exception: the screensaver takes one picture of its own drawing for the cross fade out. The timing logic has automatic tests. How it looks and how long your TV panel takes to wake have to be checked on your own TV, with WAKE TEST and SLEEP TEST.

## Styles

| Style | Look | Wake in | Sleep out | Back out |
|---|---|---|---|---|
| FADE | Black to the scene and back | 700 ms | 900 ms | 450 ms |
| CRT | A bright line opens to the picture, and closes to a dot | 700 ms | 800 ms | 700 ms |
| TILES | A grid of tiles in a diagonal wave | 850 ms | 850 ms | 800 ms |
| GLITCH | Slices step sideways and settle | 650 ms | 650 ms | 600 ms |
| MATRIX | Columns of falling rain | 1200 ms | 1200 ms | 1100 ms |
| RANDOM | A new style each time | | | |

Setup → SYSTEM → NOTIFICATIONS has TRANSITION, TRANSITION OUT (SAME AS WAKE or any style) and PREVIEW TRANSITION. FADE is the default. Reduce effects makes every transition instant.

## Wake from a note

1. A note arrives while the screen is off and the app's rule allows a wake. This needs the overlay service.
2. Visor puts up a black full screen window and wakes the box. If the screen is still off after 1.5 seconds it tries once more.
3. Once Android says the screen is on, Visor waits WAKE PANEL DELAY (2 seconds by default), because many TV panels show nothing for a few seconds after a wake. If Android never says so, it goes on after 2.5 seconds.
4. The transition plays and the cards stay for SCENE TIME. A key during the delay starts the transition at once.

## Sleep

When the last card is gone and Visor was the one that woke the TV, and no key was pressed since, the scene leaves in the TRANSITION OUT style. Then Visor waits SLEEP SETTLE (400 ms by default) and locks the screen. Android sends the TV to standby. A key or a new note before the lock cancels the sleep.

## Back

Back in the wake scene plays the leave transition over the app underneath. A second Back finishes at once. Any other key, or a new note, cancels it and keeps the cards. Home, the control center and the game profile prompt have no transition of their own.

## A note while the screensaver runs

The scene comes in over the screensaver and the screensaver's clock fades out. When the cards are done the scene leaves and the clock comes back. See [notifications.md](notifications.md).

## Leaving the screensaver

SCREENSAVER EXIT has CROSS FADE (the default: the screensaver fades straight into the screen behind it), VIA BLACK and CUT. See [screensaver.md](screensaver.md).

The arrows in the card flyout have their own small timing, see [flyout-arrows.md](flyout-arrows.md).
