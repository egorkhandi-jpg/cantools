package com.subaru.canbox;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;

public final class CarDraw {
    public static final int[] FAN_COLORS = {
            0xFF29B6F6, 0xFF26C6DA, 0xFF26A69A, 0xFF66BB6A, 0xFFD4E157, 0xFFFFA726, 0xFFFF5252
    };

    private static final float[] TEMP_STOPS = {16.0f, 19.0f, 22.0f, 24.5f, 27.0f, 29.5f, 32.0f};
    private static final int[] TEMP_COLORS = {
            0xFF29B6F6, 0xFF81D4FA, 0xFFF5F7FA, 0xFFFFE082, 0xFFFFB74D, 0xFFFF8A65, 0xFFFF1744
    };

    private static final Matrix TMP_MATRIX = new Matrix();
    private static final Path TMP_PATH = new Path();
    private static final Paint TMP_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static final float[] FLUID_STOPS = {-20.0f, 0.0f, 60.0f, 98.0f, 100.0f, 108.0f, 110.0f};
    private static final int[] FLUID_COLORS = {
            0xFF81D4FA, 0xFF81D4FA, 0xFFE3EAF2, 0xFFE3EAF2, 0xFFFFD740, 0xFFFFD740, 0xFFFF5252
    };

    private CarDraw() {}

    public static int fluidColorCelsius(float t) {
        if (t <= FLUID_STOPS[0]) return FLUID_COLORS[0];
        for (int i = 0; i < FLUID_STOPS.length - 1; i++) {
            float t0 = FLUID_STOPS[i];
            float t1 = FLUID_STOPS[i + 1];
            if (t >= t0 && t <= t1) {
                if (FLUID_COLORS[i] == FLUID_COLORS[i + 1]) return FLUID_COLORS[i];
                float k = (t - t0) / (t1 - t0);
                return lerpColor(FLUID_COLORS[i], FLUID_COLORS[i + 1], k);
            }
        }
        return FLUID_COLORS[FLUID_COLORS.length - 1];
    }

    private static int lerpColor(int c0, int c1, float k) {
        int r = Math.round(Color.red(c0) + (Color.red(c1) - Color.red(c0)) * k);
        int g = Math.round(Color.green(c0) + (Color.green(c1) - Color.green(c0)) * k);
        int b = Math.round(Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * k);
        return Color.rgb(r, g, b);
    }

    public static int fanColor(int speed) {
        int i = Math.max(1, Math.min(7, speed)) - 1;
        return FAN_COLORS[i];
    }

    public static int tempColor(String temp) {
        if ("LO".equals(temp)) return 0xFF29B6F6;
        if ("HI".equals(temp)) return 0xFFFF1744;
        float t;
        try {
            t = Float.parseFloat(temp);
        } catch (Exception e) {
            return 0xFFF5F7FA;
        }
        return tempColorCelsius(t);
    }

    public static int tempColorCelsius(float t) {
        if (t <= TEMP_STOPS[0]) return TEMP_COLORS[0];
        for (int i = 0; i < TEMP_STOPS.length - 1; i++) {
            float t0 = TEMP_STOPS[i];
            float t1 = TEMP_STOPS[i + 1];
            if (t >= t0 && t <= t1) {
                float k = (t - t0) / (t1 - t0);
                return lerpColor(TEMP_COLORS[i], TEMP_COLORS[i + 1], k);
            }
        }
        return TEMP_COLORS[TEMP_COLORS.length - 1];
    }

    public static void drawIcon(Canvas canvas, String key, float cx, float cy, float width, float ratio, int color, float glowPx) {
        Path src = SvgPaths.get(key);
        float scale = width / 100.0f;
        float h = width * ratio;
        TMP_MATRIX.reset();
        TMP_MATRIX.postScale(scale, scale);
        TMP_MATRIX.postTranslate(cx - width / 2.0f, cy - h / 2.0f);
        TMP_PATH.reset();
        TMP_PATH.addPath(src, TMP_MATRIX);

        Paint p = TMP_PAINT;
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        if (glowPx > 0) p.setShadowLayer(glowPx, 0, 0, color);
        canvas.drawPath(TMP_PATH, p);
        p.setShadowLayer(0, 0, 0, 0);
    }
}
