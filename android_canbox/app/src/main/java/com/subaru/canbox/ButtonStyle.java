package com.subaru.canbox;

/**
 * Палитра и математика «объёмных» кнопок — порт решения Н-27 из HMI (web/css/main.css):
 * border-bottom 3-4px более тёмным оттенком своего цвета, inset-блик сверху
 * rgba(255,255,255,.20), внешняя тень 0 2px 6px rgba(0,0,0,.35),
 * при нажатии сдвиг на 2px и утончение грани до 1px, в disabled плоско и 35% opacity.
 *
 * Класс без зависимостей Android — проверяется JVM-тестами (V27Test).
 */
public final class ButtonStyle {
    /** Коэффициент затемнения для нижней грани, подобран по эталонным парам HMI CSS. */
    public static final float EDGE_K = 0.60f;
    public static final float EDGE_K_PRESSED = 0.72f;

    public static final int HIGHLIGHT_NORMAL = 0x33FFFFFF;   // rgba(255,255,255,.20)
    public static final int HIGHLIGHT_PRESSED = 0x1AFFFFFF;  // rgba(255,255,255,.10)

    public static final int SHADOW_FAR = 0x14000000;
    public static final int SHADOW_NEAR = 0x26000000;
    public static final int SHADOW_PRESSED = 0x2E000000;

    public static final int DISABLED_ALPHA = 89;             // .35 * 255

    private ButtonStyle() {}

    public static int darken(int color, float k) {
        int a = color & 0xFF000000;
        int r = clamp(Math.round(((color >> 16) & 0xFF) * k));
        int g = clamp(Math.round(((color >> 8) & 0xFF) * k));
        int b = clamp(Math.round((color & 0xFF) * k));
        return a | (r << 16) | (g << 8) | b;
    }

    public static int edgeColor(int face) {
        return darken(face | 0xFF000000, EDGE_K);
    }

    public static int opaque(int color) {
        return color | 0xFF000000;
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }
}
