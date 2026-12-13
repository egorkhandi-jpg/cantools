import com.subaru.canbox.DtcDictionary;
import com.subaru.canbox.Ssm4Client;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class V19Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) {
        List<int[]> sent = new ArrayList<>();
        Ssm4Client client = new Ssm4Client((id, data, len) ->
                sent.add(new int[]{id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF}));

        client.setLightsPolling(true);
        long t = 5_000L;
        for (int i = 0; i < 4; i++) {
            client.tick(t, true);
            int[] last = sent.get(sent.size() - 1);
            check(last[0] == Ssm4Client.BIU_TX && last[1] == 3 && last[2] == 0x22, "BIU light poll on 0x752");
            int val = (i == 0 || i == 2) ? 0xFF : 0x00;
            client.onCanFrame(Ssm4Client.BIU_RX, new byte[]{4, 0x62, (byte) last[3], (byte) last[4], (byte) val, 0, 0, 0}, 8, t + 15);
            t += 200;
        }
        check(client.biuLights[0] == 1, "turnLeft ON");
        check(client.biuLights[1] == 0, "turnRight OFF");
        check(client.biuLights[2] == 1, "hazard ON");
        check(client.biuLights[3] == 0, "brakeLight OFF");

        client.setLightsPolling(false);
        int before = sent.size();
        client.tick(t + 1000, true);
        check(sent.size() == before, "no TX when lights polling disabled");

        client.requestReadDtcs();
        long now = t + 2000;
        for (int step = 0; step < 6; step++) {
            client.tick(now, true);
            int[] last = sent.get(sent.size() - 1);
            int rx = last[0] == 0x7E0 ? 0x7E8 : (last[0] == 0x7E1 ? 0x7E9 : Ssm4Client.BIU_RX);
            if (last[0] == Ssm4Client.BIU_TX) {
                client.onCanFrame(rx, new byte[]{6, 0x59, 0x02, (byte) 0xFF, (byte) 0x90, 0x10, 0x08}, 8, now + 15);
            } else {
                client.onCanFrame(rx, new byte[]{3, 0x59, 0x02, (byte) 0xFF, 0, 0, 0, 0}, 8, now + 15);
            }
            now += 250;
        }
        check(client.isDtcScanComplete(), "scan complete with BIU");
        check(client.getDtcs().size() == 1 && "B1010".equals(client.getDtcs().get(0).code), "BIU DTC B1010 parsed");
        check("BIU".equals(client.getDtcs().get(0).block), "DTC block BIU");

        DtcDictionary dict = new DtcDictionary();
        dict.load(new ByteArrayInputStream("B1010|Системная ошибка центрального блока управления\n".getBytes(StandardCharsets.UTF_8)));
        check("Системная ошибка центрального блока управления".equals(dict.lookup("B1010")), "BIU DTC Russian lookup");

        client.requestFreezeFrame(client.getDtcs().get(0));
        client.tick(now, true);
        int[] ffReq = sent.get(sent.size() - 1);
        check(ffReq[0] == Ssm4Client.BIU_TX && ffReq[1] == 5 && ffReq[2] == 0x19 && ffReq[3] == 0x04, "BIU freeze request on 0x752");
        client.onCanFrame(Ssm4Client.BIU_RX, new byte[]{7, 0x59, 0x04, (byte) 0x90, 0x10, 0x08, 0x00, 0x11}, 8, now + 15);
        check(client.getFreezeText().contains("B1010"), "BIU freeze text");

        client.requestClearDtcs();
        boolean[] cleared = new boolean[3];
        for (int step = 0; step < 6; step++) {
            client.tick(now += 300, true);
            int[] last = sent.get(sent.size() - 1);
            if (last[1] == 4 && last[2] == 0x14) {
                int rx = last[0] == 0x7E0 ? 0x7E8 : (last[0] == 0x7E1 ? 0x7E9 : Ssm4Client.BIU_RX);
                if (last[0] == 0x7E0) cleared[0] = true;
                if (last[0] == 0x7E1) cleared[1] = true;
                if (last[0] == Ssm4Client.BIU_TX) cleared[2] = true;
                client.onCanFrame(rx, new byte[]{1, 0x54, 0, 0, 0, 0, 0, 0}, 8, now + 15);
            } else {
                int rx = last[0] == 0x7E0 ? 0x7E8 : (last[0] == 0x7E1 ? 0x7E9 : Ssm4Client.BIU_RX);
                client.onCanFrame(rx, new byte[]{3, 0x59, 0x02, (byte) 0xFF, 0, 0, 0, 0}, 8, now + 15);
            }
        }
        check(cleared[0] && cleared[1] && cleared[2], "clear sent to ECM, TCM and BIU");
        check(client.getClearResult().contains("BIU"), "clear result mentions all blocks");

        System.out.println("V19Test OK: " + checks + " checks passed");
    }
}
