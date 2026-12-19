import com.subaru.canbox.CarState;
import com.subaru.canbox.TpmsProtocol;

public final class V26Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    private static void feed148(CarState st, int b0, int b6, int b7) {
        st.onFrame(0x148, new byte[]{(byte) b0, 0x1E, (byte) 0xD8, (byte) 0x86, 0x41, 0x00, (byte) b6, (byte) b7}, 8);
    }

    public static void main(String[] args) {
        CarState st = new CarState();

        int[][] liveLog = {
                {0x44, 0}, // 07:42:22 0B 1E D8 86 41 00 44 01
                {0x43, 0}, // 07:46:40
                {0x33, 0}, // 07:46:41
                {0x32, 0}, // 07:46:44
                {0x34, 0}, // 07:47:02
                {0x21, 0}, // 09:04:04
                {0x12, 0}, // 09:03:47
                {0x11, 0},
                {0x22, 0},
                {0x66, 0},
                {0x65, 0},
                {0x56, 0}
        };
        String[] liveExpected = {"D4", "D4", "D3", "D3", "D3", "D2", "D1", "D1", "D2", "D6", "D6", "D5"};
        for (int i = 0; i < liveLog.length; i++) {
            feed148(st, 0x0B, liveLog[i][0], 0x01);
            check(liveExpected[i].equals(st.gear),
                    "live 0x148 B6=" + Integer.toHexString(liveLog[i][0]) + " -> " + st.gear + " expected " + liveExpected[i]);
        }
        check(!st.getEventLog().contains("0x148"), "no unknown-gear log spam on live driving frames");

        feed148(st, 0x0E, 0xFF, 0x01);
        check("P".equals(st.gear), "P from can_log.csv");
        feed148(st, 0x0B, 0xEE, 0x01);
        check("R".equals(st.gear), "R");
        feed148(st, 0x0B, 0xE0, 0x01);
        check("R".equals(st.gear), "R transition nibble");
        feed148(st, 0x0B, 0x00, 0x01);
        check("N".equals(st.gear), "N");
        feed148(st, 0x0B, 0x01, 0x01);
        check("D1".equals(st.gear), "transition N->D1 uses actual nibble when selected=0");

        feed148(st, 0x1B, 0x33, 0x01);
        check("M3".equals(st.gear), "Manual_Gear in B0 high nibble -> M3");
        feed148(st, 0x0B, 0x44, 0x11);
        check("M4".equals(st.gear), "Paddle_Shift in B7 bits 4..5 -> M4");
        feed148(st, 0x1B, 0x65, 0x01);
        check("M6".equals(st.gear), "manual downshift selected=6 actual=5 -> M6");

        TpmsProtocol.State tp = new TpmsProtocol.State();
        tp.onFrame(TpmsProtocol.buildWheelPacket(0, 71, 42, 0, 30, 1));
        long seen = tp.wheels[0].lastSeenMs;
        check(!tp.wheels[0].isStale(seen + 30_000), "TPMS fresh at 30s");
        check(!tp.wheels[0].isStale(seen + 120_000), "TPMS fresh at 120s (parked)");
        check(!tp.wheels[0].isStale(seen + TpmsProtocol.STALE_MS), "TPMS fresh at 180s boundary");
        check(tp.wheels[0].isStale(seen + TpmsProtocol.STALE_MS + 1), "TPMS stale after 180s");
        check(!tp.hasAlarm(), "no alarm while parked and silent");

        System.out.println("V26Test OK: " + checks + " checks passed");
    }
}
