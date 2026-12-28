package com.nokoding.deck;

/** 2.35: the control center's WIFI and BLUETOOTH tiles over adb, the decisions. Pure Java. */
final class RadioPlan {
    private RadioPlan() {}

    static final int WIFI = 0, BLUETOOTH = 1;
    static final int UNKNOWN = -1, OFF = 0, ON = 1;
    static final int CHECKS = 8;
    static final long CHECK_MS = 500;

    interface State { int read(); }

    static String name(int radio) { return radio == WIFI ? "WIFI" : "BLUETOOTH"; }

    /** Android's wifi_on and bluetooth_on global settings: 1 and 2 mean on, 0 off, 3 (Wi-Fi) off by airplane mode. */
    static int fromSetting(int v) {
        if (v == 1 || v == 2) return ON;
        if (v == 0 || v == 3) return OFF;
        return UNKNOWN;
    }

    /** The lines to try, in order. */
    static String[] commands(int radio, boolean on) {
        String v = on ? "enable" : "disable";
        if (radio == WIFI) return new String[]{"svc wifi " + v};
        return new String[]{"cmd bluetooth_manager " + v, "svc bluetooth " + v};
    }

    /**
     * Runs the lines and then reads the state, because switching Wi-Fi off also drops the adb connection, so the shell
     * answer alone cannot be trusted. The next line is only tried when the one before failed.
     */
    static String run(int radio, boolean on, CloseAll.Shell shell, State state, CloseAll.Pause pause) {
        boolean sent = false;
        for (String c : commands(radio, on)) {
            AdbResult r = shell.run(c);
            if (r != null && r.isOk()) { sent = true; break; }
        }
        int want = on ? ON : OFF, now = UNKNOWN;
        for (int i = 0; i < CHECKS; i++) {
            now = state.read();
            if (now == want) return name(radio) + (on ? " ON" : " OFF");
            if (now == UNKNOWN) break;
            pause.sleep(CHECK_MS);
        }
        if (now == UNKNOWN) return sent ? "SENT, CANNOT READ THE STATE" : "ADB COULD NOT SWITCH " + name(radio);
        return name(radio) + " DID NOT CHANGE";
    }
}
