package com.subaru.canbox;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

public final class ReverseCalibPanel extends ScrollView {
    public interface Listener {
        void onPreview(ReverseGeometry g, float testWheelDeg);
        void onSave(ReverseGeometry g);
        void onCancel();
    }

    private final ReverseGeometry work = new ReverseGeometry();
    private final Listener listener;
    private float testWheelDeg = 0f;
    private TextView wheelLbl;
    private SeekBar wheelBar;

    public ReverseCalibPanel(Context ctx, ReverseGeometry current, Listener l) {
        super(ctx);
        this.listener = l;
        work.copyFrom(current);

        int pad = dp(12);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2141B26);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), 0xFF37474F);
        col.setBackground(bg);
        addView(col);

        TextView title = txt("КАЛИБРОВКА ЛИНИЙ ЗХ", 14, 0xFF90CAF9, true);
        col.addView(title);
        TextView hint = txt("Совместите края и риски (0.5 / 1 / 2 м) с метками на ровной дороге", 11.5f, 0xFFB0BEC5, false);
        hint.setPadding(0, dp(2), 0, dp(6));
        col.addView(hint);

        addSlider(col, "Точка схода (выше/ниже)", 0.05, 0.55, work.horizonV, 0.001, v -> work.horizonV = v);
        addSlider(col, "Перспектива по вертикали", 0.60, 3.00, work.depthK, 0.01, v -> work.depthK = v);
        addSlider(col, "Ширина разметки", 0.70, 2.20, work.lateralScale, 0.005, v -> work.lateralScale = v);
        addSlider(col, "Центр камеры (влево/вправо)", 0.40, 0.60, work.centerU, 0.001, v -> work.centerU = v);
        addSlider(col, "Дальность линий", 1.5, 6.0, work.maxDistM, 0.1, v -> work.maxDistM = v);

        wheelLbl = txt("", 12.5f, Color.WHITE, true);
        col.addView(wheelLbl, topMargin(dp(6)));
        wheelBar = new SeekBar(ctx);
        wheelBar.setMax(900);
        wheelBar.setProgress(450);
        wheelBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                testWheelDeg = p - 450;
                wheelLbl.setText(String.format(Locale.US, "Тест угла руля: %+.0f°", testWheelDeg));
                firePreview();
            }
        });
        col.addView(wheelBar);
        wheelLbl.setText("Тест угла руля: +0°");

        LinearLayout quick = new LinearLayout(ctx);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        addQuickBtn(quick, "−90°", -90);
        addQuickBtn(quick, "−45°", -45);
        addQuickBtn(quick, "0°", 0);
        addQuickBtn(quick, "+45°", 45);
        addQuickBtn(quick, "+90°", 90);
        col.addView(quick, topMargin(dp(4)));

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button save = btn("Сохранить", 0xFF2E7D32);
        save.setOnClickListener(v -> listener.onSave(work));
        actions.addView(save, new LinearLayout.LayoutParams(0, dp(38), 1.3f));

        Button reset = btn("Сброс", 0xFF37474F);
        reset.setOnClickListener(v -> {
            ReverseGeometry def = new ReverseGeometry();
            work.copyFrom(def);
            recreateSliders(col);
            setTestWheel(0);
        });
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        rLp.setMargins(dp(6), 0, dp(6), 0);
        actions.addView(reset, rLp);

        Button exit = btn("Выход", 0xFF37474F);
        exit.setOnClickListener(v -> listener.onCancel());
        actions.addView(exit, new LinearLayout.LayoutParams(0, dp(38), 1f));
        col.addView(actions, topMargin(dp(10)));
    }

    private void recreateSliders(LinearLayout col) {
        int idx = 2;
        col.removeViews(idx, 5);
        addSliderAt(col, idx++, "Точка схода (выше/ниже)", 0.05, 0.55, work.horizonV, 0.001, v -> work.horizonV = v);
        addSliderAt(col, idx++, "Перспектива по вертикали", 0.60, 3.00, work.depthK, 0.01, v -> work.depthK = v);
        addSliderAt(col, idx++, "Ширина разметки", 0.70, 2.20, work.lateralScale, 0.005, v -> work.lateralScale = v);
        addSliderAt(col, idx++, "Центр камеры (влево/вправо)", 0.40, 0.60, work.centerU, 0.001, v -> work.centerU = v);
        addSliderAt(col, idx, "Дальность линий", 1.5, 6.0, work.maxDistM, 0.1, v -> work.maxDistM = v);
    }

    private void setTestWheel(int deg) {
        testWheelDeg = deg;
        if (wheelBar != null) wheelBar.setProgress(deg + 450);
        if (wheelLbl != null) wheelLbl.setText(String.format(Locale.US, "Тест угла руля: %+.0f°", testWheelDeg));
        firePreview();
    }

    private interface ValSetter { void set(double v); }

    private void addSlider(LinearLayout col, String name, double min, double max, double val, double step, ValSetter setter) {
        addSliderAt(col, col.getChildCount(), name, min, max, val, step, setter);
    }

    private void addSliderAt(LinearLayout col, int index, String name, double min, double max, double val, double step, ValSetter setter) {
        LinearLayout wrap = new LinearLayout(getContext());
        wrap.setOrientation(LinearLayout.VERTICAL);
        TextView lbl = txt("", 12, 0xFFECEFF1, false);
        wrap.addView(lbl);
        SeekBar sb = new SeekBar(getContext());
        int steps = (int) Math.round((max - min) / step);
        sb.setMax(steps);
        int prog = (int) Math.round((val - min) / step);
        sb.setProgress(Math.max(0, Math.min(steps, prog)));
        lbl.setText(String.format(Locale.US, "%s: %.3f", name, min + sb.getProgress() * step));
        sb.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar bar, int p, boolean fromUser) {
                double v = min + p * step;
                lbl.setText(String.format(Locale.US, "%s: %.3f", name, v));
                setter.set(v);
                firePreview();
            }
        });
        wrap.addView(sb);
        col.addView(wrap, index, topMargin(dp(2)));
    }

    private void addQuickBtn(LinearLayout row, String label, int deg) {
        Button b = btn(label, 0xFF263244);
        b.setTextSize(11.5f);
        b.setOnClickListener(v -> setTestWheel(deg));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1f);
        lp.setMargins(dp(2), 0, dp(2), 0);
        row.addView(b, lp);
    }

    private void firePreview() {
        listener.onPreview(work, testWheelDeg);
    }

    private TextView txt(String s, float sp, int col, boolean bold) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(col);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button btn(String s, int color) {
        Button b = new Button(getContext());
        b.setText(s);
        b.setTextSize(12);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setBackground(VolumetricButton.create(color, 0, dp(8), dp(3)));
        b.setPadding(b.getPaddingLeft(), b.getPaddingTop(), b.getPaddingRight(),
                b.getPaddingBottom() + dp(3));
        return b;
    }

    private LinearLayout.LayoutParams topMargin(int m) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = m;
        return lp;
    }

    private static abstract class SimpleSeek implements SeekBar.OnSeekBarChangeListener {
        @Override public void onStartTrackingTouch(SeekBar seekBar) {}
        @Override public void onStopTrackingTouch(SeekBar seekBar) {}
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
