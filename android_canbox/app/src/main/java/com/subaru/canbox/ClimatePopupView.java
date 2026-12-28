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
    private Shader bgShader;
    private float bgShaderW = -1, bgShaderH = -1;
    private boolean bgShaderLight;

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
        UiTheme th = theme != null ? theme : UiTheme.get(getContext());
        float k = w / 768.0f;
        float pad = 20 * k;

        rect.set(1, 1, w - 1, h - 1);
        if (bgShader == null || bgShaderW != w || bgShaderH != h || bgShaderLight != th.light) {
            bgShader = new LinearGradient(0, 0, w, h, th.overlayBgTop, th.overlayBgBottom, Shader.TileMode.CLAMP);
            bgShaderW = w;
            bgShaderH = h;
            bgShaderLight = th.light;
        }
        p.setShader(bgShader);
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
        float iconS = 44 * k;
        float iconY = fanY + 3 * k;
        bx -= drawIconBadge(canvas, bx, iconY, iconS, ClimatePopupStyle.KIND_REAR, acRear, k) + 8 * k;
        bx -= drawIconBadge(canvas, bx, iconY, iconS, ClimatePopupStyle.KIND_RECIRC, recirc, k) + 8 * k;
        drawIconBadge(canvas, bx, iconY, iconS, ClimatePopupStyle.KIND_AC, acOn, k);
    }

    private float drawIconBadge(Canvas c, float rightX, float y, float s, int kind, boolean on, float k) {
        int fg = ClimatePopupStyle.color(kind, theme.light, on, theme.muted);
        rect.set(rightX - s, y, rightX, y + s);
        p.setColor(ClimatePopupStyle.badgeBg(fg, on));
        c.drawRoundRect(rect, 10 * k, 10 * k, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.2f * k);
        p.setColor(ClimatePopupStyle.badgeStroke(fg, on));
        c.drawRoundRect(rect, 10 * k, 10 * k, p);
        p.setStyle(Paint.Style.FILL);

        c.save();
        c.translate(rightX - s, y);
        float u = s / 24f;
        c.scale(u, u);
        p.setColor(fg);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        if (kind == ClimatePopupStyle.KIND_AC) drawSnowflake(c);
        else if (kind == ClimatePopupStyle.KIND_RECIRC) drawRecircIcon(c);
        else drawRearDefrostIcon(c);
        c.restore();
        p.setStyle(Paint.Style.FILL);
        return s;
    }

    private void drawSnowflake(Canvas c) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.9f);
        path.reset();
        for (int i = 0; i < 6; i++) {
            double a = Math.PI / 3 * i - Math.PI / 2;
            float dx = (float) Math.cos(a), dy = (float) Math.sin(a);
            path.moveTo(12, 12);
            path.lineTo(12 + dx * 9.5f, 12 + dy * 9.5f);
            float bx = 12 + dx * 6.2f, by = 12 + dy * 6.2f;
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                double ba = a + sgn * Math.PI / 4.5;
                path.moveTo(bx, by);
                path.lineTo(bx + (float) Math.cos(ba) * 3.2f, by + (float) Math.sin(ba) * 3.2f);
            }
        }
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawRecircIcon(Canvas c) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.7f);
        path.reset();
        path.moveTo(2.6f, 16.6f);
        path.lineTo(2.6f, 12.8f);
        path.cubicTo(2.6f, 11.6f, 3.2f, 11.0f, 4.3f, 10.7f);
        path.lineTo(6.6f, 10.1f);
        path.lineTo(9.0f, 6.9f);
        path.cubicTo(9.5f, 6.2f, 10.2f, 5.9f, 11.0f, 5.9f);
        path.lineTo(13.6f, 5.9f);
        path.cubicTo(14.4f, 5.9f, 15.1f, 6.2f, 15.6f, 6.9f);
        path.lineTo(17.9f, 10.1f);
        path.lineTo(20.2f, 10.8f);
        path.cubicTo(21.2f, 11.1f, 21.7f, 11.7f, 21.7f, 12.8f);
        path.lineTo(21.7f, 16.6f);
        path.moveTo(2.6f, 16.6f);
        path.lineTo(4.6f, 16.6f);
        path.moveTo(9.4f, 16.6f);
        path.lineTo(14.6f, 16.6f);
        path.moveTo(19.4f, 16.6f);
        path.lineTo(21.7f, 16.6f);
        c.drawPath(path, p);
        path.reset();
        path.addCircle(7.0f, 16.6f, 2.2f, Path.Direction.CW);
        path.addCircle(17.0f, 16.6f, 2.2f, Path.Direction.CW);
        c.drawPath(path, p);

        p.setStrokeWidth(1.6f);
        path.reset();
        path.moveTo(15.2f, 9.6f);
        path.lineTo(11.0f, 9.6f);
        path.cubicTo(9.6f, 9.6f, 9.6f, 12.6f, 11.0f, 12.6f);
        path.lineTo(13.6f, 12.6f);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(15.9f, 12.6f);
        path.lineTo(13.3f, 11.2f);
        path.lineTo(13.3f, 14.0f);
        path.close();
        c.drawPath(path, p);
    }

    private void drawRearDefrostIcon(Canvas c) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f);
        rect.set(3.0f, 4.6f, 21.0f, 20.0f);
        c.drawRoundRect(rect, 3.2f, 3.2f, p);
        p.setStrokeWidth(1.6f);
        for (float x : new float[]{7.4f, 12.0f, 16.6f}) {
            path.reset();
            path.moveTo(x, 17.6f);
            path.cubicTo(x - 1.5f, 15.6f, x + 1.5f, 13.6f, x, 11.6f);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
            path.reset();
            path.moveTo(x, 8.4f);
            path.lineTo(x - 1.6f, 11.4f);
            path.lineTo(x + 1.6f, 11.4f);
            path.close();
            c.drawPath(path, p);
            p.setStyle(Paint.Style.STROKE);
        }
        p.setStyle(Paint.Style.FILL);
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
