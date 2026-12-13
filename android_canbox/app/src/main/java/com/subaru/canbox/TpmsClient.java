package com.subaru.canbox;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;

public final class TpmsClient {
    public interface Listener {
        void onTpmsFrame(byte[] frame);
        void onTpmsLog(String msg);
    }

    private static final int TYPE_CH340 = 1;
    private static final int TYPE_FTDI = 2;
    private static final int TYPE_CP210X = 3;

    private final UsbManager usbManager;
    private final TpmsProtocol.State state;
    private final Listener listener;
    private final TpmsProtocol.Parser parser = new TpmsProtocol.Parser();
    private final Object writeLock = new Object();

    private UsbDeviceConnection conn;
    private UsbInterface claimedIntf;
    private UsbEndpoint epIn;
    private UsbEndpoint epOut;
    private volatile boolean running = false;
    private int chipType = 0;
    private final byte[] rawBuf = new byte[1024];
    private final byte[] payloadBuf = new byte[1024];

    public TpmsClient(UsbManager usbManager, TpmsProtocol.State state, Listener listener) {
        this.usbManager = usbManager;
        this.state = state;
        this.listener = listener;
    }

    public static boolean isTpmsAdapter(UsbDevice d) {
        return chipTypeOf(d) != 0;
    }

    public static String chipName(UsbDevice d) {
        switch (chipTypeOf(d)) {
            case TYPE_CH340: return "CH340";
            case TYPE_FTDI: return d.getProductId() == 0x6015 ? "FT231X" : "FT232R";
            case TYPE_CP210X: return "CP210x";
            default: return "";
        }
    }

    private static int chipTypeOf(UsbDevice d) {
        int vid = d.getVendorId();
        int pid = d.getProductId();
        if (vid == 0x1A86 && (pid == 0x7523 || pid == 0x5523)) return TYPE_CH340;
        if (vid == 0x0403 && (pid == 0x6001 || pid == 0x6015)) return TYPE_FTDI;
        if (vid == 0x10C4 && (pid == 0xEA60 || pid == 0xEA70)) return TYPE_CP210X;
        return 0;
    }

    public void open(UsbDevice dev) throws Exception {
        close();
        chipType = chipTypeOf(dev);
        conn = usbManager.openDevice(dev);
        if (conn == null) throw new Exception("Не удалось открыть TPMS USB");

        UsbInterface intf = dev.getInterfaceCount() > 0 ? dev.getInterface(0) : null;
        for (int i = 0; i < dev.getInterfaceCount(); i++) {
            UsbInterface inf = dev.getInterface(i);
            UsbEndpoint in = null, out = null;
            for (int j = 0; j < inf.getEndpointCount(); j++) {
                UsbEndpoint ep = inf.getEndpoint(j);
                if (ep.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
                if (ep.getDirection() == UsbConstants.USB_DIR_IN) in = ep;
                else out = ep;
            }
            if (in != null && out != null) {
                intf = inf;
                epIn = in;
                epOut = out;
                break;
            }
        }
        if (intf == null || epIn == null || epOut == null) {
            close();
            throw new Exception("Bulk-порт TPMS не найден");
        }
        if (!conn.claimInterface(intf, true)) {
            close();
            throw new Exception("claimInterface TPMS failed");
        }
        claimedIntf = intf;

        if (chipType == TYPE_CH340) initCh340();
        else if (chipType == TYPE_FTDI) initFtdi();
        else if (chipType == TYPE_CP210X) initCp210x();

        running = true;
        parser.reset();
        state.usbConnected = true;
        state.handshaken = false;
        state.chip = chipName(dev);
        state.status = "TPMS: " + state.chip + " 19200 бод";
        drainInput(120);
        write(TpmsProtocol.ackPacket());
    }

    private void drainInput(int ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            int n = conn.bulkTransfer(epIn, rawBuf, rawBuf.length, 30);
            if (n <= 0) break;
        }
    }

    private void initCh340() {
        ctrlIn(95, 0);
        sleep(10);
        ctrlOut(161, 0, 0);
        sleep(10);
        setCh340Baud19200();
        ctrlIn(149, 9496);
        ctrlOut(154, 9496, 80);
        sleep(10);
        ctrlIn(149, 1798);
        ctrlOut(161, 20511, 55562);
        sleep(10);
        setCh340Baud19200();
        ctrlOut(164, 0xFF, 0);
        ctrlIn(149, 1798);
    }

    private void setCh340Baud19200() {
        ctrlOut(154, 4882, 55554);
        ctrlOut(154, 3884, 13);
    }

