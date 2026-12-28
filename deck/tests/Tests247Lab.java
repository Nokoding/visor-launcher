package com.nokoding.deck;

/** 2.47 section 6: the short ADB LAB screen. */
final class Tests247Lab {
    private Tests247Lab() {}

    private static void check(boolean ok, String name) { LogicTests.check(ok, name); }

    static void run() {
        LogicTests.section("2.47 ADB LAB");
        check(AdbLabPlan.connect(false, false, false, false, false, false) == AdbLabPlan.NO_CLIENT, "no client");
        check(AdbLabPlan.connect(true, true, false, true, true, true) == AdbLabPlan.ALREADY && AdbLabPlan.connect(true, false, true, true, true, true) == AdbLabPlan.BUSY,
                "connected or busy does nothing");
        check(AdbLabPlan.connect(true, false, false, true, true, true) == AdbLabPlan.USE_PORT, "a port read off the screen goes first");
        check(AdbLabPlan.connect(true, false, false, true, true, false) == AdbLabPlan.RECONNECT, "paired before: reconnect");
        check(AdbLabPlan.connect(true, false, false, false, false, false) == AdbLabPlan.PAIR && AdbLabPlan.connect(true, false, false, false, false, true) == AdbLabPlan.PAIR,
                "never paired: pair");

        check(AdbLabPlan.status(true, true, "10.0.0.2:5555", AdbPairFlow.IDLE, false, false, true).equals("CONNECTED TO 10.0.0.2:5555"), "connected");
        check(AdbLabPlan.status(true, false, "", AdbPairFlow.WAIT_DIALOG, false, false, false).equals(AdbLabPlan.PAIRING_PRESS), "the one thing to press");
        check(AdbLabPlan.status(true, false, "", AdbPairFlow.WAIT_SERVICE, false, false, false).equals(AdbLabPlan.PAIRING_SERVICE)
                && AdbLabPlan.status(true, false, "", AdbPairFlow.FINISHED, true, false, false).equals(AdbLabPlan.PAIRING_WORK)
                && AdbLabPlan.status(true, false, "", AdbPairFlow.IDLE, false, true, true).equals(AdbLabPlan.CONNECTING), "while working");
        check(AdbLabPlan.status(true, false, "", AdbPairFlow.STOPPED, false, false, true).equals(AdbLabPlan.OFF)
                && AdbLabPlan.status(true, false, "", AdbPairFlow.IDLE, false, false, false).equals(AdbLabPlan.NEVER)
                && AdbLabPlan.status(false, false, "", AdbPairFlow.IDLE, false, false, false).equals(AdbResult.NEEDS_CLIENT), "the next step");

        check(AdbLabPlan.setup(true, true, false, false) == AdbLabPlan.RUN_LIST && AdbLabPlan.setup(true, false, true, false) == AdbLabPlan.GRANT_ONLY
                && AdbLabPlan.setup(false, false, true, false) == AdbLabPlan.GRANT_ONLY && AdbLabPlan.setup(true, false, false, false) == AdbLabPlan.NEED_CONNECT
                && AdbLabPlan.setup(true, true, true, true) == AdbLabPlan.RUNNING, "setup does what it can");

        String home = Tests247Notes.source("HomeActivity.java"), runner = Tests247Notes.source("AdbSetupRunner.java");
        if (home == null || runner == null) return;
        int a = home.indexOf("private void openAdbHome("), b = home.indexOf("private void openAdbLab(");
        check(a > 0 && b > a, "the short screen comes first");
        String screen = home.substring(a, b);
        String[] rows = {"STATUS", "CONNECT", "SETUP MYSELF", "DEFAULT HOME APP", "ALLOWED PHONES", "LAST RESULT", "ADVANCED"};
        int at = 0, count = 0;
        boolean order = true;
        for (String r : rows) {
            int i = screen.indexOf("new Panel.Row(\"" + r + "\")");
            order &= i > at;
            at = i;
            String help = RowHelp.of("adblab", r);
            order &= help != null && help.length() >= 12 && help.length() <= 150;
        }
        for (int i = screen.indexOf("new Panel.Row("); i >= 0; i = screen.indexOf("new Panel.Row(", i + 1)) count++;
        check(order && count == rows.length, "seven rows, in order, each with a help line");
        check(home.contains("openAdbHome(null)") && screen.contains("openAdbLab(0, null)"), "Setup opens the short screen and ADVANCED the rest");
        String full = home.substring(b);
        check(!full.substring(0, full.indexOf("static final String[] PS_FILTERS")).contains("new Panel.Row(\"CONNECT\")"), "CONNECT is on one screen only");
        check(runner.contains("grantAfter && SelfGrantRunner.holds(app)") && home.contains("AdbSetupRunner.start(this, true)"), "SETUP MYSELF also grants");
    }
}
