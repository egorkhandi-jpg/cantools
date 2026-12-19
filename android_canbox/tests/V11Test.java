import com.subaru.canbox.CarState;
import com.subaru.canbox.Op2StreamParser;
import com.subaru.canbox.TpmsProtocol;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

public final class V11Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte v : b) sb.append(String.format("%02X", v & 0xFF));
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        check(hex(TpmsProtocol.ackPacket()).equals("55AA061900E0"), "ACK packet bytes");

        byte[] hs = TpmsProtocol.handshakePacket(0x11);
        check(hs.length == 6 && (hs[3] & 0xFF) == 0x5A && (hs[4] & 0xFF) == 0x11, "handshake header");
        check(TpmsProtocol.xor(hs, 0, 5) == hs[5], "handshake xor");
        check(TpmsProtocol.expectedHandshakeReply(0x11) == (byte) (0x11 ^ 0x24), "handshake reply formula");

        long[] ftdi = TpmsProtocol.ftdiConvertBaudrate(19200);
        check(ftdi[0] == 19200, "ftdi actual baud 19200");
        check(ftdi[1] == 0, "ftdi index 0");
        check(ftdi[2] == 0x809C, "ftdi encoded divisor 0x809C, got " + Long.toHexString(ftdi[2]));

        byte[] fl = TpmsProtocol.buildWheelPacket(0x00, 67, 74, 0x00, 30, 1);
        byte[] fr = TpmsProtocol.buildWheelPacket(0x01, 68, 75, 0x00, 31, 2);
        byte[] rl = TpmsProtocol.buildWheelPacket(0x10, 64, 73, 0x00, 29, 3);
        byte[] rr = TpmsProtocol.buildWheelPacket(0x11, 64, 73, 0x00, 28, 4);
        byte[] sp = TpmsProtocol.buildWheelPacket(0x05, 70, 70, 0x00, 27, 5);
        byte[] hsReply = TpmsProtocol.withXor(new byte[]{0x55, (byte) 0xAA, 0x06, (byte) 0xA5, TpmsProtocol.expectedHandshakeReply(0x11)});

        for (int chunk = 1; chunk <= 64; chunk++) {
            TpmsProtocol.Parser p = new TpmsProtocol.Parser();
            ByteArrayOutputStream stream = new ByteArrayOutputStream();
            stream.write(new byte[]{0x00, 0x13, (byte) 0xFF, 0x55, 0x12, 0x30});
            stream.write(hsReply);
            stream.write(fl);
            stream.write(fr);
            stream.write(rl);
            stream.write(rr);
            stream.write(sp);
            byte[] all = stream.toByteArray();
            TpmsProtocol.State st = new TpmsProtocol.State();
            for (int off = 0; off < all.length; off += chunk) {
                p.feed(all, off, Math.min(chunk, all.length - off));
                byte[] f;
                while ((f = p.poll()) != null) st.onFrame(f);
            }
            check(p.badChecksum == 0, "chunk=" + chunk + " badChecksum=" + p.badChecksum);
            check(st.handshaken, "chunk=" + chunk + " handshake");
            check(st.seenCount() == 4, "chunk=" + chunk + " seen=4");
            check(!st.detailText().contains("Зап:"), "chunk=" + chunk + " no spare row in 4-sensor kit");
            check(st.packetsTotal == 6, "chunk=" + chunk + " packets=" + st.packetsTotal);
            check(st.wheels[0].kpa == 230 && Math.abs(st.wheels[0].bar() - 2.30) < 1e-9, "FL 2.30 bar");
            check(st.wheels[0].tempC == 24 && st.wheels[0].rawBat == 30, "FL temp/bat");
            check(st.wheels[2].id == 0x10 && st.wheels[3].id == 0x11, "RL/RR ids");
            check(!st.hasAlarm(), "no alarm in normal set");
        }

        TpmsProtocol.Parser resync = new TpmsProtocol.Parser();
        byte[] broken = fl.clone();
        broken[9] ^= 0x01;
        byte[] payloadWithMagic = TpmsProtocol.buildWheelPacket(0x01, 0x55, 0xAA, 0x00, 30, 9);
        ByteArrayOutputStream bs = new ByteArrayOutputStream();
        bs.write(broken);
        bs.write(payloadWithMagic);
        bs.write(rl);
        byte[] bAll = bs.toByteArray();
        resync.feed(bAll, bAll.length);
        int okFrames = 0;
        byte[] f;
        while ((f = resync.poll()) != null) okFrames++;
        check(okFrames == 2, "resync recovered 2 valid frames, got " + okFrames);
        check(resync.badChecksum == 1, "resync counted 1 bad checksum");

        byte[] usb1 = new byte[64 + 12];
        usb1[0] = 0x01; usb1[1] = 0x00;
        byte[] stream2 = new byte[72];
        System.arraycopy(hsReply, 0, stream2, 0, 6);
        System.arraycopy(fl, 0, stream2, 6, 10);
        System.arraycopy(fr, 0, stream2, 16, 10);
        System.arraycopy(rl, 0, stream2, 26, 10);
        System.arraycopy(rr, 0, stream2, 36, 10);
        System.arraycopy(sp, 0, stream2, 46, 10);
        System.arraycopy(TpmsProtocol.ackPacket(), 0, stream2, 56, 6);
        System.arraycopy(stream2, 0, usb1, 2, 62);
        usb1[64] = 0x02; usb1[65] = 0x00;
        System.arraycopy(stream2, 62, usb1, 66, 10);
        byte[] stripped = new byte[128];
        int strippedLen = TpmsProtocol.stripFtdiStatus(usb1, usb1.length, 64, stripped);
        check(strippedLen == 72, "ftdi stripped len 72, got " + strippedLen);
        check(Arrays.equals(stream2, Arrays.copyOf(stripped, 72)), "ftdi stripped bytes match");
        check(TpmsProtocol.stripFtdiStatus(new byte[]{0x01}, 1, 64, stripped) == 0, "ftdi 1-byte status only");

        TpmsProtocol.Parser ftdiParser = new TpmsProtocol.Parser();
        ftdiParser.feed(stripped, strippedLen);
        TpmsProtocol.State st2 = new TpmsProtocol.State();
        while ((f = ftdiParser.poll()) != null) st2.onFrame(f);
        check(st2.seenCount() == 4 && st2.handshaken, "ftdi reassembled stream");

        TpmsProtocol.State alarms = new TpmsProtocol.State();
        alarms.onFrame(TpmsProtocol.buildWheelPacket(0, 93, 70, 0, 30, 1));
        check(!alarms.hasAlarm(), "319 kPa normal");
        alarms.onFrame(TpmsProtocol.buildWheelPacket(0, 94, 70, 0, 30, 2));
        check(alarms.hasAlarm(), "323 kPa high alarm");
        alarms.onFrame(TpmsProtocol.buildWheelPacket(0, 67, 70, 0, 30, 3));
        alarms.onFrame(TpmsProtocol.buildWheelPacket(1, 52, 70, 0, 30, 4));
        check(alarms.hasAlarm(), "178 kPa low alarm");
        alarms.onFrame(TpmsProtocol.buildWheelPacket(1, 53, 70, 0, 30, 5));
        check(!alarms.hasAlarm(), "182 kPa normal");
        alarms.onFrame(TpmsProtocol.buildWheelPacket(16, 65, 126, 0, 30, 6));
        check(alarms.hasAlarm() && alarms.wheels[2].tempC == 76, "76C high temp alarm");
        alarms.onFrame(TpmsProtocol.buildWheelPacket(16, 65, 70, 0, 30, 7));
        alarms.onFrame(TpmsProtocol.buildWheelPacket(17, 65, 70, 0x08, 30, 8));
        check(alarms.hasAlarm() && "УТЕЧКА!".equals(alarms.wheels[3].alarmText(System.currentTimeMillis())), "leak flag");
        alarms.onFrame(TpmsProtocol.buildWheelPacket(17, 65, 70, 0x10, 20, 9));
        check(alarms.hasAlarm() && "БАТАРЕЯ".equals(alarms.wheels[3].alarmText(System.currentTimeMillis())), "low bat flag");
        alarms.onFrame(TpmsProtocol.buildWheelPacket(17, 65, 70, 0x20, 30, 10));
        check(alarms.hasAlarm() && "НЕТ СИГНАЛА".equals(alarms.wheels[3].alarmText(System.currentTimeMillis())), "lost signal flag");
        alarms.onFrame(TpmsProtocol.buildWheelPacket(17, 65, 70, 0, 30, 11));
        check(!alarms.hasAlarm(), "alarms cleared");
        check(alarms.compactLine().contains("2.3") && alarms.compactLine().contains("2.2"), "compact line: " + alarms.compactLine());

        CarState cs = new CarState();
        cs.tpms.onFrame(fl);
        check(cs.snapshot().contains("TPMS ("), "CarState snapshot contains TPMS");

        Op2StreamParser op = new Op2StreamParser();
        byte[] canFrame = new byte[]{'a', 'r', '5', 17, 0, 0, 0, 0, 1, 0, 0, 1, (byte) 0x41, 1, 2, 3, 4, 5, 6, 7, 8};
        op.feed(canFrame, canFrame.length);
        check(op.poll() != null, "Op2StreamParser regression");

        System.out.println("V11Test OK: " + checks + " checks passed");
    }
}
