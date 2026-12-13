package com.subaru.canbox;

public final class IsoTpTx {
    public static final int IDLE = 0;
    public static final int WAIT_FC = 1;
    public static final int SENDING_CF = 2;
    public static final int DONE = 3;
    public static final int ERROR = -1;

    private final Ssm4Client.Transport transport;
    private int state = IDLE;
    private byte[] payload = new byte[0];
    private int pos = 0;
    private int seq = 1;
    private int blockSize = 0;
    private int blockSent = 0;
    private int stMinMs = 0;
    private long nextCfAt = 0;

    public IsoTpTx(Ssm4Client.Transport transport) {
        this.transport = transport;
    }

    public int getState() {
        return state;
    }

    public boolean isActive() {
        return state == WAIT_FC || state == SENDING_CF;
    }

    public void reset() {
        state = IDLE;
        payload = new byte[0];
        pos = 0;
        seq = 1;
        blockSize = 0;
        blockSent = 0;
        stMinMs = 0;
        nextCfAt = 0;
    }

    public void start(int txId, byte[] msg, long nowMs) {
        reset();
        if (msg == null || msg.length < 1 || msg.length > 4095) {
            state = ERROR;
            return;
        }
        payload = msg.clone();
        if (payload.length <= 7) {
            byte[] sf = IsoTp.encodeSingleFrame(payload);
            transport.sendCan(txId, sf, 8);
            state = DONE;
            return;
        }
        byte[] ff = new byte[8];
        ff[0] = (byte) (0x10 | ((payload.length >> 8) & 0x0F));
        ff[1] = (byte) (payload.length & 0xFF);
        System.arraycopy(payload, 0, ff, 2, 6);
        pos = 6;
        seq = 1;
        state = WAIT_FC;
        transport.sendCan(txId, ff, 8);
    }

    public int onFrame(int txId, byte[] data, int len, long nowMs) {
        if (!isActive() || data == null || len < 1) return state;
        if (((data[0] >> 4) & 0x0F) != 3) return state;
        int fs = data[0] & 0x0F;
        if (fs == 1) {
            state = WAIT_FC;
            return WAIT_FC;
        }
        if (fs == 2 || len < 3) {
            reset();
            state = ERROR;
            return ERROR;
        }
        if (fs != 0) return state;
        blockSize = data[1] & 0xFF;
        blockSent = 0;
        int st = data[2] & 0xFF;
        stMinMs = st <= 0x7F ? st : 0;
        state = SENDING_CF;
        nextCfAt = nowMs;
        pump(txId, nowMs);
        return state;
    }

    public int tick(int txId, long nowMs) {
        if (state == SENDING_CF) pump(txId, nowMs);
        return state;
    }

    private void pump(int txId, long nowMs) {
        while (state == SENDING_CF && nowMs >= nextCfAt) {
            byte[] cf = new byte[8];
            cf[0] = (byte) (0x20 | (seq & 0x0F));
            int n = Math.min(7, payload.length - pos);
            System.arraycopy(payload, pos, cf, 1, n);
            pos += n;
            seq = (seq + 1) & 0x0F;
            blockSent++;
            transport.sendCan(txId, cf, 8);
            if (pos >= payload.length) {
                state = DONE;
                return;
            }
            if (blockSize > 0 && blockSent >= blockSize) {
                state = WAIT_FC;
                return;
            }
            if (stMinMs > 0) {
                nextCfAt = nowMs + stMinMs;
                return;
            }
        }
    }
}
