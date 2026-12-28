package com.nokoding.deck;

/** 2.64: finds IPHONE AND IPAD ALERTS by name, the way PointerDoors does. Null in the public build. */
final class IosDoors {
    private IosDoors() {}

    private static boolean tried;
    private static IosDoor door;

    static synchronized IosDoor get() {
        if (!tried) {
            tried = true;
            try {
                door = (IosDoor) Class.forName("com.nokoding.deck.AncsKeep").getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | RuntimeException notInThisBuild) {
                door = null;
            }
        }
        return door;
    }
}
