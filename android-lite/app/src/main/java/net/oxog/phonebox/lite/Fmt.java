package net.oxog.phonebox.lite;

import java.util.Locale;

/** Number formatting for the panel. Plain Java so it can be tested off the device. */
final class Fmt {
    private Fmt() {}

    /** Bytes per second, as the full panel shows them: "—", "820 KB/s", "12.4 MB/s", "120 MB/s", "1.1 GB/s". */
    static String rate(Double bps) {
        if (bps == null || bps.isNaN()) return "—";
        double b = bps;
        if (b >= 1e9) return String.format(Locale.US, "%.1f GB/s", b / 1e9);
        if (b >= 1e8) return String.format(Locale.US, "%.0f MB/s", b / 1e6);
        if (b >= 1e6) return String.format(Locale.US, "%.1f MB/s", b / 1e6);
        if (b >= 1e3) return String.format(Locale.US, "%.0f KB/s", b / 1e3);
        return String.format(Locale.US, "%.0f B/s", b);
    }

    static String pct(Double v) { return v == null || v.isNaN() ? "—" : Math.round(v) + "%"; }

    static String temp(Double v) { return v == null || v.isNaN() ? "" : Math.round(v) + "°C"; }

    /** "9.8 / 16 GB" (RAM and VRAM both come in GB from the agent), like the full panel. */
    static String gb(double used, double total) {
        return String.format(Locale.US, used < 100 ? "%.1f" : "%.0f", used) + " / " + Math.round(total) + " GB";
    }

    /** "3:07" / "1:02:33". */
    static String duration(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000, h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec) : String.format(Locale.US, "%d:%02d", m, sec);
    }

    /** "3 d 4 h" / "5 h 12 m" / "12 m". */
    static String uptime(long sec) {
        long d = sec / 86400, h = (sec % 86400) / 3600, m = (sec % 3600) / 60;
        if (d > 0) return d + " d " + h + " h";
        if (h > 0) return h + " h " + m + " m";
        return m + " m";
    }

    /** "now", "5 m", "2 h", "3 d": how long ago a time in ms was. */
    static String ago(long thenMs, long nowMs) {
        long s = Math.max(0, (nowMs - thenMs) / 1000);
        if (s < 60) return "now";
        if (s < 3600) return (s / 60) + " m";
        if (s < 86400) return (s / 3600) + " h";
        return (s / 86400) + " d";
    }

    /** "in 45 m", "in 2 h 10 m", "in 3 d 4 h": time until a moment in ms. */
    static String until(long atMs, long nowMs) {
        long s = Math.max(0, (atMs - nowMs) / 1000);
        long d = s / 86400, h = (s % 86400) / 3600, m = (s % 3600) / 60;
        if (d > 0) return "in " + d + " d " + h + " h";
        if (h > 0) return "in " + h + " h " + m + " m";
        return "in " + Math.max(1, m) + " m";
    }

    /** "950", "12.3k", "1.2M" tokens. */
    static String tokens(long n) {
        if (n >= 1_000_000) return String.format(Locale.US, "%.1fM", n / 1e6);
        if (n >= 10_000) return String.format(Locale.US, "%.0fk", n / 1e3);
        if (n >= 1_000) return String.format(Locale.US, "%.1fk", n / 1e3);
        return String.valueOf(n);
    }

    static double clamp01(double v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
}
