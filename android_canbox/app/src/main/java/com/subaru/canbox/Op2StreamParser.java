package com.subaru.canbox;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

public final class Op2StreamParser {
    public static final int NEED_MORE = 0;
    public static final int LINE = 1;
    public static final int FRAME = 2;

    public static final class Token {
        public int type;
        public String line;
        public int rxStatus;
        public long timestampUs;
        public int id;
        public byte[] data;
        public int len;
    }

    private byte[] buf = new byte[16384];
    private int pos = 0;
    private int len = 0;

    public void reset() {
        pos = 0;
        len = 0;
    }

    public void feed(byte[] data, int n) {
        if (n <= 0) return;
        if (pos > 0 && len + n > buf.length) {
            System.arraycopy(buf, pos, buf, 0, len - pos);
            len -= pos;
            pos = 0;
        }
        if (len + n > buf.length) {
            int cap = Math.max(buf.length * 2, len + n);
            buf = Arrays.copyOf(buf, cap);
        }
        System.arraycopy(data, 0, buf, len, n);
        len += n;
    }

    public int available() {
        return len - pos;
    }

    public Token poll() {
        while (len - pos >= 3) {
            if (buf[pos] != 'a' || buf[pos + 1] != 'r') {
                pos++;
                continue;
            }
            byte c = buf[pos + 2];
            if (c == '5') {
                if (len - pos < 4) return null;
                int flen = buf[pos + 3] & 0xFF;
                if (flen < 9 || flen > 17) {
                    pos += 2;
                    continue;
                }
                if (len - pos < 4 + flen) return null;

                Token t = new Token();
                t.type = FRAME;
                t.rxStatus = buf[pos + 4] & 0xFF;
                t.timestampUs = be32(pos + 5);
                t.id = be32(pos + 9);
                t.len = flen - 9;
                t.data = Arrays.copyOfRange(buf, pos + 13, pos + 13 + t.len);
                pos += 4 + flen;
                return t;
            }

            int end = -1;
            boolean binaryGarbage = false;
            for (int i = pos + 3; i < len && i - pos <= 4096; i++) {
                int b = buf[i] & 0xFF;
                if (b == '\n') {
                    end = i;
                    break;
                }
                if ((b < 0x20 && b != '\r' && b != '\t') || b > 0x7E) {
                    binaryGarbage = true;
                    break;
                }
            }
            if (binaryGarbage) {
                pos += 2;
                continue;
            }
            if (end < 0) {
                if (len - pos > 4096) pos += 2;
                return null;
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            for (int i = pos; i < end; i++) {
                byte b = buf[i];
                if (b != '\r') bos.write(b);
            }
            pos = end + 1;
            Token t = new Token();
            t.type = LINE;
            try {
                t.line = bos.toString("US-ASCII");
            } catch (java.io.UnsupportedEncodingException e) {
                t.line = bos.toString();
            }
            return t;
        }
        return null;
    }

    private int be32(int o) {
        return ((buf[o] & 0xFF) << 24) | ((buf[o + 1] & 0xFF) << 16)
                | ((buf[o + 2] & 0xFF) << 8) | (buf[o + 3] & 0xFF);
    }
}
