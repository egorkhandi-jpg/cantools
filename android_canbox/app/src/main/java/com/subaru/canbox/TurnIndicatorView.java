package com.subaru.canbox;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

public final class TurnIndicatorView extends View {
    // Контур снят по референсному фото: левая стрелка в прямоугольнике 108x136,
    // 7 вершин по часовой стрелке от острия (0, 68). Доли x/108 и y/136.
    private static final float[] NX = {0f, 0.463f, 0.463f, 1f, 1f, 0.463f, 0.463f};
    private static final float[] NY = {0.5f, 0f, 0.228f, 0.228f, 0.772f, 0.772f, 1f};
    private static final float RATIO = 108f / 136f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private boolean pointingLeft;
    private boolean active;
    private boolean blinkOn;
    private boolean lightTheme;

    public TurnIndicatorView(Context context, boolean pointingLeft) {
        super(context);
        this.pointingLeft = pointingLeft;
        paint.setStyle(Paint.Style.FILL);
        // setShadowLayer для фигур работает только на software-слое
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void setPointingLeft(boolean pointingLeft) {
        if (this.pointingLeft == pointingLeft) return;
        this.pointingLeft = pointingLeft;
        invalidate();
    }

    public void setArrowState(boolean active, boolean blinkOn, boolean lightTheme) {
        if (this.active == active && this.blinkOn == blinkOn && this.lightTheme == lightTheme) return;
        this.active = active;
        this.blinkOn = blinkOn;
        this.lightTheme = lightTheme;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        // Отступ ~4% с каждой стороны, чтобы свечение не резалось краем view.
        float availW = w * 0.92f;
        float availH = h * 0.92f;
        float aw = Math.min(availW, availH * RATIO);
        float ah = aw / RATIO;
        float left = (w - aw) / 2f;
        float top = (h - ah) / 2f;

        path.rewind();
        for (int i = 0; i < NX.length; i++) {
            float fx = pointingLeft ? NX[i] : 1f - NX[i];
            float x = left + fx * aw;
            float y = top + NY[i] * ah;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        path.close();

        int green = lightTheme ? 0xFF1B8A4A : 0xFF69F0AE;
        if (!active) {
            paint.setShadowLayer(0f, 0f, 0f, 0);
            paint.setColor(lightTheme ? 0xFF78909C : 0xFF546E7A);
        } else if (blinkOn) {
            paint.setShadowLayer(9f, 0f, 0f, (green & 0x00FFFFFF) | 0x55000000);
            paint.setColor(green);
        } else {
            paint.setShadowLayer(0f, 0f, 0f, 0);
            paint.setColor((green & 0x00FFFFFF) | 0x55000000);
        }
        canvas.drawPath(path, paint);
    }
}
