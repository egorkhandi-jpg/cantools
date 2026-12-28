package com.subaru.canbox;

import java.util.Arrays;
import java.util.Locale;

public final class TpmsProtocol {
    public static final int BAUD_RATE = 19200;
    public static final int WARN_HP_KPA = 320;
    public static final int WARN_LP_KPA = 180;
    public static final int WARN_HT_C = 75;
    public static final long STALE_MS = 180_000L;

    public static final int ID_FL = 0x00;
    public static final int ID_FR = 0x01;
    public static final int ID_RL = 0x10;
    public static final int ID_RR = 0x11;
    public static final int ID_SPARE = 0x05;

    private TpmsProtocol() {}

    public static byte xor(byte[] data, int off, int len) {
        byte x = 0;
        for (int i = off; i < off + len; i++) x ^= data[i];
        return x;
    }

    public static byte[] withXor(byte[] body) {
        byte[] out = Arrays.copyOf(body, body.length + 1);
        out[body.length] = xor(body, 0, body.length);
        return out;
    }

    public static byte[] ackPacket() {
        return withXor(new byte[]{0x55, (byte) 0xAA, 0x06, 0x19, 0x00});
    }

    public static byte[] handshakePacket(int seed) {
        return withXor(new byte[]{0x55, (byte) 0xAA, 0x06, 0x5A, (byte) seed});
    }

    public static byte expectedHandshakeReply(int seed) {
        return (byte) ((seed & 0xFF) ^ 32 ^ 21 ^ 16 ^ 1 ^ 2 ^ 3 ^ 4 ^ 5);
    }

    public static byte[] buildWheelPacket(int wheelId, int rawPressure, int rawTemp, int flags, int rawBat, int counter) {
        return withXor(new byte[]{
                0x55, (byte) 0xAA, 0x0A, (byte) wheelId,
                (byte) rawPressure, (byte) rawTemp, (byte) flags, (byte) rawBat, (byte) counter
        });
    }

    public static long[] ftdiConvertBaudrate(int baudrate) {
        int divisor = 24000000 / baudrate;
        int bestDivisor = 0;
        int bestBaud = 0;
        int bestBaudDiff = 0;
        int[] fracCode = {0, 3, 2, 4, 1, 5, 6, 7};
        for (int i = 0; i < 2; i++) {
            int tryDivisor = divisor + i;
            if (tryDivisor <= 8) tryDivisor = 8;
            else if (tryDivisor < 12) tryDivisor = 12;
            else if (tryDivisor > 131071) tryDivisor = 131071;
            int baudEstimate = (24000000 + (tryDivisor / 2)) / tryDivisor;
            int baudDiff = Math.abs(baudEstimate - baudrate);
            if (i == 0 || baudDiff < bestBaudDiff) {
                bestDivisor = tryDivisor;
                bestBaud = baudEstimate;
                bestBaudDiff = baudDiff;
                if (baudDiff == 0) break;
            }
        }
        long encodedDivisor = (bestDivisor >> 3) | ((long) fracCode[bestDivisor & 7] << 14);
        if (encodedDivisor == 1) encodedDivisor = 0;
        else if (encodedDivisor == 16385) encodedDivisor = 1;
        long value = encodedDivisor & 0xFFFF;
        long index = (encodedDivisor >> 16) & 0xFFFF;
        return new long[]{bestBaud, index, value};
    }

    public static int stripFtdiStatus(byte[] src, int totalBytesRead, int maxPacketSize, byte[] dest) {
        if (totalBytesRead <= 0) return 0;
        if (maxPacketSize <= 2) maxPacketSize = 64;
        int packetsCount = (totalBytesRead + maxPacketSize - 1) / maxPacketSize;
        int out = 0;
        for (int p = 0; p < packetsCount; p++) {
            int start = p * maxPacketSize;
            int pktLen = Math.min(maxPacketSize, totalBytesRead - start);
            int count = pktLen - 2;
            if (count > 0) {
                System.arraycopy(src, start + 2, dest, out, count);
                out += count;
            }
        }
        return out;
    }