    private void initFtdi() {
        ctrlOut(0, 0, 0);
        ctrlOut(1, 0x0303, 0);
        ctrlOut(2, 0, 0);
        long[] vals = TpmsProtocol.ftdiConvertBaudrate(TpmsProtocol.BAUD_RATE);
        ctrlOut(3, (int) vals[2], (int) vals[1]);
        ctrlOut(4, 0x0008, 0);
    }

    private void initCp210x() {
        ctrlOut(0x00, 1, 0);
        ctrlOut(0x07, 0x0303, 0);
        ctrlOut(0x01, 0, 0);
        byte[] baud = {
                (byte) (TpmsProtocol.BAUD_RATE & 0xFF),
                (byte) ((TpmsProtocol.BAUD_RATE >> 8) & 0xFF),
                (byte) ((TpmsProtocol.BAUD_RATE >> 16) & 0xFF),
                (byte) ((TpmsProtocol.BAUD_RATE >> 24) & 0xFF)
        };
        conn.controlTransfer(0x41, 0x1E, 0, 0, baud, 4, 1000);
        ctrlOut(0x03, 0x0800, 0);
    }

    private void ctrlOut(int req, int val, int idx) {
        if (conn != null) conn.controlTransfer(0x40, req, val, idx, null, 0, 1000);
    }

    private void ctrlIn(int req, int val) {
        if (conn != null) {
            byte[] buf = new byte[2];
            conn.controlTransfer(0xC0, req, val, 0, buf, 2, 300);
        }
    }

    public void startReadLoop() throws Exception {
        int seed = (int) (System.currentTimeMillis() & 0xFF);
        long hsStart = System.currentTimeMillis();
        long lastHs = 0;
        long lastRx = System.currentTimeMillis();
        long lastBulkInOk = System.currentTimeMillis();
        long lastKeepalive = 0;
        int inTimeouts = 0;

        while (running) {
            long now = System.currentTimeMillis();
            if (!state.handshaken) {
                long interval = (now - hsStart > 120000) ? 5000 : 1000;
                if (now - lastHs >= interval) {
                    lastHs = now;
                    write(TpmsProtocol.handshakePacket(seed));
                    lastKeepalive = now;
                }
            } else if (now - lastKeepalive >= 5000) {
                lastKeepalive = now;
                write(TpmsProtocol.ackPacket());
            }

            if (now - lastBulkInOk > 12000) {
                listener.onTpmsLog("TPMS: bulk-IN молчит/ошибка >12 с (" + inTimeouts + " таймаутов) — переподключение");
                throw new Exception("TPMS USB IN не отвечает >12 с");
            }
            if (now - lastRx > 45000) {
                listener.onTpmsLog("TPMS: нет пакетов >45 с — переподключение приёмника");
                throw new Exception("TPMS нет данных >45 с");
            }

            int n = conn.bulkTransfer(epIn, rawBuf, rawBuf.length, 2000);
            if (n < 0) {
                inTimeouts++;
                continue;
            }
            lastBulkInOk = System.currentTimeMillis();
            inTimeouts = 0;
            if (n == 0) continue;
            lastRx = System.currentTimeMillis();

            int payloadLen = n;
            byte[] payload = rawBuf;
            if (chipType == TYPE_FTDI) {
                payloadLen = TpmsProtocol.stripFtdiStatus(rawBuf, n, epIn.getMaxPacketSize(), payloadBuf);
                payload = payloadBuf;
            }
            if (payloadLen > 0) {
                parser.feed(payload, payloadLen);
                byte[] frame;
                while ((frame = parser.poll()) != null) {
                    state.badChecksum = parser.badChecksum;
                    listener.onTpmsFrame(frame);
                }
            }
            write(TpmsProtocol.ackPacket());
            lastKeepalive = System.currentTimeMillis();
        }
    }

    private void write(byte[] data) {
        synchronized (writeLock) {
            if (conn == null || epOut == null) return;
            try {
                conn.bulkTransfer(epOut, data, data.length, 500);
            } catch (Exception ignored) {}
        }
    }

    public void close() {
        running = false;
        state.usbConnected = false;
        state.handshaken = false;
        synchronized (writeLock) {
            if (conn != null) {
                try {
                    if (chipType == TYPE_CP210X) ctrlOut(0x00, 0, 0);
                    if (claimedIntf != null) conn.releaseInterface(claimedIntf);
                } catch (Exception ignored) {}
                try { conn.close(); } catch (Exception ignored) {}
                conn = null;
            }
        }
        claimedIntf = null;
        epIn = null;
        epOut = null;
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
