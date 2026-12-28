# The Visor tutorial

New in 2.9. A short set of full screen lessons that teaches the controls and the features, with a TRY IT step on some of them.

![A tutorial lesson. A rendered preview, not a photo.](images/tutorial.webp)

## Opening it

- The first time Visor starts after you install 2.9, it offers the tutorial by itself, once. Leaving it in any way (EXIT, Back, finishing) means it is not offered again. If you install over an older Visor you get it once too.
- Any time: Setup, SYSTEM, TUTORIAL. It continues at the first lesson you have not seen.
- From a phone: `adb shell am start -n com.nokoding.deck/.HomeActivity --es deck_cmd open_tutorial`

## Reading it from the couch

The text is big on purpose (40 design pixels for the lessons, 84 for the title, 54 for the TRY IT line, on a 1920x1080 screen), because a TV is read from a distance. A very long lesson shrinks a little instead of running into the TRY IT box. The note that a lesson is about a game controller sits at the top next to the lesson number, and the button hints stay on their own line at the bottom, so nothing overlaps.

## Moving through it

- A or OK: next lesson. B, left or L1: the one before. Right or R1: next.
- The chips top right do the same with a pointer, a stick or the D-pad: PREVIOUS, NEXT (FINISH on the last page) and EXIT.
- Back on the remote leaves. So does holding Start and Select for 2 seconds. Nothing behind the tutorial moves or launches while it is open.
- The bar under the text shows which lessons you have seen.

## Map this button to what?
The step draws the onn remote. Move the highlight with the D-pad and press OK to pick a button. You can also press the real button and the highlight jumps to it. The D-pad, OK and Back steer the step, so they do not jump.

The card shows what a short press and a long press do now. OK on LONG PRESS moves to the actions for a long press. Each button gets three or four suggestions, then OTHER for the whole list, app launching included. A choice is saved as a normal remap, the same one Setup, CONTROLS shows. PUT IT BACK restores the button.

Things to know:

- A long press with nothing set for the short press makes the short press do nothing. Android cannot hand a held button back to the system. The card says so when you save.
- System buttons (volume, mute, the assistant, D-pad, OK, Back, Home) stay locked until you accept the warning in Setup, CONTROLS, ADVANCED. Power never changes.
- The four app buttons have no known key code. Pick one and Visor asks you to press it. If nothing happens, the box keeps that button and no app can map it.
- Visor remembers a learned app button only while the tutorial is open. The remap itself is saved.
- With a controller connected, a GAMEPAD drawing is there too. A pad button cannot be remapped on its own, so it becomes a combo: hold L2 and press the button (hold R2 for L2 itself). If a combo already uses the button, the step edits that one. A press of any pad button on the step switches to the pad drawing.
- SKIP goes to the next lesson. DONE shows YOU CAN CHANGE THESE LATER IN SETUP, CONTROLS.

| Button | Suggested actions |
|---|---|
| Input | Visor PS menu, input picker, Visor home, previous app |
| Account switcher | Previous app, recents, Visor Setup, Visor PS menu |
| Settings | Visor PS menu, Visor Setup, Android settings, screenshot |
| TV | Visor home, previous app, play pause, Visor PS menu |
| Channel up | Next track, brightness up, previous app, Visor PS menu |
| Channel down | Previous track, brightness down, play pause, night light |
| Assistant | Visor PS menu, play pause, Visor home, previous app |
| Mute | Play pause, night light, screenshot |
| Volume up | Brightness up, next track, Visor PS menu |
| Volume down | Brightness down, previous track, play pause |
| Up | Visor PS menu, volume up, brightness up |
| Down | Play pause, volume down, brightness down |
| Left | Read as right inside Visor, previous track, previous app |
| Right | Read as left inside Visor, next track, previous app |
| OK | Read as Back inside Visor, Visor PS menu, play pause |
| Back | Read as OK inside Visor, Visor home, previous app |
| Home | Visor home, Visor PS menu, previous app |
| App buttons | Launch an app, Visor PS menu, Visor home, previous app |
| Any other button | Visor PS menu, Visor home, previous app, play pause |
| Pad X or Square | Visor PS menu, screenshot, play pause |
| Pad Y or Triangle | Previous app, recents, Visor home |
| Pad L1 | Previous track, volume down, brightness down |
| Pad R1 | Next track, volume up, brightness up |
| Pad L2 | Play pause, previous app, Visor home |
| Pad R2 | Play pause, next track, Visor PS menu |
| Pad L3 | Mute, play pause, game profile |
| Pad R3 | Exit game, performance mode, screenshot |
| Pad Create | Screenshot, night light, performance mode |
| Pad Options | Visor Setup, Visor PS menu, Visor home |

A long press leaves out the "read as" actions, and a box with no TV inputs leaves out the input picker.

## TRY IT

Some lessons ask you to press something, such as OK, L1, the PS button, or two buttons together (HOLD X THEN PRESS Y). The screen sees the press and shows DONE. While a try step is waiting, the key it wants counts for the step and does not change the page, so you can try OK without skipping the lesson. After DONE the key moves the page again.

Nothing risky can be tried here. The lesson about getting out of trouble (hold Back for 6 seconds, hold the PS button for 4 seconds, RESTORE DISPLAY, RESET ALL REMAPS) has no try step, and says not to try those now.

## The lessons

1. Welcome to Visor. What Visor is and how the tutorial works.
2. Moving around. D-pad, OK, hold OK, Menu, Back.
3. The wheel and the grid. Y, the right stick, L1 and R1.
4. The PS menu. The control center, its sections, L1 and R1.
5. The task manager. The APPS section.
6. Remapping buttons. Setup, CONTROLS, LEARN A BUTTON.
7. Map this button to what? The drawing step below (2.41).
8. Combos. Two buttons together, see [combos.md](combos.md).
9. If something goes wrong. The ways out, see [button-remap.md](button-remap.md) and [game-profiles.md](game-profiles.md).
10. Game profiles.
11. Touchpad volume.
12. Make it yours. Wallpapers, clock seconds, the screensaver and REDUCE EFFECTS.
13. That is it. Where to find this again.

The text is plain data (TutorialModel in the source), checked by tests for length and for the things it must say. Whether each statement is true on the onn box is the same as the feature it describes: the docs of each feature list what could not be checked.

## What could not be checked

- How the lessons read from the couch. Only a design mock exists.
- The 2.41 drawing step on a TV. Which key codes the onn remote really sends, whether the assistant, settings, TV and app buttons reach Visor at all, and how the drawing and highlight look.
- Whether the PS button reaches the tutorial on this box (the PS try step). If the box swallows it, that one step cannot be completed, and NEXT still moves on.

## No try step can trap you
The first press of a key that a TRY IT step waits for counts only for the step. Pressing the same key again moves the page, and A or D-pad right always move it. There is also a SKIP TRY chip that counts the step as done. A test goes through every lesson and checks that pressing R1 over and over always reaches the last page. The escape lesson now says to hold B for 1.5 seconds in the gamepad test.

Since 2.44 the full build has one more lesson, just before the last one, called CASTING since 2.45. It mentions Win+K, and UP and DOWN pick AirPlay's ALWAYS ON, CONTROL CENTER TOGGLE or OFF, OK saves it and RIGHT skips. See [airplay.md](airplay.md) and [miracast.md](miracast.md).
