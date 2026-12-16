import com.subaru.canbox.IsoTpTx;
import com.subaru.canbox.Ssm4Client;
import com.subaru.canbox.Ssm4Security;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class V20Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte v : b) sb.append(String.format(java.util.Locale.US, "%02X", v & 0xFF));
        return sb.toString();
    }

    private static void respondSf(Ssm4Client c, int rxId, long now, int... payload) {
        byte[] f = new byte[8];
        f[0] = (byte) payload.length;
        for (int i = 0; i < payload.length; i++) f[i + 1] = (byte) payload[i];
        c.onCanFrame(rxId, f, 8, now);
    }

    private static byte[] reassembleKey(List<int[]> sent, int ffIdx) {
        int[] ff = sent.get(ffIdx);
        check(ff[1] == 0x10 && ff[2] == 18, "FF declares 18-byte key message");
        check(ff[3] == 0x27 && ff[4] == 0x04, "FF starts with 27 04");
        byte[] key = new byte[16];
        for (int i = 0; i < 4; i++) key[i] = (byte) ff[5 + i];
        int[] cf1 = sent.get(ffIdx + 1);
        check(cf1[1] == 0x21, "CF1 sequence number 1");
        for (int i = 0; i < 7; i++) key[4 + i] = (byte) cf1[2 + i];
        int[] cf2 = sent.get(ffIdx + 2);
        check(cf2[1] == 0x22, "CF2 sequence number 2");
        for (int i = 0; i < 5; i++) key[11 + i] = (byte) cf2[2 + i];
        return key;
    }

    private static void feedMultiFrameSeed(Ssm4Client c, long now, byte[] seed) {
        byte[] ff = new byte[]{(byte) 0x10, (byte) 0x12, 0x67, 0x03, seed[0], seed[1], seed[2], seed[3]};
        c.onCanFrame(0x7E9, ff, 8, now);
        byte[] cf1 = new byte[8];
        cf1[0] = 0x21;
        System.arraycopy(seed, 4, cf1, 1, 7);
        c.onCanFrame(0x7E9, cf1, 8, now + 2);
        byte[] cf2 = new byte[8];
        cf2[0] = 0x22;
        System.arraycopy(seed, 11, cf2, 1, 5);
        c.onCanFrame(0x7E9, cf2, 8, now + 4);
    }

    public static void main(String[] args) throws Exception {
        byte[] k = hex("000102030405060708090A0B0C0D0E0F");
        byte[] pt = hex("00112233445566778899AABBCCDDEEFF");
        String fips = "69C4E0D86A7B0430D8CDB78070B4C55A";
        check(toHex(Ssm4Security.computeKeyJce(k, pt)).equals(fips), "JCE AES-128 FIPS-197");
        check(toHex(Ssm4Security.computeKeyPure(k, pt)).equals(fips), "Pure Java AES-128 FIPS-197");
        check(toHex(Ssm4Security.computeKey(Ssm4Security.TCM_KEY_V1, pt)).equals("803802200921FB1511086D12E759DCCA"),
                "Denso SSM4 oracle vector TCM_KEY_V1");
        check(toHex(Ssm4Security.computeKey(Ssm4Security.TCM_KEY_V194, pt)).equals("4AA62F0F8E6246C463611041C9E5E678"),
                "Denso SSM4 oracle vector TCM_KEY_V194");

        List<int[]> txSent = new ArrayList<>();
        IsoTpTx tx = new IsoTpTx((id, data, len) -> txSent.add(new int[]{id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF, data[4] & 0xFF, data[5] & 0xFF, data[6] & 0xFF, data[7] & 0xFF}));
        tx.start(0x7E1, new byte[]{0x22, 0x11, 0x3A}, 100);
        check(tx.getState() == IsoTpTx.DONE && txSent.size() == 1, "IsoTpTx SF immediate");

        byte[] msg18 = new byte[18];
        msg18[0] = 0x27; msg18[1] = 0x04;
        for (int i = 0; i < 16; i++) msg18[2 + i] = (byte) i;
        tx.start(0x7E1, msg18, 200);
        check(tx.getState() == IsoTpTx.WAIT_FC && txSent.size() == 2 && txSent.get(1)[1] == 0x10 && txSent.get(1)[2] == 18, "IsoTpTx FF sent");
        tx.onFrame(0x7E1, new byte[]{0x30, 0x00, 0x05, 0, 0, 0, 0, 0}, 8, 300);
        check(tx.getState() == IsoTpTx.SENDING_CF && txSent.size() == 3 && txSent.get(2)[1] == 0x21, "IsoTpTx CTS sends CF1");
        tx.tick(0x7E1, 304);
        check(txSent.size() == 3, "IsoTpTx respects STmin=5ms");
        tx.tick(0x7E1, 305);
        check(tx.getState() == IsoTpTx.DONE && txSent.size() == 4 && txSent.get(3)[1] == 0x22, "IsoTpTx sends CF2 after STmin");

        tx.start(0x7E1, msg18, 400);
        tx.onFrame(0x7E1, new byte[]{0x30, 0x00, 0x00, 0, 0, 0, 0, 0}, 8, 410);
        check(tx.getState() == IsoTpTx.DONE && txSent.size() == 7, "IsoTpTx STmin=0 sends all CFs");

        tx.start(0x7E1, msg18, 500);
        tx.onFrame(0x7E1, new byte[]{0x30, 0x01, 0x00, 0, 0, 0, 0, 0}, 8, 510);
        check(tx.getState() == IsoTpTx.WAIT_FC && txSent.size() == 9, "IsoTpTx block size 1 waits for FC");
        tx.onFrame(0x7E1, new byte[]{0x30, 0x00, 0x00, 0, 0, 0, 0, 0}, 8, 520);
        check(tx.getState() == IsoTpTx.DONE && txSent.size() == 10, "IsoTpTx second FC completes");

        tx.start(0x7E1, msg18, 600);
        tx.onFrame(0x7E1, new byte[]{0x32, 0x00, 0x00, 0, 0, 0, 0, 0}, 8, 610);
        check(tx.getState() == IsoTpTx.ERROR && !tx.isActive(), "IsoTpTx overflow aborts");

        List<int[]> sent = new ArrayList<>();
        Ssm4Client client = new Ssm4Client((id, data, len) -> sent.add(new int[]{
                id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF,
                data[4] & 0xFF, data[5] & 0xFF, data[6] & 0xFF, data[7] & 0xFF}));
        client.setPolling(true);
        long t = 20_000L;

        for (int i = 0; i < 6; i++) {
            client.tick(t, true);
            int[] last = sent.get(sent.size() - 1);
            check(last[0] == 0x7E0 && last[2] == 0x22, "ECM poll #" + i);
            respondSf(client, 0x7E8, t + 10, 0x62, last[3], last[4], 0x80, 0x00);
            t += 300;
        }

        client.tick(t, true);
        int[] sessReq = sent.get(sent.size() - 1);
        check(sessReq[0] == 0x7E1 && sessReq[1] == 2 && sessReq[2] == 0x10 && sessReq[3] == 0x03,
                "TCM unlock starts with 10 03 extended session");
        respondSf(client, 0x7E9, t + 5, 0x50, 0x03);
        int[] methReq = sent.get(sent.size() - 1);
        check(methReq[0] == 0x7E1 && methReq[1] == 3 && methReq[2] == 0x22 && methReq[3] == 0x02 && methReq[4] == 0x50,
                "then queries SecurityMethod 22 02 50");
        respondSf(client, 0x7E9, t + 6, 0x62, 0x02, 0x50, 0x80);
        int[] verReq = sent.get(sent.size() - 1);
        check(verReq[0] == 0x7E1 && verReq[1] == 5 && verReq[2] == 0x22 && verReq[3] == 0x02 && verReq[4] == 0x51 && verReq[5] == 0x00 && verReq[6] == 0x01,
                "then queries key version 22 02 51 00 01");
        respondSf(client, 0x7E9, t + 10, 0x7F, 0x22, 0x31);
        int[] seedReq = sent.get(sent.size() - 1);
        check(seedReq[0] == 0x7E1 && seedReq[1] == 2 && seedReq[2] == 0x27 && seedReq[3] == 0x03,
                "NRC 31 on key-version DID falls back to V1 and sends 27 03");

        byte[] seed = hex("00112233445566778899AABBCCDDEEFF");
        feedMultiFrameSeed(client, t + 20, seed);
        int fcIdx = -1;
        for (int i = 0; i < sent.size(); i++) {
            if (sent.get(i)[0] == 0x7E1 && sent.get(i)[1] == 0x30) fcIdx = i;
        }
        check(fcIdx >= 0, "client sent ISO-TP Flow Control for multi-frame seed");
        int ffIdx = fcIdx + 1;
        check(sent.get(ffIdx)[1] == 0x10, "client sent FF of 27 04 key after receiving seed");
        client.onCanFrame(0x7E9, new byte[]{0x30, 0x00, 0x00, 0, 0, 0, 0, 0}, 8, t + 30);
        byte[] expectedKey = hex("803802200921FB1511086D12E759DCCA");
        byte[] actualKey = reassembleKey(sent, ffIdx);
        check(Arrays.equals(actualKey, expectedKey), "27 04 multi-frame key matches Denso AES-128");

        respondSf(client, 0x7E9, t + 40, 0x67, 0x04);
        int[] afterUnlock = sent.get(sent.size() - 1);
        check(afterUnlock[0] == 0x7E1 && afterUnlock[1] == 3 && afterUnlock[2] == 0x22 && afterUnlock[3] == 0x11 && afterUnlock[4] == 0x3A,
                "after unlock client immediately polls 22 11 3A");
        respondSf(client, 0x7E9, t + 50, 0x62, 0x11, 0x3A, 0x01, 0x00);
        List<String[]> rows = client.getParamRows();
        check("10.00 МПа".equals(rows.get(6)[2]), "CVT secondary pressure 10.00 MPa, got " + rows.get(6)[2]);
        check(rows.get(6)[1].contains("вторичное"), "pressure label shows secondary");

        t += 300;
        client.tick(t, true);
        int[] atfReq = sent.get(sent.size() - 1);
        check(atfReq[0] == 0x7E1 && atfReq[2] == 0x22 && atfReq[3] == 0x10 && atfReq[4] == 0xD2,
                "ATF FixedPid polled directly without unlock");
        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xD2, 0x96);
        check("100 °C".equals(client.getParamRows().get(7)[2]), "ATF temp 100 C");

        t += 300;
        client.tick(t, true);
        int[] gearReq = sent.get(sent.size() - 1);
        check(gearReq[0] == 0x7E1 && gearReq[2] == 0x22 && gearReq[3] == 0x10 && gearReq[4] == 0xC6,
                "gear polled directly while TCM session fresh");
        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xC6, 0x04);
        check("4".equals(client.getParamRows().get(8)[2]), "engaged gear 4");

        t += 13500;
        for (int i = 0; i < 6; i++) {
            client.tick(t, true);
            int[] last = sent.get(sent.size() - 1);
            check(last[0] == 0x7E0, "ECM poll after gear #" + i);
            respondSf(client, 0x7E8, t + 10, 0x62, last[3], last[4], 0x80, 0x00);
            t += 300;
        }
        client.tick(t, true);
        int[] relock = sent.get(sent.size() - 1);
        check(relock[0] == 0x7E1 && relock[2] == 0x10 && relock[3] == 0x03,
                "TCM session TTL expiry triggers re-unlock via 10 03");
        respondSf(client, 0x7E9, t + 5, 0x50, 0x03);
        respondSf(client, 0x7E9, t + 6, 0x62, 0x02, 0x50, 0x80);
        respondSf(client, 0x7E9, t + 10, 0x62, 0x02, 0x51, 0x00, 0x01, 0xC2);
        feedMultiFrameSeed(client, t + 20, seed);
        int ff2Idx = sent.size() - 1;
        client.onCanFrame(0x7E9, new byte[]{0x30, 0x00, 0x00, 0, 0, 0, 0, 0}, 8, t + 30);
        check(Arrays.equals(reassembleKey(sent, ff2Idx), hex("4AA62F0F8E6246C463611041C9E5E678")),
                "key-version 0xC2 selects TCM_KEY_V194");
        respondSf(client, 0x7E9, t + 40, 0x7F, 0x27, 0x35);
        check(client.getStatus().contains("35"), "invalidKey NRC 35 surfaced");

        t += 300;
        client.tick(t, true);
        int[] cooldownPoll = sent.get(sent.size() - 1);
        check(cooldownPoll[0] == 0x7E1 && cooldownPoll[2] == 0x22 && cooldownPoll[3] == 0x10 && cooldownPoll[4] == 0xD2,
                "cooldown still allows ATF FixedPid poll");
        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xD2, 0x64);
        check("50 °C".equals(client.getParamRows().get(7)[2]), "ATF temp still updates during cooldown");

        t += 300;
        client.tick(t, true);
        int[] lockedGear = sent.get(sent.size() - 1);
        check(lockedGear[0] == 0x7E1 && lockedGear[3] == 0x10 && lockedGear[4] == 0xC6,
                "cooldown polls gear directly");
        respondSf(client, 0x7E9, t + 10, 0x7F, 0x22, 0x7F);
        check(client.getParamRows().get(8)[2].contains("NRC 7F"), "session NRC 7F visible on gear row");

        t += 4500;
        for (int i = 0; i < 6; i++) {
            client.tick(t, true);
            int[] last = sent.get(sent.size() - 1);
            check(last[0] == 0x7E0, "ECM poll before cooldown end #" + i);
            respondSf(client, 0x7E8, t + 10, 0x62, last[3], last[4], 0x80, 0x00);
            t += 300;
        }
        client.tick(t, true);
        int[] zeroSess = sent.get(sent.size() - 1);
        check(zeroSess[0] == 0x7E1 && zeroSess[2] == 0x10 && zeroSess[3] == 0x03, "unlock retried after cooldown with 10 03");
        respondSf(client, 0x7E9, t + 5, 0x7F, 0x10, 0x7F);
        respondSf(client, 0x7E9, t + 6, 0x62, 0x02, 0x50, 0x80);
        int[] zeroVer = sent.get(sent.size() - 1);
        check(zeroVer[0] == 0x7E1 && zeroVer[1] == 5 && zeroVer[3] == 0x02, "NRC 7F on 10 03 still proceeds to key-version query");
        respondSf(client, 0x7E9, t + 10, 0x7F, 0x22, 0x31);
        feedMultiFrameSeed(client, t + 20, new byte[16]);
        int[] direct = sent.get(sent.size() - 1);
        check(direct[1] == 3 && direct[2] == 0x22 && direct[3] == 0x11 && direct[4] == 0x3A,
                "all-zero seed skips 27 04 and polls directly");
        respondSf(client, 0x7E9, t + 30, 0x62, 0x11, 0x3A, 0x01, 0x80);
        check("15.00 МПа".equals(client.getParamRows().get(6)[2]), "pressure recovered after zero-seed unlock");

        Ssm4Client nrcClient = new Ssm4Client((id, data, len) -> { });
        nrcClient.setPolling(true);
        long tn = 50_000L;
        for (int i = 0; i < 3; i++) {
            nrcClient.tick(tn, true);
            respondSf(nrcClient, 0x7E8, tn + 10, 0x7F, 0x22, 0x31);
            tn += 300;
        }
        check("NRC 31".equals(nrcClient.getParamRows().get(0)[2]), "ECM NRC 31 visible in row");

        System.out.println("V20Test OK: " + checks + " checks passed");
    }
}
