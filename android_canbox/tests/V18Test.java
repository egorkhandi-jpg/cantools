import com.subaru.canbox.CarState;
import com.subaru.canbox.DtcDictionary;
import com.subaru.canbox.IsoTp;
import com.subaru.canbox.Ssm4Client;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class V18Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    private static boolean near(float a, float b, float eps) {
        return Math.abs(a - b) <= eps;
    }

    public static void main(String[] args) throws Exception {
        byte[] sf = IsoTp.encodeSingleFrame(new byte[]{0x22, 0x11, 0x14});
        check(sf.length == 8 && sf[0] == 3 && sf[1] == 0x22 && sf[2] == 0x11 && sf[3] == 0x14 && sf[7] == 0, "SF encoding");

        IsoTp iso = new IsoTp();
        byte[] out = new byte[4096];
        check(iso.feed(0x7E8, sf, 8, 0x7E8, out) == IsoTp.COMPLETE, "SF receive complete");
        check(out[0] == 0x22 && out[2] == 0x14, "SF payload");
        check(iso.feed(0x7E0, sf, 8, 0x7E8, out) == IsoTp.NONE, "wrong CAN ID ignored");

        byte[] ff = new byte[]{0x10, 0x14, 0x59, 0x02, (byte) 0xFF, 0x01, 0x71, 0x09};
        check(iso.feed(0x7E8, ff, 8, 0x7E8, out) == IsoTp.NEED_FLOW_CONTROL, "FF requests flow control");
        byte[] cf = new byte[]{0x21, 0x01, 0x00, 0x0A, 0x08, 0x41, 0x00, 0x00};
        check(iso.feed(0x7E8, cf, 8, 0x7E8, out) == IsoTp.IN_PROGRESS, "first CF of 20-byte msg still in progress");
        byte[] cf2 = new byte[]{0x22, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x00};
        check(iso.feed(0x7E8, cf2, 8, 0x7E8, out) == IsoTp.COMPLETE, "second CF completes 20-byte message");
        check(out[0] == 0x59 && out[1] == 0x02 && out[2] == (byte) 0xFF && out[3] == 0x01 && out[4] == 0x71 && out[10] == 0x41, "multi-frame payload");

        iso.feed(0x7E8, ff, 8, 0x7E8, out);
        byte[] badCf = new byte[]{0x22, 0, 0, 0, 0, 0, 0, 0};
        check(iso.feed(0x7E8, badCf, 8, 0x7E8, out) == IsoTp.ERROR, "out-of-order CF rejected");

        byte[] ff13 = new byte[]{0x10, 0x0D, 0x59, 0x02, (byte) 0xFF, 0x01, 0x71, 0x09};
        iso.feed(0x7E8, ff13, 8, 0x7E8, out);
        byte[] cf13 = new byte[]{0x21, 0x01, 0x00, 0x0A, 0x08, 0x41, 0x00, 0x00};
        check(iso.feed(0x7E8, cf13, 8, 0x7E8, out) == IsoTp.COMPLETE, "13-byte message completes in 1 CF");

        check("P000A".equals(DtcDictionary.formatDtc(0x00, 0x0A)), "P000A format");
        check("P0171".equals(DtcDictionary.formatDtc(0x01, 0x71)), "P0171 format");
        check("P0841".equals(DtcDictionary.formatDtc(0x08, 0x41)), "P0841 format");
        check("C0012".equals(DtcDictionary.formatDtc(0x40, 0x12)), "C0012 format");
        check("B0034".equals(DtcDictionary.formatDtc(0x80, 0x34)), "B0034 format");
        check("U0001".equals(DtcDictionary.formatDtc(0xC0, 0x01)), "U0001 format");
        check("Текущая".equals(DtcDictionary.statusText(0x09)), "status current");

        DtcDictionary dict = new DtcDictionary();
        dict.load(new ByteArrayInputStream("P0171|Бедная смесь\nU0001|CAN шина\n".getBytes(StandardCharsets.UTF_8)));
        check(dict.size() == 2 && "Бедная смесь".equals(dict.lookup("P0171")), "dictionary load & lookup");

        CarState cs = new CarState();
        cs.onFrame(0x140, new byte[]{(byte) 0xFF, 0, 0x39, 0x43, 0, 0, 8, 0x21}, 8);
        check(cs.gasPedalPct == 100, "gas pedal 100%");
        cs.onFrame(0x140, new byte[]{0, 0, 0x39, 0x43, 0, 0, 8, 0x21}, 8);
        check(cs.gasPedalPct == 0, "gas pedal 0%");
        cs.onFrame(0x0D1, new byte[]{0, 0, (byte) 0xFF, 0}, 4);
        check(cs.brakePedalPct == 100, "brake pedal 100%");
        cs.onFrame(0x0D4, new byte[]{(byte) 0xE8, 0x03, 0x20, 0x03, 0x40, 0x03, (byte) 0xE8, 0x03}, 8);
        check(cs.wheelSpeedValid, "wheel speed valid");
        check(near(cs.wheelSpeedKmh[0], 56.25f, 0.001f), "FL wheel speed 56.25");
        check(near(cs.wheelSpeedKmh[1], 45.0f, 0.001f), "FR wheel speed 45.0");
        check(cs.snapshot().contains("Колёса"), "snapshot includes wheel speeds");

        List<int[]> sent = new ArrayList<>();
        Ssm4Client client = new Ssm4Client((id, data, len) -> {
            sent.add(new int[]{id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF});
        });
        client.setPolling(true);
        long t = 10_000L;
        client.tick(t, true);
        check(sent.size() == 1 && sent.get(0)[0] == 0x7E0 && sent.get(0)[1] == 3 && sent.get(0)[2] == 0x22 && sent.get(0)[3] == 0x11, "poll sends 22 1114");

        client.onCanFrame(0x7E8, new byte[]{4, 0x62, 0x11, 0x14, 0x78, 0, 0, 0}, 8, t + 20);
        List<String[]> rows = client.getParamRows();
        check("-2.0 °".equals(rows.get(0)[2]), "knock correction -2.0 deg, got " + rows.get(0)[2]);

        t += 500;
        client.tick(t, true);
        client.onCanFrame(0x7E8, new byte[]{4, 0x62, 0x11, 0x35, (byte) 0x82, 0, 0, 0}, 8, t + 20);
        check("+2 А".equals(client.getParamRows().get(1)[2]), "battery current +2 A, got " + client.getParamRows().get(1)[2] + " status=" + client.getStatus());

        boolean foundCvt = false;
        for (int i = 0; i < 25 && !foundCvt; i++) {
            t += 500;
            client.tick(t, true);
            int[] last = sent.get(sent.size() - 1);
            long now = t + 20;
            if (last[0] == 0x7E1 && last[1] == 2 && last[2] == 0x10 && last[3] == 0x03) {
                client.onCanFrame(0x7E9, new byte[]{2, 0x50, 0x03, 0, 0, 0, 0, 0}, 8, now);
            } else if (last[0] == 0x7E1 && last[1] == 5 && last[2] == 0x22 && last[3] == 0x02 && last[4] == 0x51) {
                client.onCanFrame(0x7E9, new byte[]{3, 0x7F, 0x22, 0x31, 0, 0, 0, 0}, 8, now);
            } else if (last[0] == 0x7E1 && last[1] == 2 && last[2] == 0x27 && last[3] == 0x03) {
                client.onCanFrame(0x7E9, new byte[]{0x10, 0x12, 0x67, 0x03, 0, 0, 0, 0}, 8, now);
                client.onCanFrame(0x7E9, new byte[]{0x21, 0, 0, 0, 0, 0, 0, 0}, 8, now + 2);
                client.onCanFrame(0x7E9, new byte[]{0x22, 0, 0, 0, 0, 0, 0, 0}, 8, now + 4);
            } else if (last[0] == 0x7E1 && last[1] == 3 && last[3] == 0x11 && last[4] == 0x3A) {
                client.onCanFrame(0x7E9, new byte[]{5, 0x62, 0x11, 0x3A, 0x01, 0x00, 0, 0}, 8, now);
            } else if (i % 4 == 3) {
                int rx = last[0] == 0x7E0 ? 0x7E8 : (last[0] == 0x7E1 ? 0x7E9 : Ssm4Client.BIU_RX);
                client.onCanFrame(rx, new byte[]{3, 0x7F, 0x22, 0x31, 0, 0, 0, 0}, 8, now);
            } else {
                int rx = last[0] == 0x7E0 ? 0x7E8 : (last[0] == 0x7E1 ? 0x7E9 : Ssm4Client.BIU_RX);
                client.onCanFrame(rx, new byte[]{4, 0x62, (byte) last[3], (byte) last[4], 0, 0, 0, 0}, 8, now);
            }
            for (String[] r : client.getParamRows()) {
                if (r[1].contains("шкива") && "10.00 МПа".equals(r[2])) foundCvt = true;
            }
        }
        StringBuilder dbg = new StringBuilder();
        for (String[] r : client.getParamRows()) dbg.append(r[1]).append("=").append(r[2]).append("; ");
        check(foundCvt, "CVT pressure 10.00 MPa received, rows: " + dbg);

        client.requestReadDtcs();
        client.tick(t + 1000, true);
        byte[] ff2 = new byte[]{0x10, 0x09, 0x59, 0x02, (byte) 0xFF, 0x01, 0x71, 0x09};
        client.onCanFrame(0x7E8, ff2, 8, t + 1020);
        byte[] cf3 = new byte[]{0x21, 0x08, 0x41, 0x08, 0, 0, 0, 0};
        client.onCanFrame(0x7E8, cf3, 8, t + 1040);
        check(client.getDtcs().size() == 2, "ECM DTC multi-frame parsed: " + client.getDtcs().size());
        check("P0171".equals(client.getDtcs().get(0).code), "first DTC P0171");
        check("P0841".equals(client.getDtcs().get(1).code), "second DTC P0841");
        check("ЭБУ".equals(client.getDtcs().get(0).block), "DTC block ECM");

        client.tick(t + 1200, true);
        client.onCanFrame(0x7E9, new byte[]{3, 0x59, 0x02, (byte) 0xFF, 0, 0, 0, 0}, 8, t + 1220);
        client.tick(t + 1400, true);
        client.onCanFrame(0x75A, new byte[]{3, 0x59, 0x02, (byte) 0xFF, 0, 0, 0, 0}, 8, t + 1420);
        check(client.isDtcScanComplete(), "DTC scan complete after ECM+TCM+BIU replies");

        client.requestClearDtcs();
        client.tick(t + 1500, true);
        client.onCanFrame(0x7E8, new byte[]{1, 0x54, 0, 0, 0, 0, 0, 0}, 8, t + 1520);
        check(client.getClearResult().contains("ЭБУ"), "ECM clear acknowledged");

        System.out.println("V18Test OK: " + checks + " checks passed");
    }
}
