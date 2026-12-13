import com.subaru.canbox.CarState;

public final class V13Test {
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

        byte[] f152a = hex("F1 44 00 00 00 00 08 82");
        cs.onFrame(0x152, f152a, 8);
        byte[] f144a = hex("C0 00 3D AA 2B A4 20 00");
        cs.onFrame(0x144, f144a, 8);
        byte[] f282a = hex("71 41 00 45 45 01 44 00");
        cs.onFrame(0x282, f282a, 8);
        byte[] f374a = hex("26 00 00 00 80 00 00 00");
        cs.onFrame(0x374, f374a, 8);
        byte[] f281a = hex("C8 88 58 5C 60 00 00 00");
        cs.onFrame(0x281, f281a, 8);

        check(cs.getEventLog().isEmpty(), "no transition events on first frames");
        check("24.0".equals(cs.tempL) && "24.5".equals(cs.tempR), "dual zone L=24.0 R=24.5");
        check(cs.dual == 0 && cs.autoMode == 1, "auto=1 dual=0");

        cs.onFrame(0x374, hex("26 00 00 01 80 00 00 00"), 8);
        check(cs.getEventLog().contains("Двери [ПЛ ПР ЗЛ ЗП Баг]: 1 0 0 0 0"), "door open event");
        check("1 0 0 0 0".equals(cs.doorStr()), "doorStr");

        cs.onFrame(0x144, hex("C0 00 3D AA 2B A4 21 00"), 8);
        check(cs.getEventLog().contains("Круиз-контроль: включён (ожидает SET)"), "cruise on event");
        cs.onFrame(0x144, hex("C0 00 3D AA 2B A4 23 00"), 8);
        check(cs.getEventLog().contains("Круиз-контроль: АКТИВЕН (скорость зафиксирована)"), "cruise active event");

        cs.onFrame(0x282, hex("71 41 00 45 45 00 44 00"), 8);
        check(cs.getEventLog().contains("Ремень водителя: пристёгнут"), "belt fastened event");

        cs.onFrame(0x152, hex("F1 44 00 00 00 00 00 8A"), 8);
        check(cs.getEventLog().contains("Ручник: выключен"), "handbrake off event");
        check(cs.getEventLog().contains("Ближний свет: ВКЛ"), "low beam on event");

        cs.onFrame(0x281, hex("C8 9A 60 60 60 00 00 00"), 8);
        check(cs.getEventLog().contains("Климат: Лицо+ноги, L=25.0° R=25.0°, вент 6, AUTO, A/C"), "climate dual event");
        check(cs.dual == 1, "dual=1");

        cs.logEvent("Маркер перед очисткой");
        check(cs.getEventLog().contains("Маркер перед очисткой"), "manual event");
        cs.clearEventLog();
        check(cs.getEventLog().isEmpty(), "clearEventLog");

        for (int i = 0; i < 520; i++) cs.logEvent("Событие " + i);
        String[] lines = cs.getEventLog().split("\n");
        check(lines.length == 500, "ring buffer capped at 500, got " + lines.length);
        check(lines[0].contains("Событие 20"), "oldest 20 dropped, first=" + lines[0]);
        check(lines[499].contains("Событие 519"), "newest kept");
        check(lines[0].matches("^\\[\\d{2}:\\d{2}:\\d{2}\\.\\d{3}\\] Событие 20$"), "timestamp format: " + lines[0]);

        System.out.println("V13Test OK: " + checks + " checks passed");
    }
}
