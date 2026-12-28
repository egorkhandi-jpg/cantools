package com.subaru.canbox;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.Locale;

public final class OverlayView extends View {
    private final WindowManager wm;
    private final WindowManager.LayoutParams lp;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private float speedKmh = 0;
    private String gear = "?";
    private int rpm = 0;
    private int vbattMv = -1;
    private int beltDriver = -1;
    private int parkBrake = -1;
    private int cruiseOn = -1;
    private int cruiseActive = -1;
    private int coolantTemp = 0;
    private int oilTempC = 0;
    private boolean oilValid = false;
    private int cvtTempC = 0;
    private boolean cvtValid = false;
    private int turnLeft = -1;
    private int turnRight = -1;
    private int hazard = -1;

    private float downX, downY;
    private int startX, startY;
    private UiTheme theme;
    private Shader bgShader;
    private float bgShaderW = -1, bgShaderH = -1;
    private boolean bgShaderLight;

    @SuppressLint("ClickableViewAccessibility")
    public OverlayView(Context ctx, WindowManager wm) {
        super(ctx);
        this.wm = wm;
        this.theme = UiTheme.get(ctx);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        float d = getResources().getDisplayMetrics().density;
        int sw = ctx.getResources().getDisplayMetrics().widthPixels;
        int ow = Math.max((int) (280 * d), (int) (sw * 0.285f));
        lp = new WindowManager.LayoutParams(
                ow,
                (int) (ow * (88.0f / 365.0f)),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        lp.x = (int) (20 * d);
        lp.y = (int) (60 * d);

        setOnTouchListener((v, e) -> {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = lp.x;
                    startY = lp.y;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    lp.x = startX + (int) (e.getRawX() - downX);
                    lp.y = startY + (int) (e.getRawY() - downY);
                    try { wm.updateViewLayout(OverlayView.this, lp); } catch (Exception ignored) {}
                    return true;
            }
            return false;
        });
    }

    public WindowManager.LayoutParams getLayoutParamsOverlay() {
        return lp;
    }

    public void setTheme(UiTheme t) {
        this.theme = t;
        invalidate();
    }

    public void update(CarState s, boolean connected) {
        speedKmh = s.speedKmh;
        gear = s.gear;
        rpm = s.rpm;
        vbattMv = s.vbattMv;
        beltDriver = s.beltDriver;
        parkBrake = s.parkBrake;
        cruiseOn = s.cruiseOn;
        cruiseActive = s.cruiseActive;
        coolantTemp = s.coolantTemp;
        oilTempC = s.oilTempC;
        oilValid = s.oilTempValid;
        cvtTempC = s.cvtTempC;
        cvtValid = s.cvtTempValid;
        turnLeft = s.turnLeft;
        turnRight = s.turnRight;
        hazard = s.hazard;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0) return;
        float d = w / 365.0f;

        UiTheme t = theme != null ? theme : UiTheme.get(getContext());
        rect.set(1, 1, w - 1, h - 1);
        if (bgShader == null || bgShaderW != w || bgShaderH != h || bgShaderLight != t.light) {
            bgShader = new LinearGradient(0, 0, w, h, t.overlayBgTop, t.overlayBgBottom, Shader.TileMode.CLAMP);
            bgShaderW = w;
            bgShaderH = h;
            bgShaderLight = t.light;
        }
        p.setShader(bgShader);
        canvas.drawRoundRect(rect, 13 * d, 13 * d, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f * d);
        p.setColor(t.border);
        canvas.drawRoundRect(rect, 13 * d, 13 * d, p);
        p.setStyle(Paint.Style.FILL);

        float pad = 13 * d;
        float y1 = 25 * d;

        p.setFakeBoldText(true);
        p.setColor(t.txt);
        p.setTextSize(25 * d);
        String sp = String.format(Locale.US, "%.0f", speedKmh);
        canvas.drawText(sp, pad, y1, p);
        float sx = pad + p.measureText(sp);

        p.setFakeBoldText(false);
        p.setColor(t.muted);
        p.setTextSize(12 * d);
        canvas.drawText("км/ч", sx + 3 * d, y1, p);
        sx += 3 * d + p.measureText("км/ч") + 7 * d;

