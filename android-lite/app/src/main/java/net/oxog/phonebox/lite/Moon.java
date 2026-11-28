package net.oxog.phonebox.lite;

/**
 * The phase of the Moon from the mean synodic month, counted from a known new moon (2000-01-06 18:14 UTC). Good to
 * within about half a day, which is plenty for a panel. Plain Java.
 */
final class Moon {
    static final double SYNODIC_DAYS = 29.530588853;
    private static final long NEW_MOON_2000_MS = 947182440000L; // 2000-01-06 18:14 UTC
    private static final double DAY_MS = 86_400_000d;

    static final String[] NAMES = {
        "New moon", "Waxing crescent", "First quarter", "Waxing gibbous",
        "Full moon", "Waning gibbous", "Last quarter", "Waning crescent",
    };

    private Moon() {}

    /** Where in the cycle: 0 = new, 0.25 = first quarter, 0.5 = full, 0.75 = last quarter. */
    static double fraction(long ms) {
        double days = (ms - NEW_MOON_2000_MS) / DAY_MS;
        double f = (days / SYNODIC_DAYS) % 1.0;
        return f < 0 ? f + 1 : f;
    }

    /** The lit part of the disc, 0..1. */
    static double illumination(double fraction) { return (1 - Math.cos(2 * Math.PI * fraction)) / 2; }

    static double ageDays(double fraction) { return fraction * SYNODIC_DAYS; }

    /** One of {@link #NAMES}: the four main phases get about a day each side, the rest is in between. */
    static int phaseIndex(double fraction) {
        double days = fraction * SYNODIC_DAYS, q = SYNODIC_DAYS / 4;
        double[] mains = { 0, q, 2 * q, 3 * q, SYNODIC_DAYS };
        int[] idx = { 0, 2, 4, 6, 0 };
        for (int i = 0; i < mains.length; i++) if (Math.abs(days - mains[i]) < 1.0) return idx[i];
        if (days < q) return 1;
        if (days < 2 * q) return 3;
        if (days < 3 * q) return 5;
        return 7;
    }

    /** The next time (ms) the cycle reaches target (0, 0.25, 0.5 or 0.75), after nowMs. */
    static long next(double target, long nowMs) {
        double f = fraction(nowMs);
        double ahead = (target - f + 1) % 1.0;
        if (ahead < 1e-6) ahead = 1;
        return nowMs + (long) (ahead * SYNODIC_DAYS * DAY_MS);
    }
}
