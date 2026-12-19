import com.subaru.canbox.Op2StreamParser;
import com.subaru.canbox.Ssm4Client;
import com.subaru.canbox.TpmsProtocol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class V21Test {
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

    private static void feedZeroSeed(Ssm4Client c, long now) {
        byte[] ff = new byte[]{(byte) 0x10, (byte) 0x12, 0x67, 0x03, 0, 0, 0, 0};
        c.onCanFrame(0x7E9, ff, 8, now);
        c.onCanFrame(0x7E9, new byte[]{0x21, 0, 0, 0, 0, 0, 0, 0}, 8, now + 1);
        c.onCanFrame(0x7E9, new byte[]{0x22, 0, 0, 0, 0, 0, 0, 0}, 8, now + 2);
    }

    private static void unlockTcm(Ssm4Client c, List<int[]> sent, long t) {
        respondSf(c, 0x7E9, t + 5, 0x50, 0x03);
        check(lastTx(sent)[3] == 0x02 && lastTx(sent)[4] == 0x50, "unlock queries SecurityMethod 0250");
        respondSf(c, 0x7E9, t + 7, 0x62, 0x02, 0x50, 0x80);
        check(lastTx(sent)[3] == 0x02 && lastTx(sent)[4] == 0x51, "unlock queries key version");
        respondSf(c, 0x7E9, t + 10, 0x62, 0x02, 0x51, 0x00, 0x01, 0xC2);
        check(lastTx(sent)[2] == 0x27 && lastTx(sent)[3] == 0x03, "unlock requests seed 27 03");
        feedZeroSeed(c, t + 15);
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

    public static void main(String[] args) {
        List<int[]> sent = new ArrayList<>();
        List<String> logs = new ArrayList<>();
        Ssm4Client client = new Ssm4Client((id, data, len) -> sent.add(new int[]{
                id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF,
                data[4] & 0xFF, data[5] & 0xFF, data[6] & 0xFF, data[7] & 0xFF}));
        client.setLogSink(logs::add);
        client.setPolling(true);
        long t = 100_000L;

        t = pollEcmBlock(client, sent, t);

        client.tick(t, true);
        check(lastTx(sent)[2] == 0x10 && lastTx(sent)[3] == 0x03, "first CVT poll starts 10 03");
        unlockTcm(client, sent, t);
        check(lastTx(sent)[2] == 0x22 && lastTx(sent)[3] == 0x11 && lastTx(sent)[4] == 0x3A, "after unlock polls 113A");
        respondSf(client, 0x7E9, t + 20, 0x62, 0x11, 0x3A, 0x01, 0x00);
        t += 300;

        client.tick(t, true);
        check(lastTx(sent)[3] == 0x10 && lastTx(sent)[4] == 0xD2, "polls ATF 10D2");
        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xD2, 0x96);
        t += 300;

        client.tick(t, true);
        check(lastTx(sent)[3] == 0x10 && lastTx(sent)[4] == 0xC6, "polls gear 10C6");
        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xC6, 0x03);
        check("3".equals(client.getParamRows().get(8)[2]), "gear reads 3");
        t += 300;

        t = pollEcmBlock(client, sent, t);

        client.tick(t, true);
        check(lastTx(sent)[0] == 0x7E1 && lastTx(sent)[1] == 2 && lastTx(sent)[2] == 0x3E && lastTx(sent)[3] == 0x80,
                "TCM keep-alive sends 3E 80 before CVT poll after idle");
        client.onTxIdle();
        check(lastTx(sent)[1] == 3 && lastTx(sent)[2] == 0x22 && lastTx(sent)[3] == 0x11 && lastTx(sent)[4] == 0x3A,
                "onTxIdle chains from 3E 80 directly to 22 11 3A without full re-unlock");
        respondSf(client, 0x7E9, t + 10, 0x62, 0x11, 0x3A, 0x01, 0x10);
        t += 300;

        client.tick(t, true);
        check(lastTx(sent)[3] == 0x10 && lastTx(sent)[4] == 0xD2, "ATF after keepalive");
        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xD2, 0x97);
        t += 300;

        client.tick(t, true);
        check(lastTx(sent)[3] == 0x10 && lastTx(sent)[4] == 0xC6, "gear after keepalive");
        respondSf(client, 0x7E9, t + 10, 0x7F, 0x22, 0x31);
        check(client.getParamRows().get(8)[2].contains("сессия"), "first NRC 31 triggers one session re-unlock");
        t += 300;
        t = pollEcmBlock(client, sent, t);
        client.tick(t, true);
        check(lastTx(sent)[2] == 0x10 && lastTx(sent)[3] == 0x03, "session re-unlock starts 10 03");
        unlockTcm(client, sent, t);
        respondSf(client, 0x7E9, t + 20, 0x62, 0x11, 0x3A, 0x01, 0x10);
        t += 300;
        client.tick(t, true);
        respondSf(client, 0x7E9, t + 10, 0x62, 0x10, 0xD2, 0x96);
        t += 300;
        client.tick(t, true);
        respondSf(client, 0x7E9, t + 10, 0x7F, 0x22, 0x31);
        check("NRC 31".equals(client.getParamRows().get(8)[2]), "second NRC 31 after re-unlock marks DID unsupported");
        t += 300;
        t = pollEcmBlock(client, sent, t);
        client.tick(t, true);
        if (lastTx(sent)[2] == 0x3E) client.onTxIdle();
        check(lastTx(sent)[2] == 0x22 && lastTx(sent)[3] == 0x11 && lastTx(sent)[4] == 0x3A,
                "unsupported 10C6 does not trigger endless re-unlock loop");
        respondSf(client, 0x7E9, t + 10, 0x62, 0x11, 0x3A, 0x01, 0x10);

        Ssm4Client c2 = new Ssm4Client((id, data, len) -> sent.add(new int[]{
                id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF, 0, 0, 0, 0}));
        c2.setPolling(true);
        long t2 = 200_000L;
        t2 = pollEcmBlock(c2, sent, t2);
        c2.tick(t2, true);
        unlockTcm(c2, sent, t2);
        respondSf(c2, 0x7E9, t2 + 20, 0x62, 0x11, 0x3A, 0x01, 0x00);
        t2 += 300;
        c2.tick(t2, true);
        respondSf(c2, 0x7E9, t2 + 10, 0x62, 0x10, 0xD2, 0x96);
        t2 += 300;
        c2.tick(t2, true);
        respondSf(c2, 0x7E9, t2 + 10, 0x62, 0x10, 0xC6, 0x04);
        t2 += 2500;
        t2 = pollEcmBlock(c2, sent, t2);
        c2.tick(t2, true);
        if (lastTx(sent)[2] == 0x3E) c2.onTxIdle();
        int[] beforeExpired = lastTx(sent);
        check(beforeExpired[3] == 0x11 && beforeExpired[4] == 0x3A, "CVT pressure polled after idle");
        respondSf(c2, 0x7E9, t2 + 10, 0x7F, 0x22, 0x31);
        check(c2.getParamRows().get(6)[2].contains("сессия"), "expired session NRC 31 flagged as session issue");
        t2 += 300;
        c2.tick(t2, true);
        respondSf(c2, 0x7E9, t2 + 10, 0x62, 0x10, 0xD2, 0x96);
        t2 += 300;
        c2.tick(t2, true);
        check(lastTx(sent)[0] == 0x7E1 && lastTx(sent)[2] == 0x10 && lastTx(sent)[3] == 0x03,
                "expired session NRC 31 triggers immediate 10 03 re-unlock on next CVT param");
        unlockTcm(c2, sent, t2);
        check(lastTx(sent)[3] == 0x10 && lastTx(sent)[4] == 0xC6, "gear retried immediately after re-unlock");
        respondSf(c2, 0x7E9, t2 + 20, 0x62, 0x10, 0xC6, 0x06);
        check("6".equals(c2.getParamRows().get(8)[2]), "gear recovers to 6 after re-unlock");

        Ssm4Client c3 = new Ssm4Client((id, data, len) -> sent.add(new int[]{
                id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF, 0, 0, 0, 0}));
        c3.setPolling(true);
        long t3 = 300_000L;
        t3 = pollEcmBlock(c3, sent, t3);
        c3.tick(t3, true);
        respondSf(c3, 0x7E9, t3 + 5, 0x50, 0x03);
        respondSf(c3, 0x7E9, t3 + 6, 0x62, 0x02, 0x50, 0x80);
        respondSf(c3, 0x7E9, t3 + 10, 0x7F, 0x22, 0x31);
        check(lastTx(sent)[2] == 0x27 && lastTx(sent)[3] == 0x03, "27 03 sent");
        respondSf(c3, 0x7E9, t3 + 15, 0x7F, 0x27, 0x37);
        check(lastTx(sent)[2] == 0x27 && lastTx(sent)[3] == 0x03, "NRC 37 retries 27 03");
        feedZeroSeed(c3, t3 + 20);
        check(lastTx(sent)[2] == 0x22 && lastTx(sent)[3] == 0x11 && lastTx(sent)[4] == 0x3A,
                "NRC 37 retry recovers unlock");

        Ssm4Client biu = new Ssm4Client((id, data, len) -> sent.add(new int[]{
                id, data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF, 0, 0, 0, 0}));
        biu.setLightsPolling(true);
        long tb = 400_000L;
        biu.tick(tb, true);
        respondSf(biu, Ssm4Client.BIU_RX, tb + 10, 0x62, 0x10, 0xA5, 0xFF);
        tb += 200;
        for (int round = 0; round < 2; round++) {
            for (int k = 0; k < 3; k++) {
                biu.tick(tb, true);
                check(lastTx(sent)[0] == Ssm4Client.BIU_TX, "BIU poll in backoff round " + round);
                biu.tick(tb + 400, true);
                tb += 500;
            }
            if (round == 0) {
                biu.tick(tb, true);
                check(lastTx(sent)[3] == 0x10 && lastTx(sent)[4] == 0xA5, "backed-off DID skipped on wrap");
                respondSf(biu, Ssm4Client.BIU_RX, tb + 10, 0x62, 0x10, 0xA5, 0x00);
                tb += 200;
            }
        }
        int beforeBackoff = sent.size();
        for (int k = 0; k < 6; k++) {
            biu.tick(tb, true);
            check(lastTx(sent)[4] != 0xA6, "failing BIU DID 10A6 is skipped during 2.5s backoff");
            respondSf(biu, Ssm4Client.BIU_RX, tb + 10, 0x62, lastTx(sent)[3], lastTx(sent)[4], 0x00);
            tb += 200;
        }
        check(sent.size() > beforeBackoff, "other BIU DIDs continue polling during backoff");
        biu.tick(tb + 1000, true);
        check(lastTx(sent)[3] == 0x10 && lastTx(sent)[4] == 0xA6, "backed-off BIU DID retried after 2.5s");
        respondSf(biu, Ssm4Client.BIU_RX, tb + 1010, 0x62, 0x10, 0xA6, 0xFF);
        check(biu.biuLights[1] == 1, "BIU turnRight recovers after backoff");

        Ssm4Client isoErr = new Ssm4Client((id, data, len) -> { });
        isoErr.setLightsPolling(true);
        isoErr.tick(500_000L, true);
        check(isoErr.isBusy(), "job active before ISO-TP error");
        isoErr.onCanFrame(Ssm4Client.BIU_RX, new byte[]{0x10, 0x12, 0x62, 0x10, (byte) 0xA5, 1, 2, 3}, 8, 500_010L);
        isoErr.onCanFrame(Ssm4Client.BIU_RX, new byte[]{0x22, 4, 5, 6, 7, 8, 9, 10}, 8, 500_020L);
        check(!isoErr.isBusy(), "ISO-TP sequence error aborts job immediately without 900ms stall");

        Op2StreamParser op = new Op2StreamParser();
        byte[] frame = new byte[]{'a', 'r', '5', 17, 0, 0, 0, 0, 0, 0, 0, 0x01, 0x48, 0x0E, 0x11, (byte) 0xD6, (byte) 0x82, 0x41, 0x00, (byte) 0xFF, 0x01};
        byte[] stream = ("aro 41\r\narr 16 14250 42\r\nare 9 43\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] all = Arrays.copyOf(stream, stream.length + frame.length);
        System.arraycopy(frame, 0, all, stream.length, frame.length);
        List<Op2StreamParser.Token> tokens = new ArrayList<>();
        java.util.Random rnd = new java.util.Random(42);
        for (int off = 0; off < all.length; ) {
            int n = Math.min(all.length - off, 1 + rnd.nextInt(7));
            op.feed(Arrays.copyOfRange(all, off, off + n), n);
            off += n;
            Op2StreamParser.Token tok;
            while ((tok = op.poll()) != null) tokens.add(tok);
        }
        check(tokens.size() == 4, "parser produced 3 ASCII lines + 1 CAN frame");
        check(tokens.get(0).line.equals("aro 41"), "aro line parsed");
        check(tokens.get(1).line.equals("arr 16 14250 42"), "arr vbatt line parsed");
        check(tokens.get(2).line.equals("are 9 43"), "are TX error line parsed");
        check(tokens.get(3).type == Op2StreamParser.FRAME && tokens.get(3).id == 0x148 && tokens.get(3).data[6] == (byte) 0xFF,
                "binary 0x148 frame survives interleaved ASCII");

        TpmsProtocol.State tpms = new TpmsProtocol.State();
        byte[] hs = TpmsProtocol.withXor(new byte[]{0x55, (byte) 0xAA, 0x06, (byte) 0xA5, 0x01});
        check(tpms.onFrame(hs) && tpms.handshaken, "TPMS handshake frame accepted");
        byte[] wheel = TpmsProtocol.buildWheelPacket(0x00, 67, 74, 0x00, 30, 1);
        TpmsProtocol.Parser parser = new TpmsProtocol.Parser();
        for (byte b : wheel) parser.feed(new byte[]{b}, 1);
        byte[] parsed = parser.poll();
        check(parsed != null && tpms.onFrame(parsed), "TPMS wheel frame parsed byte-by-byte");
        check(tpms.seenCount() == 1 && tpms.wheels[0].kpa == 230 && tpms.wheels[0].tempC == 24,
                "TPMS wheel values decoded (2.30 bar, 24 C)");
        tpms.handshaken = false;
        tpms.handshaken = true;
        check(tpms.seenCount() == 1 && tpms.wheels[0].kpa == 230, "soft re-handshake preserves wheel readings");
        check(!tpms.wheels[0].isAlarm(tpms.wheels[0].lastSeenMs + 20000), "fresh wheel has no alarm");
        check(!tpms.wheels[0].isStale(tpms.wheels[0].lastSeenMs + 60000), "wheel not stale after 60s");
        check(tpms.wheels[0].isStale(tpms.wheels[0].lastSeenMs + TpmsProtocol.STALE_MS + 1000), "wheel marked stale after 180s");

        check(!logs.isEmpty(), "diagnostic log sink received TCM events");

        System.out.println("V21Test OK: " + checks + " checks passed");
    }
}
