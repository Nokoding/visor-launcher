package com.nokoding.deck;

/** 2.53: finds the one tap routes by name, the way UploadDoors does. Null in the public build. */
final class PhoneAdbDoors {
    private PhoneAdbDoors() {}

    private static boolean tried;
    private static PhoneAdbDoor door;

    static synchronized PhoneAdbDoor get() {
        if (!tried) {
            tried = true;
            try {
                door = (PhoneAdbDoor) Class.forName("com.nokoding.deck.TvAdbServe").getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | RuntimeException notInThisBuild) {
                door = null;
            }
        }
        return door;
    }

    private static boolean triedSpot;
    private static PhoneAdbDoor spot;

    /** 2.55: the Spotify sign in's routes (SpotServe), the same shape of door. */
    static synchronized PhoneAdbDoor spot() {
        if (!triedSpot) {
            triedSpot = true;
            try {
                spot = (PhoneAdbDoor) Class.forName("com.nokoding.deck.SpotServe").getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | RuntimeException notInThisBuild) {
                spot = null;
            }
        }
        return spot;
    }
}
