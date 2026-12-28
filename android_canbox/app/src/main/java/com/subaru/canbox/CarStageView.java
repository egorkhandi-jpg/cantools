package com.subaru.canbox;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

public final class CarStageView extends View {
    private final Bitmap carBmp;
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Matrix matrix = new Matrix();
    private final RectF tmpRect = new RectF();

    private boolean nearLights = false;
    private boolean parkLights = false;
    private int doorsMask = 0;
    private boolean drawCar = true;
    private TpmsProtocol.State tpms;
    private boolean showTpms = true;
    private UiTheme theme;
    // dirty-check: не перерисовывать, если состояние не изменилось (аудит v2.8+ M6)
    private long lastTpmsSeq = -1;
    private boolean lastTpmsAlarm;
    private int lastTpmsStaleSig = -1;
    // кэш объектов, которые раньше создавались на каждый onDraw
    private BlurMaskFilter cachedBlur;
    private float cachedBlurSx = -1f;
    private Shader cachedBeam1, cachedBeam2;
    private float cachedShaderTop = Float.NaN;
    // курс движения: в 3D-режиме оверлеи (двери/ТПМС) вращаются вместе с моделью
    private float headingTarget = 0f;
    private float headingCur = 0f;

    public void setHeading(float deg) {
        if (deg < 0f) return;
        headingTarget = deg;
        if (!drawCar) invalidate();
    }

    public void setDrawCar(boolean draw) {
        if (drawCar == draw) return;
        drawCar = draw;
        invalidate();
    }

