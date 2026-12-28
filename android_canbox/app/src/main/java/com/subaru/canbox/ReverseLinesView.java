package com.subaru.canbox;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.util.Locale;

public final class ReverseLinesView extends View {
    private volatile float wheelDeg = 0f;
    private volatile float speedKmh = 0f;
    private volatile boolean calibrationMode = false;
    private final ReverseGeometry geom = new ReverseGeometry();

    private final Paint sideLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sideOutline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickOutline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hudBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hudText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path sidePath = new Path();
    private final Path tickL = new Path();
    private final Path tickR = new Path();

    public ReverseLinesView(Context ctx) {
        super(ctx);
        setLayerType(LAYER_TYPE_SOFTWARE, null);

        sideOutline.setStyle(Paint.Style.STROKE);
        sideOutline.setStrokeWidth(dp(6));
        sideOutline.setStrokeCap(Paint.Cap.ROUND);
        sideOutline.setStrokeJoin(Paint.Join.ROUND);
        sideOutline.setColor(0x99000000);

        sideLine.setStyle(Paint.Style.STROKE);
        sideLine.setStrokeWidth(dp(2.5f));
        sideLine.setStrokeCap(Paint.Cap.ROUND);
        sideLine.setStrokeJoin(Paint.Join.ROUND);
        sideLine.setColor(0xFF00E676);

        tickOutline.setStyle(Paint.Style.STROKE);
        tickOutline.setStrokeWidth(dp(7));
        tickOutline.setStrokeCap(Paint.Cap.BUTT);
        tickOutline.setColor(0x99000000);

        tickLine.setStyle(Paint.Style.STROKE);
        tickLine.setStrokeWidth(dp(3.5f));
        tickLine.setStrokeCap(Paint.Cap.BUTT);

        hudBg.setColor(0xB3000000);
        hudText.setColor(Color.WHITE);
        hudText.setTextSize(dp(14));
        hudText.setFakeBoldText(true);
    }

    public void setGeometry(ReverseGeometry g) {
        synchronized (geom) {
            geom.copyFrom(g);
        }
        invalidate();
    }

    public void setCalibrationMode(boolean on) {
        calibrationMode = on;
        invalidate();
    }

    public void updateState(float deg, float speed) {
        wheelDeg = deg;
        speedKmh = speed;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float halfW;
        double maxD;
        synchronized (geom) {
            halfW = (float) (geom.bodyWidthM / 2.0);
            maxD = geom.maxDistM;
        }

        drawSide(canvas, w, h, halfW, maxD);
        drawSide(canvas, w, h, -halfW, maxD);

        float tickLenM = (float) (halfW * 0.45f);
        for (int i = 0; i < ReverseGeometry.TICK_DISTANCES_M.length; i++) {
            double d = ReverseGeometry.TICK_DISTANCES_M[i];
            int col = i == 0 ? 0xFF00E676 : (i == 1 ? 0xFFFFD740 : 0xFFFF5252);
            drawTick(canvas, w, h, d, halfW, tickLenM, col);
        }

        double radius = geom.turningRadiusSigned(wheelDeg);
        String rStr = Double.isInfinite(radius) ? "прямо" : String.format(Locale.US, "R %.1f м", Math.abs(radius));
        String hud = String.format(Locale.US, "R  %.0f км/ч  •  Руль %+.0f° (%s)", speedKmh, wheelDeg, rStr);
        if (calibrationMode) hud = "КАЛИБРОВКА  •  " + hud;
        float tw = hudText.measureText(hud);
        float bx = w * 0.5f - tw * 0.5f - dp(14);
        float by = h * 0.04f;
        canvas.drawRoundRect(bx, by, bx + tw + dp(28), by + dp(30), dp(8), dp(8), hudBg);
        canvas.drawText(hud, bx + dp(14), by + dp(21), hudText);
    }

    private void drawSide(Canvas canvas, int w, int h, double lateral, double maxD) {
        Path path = sidePath;
        path.reset();
        final int steps = 48;
        boolean started = false;
        synchronized (geom) {
            for (int i = 0; i <= steps; i++) {
                double d = 0.05 + (maxD - 0.05) * i / steps;
                ReverseGeometry.Point p = geom.projectBehindBumper(d, lateral, wheelDeg);
                if (!p.valid) break;
                float px = p.u * w;
                float py = p.v * h;
                if (!started) {
                    path.moveTo(px, py);
                    started = true;
                } else {
                    path.lineTo(px, py);
                }
            }
        }
        if (started) {
            canvas.drawPath(path, sideOutline);
            canvas.drawPath(path, sideLine);
        }
    }

    private void drawTick(Canvas canvas, int w, int h, double d, double outerLat, double tickLenM, int color) {
        synchronized (geom) {
            ReverseGeometry.Point l1 = geom.projectBehindBumper(d, outerLat, wheelDeg);
            ReverseGeometry.Point l2 = geom.projectBehindBumper(d, outerLat - tickLenM, wheelDeg);
            ReverseGeometry.Point r1 = geom.projectBehindBumper(d, -outerLat, wheelDeg);
            ReverseGeometry.Point r2 = geom.projectBehindBumper(d, -outerLat + tickLenM, wheelDeg);
            if (!l1.valid || !r1.valid) return;

            Path lp = tickL;
            lp.reset();
            lp.moveTo(l1.u * w, l1.v * h);
            lp.lineTo(l2.u * w, l2.v * h);
            Path rp = tickR;
            rp.reset();
            rp.moveTo(r1.u * w, r1.v * h);
            rp.lineTo(r2.u * w, r2.v * h);

            canvas.drawPath(lp, tickOutline);
            canvas.drawPath(rp, tickOutline);
            tickLine.setColor(color);
            canvas.drawPath(lp, tickLine);
            canvas.drawPath(rp, tickLine);
        }
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
