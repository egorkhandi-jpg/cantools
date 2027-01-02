package com.subaru.canbox;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Вкладка TPMS: фото шасси (вид сверху, двигатель вверх = перед) с метками давления/температуры
 * на колёсах. Позиции колёс — доли от картинки (chassis.png 528x960).
 */
public final class TpmsChassisView extends View {
    // позиции: y — по центру колёс, x — сбоку от колёс (доли от картинки; <0 и >1 — боковые поля)
    private static final float[] POS_X = {-0.28f, 1.28f, -0.28f, 1.28f};
    private static final float[] POS_Y = {0.155f, 0.155f, 0.885f, 0.885f};
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private Bitmap chassis;
    private TpmsProtocol.State tpms;
    private final float[] wheelSpeed = new float[4];
    private boolean wheelSpeedValid;
    private UiTheme theme;

    public TpmsChassisView(Context ctx) {
        super(ctx);
        theme = UiTheme.get(ctx);
    }

    public void setChassis(Bitmap bmp) {
        chassis = bmp;
        invalidate();
    }

    public void setTheme(UiTheme t) {
        theme = t;
        invalidate();
    }

    public void setTpms(TpmsProtocol.State s) {
        tpms = s;
        invalidate();
    }

    /** Скорости колёс (CAN 0x0D4) — рисуем карточки под карточками давления. */
    public void setWheelSpeeds(float[] v, boolean valid) {
        System.arraycopy(v, 0, wheelSpeed, 0, 4);
        wheelSpeedValid = valid;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (theme == null) theme = UiTheme.get(getContext());
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float iw = 528f, ih = 960f;
        float scale = Math.min(w / iw, h / ih);
        float dw = iw * scale, dh = ih * scale;
        float left = (w - dw) / 2f, top = (h - dh) / 2f;
        if (chassis != null) {
            rect.set(left, top, left + dw, top + dh);
            canvas.drawBitmap(chassis, null, rect, null);
        } else {
            p.setColor(theme.light ? 0xFFF4F7FB : 0xFF141B26);
            rect.set(left, top, left + dw, top + dh);
            canvas.drawRoundRect(rect, 12f, 12f, p);
        }
        long now = System.currentTimeMillis();
        float density = Math.min(w / 380.0f, h / 660.0f);
        float tagW = Math.min(w * 0.26f, 96f * density) * 1.95f;
        float tagH = tagW * 0.62f;
        if (tpms != null) for (int i = 0; i < 4; i++) {
            TpmsProtocol.Wheel wh = tpms.wheels[i];
            boolean seen = wh.seen;
            boolean stale = seen && wh.isStale(now);
            boolean alarm = seen && wh.isAlarm(now);
            float cx = left + POS_X[i] * dw;
            float cy = top + POS_Y[i] * dh;
            // карточки сбоку от колёс — не даём уйти за края экрана
            cx = Math.max(tagW / 2f + 6f, Math.min(w - tagW / 2f - 6f, cx));
            cy = Math.max(tagH / 2f + 6f, Math.min(h - tagH / 2f - 6f, cy));
            rect.set(cx - tagW / 2f, cy - tagH / 2f, cx + tagW / 2f, cy + tagH / 2f);

            int bgCol = theme.light ? (alarm ? 0xFAFFEBEE : 0xFAFFFFFF) : (alarm ? 0xF5301216 : 0xF2141B26);
            int strokeCol = (!seen || stale)
                    ? (theme.light ? 0xFFB0BEC5 : 0xFF37474F)
                    : (alarm ? (theme.light ? 0xFFD81B3C : 0xFFFF5252)
                    : (theme.light ? 0xFF2E9E5B : 0xFF2E7D32));
            int pCol = !seen ? (theme.light ? 0xFF90A4AE : 0xFF7F8C9D)
                    : (stale ? (theme.light ? 0xFF78909C : 0xFF90A4AE)
                    : (alarm ? (theme.light ? 0xFFD81B3C : 0xFFFF8A80) : theme.green));

            p.setStyle(Paint.Style.FILL);
            p.setColor(bgCol);
            canvas.drawRoundRect(rect, 10f * density, 10f * density, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.6f * density);
            p.setColor(strokeCol);
            canvas.drawRoundRect(rect, 10f * density, 10f * density, p);
            p.setStyle(Paint.Style.FILL);

            txt.setTextAlign(Paint.Align.CENTER);
            txt.setFakeBoldText(true);
            txt.setTextSize(36f * density);
            txt.setColor(pCol);
            String v = seen ? String.format(java.util.Locale.US, "%.1f", wh.bar()) : "—";
            canvas.drawText(v + " бар", cx, cy - 2f * density, txt);
            txt.setFakeBoldText(false);
            txt.setTextSize(27f * density);
            txt.setColor(theme.light ? 0xFF455A64 : 0xFFD8E2EE);
            String t = !seen ? "—°C" : (stale ? "нет связи" : (wh.tempC + "°C"));
            canvas.drawText(t, cx, cy + 32f * density, txt);
        }
        // карточки скорости колёс — у передних под карточками давления,
        // у задних — над (впереди давления, места снизу нет)
        float spW = tagW * 0.72f;
        float spH = tagH * 0.5f;
        for (int i = 0; i < 4; i++) {
            boolean rear = i >= 2;
            float cx = left + POS_X[i] * dw;
            float cy = top + POS_Y[i] * dh;
            cx = Math.max(spW / 2f + 6f, Math.min(w - spW / 2f - 6f, cx));
            cy = Math.max(spH / 2f + 6f, Math.min(h - spH / 2f - 6f, cy));
            float off = tagH * 0.5f + spH * 0.5f + 8f * density;
            cy += rear ? -off : off;
            cy = Math.max(spH / 2f + 6f, Math.min(h - spH / 2f - 6f, cy));
            rect.set(cx - spW / 2f, cy - spH / 2f, cx + spW / 2f, cy + spH / 2f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(theme.light ? 0xFAFFFFFF : 0xF2141B26);
            canvas.drawRoundRect(rect, 10f * density, 10f * density, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.6f * density);
            p.setColor(theme.light ? 0xFF90A4AE : 0xFF54627A);
            canvas.drawRoundRect(rect, 10f * density, 10f * density, p);
            p.setStyle(Paint.Style.FILL);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setFakeBoldText(true);
            txt.setTextSize(30f * density);
            txt.setColor(wheelSpeedValid ? (theme.light ? 0xFF37474F : 0xFFD8E2EE)
                    : (theme.light ? 0xFF90A4AE : 0xFF7F8C9D));
            canvas.drawText(wheelSpeedValid
                    ? String.format(java.util.Locale.US, "%.0f", wheelSpeed[i]) : "—", cx, cy + 10f * density, txt);
            txt.setFakeBoldText(false);
            txt.setTextSize(22f * density);
            txt.setColor(theme.light ? 0xFF78909C : 0xFF90A4AE);
            canvas.drawText("км/ч", cx, cy + 34f * density, txt);
        }
        txt.setTextAlign(Paint.Align.LEFT);
    }
}
