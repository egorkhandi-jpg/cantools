import com.subaru.canbox.Ssm4Client;

import java.util.ArrayList;
import java.util.List;

public final class V25Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    private static int[] lastTx(List<int[]> sent) {
        return sent.get(sent.size() - 1);
    }

    private static void respondSf(Ssm4Client c, int rxId, long now, int... payload) {
        byte[] f = new byte[8];
        f[0] = (byte) payload.length;
        for (int i = 0; i < payload.length; i++) f[i + 1] = (byte) payload[i];
        c.onCanFrame(rxId, f, 8, now);
    }

    public static void main(String[] args) {
        List<int[]> sent = new ArrayList<>();
        Ssm4Client c = new Ssm4Client((id, data, len) -> sent.add(new int[]{
                id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF}));

        check(c.cruiseSetSpeed == -1, "initial cruise speed unknown");
        c.tick(10_000L, true);
        check(sent.isEmpty(), "no TX before cruise polling enabled");

        c.setCruisePolling(true);
        c.tick(10_010L, true);
        int[] tx = lastTx(sent);
        check(tx[0] == 0x7E0 && tx[1] == 3 && tx[2] == 0x22 && tx[3] == 0x10 && tx[4] == 0xE3,
                "polls ECM $10E3 for cruise set speed");
        respondSf(c, 0x7E8, 10_020L, 0x62, 0x10, 0xE3, 90);
        check(c.cruiseSetSpeed == 90, "90 km/h parsed from $10E3");

        c.tick(11_000L, true);
        check(sent.size() == 1, "cruise poll throttled to 2s interval");
        c.tick(12_020L, true);
        check(sent.size() == 2, "second cruise poll after 2s");
        respondSf(c, 0x7E8, 12_030L, 0x62, 0x10, 0xE3, 0);
        check(c.cruiseSetSpeed == -1, "0 means no set speed");

        c.tick(14_030L, true);
        respondSf(c, 0x7E8, 14_040L, 0x62, 0x10, 0xE3, 0xFF);
        check(c.cruiseSetSpeed == -1, "0xFF means no set speed");

        c.tick(16_040L, true);
        c.tick(16_950L, true);
        check(c.cruiseSetSpeed == -1, "timeout keeps speed unknown");
        int afterTimeout = sent.size();
        c.tick(17_500L, true);
        check(sent.size() == afterTimeout, "failed $10E3 backs off 4s");

        c.setLightsPolling(true);
        c.tick(18_100L, true);
        tx = lastTx(sent);
        check(tx[0] == Ssm4Client.BIU_TX && tx[2] == 0x22, "BIU lights continue while cruise enabled");
        respondSf(c, Ssm4Client.BIU_RX, 18_110L, 0x62, 0x10, 0xA5, 0xFF);
        check(c.biuLights[0] == 1, "BIU light parsed");

        c.setCruisePolling(false);
        check(c.cruiseSetSpeed == -1, "disabling cruise resets value");
        int before = sent.size();
        for (int k = 0; k < 3; k++) {
            c.tick(21_000L + k * 300, true);
            respondSf(c, Ssm4Client.BIU_RX, 21_010L + k * 300, 0x62, 0x10, 0xA6, 0);
        }
        for (int[] f : sent.subList(before, sent.size())) {
            check(f[0] != 0x7E0, "no ECM cruise poll after disable");
        }

        Ssm4Client mixed = new Ssm4Client((id, data, len) -> sent.add(new int[]{
                id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF}));
        mixed.setCruisePolling(true);
        mixed.setPolling(true);
        long t = 50_000L;
        boolean sawEcmParam = false;
        boolean sawCvt = false;
        for (int i = 0; i < 8; i++) {
            mixed.tick(t, true);
            tx = lastTx(sent);
            if (tx[0] == 0x7E0 && !(tx[3] == 0x10 && tx[4] == 0xE3)) sawEcmParam = true;
            if (tx[0] == 0x7E1) sawCvt = true;
            if (tx[0] == 0x7E0) respondSf(mixed, 0x7E8, t + 10, 0x62, tx[3], tx[4], 90);
            else if (tx[0] == 0x7E1) respondSf(mixed, 0x7E9, t + 10, 0x7F, 0x22, 0x31);
            t += 250;
        }
        check(mixed.cruiseSetSpeed == 90, "cruise speed tracked during full diagnostics");
        check(sawEcmParam && sawCvt, "full diagnostics continues alongside cruise poll");

        System.out.println("V25Test OK: " + checks + " checks passed");
    }
}
