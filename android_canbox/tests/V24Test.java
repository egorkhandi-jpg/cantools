import com.subaru.canbox.CarState;
import com.subaru.canbox.Op2StreamParser;
import com.subaru.canbox.TpmsProtocol;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

public final class V24Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    private static byte[] op2Frame(int rxStatus, int id, int... payload) {
        int flen = 9 + payload.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write('a');
        out.write('r');
        out.write('5');
        out.write(flen);
        out.write(rxStatus);
        out.write(0);
        out.write(0);
        out.write(0);
        out.write(0x10);
        out.write((id >> 24) & 0xFF);
        out.write((id >> 16) & 0xFF);
        out.write((id >> 8) & 0xFF);
        out.write(id & 0xFF);
        for (int b : payload) out.write(b & 0xFF);
        return out.toByteArray();
    }

    private static void feed(Op2StreamParser p, byte[] bytes) {
        p.feed(bytes, bytes.length);
    }

    private static void feed(Op2StreamParser p, String s) {
        byte[] b = s.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        p.feed(b, b.length);
    }

    private static void testOp2StreamParser() {
        Op2StreamParser p = new Op2StreamParser();
        feed(p, "\r\naro 5\r\n");
        feed(p, new byte[]{'a', 'r', '2', 0x00, 0x09, 0x11});
        feed(p, new byte[]{'a', 'r', '5', (byte) 0xFF, 0x01, 0x02});
        feed(p, new byte[]{'a', 'r', '5', 0x08, 0x01, 0x02});
        feed(p, new byte[]{'a', 'r', '5', 0x20, 0x01, 0x02});
        byte[] f1 = op2Frame(0, 0x148, 0x0B, 0x19, 0xE6, 0x84, 0x41, 0x00, 0x22, 0x01);
        feed(p, f1);
        feed(p, "are 9 7\r\narr 16 14290 8\r\n");
        byte[] f2 = op2Frame(0x10, 0x0D4, 1, 2, 3, 4);
        feed(p, f2);

        List<Op2StreamParser.Token> tokens = new ArrayList<>();
        Op2StreamParser.Token t;
        while ((t = p.poll()) != null) tokens.add(t);

        check(tokens.size() == 5, "5 tokens (2 frames + 3 lines), got " + tokens.size());
        check(tokens.get(0).type == Op2StreamParser.LINE && "aro 5".equals(tokens.get(0).line), "line aro 5");
        check(tokens.get(1).type == Op2StreamParser.FRAME && tokens.get(1).id == 0x148, "frame 0x148");
        check(tokens.get(1).len == 8 && (tokens.get(1).data[6] & 0xFF) == 0x22, "frame 0x148 len/data");
        check(tokens.get(2).type == Op2StreamParser.LINE && "are 9 7".equals(tokens.get(2).line), "line are 9 7");
        check(tokens.get(3).type == Op2StreamParser.LINE && "arr 16 14290 8".equals(tokens.get(3).line), "line arr");
        check(tokens.get(4).type == Op2StreamParser.FRAME && tokens.get(4).id == 0x0D4 && tokens.get(4).len == 4, "frame 0x0D4");
        check((tokens.get(4).rxStatus & 0x30) != 0, "rxStatus error bits preserved");

        Op2StreamParser part = new Op2StreamParser();
        byte[] full = op2Frame(0, 0x148, 1, 2, 3, 4, 5, 6, 7, 8);
        byte[] firstHalf = new byte[10];
        System.arraycopy(full, 0, firstHalf, 0, 10);
        feed(part, firstHalf);
        check(part.poll() == null, "incomplete frame waits");
        byte[] secondHalf = new byte[full.length - 10];
        System.arraycopy(full, 10, secondHalf, 0, secondHalf.length);
        feed(part, secondHalf);
        Op2StreamParser.Token pt = part.poll();
        check(pt != null && pt.type == Op2StreamParser.FRAME && pt.len == 8 && pt.id == 0x148, "frame parsed after second half");
        check(part.poll() == null && part.available() == 0, "buffer drained");
    }

    private static void testGear148() {
        CarState st = new CarState();
        int[][] cases = {
                {0x11, 0}, {0x66, 0}, {0x21, 0}, {0x26, 0},
                {0x17, 0}, {0x27, 0}, {0x18, 0}, {0x28, 0},
                {0xFF, 0}, {0xEE, 0}, {0x00, 0}, {0x90, 0}
        };
        String[] expected = {"D1", "D6", "D2", "D2", "M+", "M+", "M-", "M-", "P", "R", "N", "?(90)"};
        for (int i = 0; i < cases.length; i++) {
            st.onFrame(0x148, new byte[]{0x0B, 0x19, (byte) 0xE6, (byte) 0x84, 0x41, 0x00, (byte) cases[i][0], 0x01}, 8);
            check(expected[i].equals(st.gear), "0x148 B6=" + Integer.toHexString(cases[i][0]) + " -> " + st.gear);
        }
        check(st.getEventLog().contains("0x148"), "unknown gear logged");
    }

    private static void testTpmsHandshakeFromWheel() {
        TpmsProtocol.State st = new TpmsProtocol.State();
        check(!st.handshaken, "initial HS false");
        byte[] wheel = TpmsProtocol.buildWheelPacket(TpmsProtocol.ID_FL, 71, 42, 0, 30, 1);
        check(st.onFrame(wheel), "valid wheel frame accepted");
        check(st.handshaken, "wheel frame marks handshaken=true");
        check(st.seenCount() == 1 && st.wheels[0].seen, "FL seen");
        check(Math.abs(st.wheels[0].kpa - 244) <= 1, "FL kpa ~244");

        st.handshaken = false;
        byte[] bad = wheel.clone();
        bad[9] ^= 0x01;
        check(!st.onFrame(bad), "bad checksum rejected");
        check(!st.handshaken, "bad checksum does not set handshaken");

        byte[] hs = TpmsProtocol.withXor(new byte[]{0x55, (byte) 0xAA, 0x06, (byte) 0xA5, 0x00});
        check(st.onFrame(hs), "A5 handshake accepted");
        check(st.handshaken, "A5 sets handshaken=true");
    }

    public static void main(String[] args) {
        testOp2StreamParser();
        testGear148();
        testTpmsHandshakeFromWheel();
        System.out.println("V24Test OK: " + checks + " checks passed");
    }
}
