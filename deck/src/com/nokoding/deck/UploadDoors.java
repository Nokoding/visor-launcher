package com.nokoding.deck;

/** 2.50: finds the zip route by name, the way AdbBridgeLoader finds the adb client. Null in the public build. */
final class UploadDoors {
    private UploadDoors() {}

    private static boolean tried;
    private static UploadDoor door;

    static synchronized UploadDoor get() {
        if (!tried) {
            tried = true;
            try {
                door = (UploadDoor) Class.forName("com.nokoding.deck.ZipServe").getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | RuntimeException notInThisBuild) {
                door = null;
            }
        }
        return door;
    }
}
