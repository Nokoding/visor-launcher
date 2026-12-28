# Flyout arrows (2.34, reworked in 2.37)

Since 2.40 the flyout is the only action style (CLASSIC is gone). A remote opens it with the expand key, a gamepad with the PS button (or A on Visor home, the screensaver and the scene). The actions are arrows drawn outside the card edge. Press a direction to preview it, press the same direction again to do it, another direction moves the preview, Back cancels, OK opens the app. The remote, the gamepad D-pad and the left stick drive the same state machine (NoteFlyout). On a gamepad A confirms the previewed direction (or opens the app), B cancels, and L1 and R1 move to another note. Holding Up or Down for 0.45 seconds also moves to another note.

## What it looks like

- Up to four arrows, one per direction, all the same size. Each is a flat bar (96 units long, 3.75 thick) and a chevron beyond it with a gap. The chevron is as wide as the bar and its open ends are cut flat. The unit is the card height over 150.
- A dark veil over the card, with the note still readable underneath and one big line in the middle. It says PICK A DIRECTION, then the name of the previewed action. Changes cross fade in 200 ms.
- The card itself tilts toward the previewed direction and goes flat again on cancel.
- There are no labels under the arrows and no key glyph in the middle.

## When it shows

The arrows fade in and drift outward the moment the flyout opens, over 450 ms (ease out cubic), the chevrons 40 ms behind. They end at 75 percent opacity and the previewed one goes to full. When the flyout closes they fade out and drift back over 200 ms. With Reduce effects they appear and leave at once, the text swaps at once and the card does not tilt or glide.

## In the control center list
OK on a note in the NOTIFICATIONS list opens the same flyout in the middle of the screen, over the menu: the same four actions, the same two presses, and hold OK to reply by voice on a note that can take one. A short OK opens the app. Back closes the flyout and the list is where you left it. After DISMISS the row leaves the list. After a reply is sent the note stays. A pointer click cancels the flyout. The list still deletes with Left, Right or Square while no flyout is open.

## Screen edges

An arrow needs about 59 units beyond the card edge and a toast sits closer to the screen edge than that. The card moves inward to make room and goes back when the flyout closes. If a card is too big for that, all four arrows shrink together. One arrow is never shrunk or hidden alone.

## Choosing the actions

Setup, SYSTEM, NOTIFICATIONS, ADVANCED: FLYOUT UP, FLYOUT DOWN, FLYOUT LEFT and FLYOUT RIGHT each pick OPEN APP, DISMISS, MUTE 1 H, APP MENU or NOTHING. The defaults are Up opens, Down dismisses, Left mutes for 1 hour, Right shows the app menu. A direction set to NOTHING has no arrow and ignores the key. The mute length is always 1 hour.

FLYOUT ARROWS (on the normal NOTIFICATIONS screen): ON (default) draws the arrows and the middle line. OFF keeps the four pills inside the card, named after the chosen actions.

## Code

- FlyoutArrowPlan: geometry, the nudge inward, the common size, colour. Pure Java.
- FlyoutArrowTiming: fade in, chevron lag, leaving, Reduce effects. Pure Java.
- FlyoutMap: the choices. CrossText: the middle line. Both pure Java.
- NoteView: stepFly (tilt and nudge springs), pushFly, drawFlyCard, drawArrows.

## Verified and not verified

Unit tested: the numbers, the mapping, the nudge and size, the timing on a fake clock, the choices, the text fade and the wiring. Not run on a TV: how it looks, how strong the tilt is and whether it leans the expected way, the readability of the note under the veil, and the frame cost. With stacked toasts the DOWN arrow of the top card can sit over the card below it. When the last card is dismissed the overlay window may go before the arrows finish fading.
