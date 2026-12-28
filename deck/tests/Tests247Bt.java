package com.nokoding.deck;

import java.util.Arrays;
import java.util.List;

/** 2.47 section 5: the Bluetooth tile. */
final class Tests247Bt {
    private Tests247Bt() {}

    private static void check(boolean ok, String name) { LogicTests.check(ok, name); }

    private static BtPlan.Dev dev(String n, int k) { return new BtPlan.Dev(n, k); }

    static void run() {
        LogicTests.section("2.47 the Bluetooth tile");
        check(BtPlan.ofClass(0x0400, 0x0418, "WH-1000XM4") == BtPlan.HEADPHONES && BtPlan.ofClass(0x0400, 0x0414, "JBL Flip") == BtPlan.SPEAKER, "audio by class");
        check(BtPlan.ofClass(0x0500, 0x0508, "Wireless Controller") == BtPlan.GAMEPAD && BtPlan.ofClass(0x0500, 0x050C, "TV RC") == BtPlan.REMOTE
                && BtPlan.ofClass(0x0500, 0x0540, "K380") == BtPlan.KEYBOARD, "peripherals by class");
        check(BtPlan.ofClass(0x1F00, 0x1F00, "Galaxy Buds") == BtPlan.HEADPHONES && BtPlan.ofClass(0, 0, "thing") == BtPlan.OTHER, "else by name");
        check(BtPlan.ofInput(true, false, "x") == BtPlan.GAMEPAD && BtPlan.ofInput(false, false, "onn Remote") == BtPlan.REMOTE
                && BtPlan.ofInput(false, true, "K380") == BtPlan.KEYBOARD && BtPlan.ofInput(false, false, "BT123") == BtPlan.REMOTE, "input devices");

        List<BtPlan.Dev> all = BtPlan.list();
        check(BtPlan.text(all, false).equals("NOTHING CONNECTED") && BtPlan.text(all, true).equals("HOLD OK FOR NAMES") && BtPlan.icons(all) == null, "none");
        BtPlan.merge(all, Arrays.asList(dev("Wireless Controller", BtPlan.GAMEPAD), dev("Wireless Controller Touchpad", BtPlan.REMOTE)));
        check(all.size() == 1 && BtPlan.text(all, true).equals("Wireless Controller") && BtPlan.icons(all) == null, "one device is named, its parts are not counted");
        BtPlan.merge(all, Arrays.asList(dev("Pixel Buds", BtPlan.HEADPHONES), dev("wireless controller", BtPlan.GAMEPAD)));
        check(all.size() == 2 && BtPlan.text(all, false).isEmpty() && Arrays.equals(BtPlan.icons(all), new int[]{BtPlan.GAMEPAD, BtPlan.HEADPHONES}), "several show icons");
        for (int i = 0; i < 6; i++) BtPlan.merge(all, Arrays.asList(dev("Other " + i, BtPlan.OTHER)));
        check(BtPlan.icons(all).length == BtPlan.MAX_ICONS, "at most four icons");

        String mf = Tests247Notes.source("../../../../AndroidManifest.xml"), host = Tests247Notes.source("BtHost.java");
        if (mf != null && host != null) {
            int a = mf.indexOf("BLUETOOTH_CONNECT\" />"), begin = mf.lastIndexOf("VISOR_NET:BEGIN", a);
            check(a > 0 && begin >= 0 && mf.lastIndexOf("VISOR_NET:END", a) < begin && mf.indexOf("VISOR_NET:END", a) > a, "BLUETOOTH_CONNECT is in the private block");
            check(!mf.contains("ACCESS_FINE_LOCATION") && !mf.contains("ACCESS_COARSE_LOCATION") && mf.contains("BLUETOOTH_SCAN\" android:usesPermissionFlags=\"neverForLocation\""), "no location, and 2.61 scanning says so");
            check(!host.contains("postDelayed(this"), "no polling");
        }
    }
}
