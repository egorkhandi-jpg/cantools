import com.subaru.canbox.CarState;
import com.subaru.canbox.MaintenanceItem;

import java.util.ArrayList;
import java.util.List;

public final class V16Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) throws Exception {
        MaintenanceItem oil = new MaintenanceItem(1L, "Замена масла", 5000, 207133.0, 4382.5, 1000L);

        check(oil.status(207133.0, 500) == MaintenanceItem.OK, "fresh item is OK");
        check(Math.abs(oil.remainingKm(207133.0) - 5000.0) < 1e-9, "fresh remaining 5000");
        check(Math.abs(oil.remainingRatio(207133.0) - 1.0) < 1e-9, "fresh ratio 1.0");
        check(Math.abs(oil.drivenKm(207000.0)) < 1e-9, "driven clamped at 0 if odo lowered");

        check(oil.status(211632.9, 500) == MaintenanceItem.OK, "remaining 500.1 is OK");
        check(oil.status(211633.0, 500) == MaintenanceItem.SOON, "remaining 500.0 is SOON");
        check(oil.status(211653.0, 500) == MaintenanceItem.SOON, "remaining 480 is SOON");
        check(oil.status(212132.9, 500) == MaintenanceItem.SOON, "remaining 0.1 is SOON");
        check(oil.status(212133.0, 500) == MaintenanceItem.OVERDUE, "remaining 0 is OVERDUE");
        check(oil.status(212483.0, 500) == MaintenanceItem.OVERDUE, "remaining -350 is OVERDUE");
        check(Math.abs(oil.remainingRatio(212483.0)) < 1e-9, "overdue ratio clamped at 0");

        check(Math.abs(oil.elapsedMotohours(4382.5)) < 1e-9, "initial elapsed motohours 0");
        check(Math.abs(oil.elapsedMotohours(4550.7) - 168.2) < 1e-6, "elapsed motohours 168.2");
        check(Math.abs(oil.elapsedMotohours(4300.0)) < 1e-9, "motohours clamped at 0");

        oil.reset(212483.0, 4550.7, 5000L);
        check(oil.status(212483.0, 500) == MaintenanceItem.OK, "after reset OK");
        check(Math.abs(oil.remainingKm(212483.0) - 5000.0) < 1e-9, "after reset remaining 5000");
        check(Math.abs(oil.elapsedMotohours(4550.7)) < 1e-9, "after reset motohours 0");
        check(!oil.warned, "after reset warned=false");

        List<MaintenanceItem> list = new ArrayList<>();
        list.add(oil);
        list.add(new MaintenanceItem(2L, "Фильтр", 15000, 200000.0, 4000.0, 1000L));
        list.add(new MaintenanceItem(3L, "Колодки", 20000, 192000.0, 3500.0, 1000L));
        check(MaintenanceItem.dueCount(list, 212483.0, 500) == 1, "dueCount counts only OVERDUE pads");
        check(MaintenanceItem.dueCount(list, 214633.0, 500) == 2, "dueCount counts SOON filter + OVERDUE pads");

        CarState cs = new CarState();
        cs.totalOdometerKm = 207133.0;
        cs.totalMotohours = 4382.5;

        for (int i = 0; i < 30; i++) {
            cs.onFrame(0x141, new byte[]{0, 0, 0, 0, 0x20, 0x03}, 6);
            Thread.sleep(3);
        }
        double mhAfterIdle = cs.totalMotohours;
        check(mhAfterIdle > 4382.5, "motohours increase when rpm > 300: " + mhAfterIdle);
        check(cs.driveTimeSec > 0, "driveTimeSec increases when rpm > 300");

        for (int i = 0; i < 20; i++) {
            cs.onFrame(0x141, new byte[]{0, 0, 0, 0, 0x00, 0x00}, 6);
            Thread.sleep(3);
        }
        check(Math.abs(cs.totalMotohours - mhAfterIdle) < 1e-9, "motohours frozen when engine off");

        double odoBefore = cs.totalOdometerKm;
        for (int i = 0; i < 30; i++) {
            cs.onFrame(0x0D1, new byte[]{0x20, 0x00}, 2);
            Thread.sleep(3);
        }
        check(cs.totalOdometerKm > odoBefore, "totalOdometerKm integrates speed");
        check(cs.tripDistKm > 0, "tripDistKm integrates speed");

        double odoMoving = cs.totalOdometerKm;
        for (int i = 0; i < 20; i++) {
            cs.onFrame(0x0D1, new byte[]{0x00, 0x00}, 2);
            Thread.sleep(3);
        }
        check(Math.abs(cs.totalOdometerKm - odoMoving) < 1e-9, "totalOdometerKm frozen at 0 km/h");

        cs.resetTrip();
        check(cs.tripDistKm == 0 && cs.tripFuelL == 0 && cs.driveTimeSec == 0, "resetTrip clears trip and driveTimeSec");
        check(cs.totalOdometerKm >= odoMoving, "resetTrip keeps totalOdometerKm");
        check(cs.totalMotohours >= mhAfterIdle, "resetTrip keeps totalMotohours");
        check(cs.snapshot().contains("Моточасы:"), "snapshot includes total motohours");

        System.out.println("V16Test OK: " + checks + " checks passed");
    }
}
