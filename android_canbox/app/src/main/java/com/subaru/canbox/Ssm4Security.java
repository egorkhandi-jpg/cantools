package com.subaru.canbox;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

public final class Ssm4Security {
    public static final byte[] TCM_KEY_V1 = new byte[]{
            0x7D, (byte) 0x89, (byte) 0xDD, (byte) 0xE1, (byte) 0xC9, 0x5A, 0x22, 0x4E,
            (byte) 0xD7, 0x23, (byte) 0xE0, 0x44, (byte) 0x96, (byte) 0xF4, (byte) 0xC0, (byte) 0xAE
    };

    public static final byte[] TCM_KEY_V194 = new byte[]{
            0x37, 0x49, 0x0E, 0x2C, 0x46, (byte) 0xC5, 0x7F, (byte) 0x8C,
            (byte) 0xB2, 0x2F, (byte) 0xEC, 0x48, 0x13, 0x39, 0x65, (byte) 0xD6
    };

    private static final int[] SBOX = new int[256];
    private static final int[] RCON = {0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1B, 0x36};

    static {
        int[] p = new int[256], q = new int[256];
        int x = 1;
        for (int i = 0; i < 255; i++) {
            p[i] = x;
            q[x] = i;
            x ^= (x << 1) ^ ((x & 0x80) != 0 ? 0x1B : 0);
            x &= 0xFF;
        }
        p[255] = p[0];
        q[0] = 0;
        for (int i = 0; i < 256; i++) {
            int v = q[i];
            int inv = i == 0 ? 0 : p[(255 - v) % 255];
            int s = inv;
            for (int r = 1; r <= 4; r++) {
                inv = ((inv << 1) | (inv >>> 7)) & 0xFF;
                s ^= inv;
            }
            SBOX[i] = s ^ 0x63;
        }
    }

    public static final int[] TCM_LEGACY_KEY_TABLE = {
            0x9E99, 0x685C, 0x874D, 0xF11E, 0x27D4, 0xA967, 0xB63B, 0x7A37,
            0xE23B, 0xA8D0, 0x9B82, 0xAC43, 0xE874, 0x7FC5, 0x7141, 0x8B44
    };

    private static final int[] LEGACY_SBOX = {
            5, 6, 7, 1, 9, 12, 13, 8,
            10, 13, 2, 11, 15, 4, 0, 3,
            11, 4, 6, 0, 15, 2, 13, 9,
            5, 12, 1, 10, 3, 13, 14, 8
    };

    private Ssm4Security() {}

    public static byte[] computeLegacyKey(int security, byte[] seed4) {
        if (seed4 == null || seed4.length < 4) {
            throw new IllegalArgumentException("Legacy SSM4 seed requires 4 bytes");
        }
        int s0 = seed4[0] & 0xFF, s1 = seed4[1] & 0xFF, s2 = seed4[2] & 0xFF, s3 = seed4[3] & 0xFF;
        int s32 = security == 5
                ? ((s2 << 24) | (s1 << 16) | (s3 << 8) | s0)
                : ((s2 << 24) | (s0 << 16) | (s1 << 8) | s3);
        int[] v = new int[18];
        v[0] = s32 & 0xFFFF;
        v[1] = (s32 >> 16) & 0xFFFF;
        v[2] = (v[1] ^ legacyF(TCM_LEGACY_KEY_TABLE[15] ^ v[0])) & 0xFFFF;
        v[3] = (v[0] ^ legacyF(TCM_LEGACY_KEY_TABLE[14] ^ v[2])) & 0xFFFF;
        for (int i = 3; i <= 16; i++) {
            v[i + 1] = (v[i - 1] ^ legacyF(TCM_LEGACY_KEY_TABLE[16 - i] ^ v[i])) & 0xFFFF;
        }
        int k = ((v[17] << 16) | v[16]) & 0xFFFFFFFF;
        if (security == 5) {
            return new byte[]{(byte) k, (byte) (k >> 8), (byte) (k >> 24), (byte) (k >> 16)};
        }
        return new byte[]{(byte) k, (byte) (k >> 16), (byte) (k >> 8), (byte) (k >> 24)};
    }

