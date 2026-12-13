package com.subaru.canbox;

public final class IsoTp {
    public static final int NONE = 0;
    public static final int COMPLETE = 1;
    public static final int NEED_FLOW_CONTROL = 2;
    public static final int IN_PROGRESS = 3;
    public static final int ERROR = -1;

    private byte[] rxBuf = new byte[4096];
    private int rxTotal = 0;
    private int rxPos = 0;
    private int rxSeq = 1;
    private int lastRxLen = 0;

    public IsoTp() {}

    public int getLastRxLen() {
        return lastRxLen;
    }

    public static byte[] encodeSingleFrame(byte[] payload) {
        if (payload == null || payload.length < 1 || payload.length > 7) {
            throw new IllegalArgumentException("Single frame payload must be 1..7 bytes");
        }
        byte[] out = new byte[8];
        out[0] = (byte) payload.length;
        System.arraycopy(payload, 0, out, 1, payload.length);
        return out;
    }

    public static byte[] flowControl() {
        return new byte[]{0x30, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00};
    }

    public void reset() {
        rxTotal = 0;
        rxPos = 0;
        rxSeq = 1;
    }

    public synchronized int feed(int id, byte[] data, int len, int expectedRxId, byte[] outMsg) {
        if (id != expectedRxId || data == null || len < 1) return NONE;
        int type = (data[0] >> 4) & 0x0F;
        switch (type) {
            case 0: {
                int n = data[0] & 0x0F;
                if (n < 1 || n > 7 || n > len - 1) return ERROR;
                reset();
                System.arraycopy(data, 1, outMsg, 0, n);
                lastRxLen = n;
                return COMPLETE;
            }
            case 1: {
                if (len < 3) return ERROR;
                int total = ((data[0] & 0x0F) << 8) | (data[1] & 0xFF);
                if (total < 8 || total > rxBuf.length) {
                    reset();
                    return ERROR;
                }
                rxTotal = total;
                rxPos = Math.min(6, len - 2);
                System.arraycopy(data, 2, rxBuf, 0, rxPos);
                rxSeq = 1;
                return NEED_FLOW_CONTROL;
            }
            case 2: {
                if (rxTotal == 0) return ERROR;
                if ((data[0] & 0x0F) != rxSeq) {
                    reset();
                    return ERROR;
                }
                int n = Math.min(len - 1, rxTotal - rxPos);
                if (n > 0) {
                    System.arraycopy(data, 1, rxBuf, rxPos, n);
                    rxPos += n;
                }
                rxSeq = (rxSeq + 1) & 0x0F;
                if (rxPos >= rxTotal) {
                    int total = rxTotal;
                    System.arraycopy(rxBuf, 0, outMsg, 0, total);
                    reset();
                    lastRxLen = total;
                    return COMPLETE;
                }
                return IN_PROGRESS;
            }
            case 3:
                return IN_PROGRESS;
            default:
                return ERROR;
        }
    }

    public static String hex(byte[] d, int len) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(len, d.length); i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format(java.util.Locale.US, "%02X", d[i] & 0xFF));
        }
        return sb.toString();
    }
}
