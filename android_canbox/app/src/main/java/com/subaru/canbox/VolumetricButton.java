package com.subaru.canbox;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.widget.TextView;

/**
 * Объёмные кнопки — порт решения Н-27 из HMI (C:\HMI\web\css\main.css):
 * тёмная нижняя грань своим же цветом, блик сверху, мягкая внешняя тень,
 * утапливание на 2px при нажатии (грань тоньше, блик и тень слабее), плоско в disabled.
 */
public final class VolumetricButton {

    public static final class Volumetric extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rf = new RectF();
        private final int face;
        private final int stroke;
        private final float radius;
        private final float edge;
        private boolean pressed;
        private boolean enabled = true;

        public Volumetric(int face, int stroke, float radius, float edge) {
            this.face = face;
            this.stroke = stroke;
            this.radius = radius;
            this.edge = Math.max(1f, edge);
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        public boolean setState(int[] stateSet) {
            boolean p = false;
            boolean en = false;
            for (int s : stateSet) {
                if (s == android.R.attr.state_pressed) p = true;
                else if (s == android.R.attr.state_enabled) en = true;
            }
            if (p == pressed && en == enabled) return false;
            pressed = p;
            enabled = en;
            invalidateSelf();
            return true;
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;

            float left = b.left + 1f;
            float top = b.top + 1f;
            float right = b.right - 1f;
            float bottom = b.bottom - (pressed ? 3f : 4f);
            float dy = pressed ? 2f : 0f;

            if (!enabled) {
                paint.setColor(ButtonStyle.opaque(face));
                paint.setAlpha(ButtonStyle.DISABLED_ALPHA);
                rf.set(left, top, right, bottom);
                c.drawRoundRect(rf, radius, radius, paint);
                paint.setAlpha(255);
                return;
            }

            float edgeNow = pressed ? Math.max(1f, edge * 0.30f) : edge;

            if (pressed) {
                paint.setColor(ButtonStyle.SHADOW_PRESSED);
                rf.set(left, top + dy, right, bottom + dy + 1f);
                c.drawRoundRect(rf, radius, radius, paint);
            } else {
                paint.setColor(ButtonStyle.SHADOW_FAR);
                rf.set(left - 1f, top + 1f, right + 1f, bottom + 3f);
                c.drawRoundRect(rf, radius + 2f, radius + 2f, paint);
                paint.setColor(ButtonStyle.SHADOW_NEAR);
                rf.set(left, top + 1f, right, bottom + 2f);
                c.drawRoundRect(rf, radius + 1f, radius + 1f, paint);
            }

            paint.setColor(pressed
                    ? ButtonStyle.darken(ButtonStyle.opaque(face), ButtonStyle.EDGE_K_PRESSED)
                    : ButtonStyle.edgeColor(face));
            rf.set(left, top + dy, right, bottom + dy);
            c.drawRoundRect(rf, radius, radius, paint);

            paint.setColor(face);
            rf.set(left, top + dy, right, bottom + dy - edgeNow);
            c.drawRoundRect(rf, radius, radius, paint);

            if (stroke != 0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1f);
                paint.setColor(stroke);
                rf.set(left + 0.5f, top + dy + 0.5f, right - 0.5f, bottom + dy - edgeNow - 0.5f);
                c.drawRoundRect(rf, radius, radius, paint);
                paint.setStyle(Paint.Style.FILL);
            }

            paint.setColor(pressed ? ButtonStyle.HIGHLIGHT_PRESSED : ButtonStyle.HIGHLIGHT_NORMAL);
            float hl = Math.max(1f, edge * 0.35f);
            rf.set(left + radius * 0.45f, top + dy + 0.5f,
                    right - radius * 0.45f, top + dy + 0.5f + hl);
            c.drawRoundRect(rf, hl * 0.5f, hl * 0.5f, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private VolumetricButton() {}

    public static Drawable create(int face, int stroke, float radiusPx, float edgePx) {
        return new Volumetric(face, stroke, radiusPx, edgePx);
    }

    /** Фон + компенсация нижнего padding, чтобы текст остался оптически по центру. */
    public static void apply(TextView tv, int face, int stroke, float radiusPx, float edgePx) {
        tv.setBackground(create(face, stroke, radiusPx, edgePx));
        tv.setPadding(tv.getPaddingLeft(), tv.getPaddingTop(), tv.getPaddingRight(),
                tv.getPaddingBottom() + Math.round(edgePx) + 3);
    }
}
