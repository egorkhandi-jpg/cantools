package com.subaru.canbox;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class DoorPopupView extends LinearLayout {
    private final CarStageView carStage;
    private final TextView titleTv;
    private final TextView countTv;
    private final TextView listTv;
    private final View divider;
    private final GradientDrawable bg = new GradientDrawable();

    public DoorPopupView(Context ctx) {
        super(ctx);
        setOrientation(HORIZONTAL);
        int pad = dp(16);
        setPadding(pad + dp(4), pad, pad + dp(8), pad);
        bg.setCornerRadius(dp(22));
        setBackground(bg);

        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(VERTICAL);
        titleTv = new TextView(ctx);
        titleTv.setTextSize(14);
        titleTv.setTextColor(0xFFFFAB91);
        titleTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleTv.setLetterSpacing(0.08f);
        titleTv.setText("ОТКРЫТЫЕ ДВЕРИ");
        left.addView(titleTv);

        carStage = new CarStageView(ctx);
        carStage.setShowTpms(false);
        left.addView(carStage, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        addView(left, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.35f));

        divider = new View(ctx);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(dp(1), LayoutParams.MATCH_PARENT);
        divLp.setMargins(dp(10), dp(8), dp(18), dp(8));
        addView(divider, divLp);

        LinearLayout right = new LinearLayout(ctx);
        right.setOrientation(VERTICAL);
        right.setGravity(Gravity.CENTER_VERTICAL);
        countTv = new TextView(ctx);
        countTv.setTextSize(20);
        countTv.setTextColor(0xFFFFAB91);
        countTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        countTv.setPadding(0, 0, 0, dp(10));
        right.addView(countTv);

        listTv = new TextView(ctx);
        listTv.setTextSize(17);
        listTv.setLineSpacing(dp(4), 1.0f);
        right.addView(listTv);

        TextView hint = new TextView(ctx);
        hint.setText("Остальные двери закрыты\nОкно скроется автоматически");
        hint.setTextSize(13);
        hint.setTextColor(0xFF8FA3BF);
        hint.setLineSpacing(dp(3), 1.0f);
        hint.setPadding(0, dp(14), 0, 0);
        right.addView(hint);

        addView(right, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        setTheme(UiTheme.get(ctx));
    }

    private UiTheme curTheme;

    public void setTheme(UiTheme t) {
        curTheme = t;
        bg.setColor(t.panelSolid);
        bg.setStroke(dp(1.5f), t.orange);
        divider.setBackgroundColor(t.divider);
        listTv.setTextColor(t.txt);
        carStage.setTheme(t);
        invalidate();
    }

    public void updateDoors(int mask, CarState s) {
        if (curTheme == null) setTheme(UiTheme.get(getContext()));
        carStage.setCarData(s.nearLights == 1, s.parkLights == 1, mask);
        int n = Integer.bitCount(mask & 0x1F);
        countTv.setText("Открыто " + n + " " + plural(n));
        StringBuilder sb = new StringBuilder();
        if ((mask & 0x01) != 0) sb.append("• Передняя левая дверь\n");
        if ((mask & 0x02) != 0) sb.append("• Передняя правая дверь\n");
        if ((mask & 0x04) != 0) sb.append("• Задняя левая дверь\n");
        if ((mask & 0x08) != 0) sb.append("• Задняя правая дверь\n");
        if ((mask & 0x10) != 0) sb.append("• Багажник\n");
        if (sb.length() > 0) sb.setLength(sb.length() - 1);
        listTv.setText(sb.toString());
        titleTv.setText(mask == 0x10 ? "ОТКРЫТ БАГАЖНИК" : "ОТКРЫТЫЕ ДВЕРИ");
    }

    private static String plural(int n) {
        if (n == 1) return "элемент";
        if (n >= 2 && n <= 4) return "элемента";
        return "элементов";
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