    public static final class Parser {
        private final byte[] buf = new byte[512];
        private int head = 0;
        private int size = 0;
        public int badChecksum = 0;

        public void reset() {
            head = 0;
            size = 0;
        }

        public void feed(byte[] data, int len) {
            feed(data, 0, len);
        }

        public void feed(byte[] data, int off, int len) {
            for (int i = off; i < off + len; i++) {
                if (size == buf.length) {
                    head = (head + 1) % buf.length;
                    size--;
                }
                buf[(head + size) % buf.length] = data[i];
                size++;
            }
        }

        public byte[] poll() {
            while (size > 0) {
                if (buf[head] != 0x55) {
                    drop(1);
                    continue;
                }
                if (size < 3) return null;
                int len = buf[(head + 2) % buf.length] & 0xFF;
                if (buf[(head + 1) % buf.length] != (byte) 0xAA || len < 4 || len > 32) {
                    drop(1);
                    continue;
                }
                if (size < len) return null;
                byte x = 0;
                for (int i = 0; i < len - 1; i++) x ^= buf[(head + i) % buf.length];
                if (x != buf[(head + len - 1) % buf.length]) {
                    badChecksum++;
                    drop(1);
                    continue;
                }
                byte[] frame = new byte[len];
                for (int i = 0; i < len; i++) frame[i] = buf[(head + i) % buf.length];
                drop(len);
                return frame;
            }
            return null;
        }

        private void drop(int n) {
            head = (head + n) % buf.length;
            size -= n;
        }
    }

    public static final class Wheel {
        public final int id;
        public final String label;
        public volatile boolean seen = false;
        public volatile int rawPressure = 0;
        public volatile int kpa = 0;
        public volatile int tempC = 0;
        public volatile int flags = 0;
        public volatile int rawBat = 0;
        public volatile int counter = 0;
        public volatile long lastSeenMs = 0;

        Wheel(int id, String label) {
            this.id = id;
            this.label = label;
        }

        public double bar() {
            return kpa / 100.0;
        }

        public boolean leak() { return (flags & 0x08) != 0; }
        public boolean lowBat() { return (flags & 0x10) != 0; }
        public boolean lostSignal() { return (flags & 0x20) != 0; }
        public boolean hasBatVoltage() { return rawBat > 0 && rawBat < 60; }

        public boolean isStale(long nowMs) {
            return seen && lastSeenMs > 0 && (nowMs - lastSeenMs > STALE_MS);
        }

        public boolean isAlarm(long nowMs) {
            if (!seen || isStale(nowMs)) return false;
            return leak() || lowBat() || lostSignal()
                    || kpa < WARN_LP_KPA || kpa > WARN_HP_KPA || tempC > WARN_HT_C;
        }

        public String alarmText(long nowMs) {
            if (isStale(nowMs)) return "НЕТ СВЯЗИ";
            if (leak()) return "УТЕЧКА!";
            if (kpa < WARN_LP_KPA) return "НИЗКОЕ ДАВЛ.";
            if (kpa > WARN_HP_KPA) return "ВЫСОКОЕ ДАВЛ.";
            if (tempC > WARN_HT_C) return "ПЕРЕГРЕВ!";
            if (lostSignal() || isStale(nowMs)) return "НЕТ СИГНАЛА";
            if (lowBat()) return "БАТАРЕЯ";
            return "";
        }
    }

    public static final class State {
        public final Wheel[] wheels = {
                new Wheel(ID_FL, "ПЛ"),
                new Wheel(ID_FR, "ПР"),
                new Wheel(ID_RL, "ЗЛ"),
                new Wheel(ID_RR, "ЗП"),
                new Wheel(ID_SPARE, "Запаска")
        };
        public volatile boolean usbConnected = false;
        public volatile boolean handshaken = false;
        public volatile boolean enabled = true;
        public volatile String chip = "";
        public volatile String status = "TPMS: адаптер не найден";
        public volatile long lastRxMs = 0;
        public volatile int packetsTotal = 0;
        public volatile int badChecksum = 0;
        public volatile String lastRawHex = "";
        public volatile long newDataSeq = 0;

