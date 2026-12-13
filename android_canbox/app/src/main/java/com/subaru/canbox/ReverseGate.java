package com.subaru.canbox;

public final class ReverseGate {
    public static final long DELAY_MS = 1500L;

    private long rSinceMs = -1L;
    private boolean shown = false;

    public synchronized boolean update(boolean enabled, boolean canFresh, boolean gearR, boolean testing, long nowMs) {
        boolean rCond = enabled && canFresh && gearR;
        if (!rCond) {
            rSinceMs = -1L;
            shown = false;
        } else if (rSinceMs < 0) {
            rSinceMs = nowMs;
            shown = false;
        } else if (nowMs - rSinceMs >= DELAY_MS) {
            shown = true;
        }
        return shown || (enabled && testing);
    }

    public synchronized boolean isDelaying(long nowMs) {
        return rSinceMs >= 0 && !shown && nowMs - rSinceMs < DELAY_MS;
    }

    public synchronized long remainingMs(long nowMs) {
        if (rSinceMs < 0 || shown) return 0;
        return Math.max(0L, DELAY_MS - (nowMs - rSinceMs));
    }

    public synchronized void reset() {
        rSinceMs = -1L;
        shown = false;
    }
}
