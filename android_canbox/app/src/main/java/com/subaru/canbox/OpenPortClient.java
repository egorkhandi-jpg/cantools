package com.subaru.canbox;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class OpenPortClient {
    public static final int VID = 0x0403;
    public static final int[] PIDS = {0xCC4D, 0xCC4B, 0xCC4C};

    public interface Listener {
        void onStatus(String status);
        void onFirmware(String fw);
        void onVbatt(int mv);
        void onCanFrame(int id, byte[] data, int len);
    }

    private final UsbManager usbManager;
    private final Listener listener;
    private final Op2StreamParser parser = new Op2StreamParser();
    private UsbDeviceConnection conn;
    private UsbInterface dataIntf;
    private UsbInterface ctrlIntf;
    private UsbEndpoint epIn;
    private UsbEndpoint epOut;
    private volatile boolean running = false;
    private int seq = 0;
    private final byte[] usbChunk = new byte[4096];
    private final ConcurrentLinkedQueue<TxFrame> txQueue = new ConcurrentLinkedQueue<>();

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
        conn = usbManager.openDevice(dev);
        if (conn == null) throw new Exception("Не удалось открыть USB-устройство");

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
        if (dataIntf == null) throw new Exception("Bulk-интерфейс OpenPort не найден");

        if (ctrlIntf != null) conn.claimInterface(ctrlIntf, true);
        if (!conn.claimInterface(dataIntf, true)) throw new Exception("claimInterface failed");

        if (ctrlIntf != null) {
            byte[] lineCoding = {0x00, (byte) 0xC2, 0x01, 0x00, 0x00, 0x00, 0x08};
            conn.controlTransfer(0x21, 0x20, 0, ctrlIntf.getId(), lineCoding, 7, 500);
            conn.controlTransfer(0x21, 0x22, 0x0003, ctrlIntf.getId(), null, 0, 500);
        }

        running = true;
        parser.reset();
        writeRaw(new byte[]{'\r', '\n'});
        sleep(80);
        drainInput(100);

        String fw = command("ati", null, 1500);
        if (!fw.startsWith("ari")) throw new Exception("OpenPort не ответил на ati: " + fw);
        listener.onFirmware(fw);
        command("ata", null, 1500);
        command("ato5 0 500000 0", null, 3000);
        command("atf5 1 4 4", new byte[8], 2000);
        pollVbatt();
        return true;
    }

    public void startReadLoop() {
        long lastVbatt = System.currentTimeMillis();
        while (running) {
            try {
                flushTxQueue();
                Op2StreamParser.Token t = nextToken(120);
                if (System.currentTimeMillis() - lastVbatt > 2000) {
                    lastVbatt = System.currentTimeMillis();
                    pollVbatt();
                    continue;
                }
                if (t == null) continue;
                if (t.type == Op2StreamParser.FRAME) {
                    dispatchFrame(t);
                } else if (t.type == Op2StreamParser.LINE && t.line.startsWith("are")) {
                    listener.onStatus("Ошибка адаптера: " + t.line);
                }
            } catch (Exception e) {
                if (running) listener.onStatus("USB ошибка: " + e.getMessage());
                break;
            }
        }
    }

    public void close() {
        running = false;
        if (conn != null) {
            try {
                if (dataIntf != null) conn.releaseInterface(dataIntf);
                if (ctrlIntf != null) conn.releaseInterface(ctrlIntf);
            } catch (Exception ignored) {}
            try { conn.close(); } catch (Exception ignored) {}
            conn = null;
        }
        dataIntf = null;
        ctrlIntf = null;
        epIn = null;
        epOut = null;
    }

    private void pollVbatt() {
        try {
            String vb = command("atr 16", null, 400);
            String[] parts = vb.split("\\s+");
            if (parts.length >= 3 && parts[0].equals("arr")) {
                listener.onVbatt(Integer.parseInt(parts[2]));
            }
        } catch (Exception ignored) {}
    }

    private void dispatchFrame(Op2StreamParser.Token t) {
        if ((t.rxStatus & 0x30) != 0) return;
        listener.onCanFrame(t.id, t.data, t.len);
    }

    private void flushTxQueue() throws Exception {
        TxFrame f;
        int budget = 2;
        while (running && budget-- > 0 && (f = txQueue.poll()) != null) {
            transmitFrame(f);
        }
    }

    private void transmitFrame(TxFrame f) throws Exception {
        int s = ++seq;
        if (s <= 0 || s > 0xFFFF) {
            seq = 1;
            s = 1;
        }
        String hdr = String.format(Locale.US, "att5 %d 0 100000 %d\r\n", 4 + f.len, s);
        writeRaw(hdr.getBytes(StandardCharsets.US_ASCII));
        byte[] pkt = new byte[4 + f.len];
        pkt[0] = (byte) ((f.id >> 24) & 0xFF);
        pkt[1] = (byte) ((f.id >> 16) & 0xFF);
        pkt[2] = (byte) ((f.id >> 8) & 0xFF);
        pkt[3] = (byte) (f.id & 0xFF);
        System.arraycopy(f.data, 0, pkt, 4, f.len);
        writeRaw(pkt);

        long deadline = System.currentTimeMillis() + 300;
        while (System.currentTimeMillis() < deadline && running) {
            Op2StreamParser.Token t = nextToken((int) Math.max(1, deadline - System.currentTimeMillis()));
            if (t == null) break;
            if (t.type == Op2StreamParser.FRAME) {
                dispatchFrame(t);
                continue;
            }
            String line = t.line;
            String[] p = line.split("\\s+");
            if (p.length >= 2) {
                try {
                    int rseq = Integer.parseInt(p[p.length - 1]);
                    if (rseq != s) continue;
                } catch (NumberFormatException ignored) {}
            }
            if (line.startsWith("are")) {
                throw new Exception("OpenPort TX error: " + line);
            }
            if (line.startsWith("aro")) return;
        }
    }

    private String command(String cmd, byte[] payload, int timeoutMs) throws Exception {
        if (!running) throw new Exception("Закрыто");
        int s = ++seq;
        if (s <= 0 || s > 0xFFFF) { seq = 1; s = 1; }
        String full = String.format(Locale.US, "%s %d\r\n", cmd, s);
        writeRaw(full.getBytes(StandardCharsets.US_ASCII));
        if (payload != null && payload.length > 0) writeRaw(payload);

        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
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
        int off = 0;
        while (off < data.length) {
            int n = conn.bulkTransfer(epOut, data, off, data.length - off, 1000);
            if (n <= 0) throw new Exception("bulkTransfer OUT failed");
            off += n;
        }
    }

    private void drainInput(int ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            int n = conn.bulkTransfer(epIn, usbChunk, usbChunk.length, 50);
            if (n <= 0) break;
        }
    }

    private boolean readMore(long deadline) throws Exception {
        if (System.currentTimeMillis() >= deadline) return false;
        int remain = (int) Math.max(1, deadline - System.currentTimeMillis());
        int n = conn.bulkTransfer(epIn, usbChunk, usbChunk.length, Math.min(remain, 200));
        if (n < 0) {
            if (System.currentTimeMillis() >= deadline) return false;
            return true;
        }
        if (n == 0) return false;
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
