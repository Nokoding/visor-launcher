# One controller for a PS5 and the TV

A DualSense can remember up to four devices. You switch between them with buttons on the controller. The memory is in the controller itself, so Visor cannot switch it for you.

**Not tried by us yet:** the steps come from [Sony's guide](https://www.playstation.com/en-us/support/hardware/pair-dualsense-controller-bluetooth/). We have no PS5, so testers are checking them with Visor right now.

## You need

- A DualSense or DualSense Edge. An older DualShock 4 does not have these four places, so it has to be paired again each time.
- A PS5 with current system software, and a USB cable that carries data.
- Visor on the TV.

## 1. Update the controller

1. On the PS5, update the system software: Settings → System → System Software.
2. Connect the controller to the PS5 with the cable.
3. Open Settings → Accessories → Controller (General) → DualSense Wireless Controller Device Software, and install an update if there is one.

The four places came with an update in September 2025. A controller without it remembers one device only, and pairing it with the TV makes it forget the PS5.

## 2. Pair it with the PS5

1. With the cable in, press the PS button. The controller takes the next free place for the PS5.
2. Pull out the cable and check that the controller still works on the PS5.

## 3. Pair it with the TV

1. If the TV already lists this controller, remove it there first: Settings → Remotes & Accessories, choose it, then Forget.
2. Hold the PS button until the controller's lights go out. The cable must be out.
3. Hold **circle and the PS button** for more than 5 seconds, until the lights flash twice. That is place 2.
4. On the TV open Settings → Remotes & Accessories, add an accessory and choose the controller.

If the PS5 stops answering later, it was probably in place 2 itself. Pair the PS5 again with the cable, then pair the TV on **square and the PS button** (place 4).

## 4. Switch between them

Turn on the device you want first. Then hold both buttons for about 3 seconds and let go when the lights blink. Holding for more than 5 seconds starts pairing instead.

| Place | Hold | Lights |
|---|---|---|
| 1 | PS button and triangle | One |
| 2 | PS button and circle | Two |
| 3 | PS button and cross | Three |
| 4 | PS button and square | Four |

The first device paired takes place 1. If that was your PS5, triangle goes to the PS5 and circle goes to the TV. If triangle does nothing, try the others.

## 5. Turn off the PS5

While the controller is connected to the TV, the PS5 does not hear it. The PS button alone goes to the device you used last.

1. Switch back to the PS5: hold the PS button and triangle for about 3 seconds.
2. Press the PS button, open Power and turn the PS5 off or put it in rest mode.
3. Switch to the TV: hold the PS button and circle for about 3 seconds.

No controller at hand? The power button on the PS5 works too.

## For testers

Go through these with Visor on the TV, then [send the short report](https://github.com/Nokoding/visor-launcher/issues/new?template=controller_test.yml). You need a free GitHub account, and the report is public.

1. **TV to PS5.** PS5 on, controller on the TV. Hold PS and triangle. Does the PS5 answer?
2. **Turn it off.** Can you now turn the PS5 off with the controller?
3. **PS5 to TV.** Hold PS and circle. Does the controller work in Visor again, without pairing?
4. **PS5 asleep.** PS5 in rest mode, controller on the TV. Hold PS and triangle. Does the PS5 wake up?
5. **Visor's menu.** Does Visor's menu open on the TV while you hold the buttons? Does it get in the way?
6. **PS button after a break.** Turn the controller off, press only the PS button. Which device does it go to?
7. **Three times.** Switch back and forth three times. Does it work each time?
