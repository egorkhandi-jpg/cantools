package com.subaru.canbox;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

public final class TpmsPopupView extends LinearLayout {
    private final CarStageView carStage;
    private final TextView titleTv;
    private final TextView normTv;
    private final TextView alarmTv;
    private final TextView spareTv;
    private final GradientDrawable bg;

    public TpmsPopupView(Context ctx) {
        super(ctx);
        setOrientation(VERTICAL);
        int pad = dp(16);
        setPadding(pad + dp(6), pad, pad + dp(6), pad + dp(4));
        bg = new GradientDrawable();
        bg.setCornerRadius(dp(22));
        setBackground(bg);

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        titleTv = new TextView(ctx);
        titleTv.setText("ДАВЛЕНИЕ В ШИНАХ");
        titleTv.setTextSize(15);
        titleTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleTv.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        header.addView(titleTv, tlp);

        alarmTv = new TextView(ctx);
        alarmTv.setTextSize(13);
        alarmTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        alarmTv.setPadding(dp(10), dp(4), dp(10), dp(4));
        header.addView(alarmTv);
        addView(header);

        carStage = new CarStageView(ctx);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
        addView(carStage, clp);

        LinearLayout footer = new LinearLayout(ctx);
        footer.setOrientation(HORIZONTAL);
        footer.setPadding(dp(8), 0, dp(8), 0);

        normTv = new TextView(ctx);
        normTv.setText("Норма: 1.8 – 3.2 бар");
        normTv.setTextSize(12.5f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        footer.addView(normTv, nlp);

        spareTv = new TextView(ctx);
        spareTv.setTextSize(12.5f);
        footer.addView(spareTv);
        addView(footer);
        setTheme(UiTheme.get(ctx));
    }

    public void setTheme(UiTheme t) {
        bg.setColor(t.panelSolid);
        titleTv.setTextColor(t.txt);
        normTv.setTextColor(t.muted);
        carStage.setTheme(t);
        invalidate();
    }

    public void setCarLights(boolean near, boolean park, int doors) {
        carStage.setCarData(near, park, doors);
    }

    public void updateState(TpmsProtocol.State s, boolean demo) {
        UiTheme t = UiTheme.get(getContext());
        setTheme(t);
        carStage.setTpms(s);
        long now = System.currentTimeMillis();
        StringBuilder alarms = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            TpmsProtocol.Wheel w = s.wheels[i];
            if (w.isAlarm(now)) {
                if (alarms.length() > 0) alarms.append(", ");
                alarms.append(w.label).append(' ').append(w.alarmText(now));
            }
        }
        boolean anyAlarm = alarms.length() > 0;
        bg.setStroke(dp(1.5f), anyAlarm ? t.red : t.border);
        if (demo) {
            alarmTv.setText("ДЕМО-РЕЖИМ");
            alarmTv.setTextColor(t.amber);
            alarmTv.setBackgroundColor(0x1AFFD740);
        } else if (anyAlarm) {
            alarmTv.setText("⚠ " + alarms);
            alarmTv.setTextColor(t.red);
            alarmTv.setBackgroundColor(0x1FFF5252);
        } else if (s.seenCount() == 4) {
            alarmTv.setText("✓ ВСЕ 4 КОЛЕСА В НОРМЕ");
            alarmTv.setTextColor(t.green);
            alarmTv.setBackgroundColor(0x1A69F0AE);
        } else {
            alarmTv.setText("ПОЛУЧЕНО " + s.seenCount() + " / 4");
            alarmTv.setTextColor(t.muted);
            alarmTv.setBackgroundColor(t.chipBg);
        }

        TpmsProtocol.Wheel sp = s.wheels[4];
        if (sp.seen) {
            spareTv.setText(String.format(Locale.US, "Запаска: %.1f бар / %d°C", sp.bar(), sp.tempC));
            spareTv.setTextColor(sp.isAlarm(now) ? t.red : t.muted);
        } else {
            spareTv.setText("Запаска: нет датчика");
            spareTv.setTextColor(t.muted);
        }
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