    private static int legacyF(int x) {
        x &= 0xFFFF;
        int i3 = ((x & 1) << 4) | ((x >> 12) & 0xF);
        int i2 = (x >> 8) & 0x1F;
        int i1 = (x >> 4) & 0x1F;
        int i0 = x & 0x1F;
        int y = (LEGACY_SBOX[i3] << 12) | (LEGACY_SBOX[i2] << 8) | (LEGACY_SBOX[i1] << 4) | LEGACY_SBOX[i0];
        return (((y & 7) << 13) | (y >> 3)) & 0xFFFF;
    }

    public static byte[] computeKey(byte[] key16, byte[] seed16) {
        if (key16 == null || key16.length != 16 || seed16 == null || seed16.length < 16) {
            throw new IllegalArgumentException("AES-128 requires 16-byte key and seed");
        }
        try {
            return computeKeyJce(key16, seed16);
        } catch (Throwable t) {
            return computeKeyPure(key16, seed16);
        }
    }

    public static byte[] computeKeyJce(byte[] key16, byte[] seed16) throws Exception {
        Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key16, "AES"));
        return c.doFinal(seed16, 0, 16);
    }

    public static byte[] computeKeyPure(byte[] key16, byte[] seed16) {
        byte[] rk = expandKey(key16);
        int[] st = new int[16];
        for (int i = 0; i < 16; i++) st[i] = seed16[i] & 0xFF;
        addRoundKey(st, rk, 0);
        for (int round = 1; round <= 9; round++) {
            subBytes(st);
            shiftRows(st);
            mixColumns(st);
            addRoundKey(st, rk, round * 16);
        }
        subBytes(st);
        shiftRows(st);
        addRoundKey(st, rk, 160);
        byte[] out = new byte[16];
        for (int i = 0; i < 16; i++) out[i] = (byte) st[i];
        return out;
    }

    private static byte[] expandKey(byte[] key) {
        byte[] w = new byte[176];
        System.arraycopy(key, 0, w, 0, 16);
        int pos = 16;
        int rc = 0;
        byte[] t = new byte[4];
        while (pos < 176) {
            System.arraycopy(w, pos - 4, t, 0, 4);
            if (pos % 16 == 0) {
                byte tmp = t[0];
                t[0] = (byte) (SBOX[t[1] & 0xFF] ^ RCON[rc++]);
                t[1] = (byte) SBOX[t[2] & 0xFF];
                t[2] = (byte) SBOX[t[3] & 0xFF];
                t[3] = (byte) SBOX[tmp & 0xFF];
            }
            for (int i = 0; i < 4; i++) {
                w[pos] = (byte) (w[pos - 16] ^ t[i]);
                pos++;
            }
        }
        return w;
    }

    private static void subBytes(int[] s) {
        for (int i = 0; i < 16; i++) s[i] = SBOX[s[i]];
    }

    private static void shiftRows(int[] s) {
        int t;
        t = s[1]; s[1] = s[5]; s[5] = s[9]; s[9] = s[13]; s[13] = t;
        t = s[2]; s[2] = s[10]; s[10] = t; t = s[6]; s[6] = s[14]; s[14] = t;
        t = s[3]; s[3] = s[15]; s[15] = s[11]; s[11] = s[7]; s[7] = t;
    }

    private static int xtime(int a) {
        return ((a << 1) ^ ((a & 0x80) != 0 ? 0x1B : 0)) & 0xFF;
    }

    private static void mixColumns(int[] s) {
        for (int c = 0; c < 4; c++) {
            int i = c * 4;
            int a0 = s[i], a1 = s[i + 1], a2 = s[i + 2], a3 = s[i + 3];
            int all = a0 ^ a1 ^ a2 ^ a3;
            s[i] = a0 ^ all ^ xtime(a0 ^ a1);
            s[i + 1] = a1 ^ all ^ xtime(a1 ^ a2);
            s[i + 2] = a2 ^ all ^ xtime(a2 ^ a3);
            s[i + 3] = a3 ^ all ^ xtime(a3 ^ a0);
        }
    }

    private static void addRoundKey(int[] s, byte[] rk, int off) {
        for (int i = 0; i < 16; i++) s[i] ^= rk[off + i] & 0xFF;
    }
}