        public Wheel wheelById(int id) {
            for (Wheel w : wheels) if (w.id == id) return w;
            return null;
        }

        public synchronized boolean onFrame(byte[] frame) {
            if (frame == null || frame.length < 4) return false;
            if ((frame[0] & 0xFF) != 0x55 || (frame[1] & 0xFF) != 0xAA) return false;
            int len = frame[2] & 0xFF;
            if (len != frame.length || xor(frame, 0, len - 1) != frame[len - 1]) return false;

            lastRxMs = System.currentTimeMillis();
            packetsTotal++;
            lastRawHex = CarState.hex(frame, frame.length);

            if (len == 6 && (frame[3] & 0xFF) == 0xA5) {
                handshaken = true;
                return true;
            }
            if (len != 10) return false;
            Wheel w = wheelById(frame[3] & 0xFF);
            if (w == null) return false;

            w.rawPressure = frame[4] & 0xFF;
            w.kpa = (int) (w.rawPressure * 3.44);
            w.tempC = (frame[5] & 0xFF) - 50;
            w.flags = frame[6] & 0xFF;
            w.rawBat = frame[7] & 0xFF;
            w.counter = frame[8] & 0xFF;
            w.lastSeenMs = lastRxMs;
            w.seen = true;
            handshaken = true;
            newDataSeq++;
            return true;
        }

        public synchronized int seenCount() {
            int n = 0;
            for (int i = 0; i < 4; i++) if (wheels[i].seen) n++;
            return n;
        }

        /** Полный сброс состояния колёс: при (ре)подключении приёмника и при его отключении. */
        public synchronized void resetWheels() {
            for (Wheel w : wheels) {
                w.seen = false;
                w.lastSeenMs = 0;
                w.counter = 0;
                w.kpa = 0;
                w.tempC = 0;
                w.flags = 0;
                w.rawBat = 0;
                w.rawPressure = 0;
            }
            newDataSeq++;
        }

        public synchronized boolean hasAlarm() {
            long now = System.currentTimeMillis();
            for (int i = 0; i < 4; i++) if (wheels[i].isAlarm(now)) return true;
            return false;
        }

        public synchronized String compactLine() {
            if (seenCount() == 0) return "TPMS: нет данных";
            StringBuilder sb = new StringBuilder("Шины: ");
            for (int i = 0; i < 4; i++) {
                if (i == 2) sb.append(" | ");
                Wheel w = wheels[i];
                if (!w.seen) sb.append(" —  ");
                else {
                    sb.append(String.format(Locale.US, "%.1f", w.bar()));
                    if (w.isAlarm(System.currentTimeMillis())) sb.append('!');
                    else sb.append(' ');
                }
            }
            sb.append(" б");
            return sb.toString();
        }

        public synchronized String detailText() {
            if (seenCount() == 0 && !usbConnected) return "TPMS: адаптер не подключён";
            StringBuilder sb = new StringBuilder();
            sb.append("TPMS (").append(chip.isEmpty() ? "USB" : chip)
                    .append(handshaken ? ", HS OK" : ", HS...")
                    .append(", пакетов ").append(packetsTotal)
                    .append(", битых ").append(badChecksum).append("): ");
            for (int i = 0; i < 4; i++) {
                if (i > 0) sb.append("  ");
                Wheel w = wheels[i];
                sb.append(w.label).append(' ');
                if (!w.seen) sb.append("—");
                else sb.append(String.format(Locale.US, "%.1fб/%d°", w.bar(), w.tempC));
            }
            if (!lastRawHex.isEmpty()) sb.append("\n  raw: ").append(lastRawHex);
            return sb.toString();
        }
    }
}
