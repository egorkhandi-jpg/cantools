import com.subaru.canbox.CarState;
import com.subaru.canbox.FuelSmoother;
import com.subaru.canbox.TpmsProtocol;

public final class V15Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) {
        FuelSmoother fs = new FuelSmoother();
        long t = 1_000_000L;
        float v = fs.addSample(50f, t, true);
        check(Math.abs(v - 50f) < 0.001f, "first sample immediate 50%");

        for (int i = 1; i <= 20; i++) {
            v = fs.addSample(10f, t + i * 50L, true);
        }
        check(v > 45f && v < 50f, "driving EMA smooths sustained change slowly: " + v);

        fs.reset();
        fs.addSample(50f, t, true);
        for (int i = 1; i <= 5; i++) {
            v = fs.addSample(i == 3 ? 0f : 50f, t + i * 50L, true);
        }
        check(Math.abs(v - 50f) < 0.05f, "median rejects single-frame dropout spike, got " + v);

        for (int i = 6; i <= 1500; i++) {
            v = fs.addSample(80f, t + i * 50L, true);
        }
        check(v > 79.0f && v <= 80.0f, "EMA converges to 80% while driving after 75s, got " + v);

        fs.reset();
        fs.addSample(50f, t, true);
        for (int i = 1; i <= 20; i++) v = fs.addSample(48f, t + i * 50L, false);
        float stationaryV = v;
        fs.reset();
        fs.addSample(50f, t, true);
        for (int i = 1; i <= 20; i++) v = fs.addSample(48f, t + i * 50L, true);
        check(stationaryV < v, "stationary tau faster than moving tau: stat=" + stationaryV + " mov=" + v);

        float beforeGap = v;
        v = fs.addSample(20f, t + 60_000L, true);
        check(Math.abs(v - 20f) < 0.001f, "gap >10s resets smoother immediately");

        TpmsProtocol.State ts = new TpmsProtocol.State();
        ts.onFrame(TpmsProtocol.buildWheelPacket(0, 67, 24, 0, 30, 1));
        ts.wheels[0].lastSeenMs = System.currentTimeMillis() - 60_000L;
        check(!ts.wheels[0].isStale(System.currentTimeMillis()), "wheel not stale after 60s (parked sensors)");
        ts.wheels[0].lastSeenMs = System.currentTimeMillis() - (TpmsProtocol.STALE_MS + 5_000L);
        check(ts.wheels[0].isStale(System.currentTimeMillis()), "wheel stale after 180s");
        check(!ts.hasAlarm(), "stale wheel does not latch red alarm");
        check("НЕТ СВЯЗИ".equals(ts.wheels[0].alarmText(System.currentTimeMillis())), "stale text");

        CarState cs = new CarState();
        cs.onFrame(0x282, new byte[]{0x30, 0x02, 0, 0x45, 0x45, 0, 0, 0}, 8);
        check(cs.rawFuelPct > 0 && Math.abs(cs.fuelPct - cs.rawFuelPct) < 0.01f, "CarState first fuel sample immediate");
        check(cs.snapshot().contains("сырое"), "snapshot shows raw fuel");

        System.out.println("V15Test OK: " + checks + " checks passed");
    }
}
