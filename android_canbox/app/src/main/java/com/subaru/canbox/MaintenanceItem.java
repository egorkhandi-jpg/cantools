package com.subaru.canbox;

public final class MaintenanceItem {
    public static final int OK = 0;
    public static final int SOON = 1;
    public static final int OVERDUE = 2;

    public long id;
    public String title;
    public int intervalKm;
    public double startOdoKm;
    public double startMotohours;
    public long createdAtMs;
    public boolean warned;

    public MaintenanceItem(long id, String title, int intervalKm, double startOdoKm, double startMotohours, long createdAtMs) {
        this.id = id;
        this.title = title;
        this.intervalKm = intervalKm;
        this.startOdoKm = startOdoKm;
        this.startMotohours = startMotohours;
        this.createdAtMs = createdAtMs;
    }

    public double drivenKm(double currentOdoKm) {
        return Math.max(0.0, currentOdoKm - startOdoKm);
    }

    public double remainingKm(double currentOdoKm) {
        return intervalKm - (currentOdoKm - startOdoKm);
    }

    public double elapsedMotohours(double currentMotohours) {
        return Math.max(0.0, currentMotohours - startMotohours);
    }

    public int status(double currentOdoKm, int warnKm) {
        double rem = remainingKm(currentOdoKm);
        if (rem <= 0.0) return OVERDUE;
        if (rem <= warnKm) return SOON;
        return OK;
    }

    public double remainingRatio(double currentOdoKm) {
        if (intervalKm <= 0) return 0.0;
        return Math.max(0.0, Math.min(1.0, remainingKm(currentOdoKm) / intervalKm));
    }

    public void reset(double currentOdoKm, double currentMotohours, long nowMs) {
        startOdoKm = currentOdoKm;
        startMotohours = currentMotohours;
        createdAtMs = nowMs;
        warned = false;
    }

    public static int dueCount(java.util.List<MaintenanceItem> items, double odoKm, int warnKm) {
        int n = 0;
        for (MaintenanceItem it : items) if (it.status(odoKm, warnKm) != OK) n++;
        return n;
    }
}
