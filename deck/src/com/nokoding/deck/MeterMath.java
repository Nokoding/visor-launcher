package com.nokoding.deck;

/** 2.37: the arithmetic of the resource meters (home stats panel and control center). Pure Java, no allocation. */
final class MeterMath {
    private MeterMath() {}

    /** temperature() result for a reading that makes no sense. */
    static final int NO_TEMP = Integer.MIN_VALUE;

    /**
     * Reads the first line of /proc/stat ("cpu  user nice system idle iowait ...").
     * @param out out[0] gets the total time, out[1] the idle time (idle and iowait)
     * @return false when the bytes are not that line
     */
    static boolean cpuTimes(byte[] b, int n, long[] out) {
        if (b == null || n < 8 || n > b.length || b[0] != 'c' || b[1] != 'p' || b[2] != 'u') return false;
        long total = 0, idle = 0;
        int field = 0, i = 3;
        while (i < n && b[i] != '\n') {
            while (i < n && b[i] == ' ') i++;
            long v = 0;
            boolean any = false;
            while (i < n && b[i] >= '0' && b[i] <= '9') { v = v * 10 + (b[i] - '0'); i++; any = true; }
            if (!any) break;
            total += v;
            if (field == 3 || field == 4) idle += v;
            field++;
        }
        if (field < 4) return false;
        out[0] = total;
        out[1] = idle;
        return true;
    }

    /** Busy share 0..1 between two readings, or -1 when there is no earlier one or time did not move. */
    static float cpuBusy(long lastTotal, long lastIdle, long total, long idle) {
        if (lastTotal < 0 || total <= lastTotal) return -1f;
        return KnobMath.clamp(1f - (idle - lastIdle) / (float) (total - lastTotal));
    }

    /** Deck's own share of all cores over dtMs, or -1 when it can't be told. */
    static float ownCpu(long lastCpuMs, long cpuMs, long dtMs, int cores) {
        if (lastCpuMs < 0 || cpuMs < lastCpuMs || dtMs <= 0 || cores <= 0) return -1f;
        return KnobMath.clamp((cpuMs - lastCpuMs) / (float) (dtMs * cores));
    }

    /** A thermal zone value (millidegrees or degrees) in whole degrees C, or NO_TEMP when it is not between 1 and 125. */
    static int temperature(long raw) {
        long c = raw > 1000 ? Math.round(raw / 1000.0) : raw;
        return c >= 1 && c <= 125 ? (int) c : NO_TEMP;
    }

    /** The number at the start of a small file such as a thermal zone's temp, or -1. */
    static long number(byte[] b, int n) {
        long v = 0;
        int i = 0;
        while (i < n && i < b.length && b[i] >= '0' && b[i] <= '9' && v < 100000000L) v = v * 10 + (b[i++] - '0');
        return i == 0 ? -1 : v;
    }

    static float share(long used, long total) { return total > 0 ? KnobMath.clamp(used / (float) total) : 0f; }
}
