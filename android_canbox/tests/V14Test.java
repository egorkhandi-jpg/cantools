import com.subaru.canbox.CarState;
import com.subaru.canbox.TpmsProtocol;

public final class V14Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    private static byte[] hex(String s) {
        String[] p = s.trim().split("\\s+");
        byte[] out = new byte[p.length];
        for (int i = 0; i < p.length; i++) out[i] = (byte) Integer.parseInt(p[i], 16);
        return out;
    }

    public static void main(String[] args) {
        CarState cs = new CarState();

        cs.onFrame(0x360, hex("C7 00 1E 29 0E 50 00 00"), 8);
        check(cs.coolantTemp == 1, "coolant 1C");
        check(cs.oilTempC == -10, "oil -10C");

        cs.onFrame(0x360, hex("C7 00 64 6E 0E 50 00 00"), 8);
        check(cs.coolantTemp == 70 && cs.oilTempC == 60, "coolant 70 oil 60");

        cs.onFrame(0x360, hex("C7 00 8C 96 0E 50 00 00"), 8);
        check(cs.coolantTemp == 110 && cs.oilTempC == 100, "coolant 110 oil 100");

        cs.onFrame(0x368, hex("04 00 00 22 00 00 00 00"), 8);
        check(cs.cvtTempValid && cs.cvtTempC == -6, "cvt -6C from 0x22");

        cs.onFrame(0x368, hex("04 00 00 98 00 00 00 00"), 8);
        check(cs.cvtTempC == 112, "cvt 112C from 0x98");

        TpmsProtocol.State ts = new TpmsProtocol.State();
        ts.onFrame(TpmsProtocol.buildWheelPacket(0, 67, 24, 0, 30, 1));
        ts.onFrame(TpmsProtocol.buildWheelPacket(1, 67, 25, 0, 30, 2));
        check(ts.seenCount() == 2 && !ts.hasAlarm(), "tpms 2 wheels ok");
        ts.onFrame(TpmsProtocol.buildWheelPacket(0, 40, 24, 0, 30, 3));
        check(ts.hasAlarm(), "tpms low pressure alarm");

        cs.logEvent("v1.4 check");
        check(cs.getEventLog().contains("v1.4 check"), "event log works");

        System.out.println("V14Test OK: " + checks + " checks passed");
    }
}
