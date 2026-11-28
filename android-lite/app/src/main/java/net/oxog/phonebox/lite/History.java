package net.oxog.phonebox.lite;

/** The last 60 values of one or two series, for the charts. Plain Java. */
final class History {
    static final int N = 60;
    private final float[] a = new float[N], b = new float[N];
    private int count;
    private boolean two;

    void push(double va) { push(va, Double.NaN); }

    void push(double va, double vb) {
        System.arraycopy(a, 1, a, 0, N - 1);
        System.arraycopy(b, 1, b, 0, N - 1);
        a[N - 1] = (float) (Double.isNaN(va) ? 0 : va);
        b[N - 1] = (float) (Double.isNaN(vb) ? 0 : vb);
        if (!Double.isNaN(vb)) two = true;
        if (count < N) count++;
    }

    int count() { return count; }
    boolean two() { return two; }
    float a(int i) { return a[i]; }
    float b(int i) { return b[i]; }

    float max() {
        float m = 0;
        for (int i = N - count; i < N; i++) m = Math.max(m, Math.max(a[i], two ? b[i] : 0));
        return m;
    }

    float last() { return count == 0 ? 0 : a[N - 1]; }
}
