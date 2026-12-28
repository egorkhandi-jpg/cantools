package com.subaru.canbox;

/** Цвета иконок и размер окна попапа климата (чистая логика, без android.*). */
public final class ClimatePopupStyle {
    public static final int KIND_AC = 0;
    public static final int KIND_RECIRC = 1;
    public static final int KIND_REAR = 2;

    public static final float WIDTH_FRACTION = 0.78f;
    public static final float ASPECT = 352.0f / 768.0f;
    public static final int MAX_W = 880;
    public static final int MAX_H = 650;
    public static final int MARGIN = 32;

    private ClimatePopupStyle() {}

    public static int[] popupSize(int screenW, int screenH) {
        int cw = Math.min((int) (screenW * WIDTH_FRACTION), Math.min(MAX_W, screenW - MARGIN));
        int ch = (int) (cw * ASPECT);
        int maxH = Math.min(MAX_H, screenH - MARGIN);
        if (ch > maxH) {
            ch = maxH;
            cw = (int) (ch / ASPECT);
        }
        return new int[]{cw, ch};
    }

    public static int color(int kind, boolean light, boolean on, int muted) {
        if (!on) return muted;
        switch (kind) {
            case KIND_AC: return light ? 0xFF0277BD : 0xFF40C4FF;
            case KIND_RECIRC: return light ? 0xFF1B8A4A : 0xFF69F0AE;
            default: return light ? 0xFF7C4DFF : 0xFFB388FF;
        }
    }

    public static int badgeBg(int fg, boolean on) {
        return (fg & 0x00FFFFFF) | (on ? 0x2E000000 : 0x14000000);
    }

    public static int badgeStroke(int fg, boolean on) {
        return (fg & 0x00FFFFFF) | (on ? 0x8C000000 : 0x40000000);
    }
}
