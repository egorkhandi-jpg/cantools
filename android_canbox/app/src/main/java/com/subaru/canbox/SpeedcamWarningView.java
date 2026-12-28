package com.subaru.canbox;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Карточка предупреждения SpeedCam на главном экране: знак 3.24 (круг с красной каймой)
 * с цифрой ограничения + пиктограмма камеры + дистанция. Рисуется вручную, стиль — UiTheme.
 */
public final class SpeedcamWarningView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private UiTheme theme;

    private boolean active;
    private int limitKmh;
    private int distM = -1;
    private int exceed;
    private boolean mobile;

    public SpeedcamWarningView(Context ctx) {
        super(ctx);
        theme = UiTheme.get(ctx);
    }

    public void setTheme(UiTheme t) {
        theme = t;
        invalidate();
    }

    public void setState(boolean active, int limitKmh, int distM, int exceed, boolean mobile) {
        this.active = active;
        this.limitKmh = limitKmh;
        this.distM = distM;
        this.exceed = exceed;
        this.mobile = mobile;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!active || theme == null) return;
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float density = getResources().getDisplayMetrics().density;

        int strokeCol = mobile ? theme.amber : theme.red;

        // Фон карточки
        p.setStyle(Paint.Style.FILL);
        p.setColor(theme.panelSolid);
        rect.set(1f * density, 1f * density, w - 1f * density, h - 1f * density);
        canvas.drawRoundRect(rect, 12f * density, 12f * density, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * density);
        p.setColor(strokeCol);
        canvas.drawRoundRect(rect, 12f * density, 12f * density, p);

        // Знак 3.24: круг с красной каймой
        float signR = h * 0.34f;
        float cx = signR + 14f * density;
        float cy = h / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(theme.light ? 0xFFFFFFFF : 0xFF10151D);
        canvas.drawCircle(cx, cy, signR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(3f, signR * 0.16f));
        p.setColor(strokeCol);
        canvas.drawCircle(cx, cy, signR - p.getStrokeWidth() / 2f, p);

        // Цифра ограничения (или «!» для мобильной без лимита)
        txt.setColor(theme.txt);
        txt.setFakeBoldText(true);
        txt.setTextAlign(Paint.Align.CENTER);
        if (limitKmh > 0) {
            txt.setTextSize(signR * 1.05f);
            canvas.drawText(String.valueOf(limitKmh), cx, cy + txt.getTextSize() * 0.36f, txt);
        } else if (mobile) {
            txt.setTextSize(signR * 1.2f);
            canvas.drawText("!", cx, cy + txt.getTextSize() * 0.36f, txt);
        } else {
            // стационарная камера без известного лимита — пиктограмма внутри знака
            float gw = signR * 1.05f;
            drawCameraGlyph(canvas, cx - gw / 2f, cy - gw * 0.31f, gw, gw * 0.62f, density, strokeCol);
        }

        // Пиктограмма камеры справа от знака
        float camW = signR * 1.15f;
        float camH = camW * 0.62f;
        float camX = cx + signR + 12f * density;
        float camY = cy - camH / 2f;
        drawCameraGlyph(canvas, camX, camY, camW, camH, density, strokeCol);

        // Дистанция
        txt.setTextAlign(Paint.Align.LEFT);
        txt.setTextSize(15f * density);
        txt.setColor(theme.txt);
        float tx = camX + camW + 12f * density;
        String dist = distM >= 1000 ? String.format(java.util.Locale.US, "%.1f км", distM / 1000.0)
                : distM + " м";
        canvas.drawText(dist, tx, cy - 2f * density, txt);
        txt.setTextSize(11.5f * density);
        txt.setColor(theme.muted);
        String cap = mobile ? "мобильная камера"
                : (limitKmh > 0 ? "камера контроля" : "камера (лимит неизвестен)");
        canvas.drawText(cap, tx, cy + 14f * density, txt);

        // Превышение — справа красным
        if (exceed > 0 && !mobile) {
            txt.setTextAlign(Paint.Align.RIGHT);
            txt.setTextSize(17f * density);
            txt.setColor(theme.red);
            canvas.drawText("+" + exceed, w - 12f * density, cy + 2f * density, txt);
            txt.setTextSize(11.5f * density);
            txt.setColor(theme.muted);
            canvas.drawText("превышение", w - 12f * density, cy + 16f * density, txt);
            txt.setTextAlign(Paint.Align.LEFT);
        }
    }

    private void drawCameraGlyph(Canvas canvas, float x, float y, float w, float h,
                                 float density, int col) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f * density);
        p.setColor(col);
        // Корпус
        rect.set(x, y, x + w * 0.78f, y + h);
        canvas.drawRoundRect(rect, 3f * density, 3f * density, p);
        // Объектив
        float lx = x + w * 0.78f + 3f * density;
        p.setStyle(Paint.Style.FILL);
        canvas.drawCircle(lx + w * 0.09f, y + h / 2f, w * 0.085f, p);
        // Ножка
        path.reset();
        path.moveTo(x + w * 0.3f, y + h);
        path.lineTo(x + w * 0.25f, y + h + 5f * density);
        path.lineTo(x + w * 0.55f, y + h + 5f * density);
        path.lineTo(x + w * 0.5f, y + h);
        path.close();
        canvas.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }
}
