package com.nokoding.deck;

/**
 * 2.31 brightness settings as plain values, with every value held in its range. Pure Java: the Android side gives a
 * Src that reads the preferences. Bad or missing values fall back to the defaults.
 */
final class DimConfig {
    static final String K_LEVEL = "dimLevel", K_FLOOR = "dimFloor", K_IDLE_TIME = "dimIdleTime", K_IDLE_LEVEL = "dimIdleLevel",
            K_METHOD = "dimMethod", K_NIGHT = "dimNight", K_NIGHT_STR = "dimNightStr", K_NIGHT_METHOD = "dimNightMethod",
            K_SCHED = "dimSched", K_START = "dimStart", K_END = "dimEnd", K_SCHED_LAST = "dimSchedLast",
            K_KEY = "dimKey", K_STICK = "dimStick", K_INVERT = "dimInv", K_EXTRA_OWNED = "dimExtraOwned", K_NIGHT_OWNED = "dimNightOwned",
            K_UNDIM = "dimUndim",
            // 2.59
            K_WARMTH = "dimWarmK", K_WAY = "dimNightWay", K_TESTED = "dimNightOk", K_OFFERED = "dimNightOffered",
            K_BED = "dimBed", K_BED_K = "dimBedK", K_BY_HAND = "dimNightByHand", K_MATRIX_BOOT = "dimMatrixBoot",
            // 2.60. K_TESTED has a new name on purpose: an old yes did not know the GPU ways, so the test is run again
            K_BOOST = "dimNightBoost", K_GPU = "dimGpuFix", K_GPU_BOOT = "dimGpuBoot";

    static final int METHOD_OVERLAY = 0, METHOD_EXTRA = 1;
    static final String[] METHOD_NAMES = {"OVERLAY", "EXTRA DIM (TRY)"};
    static final int KEY_DEFAULT = 103;   // KEYCODE_BUTTON_R1

    interface Src {
        int getInt(String key, int def);
        boolean getBoolean(String key, boolean def);
    }

    int level = DimMath.LEVEL_MAX, floor = DimMath.FLOOR_DEFAULT, idleTime = DimIdle.TIME_DEFAULT, idleLevel = DimMath.IDLE_LEVEL_DEFAULT,
            method = METHOD_OVERLAY, warmK = NightColor.WARM_DEFAULT, nightWay = NightLadder.AUTO, nightTested, nightBoost, bed = -1, bedK = NightColor.BED_DEFAULT,
            startMin = DimSchedule.START_DEFAULT, endMin = DimSchedule.END_DEFAULT, holdKey = KEY_DEFAULT, stickMode = DimStick.SPIN,
            undim = LookPlan.CASTING;
    boolean night, schedule, schedLast, invert, byHand = true, offered;

    /** Reads and fixes every value. The saved level is also held to the saved floor (the safety rule). */
    static DimConfig load(Src s) {
        DimConfig c = new DimConfig();
        if (s == null) return c;
        c.floor = DimMath.floor(s.getInt(K_FLOOR, DimMath.FLOOR_DEFAULT));
        c.level = DimMath.safeStart(s.getInt(K_LEVEL, DimMath.LEVEL_MAX), c.floor);
        c.idleTime = DimIdle.clampIndex(s.getInt(K_IDLE_TIME, DimIdle.TIME_DEFAULT));
        c.idleLevel = DimMath.IDLE_LEVELS[DimMath.idleLevelIndex(s.getInt(K_IDLE_LEVEL, DimMath.IDLE_LEVEL_DEFAULT))];
        c.undim = LookPlan.mode(s.getInt(K_UNDIM, LookPlan.CASTING));
        int m = s.getInt(K_METHOD, METHOD_OVERLAY);
        c.method = m == METHOD_EXTRA ? METHOD_EXTRA : METHOD_OVERLAY;
        c.night = s.getBoolean(K_NIGHT, false);
        // 2.59, with the strength and method of older versions moved over (K_NIGHT_STR and K_NIGHT_METHOD are only read)
        c.warmK = NightLadder.warmth(s.getInt(K_WARMTH, 0), s.getInt(K_NIGHT_STR, -1));
        c.nightWay = NightLadder.wayFrom(s.getInt(K_WAY, -1), s.getInt(K_NIGHT_METHOD, 0));
        c.nightTested = NightLadder.tested(s.getInt(K_TESTED, 0));
        c.nightBoost = NightColor.boostIndex(s.getInt(K_BOOST, 0));
        c.bed = NightPlan.BED_TIMES[NightPlan.bedIndex(s.getInt(K_BED, -1))];
        c.bedK = NightColor.kelvinOfStep(NightColor.stepOfKelvin(s.getInt(K_BED_K, NightColor.BED_DEFAULT)));
        c.byHand = s.getBoolean(K_BY_HAND, true);
        c.offered = s.getBoolean(K_OFFERED, false);
        c.schedule = s.getBoolean(K_SCHED, false);
        c.startMin = DimSchedule.STARTS[DimSchedule.nearest(DimSchedule.STARTS, s.getInt(K_START, DimSchedule.START_DEFAULT))];
        c.endMin = DimSchedule.ENDS[DimSchedule.nearest(DimSchedule.ENDS, s.getInt(K_END, DimSchedule.END_DEFAULT))];
        c.schedLast = s.getBoolean(K_SCHED_LAST, false);
        int k = s.getInt(K_KEY, KEY_DEFAULT);
        c.holdKey = k == 0 ? 0 : (TouchVol.validHoldKey(k) ? k : KEY_DEFAULT);   // 0 is OFF
        c.stickMode = s.getInt(K_STICK, DimStick.SPIN) == DimStick.UPDOWN ? DimStick.UPDOWN : DimStick.SPIN;
        c.invert = s.getBoolean(K_INVERT, false);
        return c;
    }
}
