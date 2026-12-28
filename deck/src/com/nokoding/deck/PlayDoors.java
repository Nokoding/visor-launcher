package com.nokoding.deck;

/** 2.63: finds PLAY ON TV by name, the way PointerDoors does. Null in the public build. */
final class PlayDoors {
    private PlayDoors() {}

    private static boolean tried;
    private static PlayDoor door;

    static synchronized PlayDoor get() {
        if (!tried) {
            tried = true;
            try {
                door = (PlayDoor) Class.forName("com.nokoding.deck.PtvServe").getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | RuntimeException notInThisBuild) {
                door = null;
            }
        }
        return door;
    }
}
