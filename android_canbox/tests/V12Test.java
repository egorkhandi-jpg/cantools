import com.subaru.canbox.CarState;

public final class V12Test {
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
        check(!cs.oilTempValid && !cs.cvtTempValid && cs.cruiseOn == -1, "initial invalid state");

        byte[] f360 = hex("C7 00 74 75 0E 50 00 00");
        cs.onFrame(0x360, f360, f360.length);
        check(cs.coolantTemp == 77, "coolant 77C");
        check(cs.oilTempValid && cs.oilTempC == 76, "oil temp 76C");

        byte[] f368 = hex("04 00 00 75 00 00 00 00");
        cs.onFrame(0x368, f368, f368.length);
        check(cs.cvtTempValid && cs.cvtTempC == 77, "cvt temp 77C");

        byte[] crzOff = hex("C0 00 3D AA 2B A4 20 00");
        cs.onFrame(0x144, crzOff, crzOff.length);
        check(cs.cruiseOn == 0 && cs.cruiseActive == 0, "cruise off");

        byte[] crzOn = hex("C0 00 3A AA 2B A4 21 00");
        cs.onFrame(0x144, crzOn, crzOn.length);
        check(cs.cruiseOn == 1 && cs.cruiseActive == 0, "cruise master on");

        byte[] crzActive = hex("C0 00 3A AA 2B A4 23 00");
        cs.onFrame(0x144, crzActive, crzActive.length);
        check(cs.cruiseOn == 1 && cs.cruiseActive == 1, "cruise active");

        String snap = cs.snapshot();
        check(snap.contains("Масло ДВС: 76°C"), "snapshot oil temp");
        check(snap.contains("Масло CVT: 77°C"), "snapshot cvt temp");
        check(snap.contains("АКТИВЕН"), "snapshot cruise active");

        cs.onFrame(0x144, crzOff, crzOff.length);
        check(cs.snapshot().contains("Круиз-контроль: выключен"), "snapshot cruise off");

        System.out.println("V12Test OK: " + checks + " checks passed");
    }
}
