package com.nokoding.deck;

/** 2.62: finds the mouse and keyboard by name, the way PhoneAdbDoors does. Null in the public build. */
final class PointerDoors {
    private PointerDoors() {}

    private static boolean tried;
    private static PointerDoor door;

    static synchronized PointerDoor get() {
        if (!tried) {
            tried = true;
            try {
                door = (PointerDoor) Class.forName("com.nokoding.deck.VmkServe").getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | RuntimeException notInThisBuild) {
                door = null;
            }
        }
        return door;
    }
}
