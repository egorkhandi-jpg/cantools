package com.subaru.canbox;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class OpenPortClient {
    public static final int VID = 0x0403;
    public static final int[] PIDS = {0xCC4D, 0xCC4B, 0xCC4C};

    public interface Listener {
        void onStatus(String status);
        void onFirmware(String fw);
        void onVbatt(int mv);
        void onCanFrame(int id, byte[] data, int len);
        default void onTxIdle() {}
        default void onTxError(String error) {}
    }

    private final UsbManager usbManager;
    private final Listener listener;
    private final Op2StreamParser parser = new Op2StreamParser();
    private volatile UsbDeviceConnection conn;
    private UsbInterface dataIntf;
    private UsbInterface ctrlIntf;
    private UsbEndpoint epIn;
    private UsbEndpoint epOut;
    private volatile boolean running = false;
    private int seq = 0;
    private final byte[] usbChunk = new byte[4096];
    private final ConcurrentLinkedQueue<TxFrame> txQueue = new ConcurrentLinkedQueue<>();
    private final Map<Integer, Long> pendingTx = new HashMap<>();
    private long lastTxWriteAt = 0;
    private long lastVbattReqAt = 0;
    private long txBackoffUntil = 0;
    private int consecutiveTxErrors = 0;

    private static final class TxFrame {
        final int id;
        final byte[] data;
        final int len;

        TxFrame(int id, byte[] data, int len) {
            this.id = id;
            this.data = data;
            this.len = Math.min(len, 8);
        }
    }

    public void sendCanFrame(int id, byte[] data, int len) {
        if (!running || data == null || len <= 0) return;
        if (txQueue.size() >= 24) txQueue.poll();
        txQueue.offer(new TxFrame(id, data.clone(), len));
    }

    public OpenPortClient(UsbManager usbManager, Listener listener) {
        this.usbManager = usbManager;
        this.listener = listener;
    }

    public static boolean isOpenPort(UsbDevice d) {
        if (d.getVendorId() != VID) return false;
        for (int pid : PIDS) if (d.getProductId() == pid) return true;
        return false;
    }

    public boolean open(UsbDevice dev) throws Exception {
        close();
        UsbDeviceConnection c = usbManager.openDevice(dev);
        if (c == null) throw new Exception("Не удалось открыть USB-устройство");
        conn = c;

        for (int i = 0; i < dev.getInterfaceCount(); i++) {
            UsbInterface inf = dev.getInterface(i);
            if (inf.getInterfaceClass() == UsbConstants.USB_CLASS_COMM) ctrlIntf = inf;
            UsbEndpoint in = null, out = null;
            for (int j = 0; j < inf.getEndpointCount(); j++) {
                UsbEndpoint ep = inf.getEndpoint(j);
                if (ep.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
                if (ep.getDirection() == UsbConstants.USB_DIR_IN) in = ep;
                else out = ep;
            }
            if (in != null && out != null) {
                dataIntf = inf;
                epIn = in;
                epOut = out;
                if (inf.getInterfaceClass() == UsbConstants.USB_CLASS_CDC_DATA) break;
            }
        }
        if (dataIntf == null) {
            close();
            throw new Exception("Bulk-интерфейс OpenPort не найден");
        }

        if (ctrlIntf != null) c.claimInterface(ctrlIntf, true);
        if (!c.claimInterface(dataIntf, true)) {
            close();
            throw new Exception("claimInterface failed");
        }

        if (ctrlIntf != null) {
            byte[] lineCoding = {0x00, (byte) 0xC2, 0x01, 0x00, 0x00, 0x00, 0x08};
            c.controlTransfer(0x21, 0x20, 0, ctrlIntf.getId(), lineCoding, 7, 500);
            c.controlTransfer(0x21, 0x22, 0x0003, ctrlIntf.getId(), null, 0, 500);
        }

        running = true;
        parser.reset();
        txQueue.clear();
        pendingTx.clear();
        consecutiveTxErrors = 0;
        txBackoffUntil = 0;
        writeRaw(new byte[]{'\r', '\n'});
        sleep(60);

        String fw = command("ati", null, 1500);
        if (!fw.startsWith("ari")) {
            close();
            throw new Exception("OpenPort не ответил на ati: " + fw);
        }
        listener.onFirmware(fw);
        command("ata", null, 1500);
        parser.reset();
        command("ato5 0 500000 0", null, 3000);
        command("atf5 1 4 4", new byte[8], 2000);
        sleep(60);
        return true;
    }

    public void startReadLoop() {
        final UsbDeviceConnection c = conn;
        if (c == null) return;
        lastVbattReqAt = System.currentTimeMillis();
        while (running && conn == c) {
            try {
                flushTxQueue();
                Op2StreamParser.Token t = nextToken(80);
                long now = System.currentTimeMillis();
                if (t != null) {
                    if (t.type == Op2StreamParser.FRAME) {
                        dispatchFrame(t);
                    } else if (t.type == Op2StreamParser.LINE) {
                        handleAsyncLine(t.line, now);
                    }
                }
                checkTxTimeouts(now);
                if (now - lastVbattReqAt >= 5000 && txQueue.isEmpty() && pendingTx.isEmpty() && now >= txBackoffUntil) {
                    lastVbattReqAt = now;
                    int s = nextSeq();
                    writeRaw(String.format(Locale.US, "atr 16 %d\r\n", s).getBytes(StandardCharsets.US_ASCII));
                }
            } catch (Exception e) {
                if (running && conn == c) listener.onStatus("USB ошибка: " + e.getMessage());
                break;
            }
        }
    }

    public void close() {
        running = false;
        UsbDeviceConnection c = conn;
        conn = null;
        if (c != null) {
            try {
                if (dataIntf != null) c.releaseInterface(dataIntf);
                if (ctrlIntf != null) c.releaseInterface(ctrlIntf);
            } catch (Exception ignored) {}
            try { c.close(); } catch (Exception ignored) {}
        }
        dataIntf = null;
        ctrlIntf = null;
        epIn = null;
        epOut = null;
        txQueue.clear();
        pendingTx.clear();
    }

    private void dispatchFrame(Op2StreamParser.Token t) {
        if ((t.rxStatus & 0x30) != 0) return;
        listener.onCanFrame(t.id, t.data, t.len);
    }

    private void handleAsyncLine(String line, long now) throws Exception {
        String[] p = line.split("\\s+");
        int rseq = -1;
        if (p.length >= 2) {
            try {
                rseq = Integer.parseInt(p[p.length - 1]);
            } catch (NumberFormatException ignored) {}
        }
        if (line.startsWith("arr")) {
            if (p.length >= 3) {
                try {
                    listener.onVbatt(Integer.parseInt(p[2]));
                } catch (NumberFormatException ignored) {}
            }
            return;
        }
        if (line.startsWith("are")) {
            boolean wasTx = rseq >= 0 && pendingTx.remove(rseq) != null;
            if (!wasTx && p.length == 2 && !pendingTx.isEmpty()) {
                Iterator<Integer> it = pendingTx.keySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                    wasTx = true;
                }
            }
            if (wasTx) {
                noteTxFailure(now, 250);
                listener.onTxError("OpenPort TX: " + line);
                notifyTxIdleIfDrained();
                if (consecutiveTxErrors >= 6) {
                    throw new Exception("OpenPort CAN TX отказывает (" + line + ")");
                }
            } else {
                listener.onStatus("Ошибка адаптера: " + line);
            }
            return;
        }
        if (line.startsWith("aro") && rseq >= 0) {
            if (pendingTx.remove(rseq) != null) {
                consecutiveTxErrors = 0;
                notifyTxIdleIfDrained();
            }
        }
    }

    private void noteTxFailure(long now, long backoffMs) {
        consecutiveTxErrors++;
        txBackoffUntil = now + backoffMs;
    }

    private void notifyTxIdleIfDrained() {
        if (txQueue.isEmpty() && pendingTx.isEmpty()) {
            listener.onTxIdle();
        }
    }

    private void checkTxTimeouts(long now) throws Exception {
        Iterator<Map.Entry<Integer, Long>> it = pendingTx.entrySet().iterator();
        boolean failed = false;
        while (it.hasNext()) {
            Map.Entry<Integer, Long> e = it.next();
            if (now - e.getValue() > 700) {
                it.remove();
                failed = true;
            }
        }
        if (failed) {
            noteTxFailure(now, 500);
            listener.onTxError("Таймаут подтверждения OpenPort TX");
            notifyTxIdleIfDrained();
            if (consecutiveTxErrors >= 6) {
                throw new Exception("OpenPort CAN TX не отвечает (6 таймаутов подряд)");
            }
        }
    }

    private void flushTxQueue() throws Exception {
        if (txQueue.isEmpty() || !pendingTx.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (now < txBackoffUntil) return;
        TxFrame f = txQueue.poll();
        if (f == null) return;
        long gap = now - lastTxWriteAt;
        if (lastTxWriteAt > 0 && gap < 10) {
            sleep(10 - gap);
        }
        transmitFrame(f);
        lastTxWriteAt = System.currentTimeMillis();
        notifyTxIdleIfDrained();
    }

    private void transmitFrame(TxFrame f) throws Exception {
        int s = nextSeq();
        String hdr = String.format(Locale.US, "att5 %d 0 100000 %d\r\n", 4 + f.len, s);
        writeRaw(hdr.getBytes(StandardCharsets.US_ASCII));
        byte[] pkt = new byte[4 + f.len];
        pkt[0] = (byte) ((f.id >> 24) & 0xFF);
        pkt[1] = (byte) ((f.id >> 16) & 0xFF);
        pkt[2] = (byte) ((f.id >> 8) & 0xFF);
        pkt[3] = (byte) (f.id & 0xFF);
        System.arraycopy(f.data, 0, pkt, 4, f.len);
        writeRaw(pkt);
        pendingTx.put(s, System.currentTimeMillis());
    }

    private int nextSeq() {
        int s = ++seq;
        if (s <= 0 || s > 0xFFFF) {
            seq = 1;
            s = 1;
        }
        return s;
    }

    private String command(String cmd, byte[] payload, int timeoutMs) throws Exception {
        if (!running) throw new Exception("Закрыто");
        int s = nextSeq();
        String full = String.format(Locale.US, "%s %d\r\n", cmd, s);
        writeRaw(full.getBytes(StandardCharsets.US_ASCII));
        if (payload != null && payload.length > 0) writeRaw(payload);

        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline && running) {
            Op2StreamParser.Token t = nextToken((int) Math.max(1, deadline - System.currentTimeMillis()));
            if (t == null) continue;
            if (t.type == Op2StreamParser.FRAME) {
                dispatchFrame(t);
                continue;
            }
            String line = t.line;
            if (line.startsWith("ari")) return line;
            String[] p = line.split("\\s+");
            if (p.length >= 2) {
                try {
                    int rseq = Integer.parseInt(p[p.length - 1]);
                    if (rseq != s) continue;
                } catch (NumberFormatException ignored) {}
            }
            if (line.startsWith("are")) {
                String[] ep = line.split("\\s+");
                throw new Exception("OpenPort error " + (ep.length > 1 ? ep[1] : line));
            }
            return line;
        }
        throw new Exception("Таймаут команды: " + cmd);
    }

    private void writeRaw(byte[] data) throws Exception {
        UsbDeviceConnection c = conn;
        UsbEndpoint out = epOut;
        if (c == null || out == null) throw new Exception("USB закрыт");
        int off = 0;
        while (off < data.length && running) {
            int n = c.bulkTransfer(out, data, off, data.length - off, 300);
            if (n < 0) {
                if (!running || conn != c) throw new Exception("USB закрыт");
                continue;
            }
            if (n == 0) throw new Exception("bulkTransfer OUT failed");
            off += n;
        }
    }

    private boolean readMore(long deadline) throws Exception {
        if (System.currentTimeMillis() >= deadline) return false;
        UsbDeviceConnection c = conn;
        if (c == null || epIn == null) throw new Exception("USB закрыт");
        int remain = (int) Math.max(1, deadline - System.currentTimeMillis());
        int n = c.bulkTransfer(epIn, usbChunk, usbChunk.length, Math.min(remain, 100));
        if (!running || conn != c) return false;
        if (n <= 0) {
            return System.currentTimeMillis() < deadline;
        }
        parser.feed(usbChunk, n);
        return true;
    }

    private Op2StreamParser.Token nextToken(int timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (running) {
            Op2StreamParser.Token t = parser.poll();
            if (t != null) return t;
            if (!readMore(deadline)) return null;
        }
        return null;
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
