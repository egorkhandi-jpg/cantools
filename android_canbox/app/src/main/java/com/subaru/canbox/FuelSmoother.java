package com.subaru.canbox;

public final class FuelSmoother {
    private static final int WINDOW = 20;
    private final float[] ring = new float[WINDOW];
    private final float[] sortBuf = new float[WINDOW];
    private int count = 0;
    private int idx = 0;
    private boolean initialized = false;
    private float smoothed = 0f;
    private long lastMs = 0;

    public synchronized float addSample(float rawPct, long nowMs, boolean moving) {
        float v = Math.max(0f, Math.min(100f, rawPct));
        if (lastMs > 0 && (nowMs - lastMs > 10000 || nowMs < lastMs)) {
            count = 0;
            idx = 0;
            initialized = false;
        }
        lastMs = nowMs;

        ring[idx] = v;
        idx = (idx + 1) % WINDOW;
        if (count < WINDOW) count++;

        float med = median(count);
        if (!initialized) {
            smoothed = med;
            initialized = true;
            lastSampleMs = nowMs;
            return smoothed;
        }

        double dtSec = Math.max(0.001, Math.min(2.0, (nowMs - (lastSampleMs > 0 ? lastSampleMs : nowMs - 50)) / 1000.0));
        lastSampleMs = nowMs;
        double tau = moving ? 18.0 : 5.0;
        double alpha = 1.0 - Math.exp(-dtSec / tau);
        smoothed += (med - smoothed) * alpha;
        return smoothed;
    }

    private long lastSampleMs = 0;

    public synchronized float getSmoothed() {
        return smoothed;
    }

    public synchronized void reset() {
        count = 0;
        idx = 0;
        initialized = false;
        lastMs = 0;
        lastSampleMs = 0;
    }

    private float median(int n) {
        System.arraycopy(ring, 0, sortBuf, 0, n);
        for (int i = 1; i < n; i++) {
            float key = sortBuf[i];
            int j = i - 1;
            while (j >= 0 && sortBuf[j] > key) {
                sortBuf[j + 1] = sortBuf[j];
                j--;
            }
            sortBuf[j + 1] = key;
        }
        if ((n & 1) == 1) return sortBuf[n / 2];
        return (sortBuf[n / 2 - 1] + sortBuf[n / 2]) * 0.5f;
    }
}
