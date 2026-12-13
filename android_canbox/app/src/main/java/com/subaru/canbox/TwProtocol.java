package com.subaru.canbox;

public final class TwProtocol {
    public static final int MSG_MCU_VERSION = 266;
    public static final int MSG_CAN_DATA = 1281;
    public static final int MSG_STEERING = 1286;

    public static final int CMD_DOORS_VW = 36;
    public static final int CMD_CLIMATE_TOYOTA = 33;
    public static final int CMD_CLIMATE_VW = 40;

    private TwProtocol() {}

    public static byte[] buildSmsg(int what, byte[] payload) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(8 + payload.length)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) what);
        b.putShort((short) 0x0300);
        b.putInt(payload.length);
        b.put(payload);
        return b.array();
    }

    public static byte[] steeringPacket(float wheelDeg) {
        int sw = (int) Math.round(wheelDeg * 12.0f);
        if (sw > 5400) sw = 5400;
        if (sw < -5400) sw = -5400;
        return new byte[]{(byte) (sw & 0xFF), (byte) ((sw >> 8) & 0xFF), 0x18, 0x15};
    }

    public static int climateCommand(boolean toyota) {
        return toyota ? CMD_CLIMATE_TOYOTA : CMD_CLIMATE_VW;
    }

    public static int climateTempCode(int raw, boolean toyota) {
        if (raw == 0x00) return 0;
        if (raw == 0xB0) return 31;
        if (raw < 0x28 || raw > 0x98) return 0;
        int code = (raw - 36) / 4;
        if (toyota) code += 4;
        if (code < 1) code = 1;
        if (code > (toyota ? 28 : 29)) code = toyota ? 28 : 29;
        return code;
    }

    public static byte[] climatePacket(int acOn, int recirc, int dual, int acMax, int acRear,
                                       int fanSpeed, int modeBits, int rawTempL, int rawTempR,
                                       boolean showPopup, boolean toyota) {
        return climatePacket(acOn, recirc, dual, acMax, acRear, fanSpeed, modeBits, rawTempL, rawTempR,
                showPopup, toyota, 0);
    }

    public static byte[] climatePacket(int acOn, int recirc, int dual, int acMax, int acRear,
                                       int fanSpeed, int modeBits, int rawTempL, int rawTempR,
                                       boolean showPopup, boolean toyota, int autoMode) {
        int b0 = 0x80;
        if (acOn == 1) b0 |= 0x40;
        if (recirc == 1) b0 |= 0x20;
        if (dual == 1) b0 |= 0x04;
        if (acMax == 1) b0 |= 0x02;
        if (acRear == 1) b0 |= 0x01;

        boolean wind = false, middle = false, floor = false;
        switch (modeBits & 0x1F) {
            case 0x04:
                middle = true;
                break;
            case 0x08:
                middle = true;
                floor = true;
                break;
            case 0x0C:
                floor = true;
                break;
            case 0x10:
                floor = true;
                wind = true;
                break;
            case 0x14:
            case 0x1C:
            case 0x34:
            case 0x3C:
                wind = true;
                break;
        }

        int b1 = showPopup ? 0x10 : 0;
        if (wind) b1 |= 0x80;
        if (middle) b1 |= 0x40;
        if (floor) b1 |= 0x20;
        b1 |= (fanSpeed & 0x07);

        int b4 = 0;
        if (autoMode == 1) b4 |= 0x80;
        if (acRear == 1) b4 |= 0x40;

        return new byte[]{
                (byte) b0, (byte) b1,
                (byte) climateTempCode(rawTempL, toyota),
                (byte) climateTempCode(rawTempR, toyota),
                (byte) b4
        };
    }

    public static byte[] doorPacket(int doorsMask) {
        int b = 0;
        if ((doorsMask & 0x01) != 0) b |= 0x80;
        if ((doorsMask & 0x02) != 0) b |= 0x40;
        if ((doorsMask & 0x04) != 0) b |= 0x20;
        if ((doorsMask & 0x08) != 0) b |= 0x10;
        if ((doorsMask & 0x10) != 0) b |= 0x08;
        return new byte[]{(byte) b};
    }
}