    public CarStageView(Context ctx) {
        super(ctx);
        theme = UiTheme.get(ctx);
        carBmp = BitmapFactory.decodeResource(getResources(), R.drawable.subaru_top_vertical);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void setTheme(UiTheme t) {
        this.theme = t;
        invalidate();
    }

    public void setCarData(boolean nearLights, boolean parkLights, int doorsMask) {
        if (this.nearLights == nearLights && this.parkLights == parkLights && this.doorsMask == doorsMask) {
            return;
        }
        this.nearLights = nearLights;
        this.parkLights = parkLights;
        this.doorsMask = doorsMask;
        invalidate();
    }

    public void setTpms(TpmsProtocol.State tpms) {
        boolean changed = this.tpms != tpms;
        this.tpms = tpms;
        if (tpms != null) {
            long seq = tpms.newDataSeq;
            boolean alarm = tpms.hasAlarm();
            long now = System.currentTimeMillis();
            int staleSig = 0;
            for (int i = 0; i < 4; i++) if (tpms.wheels[i].isStale(now)) staleSig |= 1 << i;
            if (seq != lastTpmsSeq || alarm != lastTpmsAlarm || staleSig != lastTpmsStaleSig) changed = true;
            lastTpmsSeq = seq;
            lastTpmsAlarm = alarm;
            lastTpmsStaleSig = staleSig;
        }
        if (changed) invalidate();
    }

    public void setShowTpms(boolean show) {
        this.showTpms = show;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (carBmp == null) return;
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float carH = h * 0.94f;
        float carW = carH * (134.0f / 302.0f);
        float left = (w - carW) / 2.0f;
        float top = (h - carH) / 2.0f + h * 0.02f;
        float sx = carW / 134.0f;
        float sy = carH / 302.0f;

        matrix.reset();
        matrix.postScale(sx, sy);
        matrix.postTranslate(left, top);

        if (drawCar) {
            if (nearLights) {
                drawBeams(canvas, left, top, sx, sy, carW);
            }

            tmpRect.set(left, top, left + carW, top + carH);
            canvas.drawBitmap(carBmp, null, tmpRect, bmpPaint);

            if (nearLights || parkLights) {
                drawHeadlightLenses(canvas, matrix);
            }
        }
        if (doorsMask != 0 || showTpms) {
            // в 3D-режиме оверлеи поворачиваются по курсу вместе с моделью
            if (!drawCar) {
                if (GlbModel.angleDeltaAbs(headingCur, headingTarget) > 0.5f) {
                    headingCur = GlbModel.lerpAngleDeg(headingCur, headingTarget, 0.25f);
                    postInvalidateOnAnimation();
                } else {
                    headingCur = headingTarget;
                }
                canvas.save();
                canvas.rotate(headingCur, left + carW / 2f, top + carH / 2f);
            }
            if (doorsMask != 0) {
                drawDoors(canvas, matrix);
            }
            if (showTpms) {
                drawTpmsTags(canvas, w, h);
            }
            if (!drawCar) canvas.restore();
        }
    }

    private void drawBeams(Canvas canvas, float left, float top, float sx, float sy, float carW) {
        p.setStyle(Paint.Style.FILL);
        if (cachedBlur == null || cachedBlurSx != sx) {
            cachedBlur = new BlurMaskFilter(6f * sx, BlurMaskFilter.Blur.NORMAL);
            cachedBlurSx = sx;
        }
        p.setMaskFilter(cachedBlur);

        if (cachedBeam1 == null || cachedShaderTop != top) {
            cachedBeam1 = new LinearGradient(0, top + 22 * sy, 0, top - 30 * sy,
                    new int[]{0x99FFF9C4, 0x3DFFF9C4, 0x00FFF9C4}, null, Shader.TileMode.CLAMP);
            cachedBeam2 = new LinearGradient(0, top + 20 * sy, 0, top - 24 * sy,
                    0xBFFFFFFF, 0x00FFFDE7, Shader.TileMode.CLAMP);
            cachedShaderTop = top;
        }
        p.setShader(cachedBeam1);
        path.reset();
        path.moveTo(left + 14 * sx, top + 22 * sy);
        path.lineTo(left - 8 * sx, top - 30 * sy);
        path.lineTo(left + 48 * sx, top - 30 * sy);
        path.lineTo(left + 32 * sx, top + 22 * sy);
        path.close();
        canvas.drawPath(path, p);

        path.reset();
        path.moveTo(left + 120 * sx, top + 22 * sy);
        path.lineTo(left + 102 * sx, top - 30 * sy);
        path.lineTo(left + 142 * sx, top - 30 * sy);
        path.lineTo(left + 120 * sx, top + 22 * sy);
        path.close();
        canvas.drawPath(path, p);

        p.setShader(cachedBeam2);
        path.reset();
        path.moveTo(left + 20 * sx, top + 20 * sy);
        path.lineTo(left + 4 * sx, top - 24 * sy);
        path.lineTo(left + 38 * sx, top - 24 * sy);
        path.lineTo(left + 29 * sx, top + 20 * sy);
        path.close();
        canvas.drawPath(path, p);

        path.reset();
        path.moveTo(left + 114 * sx, top + 20 * sy);
        path.lineTo(left + 108 * sx, top - 24 * sy);
        path.lineTo(left + 130 * sx, top - 24 * sy);
        path.lineTo(left + 110 * sx, top + 20 * sy);
        path.close();
        canvas.drawPath(path, p);

        p.setShader(null);
        p.setMaskFilter(null);
    }

    private void drawHeadlightLenses(Canvas canvas, Matrix m) {
        if (nearLights) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFDE7);
            p.setShadowLayer(6f * (carW() / 134f), 0, 0, 0xFFFFEE58);
            path.reset();
            path.moveTo(12, 14); path.quadTo(22, 9, 32, 13); path.lineTo(35, 33); path.quadTo(24, 30, 15, 23); path.close();
            path.transform(m);
            canvas.drawPath(path, p);

            path.reset();
            path.moveTo(122, 14); path.quadTo(112, 9, 102, 13); path.lineTo(99, 33); path.quadTo(110, 30, 119, 23); path.close();
            path.transform(m);
            canvas.drawPath(path, p);
            p.setShadowLayer(0, 0, 0, 0);
        } else if (parkLights) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFD740);
            p.setShadowLayer(5f * (carW() / 134f), 0, 0, 0xFFFFA726);
            path.reset();
            path.moveTo(13, 15); path.quadTo(22, 11, 31, 14); path.lineTo(33, 30); path.quadTo(24, 28, 16, 22); path.close();
            path.transform(m);
            canvas.drawPath(path, p);

            path.reset();
            path.moveTo(121, 15); path.quadTo(112, 11, 103, 14); path.lineTo(101, 30); path.quadTo(110, 28, 118, 22); path.close();
            path.transform(m);
            canvas.drawPath(path, p);
            p.setShadowLayer(0, 0, 0, 0);
        }
    }

    private float carW() {
        return getHeight() * 0.94f * (134.0f / 302.0f);
    }

    private void drawDoors(Canvas canvas, Matrix m) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xD9FF3D00);
        p.setShadowLayer(4f, 0, 0, 0xE6FF3D00);
        if ((doorsMask & 0x01) != 0) drawRoundInMatrix(canvas, -5, 82, 4, 158, 4.5f, m);
        if ((doorsMask & 0x02) != 0) drawRoundInMatrix(canvas, 130, 82, 139, 158, 4.5f, m);
        if ((doorsMask & 0x04) != 0) drawRoundInMatrix(canvas, -5, 166, 4, 238, 4.5f, m);
        if ((doorsMask & 0x08) != 0) drawRoundInMatrix(canvas, 130, 166, 139, 238, 4.5f, m);
        if ((doorsMask & 0x10) != 0) drawRoundInMatrix(canvas, 37, 289, 97, 301, 5f, m);
        p.setShadowLayer(0, 0, 0, 0);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f);
        p.setColor(0xFFFF8A65);
        if ((doorsMask & 0x01) != 0) drawRoundStroke(canvas, -5, 82, 4, 158, 4.5f, m);
        if ((doorsMask & 0x02) != 0) drawRoundStroke(canvas, 130, 82, 139, 158, 4.5f, m);
        if ((doorsMask & 0x04) != 0) drawRoundStroke(canvas, -5, 166, 4, 238, 4.5f, m);
        if ((doorsMask & 0x08) != 0) drawRoundStroke(canvas, 130, 166, 139, 238, 4.5f, m);
        if ((doorsMask & 0x10) != 0) drawRoundStroke(canvas, 37, 289, 97, 301, 5f, m);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawRoundInMatrix(Canvas c, float l, float t, float r, float b, float rad, Matrix m) {
        path.reset();
        path.addRoundRect(l, t, r, b, rad, rad, Path.Direction.CW);
        path.transform(m);
        c.drawPath(path, p);
    }

    private void drawRoundStroke(Canvas c, float l, float t, float r, float b, float rad, Matrix m) {
        drawRoundInMatrix(c, l, t, r, b, rad, m);
    }

    private void drawTpmsTags(Canvas canvas, float w, float h) {
        if (theme == null) theme = UiTheme.get(getContext());
        long now = System.currentTimeMillis();
        float density = Math.min(w / 380.0f, h / 470.0f);
        float carH = h * 0.94f;
        float carW = carH * (134.0f / 302.0f);
        float carLeft = (w - carW) / 2.0f;
        float tagW = Math.min(w * 0.32f, 88f * density);
        float tagH = tagW * 0.60f;
        float lx = carLeft + carW * 0.08f;
        float rx = carLeft + carW * 0.92f;
        lx = Math.max(tagW / 2f + 2f, lx);
        rx = Math.min(w - tagW / 2f - 2f, rx);
        float[][] pos = {
                {lx / w, 0.26f},
                {rx / w, 0.26f},
                {lx / w, 0.78f},
                {rx / w, 0.78f}
        };
        for (int i = 0; i < 4; i++) {
            TpmsProtocol.Wheel wh = tpms != null ? tpms.wheels[i] : null;
            boolean seen = wh != null && wh.seen;
            boolean stale = seen && wh.isStale(now);
            boolean alarm = seen && wh.isAlarm(now);
            float cx = w * pos[i][0];
            float cy = h * pos[i][1];
            tmpRect.set(cx - tagW / 2f, cy - tagH / 2f, cx + tagW / 2f, cy + tagH / 2f);

            int bgCol = theme.light ? (alarm ? 0xFAFFEBEE : 0xFAFFFFFF) : (alarm ? 0xF5301216 : 0xF2141B26);
            int strokeCol = (!seen || stale)
                    ? (theme.light ? 0xFFB0BEC5 : 0xFF37474F)
                    : (alarm ? (theme.light ? 0xFFD81B3C : 0xFFFF5252) : (theme.light ? 0xFF2E9E5B : 0xFF2E7D32));
            int pCol = !seen ? (theme.light ? 0xFF90A4AE : 0xFF7F8C9D)
                    : (stale ? (theme.light ? 0xFF78909C : 0xFF90A4AE)
                    : (alarm ? (theme.light ? 0xFFD81B3C : 0xFFFF8A80) : theme.green));
            int tCol = stale ? (theme.light ? 0xFFB26A00 : 0xFFFFD740) : (theme.light ? 0xFF455A64 : 0xFFD8E2EE);

            p.setStyle(Paint.Style.FILL);
            p.setColor(bgCol);
            canvas.drawRoundRect(tmpRect, 9f * density, 9f * density, p);

            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.4f * density);
            p.setColor(strokeCol);
            canvas.drawRoundRect(tmpRect, 9f * density, 9f * density, p);
            p.setStyle(Paint.Style.FILL);

            p.setTextAlign(Paint.Align.CENTER);
            p.setFakeBoldText(true);
            p.setTextSize(18f * density);
            p.setColor(pCol);
            String v = seen ? String.format(java.util.Locale.US, "%.1f", wh.bar()) : "—";
            canvas.drawText(v + " бар", cx, cy - 1f * density, p);

            p.setFakeBoldText(false);
            p.setTextSize(13.5f * density);
            p.setColor(tCol);
            String t = !seen ? "—°C" : (stale ? "нет связи" : (wh.tempC + "°C"));
            canvas.drawText(t, cx, cy + 16f * density, p);
        }
        p.setTextAlign(Paint.Align.LEFT);
    }
}
