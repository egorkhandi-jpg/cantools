import com.subaru.canbox.Ssm4Client;
import com.subaru.canbox.Ssm4Security;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class V22Test {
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
        for (byte v : b) sb.append(String.format(Locale.US, "%02X", v & 0xFF));
        return sb.toString();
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
        for (int i = 0; i < 6; i++) {
            c.tick(t, true);
            int[] last = lastTx(sent);
            check(last[0] == 0x7E0 && last[2] == 0x22, "ECM poll #" + i);
            respondSf(c, 0x7E8, t + 10, 0x62, last[3], last[4], 0x80, 0x00);
            t += 300;
        }
        return t;
    }

    private static int refF(int x) {
        int[] sbox = {
                5, 6, 7, 1, 9, 12, 13, 8, 10, 13, 2, 11, 15, 4, 0, 3,
                11, 4, 6, 0, 15, 2, 13, 9, 5, 12, 1, 10, 3, 13, 14, 8
        };
        int y = (sbox[((x & 1) << 4) | ((x >>> 12) & 15)] << 12)
                | (sbox[(x >>> 8) & 31] << 8)
                | (sbox[(x >>> 4) & 31] << 4)
                | sbox[x & 31];
        return ((y << 13) | (y >>> 3)) & 0xFFFF;
    }

    private static byte[] refLegacy(int sec, byte[] seed) {
        int s0 = seed[0] & 255, s1 = seed[1] & 255, s2 = seed[2] & 255, s3 = seed[3] & 255;
        int s32 = sec == 5 ? ((s2 << 24) | (s1 << 16) | (s3 << 8) | s0)
                : ((s2 << 24) | (s0 << 16) | (s1 << 8) | s3);
        int[] kt = Ssm4Security.TCM_LEGACY_KEY_TABLE;
        int[] v = new int[18];
        v[0] = s32 & 0xFFFF;
        v[1] = s32 >>> 16;
        v[2] = (v[1] ^ refF(kt[15] ^ v[0])) & 0xFFFF;
        v[3] = (v[0] ^ refF(kt[14] ^ v[2])) & 0xFFFF;
        for (int i = 3; i <= 16; i++) v[i + 1] = (v[i - 1] ^ refF(kt[16 - i] ^ v[i])) & 0xFFFF;
        int k = (v[17] << 16) | v[16];
        return sec == 5
                ? new byte[]{(byte) k, (byte) (k >>> 8), (byte) (k >>> 24), (byte) (k >>> 16)}
                : new byte[]{(byte) k, (byte) (k >>> 16), (byte) (k >>> 8), (byte) (k >>> 24)};
    }

    public static void main(String[] args) {
        check("7524247F".equals(toHex(Ssm4Security.computeLegacyKey(3, hex("00112233")))),
                "Denso DLL vector 00112233 -> 7524247F");
        check("DE0CCDE8".equals(toHex(Ssm4Security.computeLegacyKey(3, hex("01020304")))),
                "Denso DLL vector 01020304 -> DE0CCDE8");
        check("85CCD229".equals(toHex(Ssm4Security.computeLegacyKey(3, hex("A5B6C7D8")))),
                "Denso DLL vector A5B6C7D8 -> 85CCD229");
        check("15D5F2BB".equals(toHex(Ssm4Security.computeLegacyKey(3, hex("00000001")))),
                "Denso DLL vector 00000001 -> 15D5F2BB");
        java.util.Random rnd = new java.util.Random(777);
        for (int i = 0; i < 50; i++) {
            byte[] s = new byte[4];
            rnd.nextBytes(s);
            check(Arrays.equals(Ssm4Security.computeLegacyKey(3, s), refLegacy(3, s)),
                    "random legacy vector #" + i);
        }

        List<int[]> sent = new ArrayList<>();
        List<String> logs = new ArrayList<>();
        Ssm4Client client = new Ssm4Client((id, data, len) -> sent.add(new int[]{
                id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF,
                data[4] & 0xFF, data[5] & 0xFF, data[6] & 0xFF, data[7] & 0xFF}));
        client.setLogSink(logs::add);
        client.setPolling(true);
        long t = 600_000L;

        t = pollEcmBlock(client, sent, t);

        client.tick(t, true);
        check(lastTx(sent)[0] == 0x7E1 && lastTx(sent)[2] == 0x10 && lastTx(sent)[3] == 0x03,
                "first CVT poll starts 10 03 unlock");
        respondSf(client, 0x7E9, t + 5, 0x50, 0x03);
        check(lastTx(sent)[3] == 0x02 && lastTx(sent)[4] == 0x50, "queries 22 02 50");
        respondSf(client, 0x7E9, t + 10, 0x62, 0x02, 0x50, 0x00);
        check(lastTx(sent)[2] == 0x27 && lastTx(sent)[3] == 0x03,
                "SecurityMethod=0 goes straight to 27 03 (legacy)");
        respondSf(client, 0x7E9, t + 15, 0x67, 0x03, 0x11, 0x22, 0x33, 0x44);
        int[] keyFrame = lastTx(sent);
        check(keyFrame[0] == 0x7E1 && keyFrame[1] == 6 && keyFrame[2] == 0x27 && keyFrame[3] == 0x04,
                "legacy 4-byte seed answered with single-frame 27 04 (len=6)");
        byte[] expectedKey = Ssm4Security.computeLegacyKey(3, hex("11223344"));
        check(keyFrame[4] == (expectedKey[0] & 0xFF) && keyFrame[5] == (expectedKey[1] & 0xFF)
                        && keyFrame[6] == (expectedKey[2] & 0xFF) && keyFrame[7] == (expectedKey[3] & 0xFF),
                "legacy key bytes match Denso algorithm");

        respondSf(client, 0x7E9, t + 20, 0x67, 0x04);
        check(lastTx(sent)[2] == 0x22 && lastTx(sent)[3] == 0x11 && lastTx(sent)[4] == 0x3A,
                "after legacy unlock polls 22 11 3A");
        respondSf(client, 0x7E9, t + 25, 0x62, 0x11, 0x3A, 0x01, 0x00);
        check("10.00 МПа".equals(client.getParamRows().get(6)[2]), "secondary pulley pressure 10.00 MPa");
        t += 300;

        client.tick(t, true);
        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xD2, 0x96);
        t += 300;
        client.tick(t, true);
        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xC6, 0x05);
        check("5".equals(client.getParamRows().get(8)[2]), "engaged gear 5 after legacy unlock");
        t += 300;
        t = pollEcmBlock(client, sent, t);
        client.tick(t, true);
        if (lastTx(sent)[2] == 0x3E) client.onTxIdle();
        respondSf(client, 0x7E9, t + 10, 0x7F, 0x22, 0x12);
        check(client.getParamRows().get(6)[2].contains("NRC 12"), "NRC 12 in active session flagged for re-unlock");
        t += 300;
        client.tick(t, true);
        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xD2, 0x96);
        t += 300;
        client.tick(t, true);
        check(lastTx(sent)[0] == 0x7E1 && lastTx(sent)[2] == 0x10 && lastTx(sent)[3] == 0x03,
                "NRC 12 on CVT DID triggers 10 03 re-unlock");

        Ssm4Client c2 = new Ssm4Client((id, data, len) -> sent.add(new int[]{
                id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF,
                data[4] & 0xFF, data[5] & 0xFF, data[6] & 0xFF, data[7] & 0xFF}));
        c2.setPolling(true);
        long t2 = 700_000L;
        t2 = pollEcmBlock(c2, sent, t2);
        c2.tick(t2, true);
        respondSf(c2, 0x7E9, t2 + 5, 0x50, 0x03);
        respondSf(c2, 0x7E9, t2 + 6, 0x62, 0x02, 0x50, 0x80);
        respondSf(c2, 0x7E9, t2 + 10, 0x62, 0x02, 0x51, 0x00, 0x01, 0xC2);
        respondSf(c2, 0x7E9, t2 + 15, 0x67, 0x03, 0x00, 0x00, 0x00, 0x01);
        int[] autoLegacy = lastTx(sent);
        check(autoLegacy[1] == 6 && autoLegacy[2] == 0x27 && autoLegacy[3] == 0x04,
                "4-byte seed auto-detected even when 0250=0x80");
        check(autoLegacy[4] == 0x15 && autoLegacy[5] == 0xD5 && autoLegacy[6] == 0xF2 && autoLegacy[7] == 0xBB,
                "auto-detected legacy key matches 00000001 vector, got " + Arrays.toString(autoLegacy));

        Ssm4Client c3 = new Ssm4Client((id, data, len) -> sent.add(new int[]{
                id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF, 0, 0, 0, 0}));
        c3.setPolling(true);
        long t3 = 800_000L;
        t3 = pollEcmBlock(c3, sent, t3);
        c3.tick(t3, true);
        respondSf(c3, 0x7E9, t3 + 5, 0x50, 0x03);
        respondSf(c3, 0x7E9, t3 + 6, 0x62, 0x02, 0x50, 0x00);
        respondSf(c3, 0x7E9, t3 + 10, 0x67, 0x03, 0x00, 0x00, 0x00, 0x00);
        check(lastTx(sent)[2] == 0x22 && lastTx(sent)[3] == 0x11 && lastTx(sent)[4] == 0x3A,
                "all-zero 4-byte seed skips 27 04 and polls directly");

        System.out.println("V22Test OK: " + checks + " checks passed");
    }
}
