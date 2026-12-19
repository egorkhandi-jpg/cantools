package com.subaru.canbox;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

public final class LampView extends View {
    public static final int OFF = 0;
    public static final int RED = 1;
    public static final int AMBER = 2;
    public static final int GREEN = 3;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private UiTheme theme;
    private String iconKey = "seatbelt_parts";
    private float iconRatio = 0.95f;
    private int state = OFF;
    private String caption = "";
    private String valueText = null;
    private String valueUnit = "";

    public LampView(Context ctx) {
        super(ctx);
        theme = UiTheme.get(ctx);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void setTheme(UiTheme t) {
        this.theme = t;
        invalidate();
    }

    public void setIcon(String key, float ratio) {
        this.iconKey = key;
        this.iconRatio = ratio;
        invalidate();
    }

    public void setValueText(String value, String unit) {
        this.valueText = value;
        this.valueUnit = unit == null ? "" : unit;
        invalidate();
    }

    public void setState(int state, String caption) {
        this.state = state;
        this.caption = caption;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (theme == null) theme = UiTheme.get(getContext());
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float u = Math.min(w / 110.0f, h / 90.0f);

        int red = theme.light ? 0xFFD81B3C : 0xFFFF1744;
        int fg;
        int bg;
        int stroke;
        int capCol;
        switch (state) {
            case RED:
                fg = red;
                bg = theme.light ? 0xFFFFEBEE : 0x8C2D0C14;
                stroke = red;
                capCol = red;
                break;
            case AMBER:
                fg = theme.light ? 0xFFB26A00 : 0xFFFFD740;
                bg = theme.light ? 0xFFFFF8E1 : 0x73302608;
                stroke = fg;
                capCol = fg;
                break;
            case GREEN:
                fg = theme.green;
                bg = theme.light ? 0xFFE8F5E9 : 0x730A2A1A;
                stroke = fg;
                capCol = fg;
                break;
            default:
                fg = theme.lampOffIcon;
                bg = theme.lampOffBg;
                stroke = theme.boxBorder;
                capCol = theme.lampOffTxt;
                break;
        }

        rect.set(0, 0, w - 1, h - 1);
        p.setStyle(Paint.Style.FILL);
        p.setColor(bg);
        canvas.drawRoundRect(rect, 9 * u, 9 * u, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, 1.1f * u));
        p.setColor(stroke);
        canvas.drawRoundRect(rect, 9 * u, 9 * u, p);
        p.setStyle(Paint.Style.FILL);

        float ts = Math.min(w / 104.0f, h / 68.0f);
        if (valueText != null) {
            p.setTextAlign(Paint.Align.CENTER);
            p.setFakeBoldText(true);
            p.setColor(fg);
            p.setTextSize(Math.min(w * 0.25f, h * 0.35f));
            canvas.drawText(valueText, w / 2f, h * 0.36f, p);
            p.setFakeBoldText(false);
            p.setTextSize(10.5f * ts);
            canvas.drawText(valueUnit, w / 2f, h * 0.55f, p);
        } else {
            float iconSize = Math.min(w * 0.24f, h * 0.27f);
            CarDraw.drawIcon(canvas, iconKey, w / 2f, h * 0.26f, iconSize, iconRatio, fg, state != OFF ? 3 * u : 0);
        }

        p.setColor(capCol);
        p.setFakeBoldText(state != OFF);
        p.setTextSize(10f * ts);
        p.setTextAlign(Paint.Align.CENTER);
        String[] lines = caption.split("\n");
        float startY = h * (valueText != null ? 0.78f : 0.60f);
        for (int i = 0; i < lines.length; i++) {
            canvas.drawText(lines[i], w / 2f, startY + i * 11.5f * ts, p);
        }
        p.setFakeBoldText(false);
        p.setTextAlign(Paint.Align.LEFT);
    }
}
