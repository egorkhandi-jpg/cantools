package com.subaru.canbox;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class NoticePopupView extends LinearLayout {
    private final GradientDrawable bg;
    private final TextView titleTv;
    private final TextView msgTv;

    public NoticePopupView(Context ctx) {
        super(ctx);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        int p = dp(20);
        setPadding(p + dp(10), p, p + dp(10), p);
        bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        setBackground(bg);

        titleTv = new TextView(ctx);
        titleTv.setTextSize(17);
        titleTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleTv.setGravity(Gravity.CENTER);
        addView(titleTv);

        msgTv = new TextView(ctx);
        msgTv.setTextSize(16);
        msgTv.setGravity(Gravity.CENTER);
        msgTv.setLineSpacing(dp(4), 1.0f);
        addView(msgTv, marginTop(dp(8)));
    }

    public void show(String title, String msg, boolean overdue) {
        UiTheme t = UiTheme.get(getContext());
        bg.setColor(t.panelSolid);
        msgTv.setTextColor(t.txt);
        int col = overdue ? t.red : t.amber;
        bg.setStroke(dp(2), col);
        titleTv.setTextColor(col);
        titleTv.setText(title);
        msgTv.setText(msg);
    }

    private LinearLayout.LayoutParams marginTop(int m) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = m;
        return lp;
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
