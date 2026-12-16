import com.subaru.canbox.Ssm4Client;

import java.util.ArrayList;
import java.util.List;

public final class V23Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    private static void respondSf(Ssm4Client c, int rxId, long now, int... payload) {
        byte[] f = new byte[8];
        f[0] = (byte) payload.length;
        for (int i = 0; i < payload.length; i++) f[i + 1] = (byte) payload[i];
        c.onCanFrame(rxId, f, 8, now);
    }

    private static int[] lastTx(List<int[]> sent) {
        return sent.get(sent.size() - 1);
    }

    private static long pollEcmBlock(Ssm4Client c, List<int[]> sent, long t) {
        int done = 0;
        int guard = 0;
        while (done < 6 && guard++ < 24) {
            c.tick(t, true);
            int[] last = lastTx(sent);
            if (last[0] == 0x7E0 && last[2] == 0x22) {
                respondSf(c, 0x7E8, t + 10, 0x62, last[3], last[4], 0x80, 0x00);
                done++;
            } else if (last[0] == 0x7E1) {
                if (last[2] == 0x22 && last[3] == 0x11) respondSf(c, 0x7E9, t + 10, 0x62, 0x11, 0x3A, 0x01, 0x00);
                else if (last[2] == 0x22 && last[3] == 0x10 && last[4] == 0xD2)
                    respondSf(c, 0x7E9, t + 10, 0x62, 0x10, 0xD2, 0x96);
                else if (last[2] == 0x22 && last[3] == 0x10 && last[4] == 0xC6)
                    respondSf(c, 0x7E9, t + 10, 0x7F, 0x22, 0x31);
            }
            t += 300;
        }
        check(done == 6, "ECM block completed");
        return t;
    }

    private static void legacyUnlock(Ssm4Client c, List<int[]> sent, long t) {
        respondSf(c, 0x7E9, t + 5, 0x50, 0x03);
        check(lastTx(sent)[3] == 0x02 && lastTx(sent)[4] == 0x50, "queries 22 02 50");
        respondSf(c, 0x7E9, t + 7, 0x62, 0x02, 0x50, 0x00);
        check(lastTx(sent)[2] == 0x27 && lastTx(sent)[3] == 0x03, "legacy 27 03");
        respondSf(c, 0x7E9, t + 12, 0x67, 0x03, 0x11, 0x22, 0x33, 0x44);
        respondSf(c, 0x7E9, t + 18, 0x67, 0x04);
    }

    public static void main(String[] args) {
        List<int[]> sent = new ArrayList<>();
        Ssm4Client client = new Ssm4Client((id, data, len) -> sent.add(new int[]{
                id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF,
                data[4] & 0xFF, data[5] & 0xFF, data[6] & 0xFF, data[7] & 0xFF}));
        client.setPolling(true);
        long t = 900_000L;

        t = pollEcmBlock(client, sent, t);
        client.tick(t, true);
        check(lastTx(sent)[2] == 0x10 && lastTx(sent)[3] == 0x03, "first unlock 10 03");
        legacyUnlock(client, sent, t);
        check(lastTx(sent)[3] == 0x11 && lastTx(sent)[4] == 0x3A, "polls 113A after legacy unlock");
        respondSf(client, 0x7E9, t + 22, 0x62, 0x11, 0x3A, 0x01, 0x00);
        t += 300;
        client.tick(t, true);
        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xD2, 0x96);
        t += 300;
        client.tick(t, true);
        respondSf(client, 0x7E9, t + 10, 0x7F, 0x22, 0x31);
        t += 300;
        t = pollEcmBlock(client, sent, t);
        client.tick(t, true);
        check(lastTx(sent)[2] == 0x10 && lastTx(sent)[3] == 0x03, "NRC 31 on 10C6 triggers one re-unlock");
        legacyUnlock(client, sent, t);
        respondSf(client, 0x7E9, t + 22, 0x62, 0x11, 0x3A, 0x01, 0x10);
        t += 300;
        client.tick(t, true);
        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xD2, 0x96);
        t += 300;
        client.tick(t, true);
        respondSf(client, 0x7E9, t + 10, 0x7F, 0x22, 0x31);
        check("NRC 31".equals(client.getParamRows().get(8)[2]), "10C6 marked unsupported after re-unlock");

        int before = sent.size();
        boolean saw103 = false;
        for (int cycle = 0; cycle < 3; cycle++) {
            t = pollEcmBlock(client, sent, t + 300);
            for (int k = 0; k < 3; k++) {
                t += 300;
                client.tick(t, true);
                if (lastTx(sent)[2] == 0x3E) client.onTxIdle();
                int[] last = lastTx(sent);
                if (last[0] == 0x7E1 && last[2] == 0x10 && last[3] == 0x03) saw103 = true;
                if (last[0] == 0x7E1) {
                    if (last[2] == 0x22 && last[3] == 0x11) respondSf(client, 0x7E9, t + 10, 0x62, 0x11, 0x3A, 0x01, 0x20);
                    else if (last[2] == 0x22 && last[3] == 0x10 && last[4] == 0xD2)
                        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xD2, 0x96);
                    else if (last[2] == 0x22 && last[3] == 0x10 && last[4] == 0xC6)
                        respondSf(client, 0x7E9, t + 10, 0x7F, 0x22, 0x31);
                }
            }
        }
        check(sent.size() > before, "polling continues after 10C6 unsupported");
        check(!saw103, "unsupported 10C6 does not trigger more 10 03 unlock chains");

        System.out.println("V23Test OK: " + checks + " checks passed");
    }
}
