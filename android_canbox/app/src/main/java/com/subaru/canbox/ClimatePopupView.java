package com.subaru.canbox;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.Locale;

public final class ClimatePopupView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    private String tempL = "—";
    private String tempR = "—";
    private String mode = "—";
    private String modeKey = "face";
    private int fanSpeed = 0;
    private boolean autoMode = false;
    private boolean dual = false;
    private boolean acOn = false;
    private boolean recirc = false;
    private boolean acRear = false;
    private UiTheme theme;

    public ClimatePopupView(Context ctx) {
        super(ctx);
        theme = UiTheme.get(ctx);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void setTheme(UiTheme t) {
        this.theme = t;
        invalidate();
    }

    public void updateState(CarState s) {
        tempL = s.tempL;
        tempR = s.tempR;
        mode = s.climateMode;
        int m = s.climateModeBits;
        if (m == 0x04) modeKey = "face";
        else if (m == 0x08) modeKey = "bi";
        else if (m == 0x0C) modeKey = "feet";
        else if (m == 0x10) modeKey = "feet_wind";
        else modeKey = "wind";
        fanSpeed = Math.max(1, Math.min(7, s.fanSpeed));
        autoMode = s.autoMode == 1;
        dual = s.dual == 1;
        acOn = s.acOn == 1;
        recirc = s.recirc == 1;
        acRear = s.acRear == 1;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        UiTheme th = UiTheme.get(getContext());
        this.theme = th;
        float k = w / 768.0f;
        float pad = 20 * k;

        rect.set(1, 1, w - 1, h - 1);
        p.setShader(new LinearGradient(0, 0, w, h, th.overlayBgTop, th.overlayBgBottom, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, 24 * k, 24 * k, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * k);
        p.setColor(th.border);
        canvas.drawRoundRect(rect, 24 * k, 24 * k, p);
        p.setStyle(Paint.Style.FILL);

        p.setColor(th.muted);
        p.setTextSize(14 * k);
        p.setFakeBoldText(true);
        canvas.drawText("КЛИМАТ • ДВЕ ЗОНЫ", pad + 8 * k, 30 * k, p);

        float rightX = w - pad - 8 * k;
        String autoTxt = autoMode ? "AUTO" : "РУЧНОЙ";
        p.setTextSize(16 * k);
        float autoW = p.measureText(autoTxt) + 24 * k;
        int autoFg = autoMode ? (th.light ? 0xFFB26A00 : 0xFFFFD740) : th.muted;
        drawBadge(canvas, rightX - autoW, 10 * k, autoW, 28 * k,
                autoFg,
                (autoFg & 0x00FFFFFF) | (autoMode ? 0x1F000000 : 0x0A000000),
                (autoFg & 0x00FFFFFF) | (autoMode ? 0x73000000 : 0x14000000), autoTxt, k);
        rightX -= autoW + 8 * k;
        if (dual) {
            p.setTextSize(13 * k);
            float dualW = p.measureText("DUAL") + 20 * k;
            drawBadge(canvas, rightX - dualW, 10 * k, dualW, 28 * k,
                    0xFF80D8FF, 0x1A80D8FF, 0x6680D8FF, "DUAL", k);
        }

        float tempCy = 208 * k;
        float sideW = w * 0.28f;
        drawZoneTemp(canvas, tempL, w * 0.19f, tempCy, "ЛЕВАЯ ЗОНА (L)", sideW, k);
        drawZoneTemp(canvas, tempR, w * 0.81f, tempCy, "ПРАВАЯ ЗОНА (R)", sideW, k);

        drawPerson(canvas, w * 0.50f, 136 * k, 100 * k, k);

        float fanY = h - 62 * k;
        p.setColor(th.divider);
        canvas.drawRect(pad, fanY - 8 * k, w - pad, fanY - 7 * k, p);

        int fcol = CarDraw.fanColor(fanSpeed);
        CarDraw.drawIcon(canvas, "propeller", pad + 26 * k, fanY + 26 * k, 40 * k, 1.0f, fcol, 3 * k);

        float barsX = pad + 62 * k;
        float barsW = 280 * k;
        float bw = 32 * k;
        float gap = (barsW - 7 * bw) / 6.0f;
        for (int i = 0; i < 7; i++) {
            float bh = (12 + i * 6.0f) * k;
            rect.set(barsX + i * (bw + gap), fanY + 50 * k - bh, barsX + i * (bw + gap) + bw, fanY + 50 * k);
            p.setColor(i < fanSpeed ? fcol : th.boxBorder);
            canvas.drawRoundRect(rect, 4 * k, 4 * k, p);
        }

        p.setColor(fcol);
        p.setTextSize(22 * k);
        p.setFakeBoldText(true);
        p.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(String.valueOf(fanSpeed), barsX + barsW + 18 * k, fanY + 36 * k, p);
        p.setTextAlign(Paint.Align.LEFT);

        float bx = w - pad - 8 * k;
        if (acRear) {
            bx -= drawMeasuredBadge(canvas, bx, fanY + 13 * k, "ЗАДНЕЕ СТЕКЛО", 0xFFB388FF, k) + 6 * k;
        }
        bx -= drawMeasuredBadge(canvas, bx, fanY + 13 * k, recirc ? "РЕЦИРК" : "ПРИТОК",
                recirc ? 0xFF40C4FF : th.muted, k) + 6 * k;
        drawMeasuredBadge(canvas, bx, fanY + 13 * k, acOn ? "A/C ВКЛ" : "A/C ВЫКЛ",
                acOn ? th.green : th.muted, k);
    }

    private void drawBadge(Canvas c, float x, float y, float bw, float bh, int fg, int bg, int stroke, String txt, float k) {
        rect.set(x, y, x + bw, y + bh);
        p.setColor(bg);
        c.drawRoundRect(rect, 8 * k, 8 * k, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1f * k);
        p.setColor(stroke);
        c.drawRoundRect(rect, 8 * k, 8 * k, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(fg);
        p.setFakeBoldText(true);
        p.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(txt, x + bw / 2f, y + bh / 2f - (fm.ascent + fm.descent) / 2f, p);
        p.setTextAlign(Paint.Align.LEFT);
        p.setFakeBoldText(false);
    }

    private float drawMeasuredBadge(Canvas c, float rightX, float y, String txt, int col, float k) {
        p.setTextSize(11.5f * k);
        p.setFakeBoldText(true);
        float bw = p.measureText(txt) + 18 * k;
        float bh = 24 * k;
        int rgb = col & 0x00FFFFFF;
        drawBadge(c, rightX - bw, y, bw, bh, col, rgb | 0x1A000000, rgb | 0x59000000, txt, k);
        p.setFakeBoldText(false);
        return bw;
    }

    private void drawZoneTemp(Canvas c, String t, float cx, float cy, String caption, float maxW, float k) {
        int col = theme.climateTempColor(t);
        boolean special = "LO".equals(t) || "HI".equals(t) || t.contains("?");
        float size = (special ? 66f : 72f) * k;
        p.setTextSize(size);
        p.setFakeBoldText(true);
        while (p.measureText(t) > maxW && size > 30 * k) {
            size -= 2 * k;
            p.setTextSize(size);
        }
        p.setColor(col);
        if (!theme.light) p.setShadowLayer(14 * k, 0, 0, (col & 0x00FFFFFF) | 0x55000000);
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText(t, cx, cy + 14 * k, p);
        p.setShadowLayer(0, 0, 0, 0);
        p.setFakeBoldText(false);
        p.setTextSize(11.5f * k);
        p.setColor(theme.muted);
        c.drawText(caption, cx, cy + 34 * k, p);
        p.setTextAlign(Paint.Align.LEFT);
    }

    private void drawPerson(Canvas c, float cx, float topY, float size, float k) {
        boolean face = "face".equals(modeKey) || "bi".equals(modeKey);
        boolean feet = "feet".equals(modeKey) || "bi".equals(modeKey) || "feet_wind".equals(modeKey);
        boolean wind = "wind".equals(modeKey) || "feet_wind".equals(modeKey);
        int offCol = theme.lampOffIcon;

        CarDraw.drawIcon(c, "defrost_wind", cx - 12 * k, topY + 10 * k, 72 * k, 0.70f, wind ? 0xFFB388FF : offCol, wind ? 4 * k : 0);

        float unit = size / 58.0f;
        float left = cx - 26.0f * unit;
        float py = topY + 30 * k;
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.postScale(unit, unit);
        m.postTranslate(left, py);

        p.setStyle(Paint.Style.FILL);
        p.setColor(theme.txt);
        path.reset();
        path.addPath(SvgPaths.get("person_body"), m);
        c.drawPath(path, p);
        path.reset();
        path.addPath(SvgPaths.get("person_head"), m);
        c.drawPath(path, p);

        p.setColor(theme.panelSolid);
        c.drawCircle(left + 46.6f * unit, py + 5.6f * unit, 2.1f * unit, p);

        p.setColor(face ? 0xFF40C4FF : offCol);
        if (face) p.setShadowLayer(3.5f * k, 0, 0, 0xA640C4FF);
        path.reset();
        path.addPath(SvgPaths.get("person_face"), m);
        c.drawPath(path, p);
        p.setShadowLayer(0, 0, 0, 0);

        p.setColor(feet ? 0xFFFFA726 : offCol);
        if (feet) p.setShadowLayer(3.5f * k, 0, 0, 0xA6FFA726);
        path.reset();
        path.addPath(SvgPaths.get("person_feet"), m);
        c.drawPath(path, p);
        p.setShadowLayer(0, 0, 0, 0);

        p.setColor(theme.txt);
        p.setTextSize(15 * k);
        p.setFakeBoldText(true);
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText(mode, cx, py + 48 * unit + 14 * k, p);
        p.setFakeBoldText(false);
        p.setTextAlign(Paint.Align.LEFT);
    }
}
