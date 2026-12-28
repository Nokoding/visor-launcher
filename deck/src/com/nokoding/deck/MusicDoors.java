package com.nokoding.deck;

/** 2.54: finds phone music by name, the way UploadDoors does. Null in the public build. */
final class MusicDoors {
    private MusicDoors() {}

    private static boolean tried;
    private static MusicDoor door;

    static synchronized MusicDoor get() {
        if (!tried) {
            tried = true;
            try {
                door = (MusicDoor) Class.forName("com.nokoding.deck.PhoneMusicServe").getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | RuntimeException notInThisBuild) {
                door = null;
            }
        }
        return door;
    }
}