        p.setFakeBoldText(true);
        p.setTextSize(12 * d);
        float gw = p.measureText(gear) + 12 * d;
        rect.set(sx, y1 - 14 * d, sx + gw, y1 + 3 * d);
        p.setColor(t.gearBg);
        canvas.drawRoundRect(rect, 5 * d, 5 * d, p);
        p.setColor(t.accent);
        canvas.drawText(gear, sx + 6 * d, y1 - 1 * d, p);
        sx += gw + 10 * d;

        p.setFakeBoldText(false);
        p.setColor(t.subTxt);
        p.setTextSize(12.5f * d);
        String sub = rpm + " rpm • " + (vbattMv >= 0 ? String.format(Locale.US, "%.1fВ", vbattMv / 1000.0) : "— В");
        canvas.drawText(sub, sx, y1 - 1 * d, p);

        float lx = w - pad - 10 * d;
        drawMiniLamp(canvas, lx, 17 * d, "cruise_parts", cruiseColor(), cruiseOn == 1 || cruiseActive == 1, d, 0.964f);
        lx -= 30 * d;
        drawMiniLamp(canvas, lx, 17 * d, "parking_brake_parts", parkBrake == 1 ? (t.light ? 0xFFD81B3C : 0xFFFF1744) : t.lampOffTxt, parkBrake == 1, d, 0.755f);
        lx -= 30 * d;
        drawMiniLamp(canvas, lx, 17 * d, "seatbelt_parts", beltDriver == 0 ? (t.light ? 0xFFD81B3C : 0xFFFF1744) : t.lampOffTxt, beltDriver == 0, d, 0.95f);

        if (turnLeft == 1 || turnRight == 1 || hazard == 1) {
            boolean blinkOn = (System.currentTimeMillis() % 900L) < 480L;
            int gCol = t.light ? 0xFF1B8A4A : 0xFF69F0AE;
            p.setFakeBoldText(true);
            p.setTextSize(17 * d);
            p.setTextAlign(Paint.Align.CENTER);
            p.setColor((turnLeft == 1 || hazard == 1) && blinkOn ? gCol : t.lampOffTxt);
            canvas.drawText("◀", lx - 28 * d, 22 * d, p);
            p.setColor((turnRight == 1 || hazard == 1) && blinkOn ? gCol : t.lampOffTxt);
            canvas.drawText("▶", lx - 48 * d, 22 * d, p);
            p.setTextAlign(Paint.Align.LEFT);
            p.setFakeBoldText(false);
        }

        float divY = 41 * d;
        p.setColor(t.divider);
        canvas.drawRect(pad, divY, w - pad, divY + 1, p);

        float y2 = 68 * d;
        p.setTextSize(15 * d);
        float seg = (w - 2 * pad) / 3f;
        drawTempSeg(canvas, pad, y2, "ОЖ ", coolantTemp + "°", t.fluidColor(coolantTemp), d);
        drawTempSeg(canvas, pad + seg, y2, "Масло ", oilValid ? oilTempC + "°" : "—", oilValid ? t.fluidColor(oilTempC) : t.muted, d);
        drawTempSeg(canvas, pad + 2 * seg, y2, "CVT ", cvtValid ? cvtTempC + "°" : "—", cvtValid ? t.fluidColor(cvtTempC) : t.muted, d);
    }

    private int cruiseColor() {
        if (cruiseActive == 1) return theme.green;
        if (cruiseOn == 1) return theme.light ? 0xFFB26A00 : 0xFFFFD740;
        return theme.lampOffTxt;
    }

    private void drawMiniLamp(Canvas c, float cx, float cy, String key, int col, boolean active, float d, float ratio) {
        if (active) {
            rect.set(cx - 11 * d, cy - 11 * d, cx + 11 * d, cy + 11 * d);
            p.setColor((col & 0x00FFFFFF) | 0x22000000);
            c.drawRoundRect(rect, 5 * d, 5 * d, p);
        }
        CarDraw.drawIcon(c, key, cx, cy, 17 * d, ratio, col, 0);
    }

    private void drawTempSeg(Canvas c, float x, float y, String label, String val, int valCol, float d) {
        p.setFakeBoldText(false);
        p.setColor(theme.subTxt);
        p.setTextSize(13 * d);
        c.drawText(label, x, y, p);
        float lw = p.measureText(label);
        p.setFakeBoldText(true);
        p.setColor(valCol);
        c.drawText(val, x + lw, y, p);
        p.setFakeBoldText(false);
    }
}
