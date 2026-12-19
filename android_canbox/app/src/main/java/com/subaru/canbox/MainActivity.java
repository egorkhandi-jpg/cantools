package com.subaru.canbox;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.BroadcastReceiver;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int TAB_HOME = 0;
    private static final int TAB_TRIPS = 1;
    private static final int TAB_TO = 2;
    private static final int TAB_LOG = 3;
    private static final int TAB_SET = 4;
    private static final int TAB_DIAG = 5;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private float sf = 1.0f;
    private int tab = TAB_HOME;
    private UiTheme th;
    private boolean toFormVisible = false;
    private String lastMaintSig = "";
    private String lastTripsSig = "";
    private String lastLogText = "";
    private int refreshTick = 0;
    private int logTick = 0;

    private LinearLayout headerLeft;
    private LinearLayout headerRight;
    private FrameLayout contentFrame;
    private LinearLayout bottomNav;
    private TextView logBtn;
    private TextView gearBtn;

    private TextView canPill, tpmsPill, ambPill;
    private TextView fuelPct, fuelLiters, fuelRange, fuelSmooth, fuelNow, fuelAvg;
    private TextView totalOdoTv, totalMhTv, driveTimeTv;
    private TextView tripKpi, tripAvg, tripNow, mainLogBtn, tripsHistoryBox;
    private View fuelFill;
    private TextView speedTv, gearTv, rpmTv, tempCool, tempOil, tempCvt, turnLeftTv, turnRightTv, ambHomeVal;
    private TextView stVolt, stIllum, stWheel, stPark, stGas, stBrake;
    private View gasFill, brakeFill;

    private TextView[] wheelTvs = new TextView[4];
    private TextView wheelSpreadTv, wheelStatusTv;
    private TextView diagPollBtn, diagPollStatus;
    private LinearLayout diagParamBox;
    private TextView diagDtcStatus, diagClearStatus, diagFreezeTv, diagReadBtn, diagClearBtn;
    private LinearLayout diagDtcList;
    private String lastDtcSig = "";
    private int diagTick = 0;
    private LampView lampBelt, lampBrake, lampCruise;
    private CarStageView carStage;
    private TextView doorBadge;
    private FrameLayout carCard;

    private LinearLayout maintList;
    private EditText toTitleIn, toIntervalIn;
    private TextView toAddBtn;

    private TextView logConsole;
    private ScrollView logScroll;
    private TextView autoScrollBtn;
    private boolean autoScroll = true;

    private TextView setOverlayDiag, setPermStatus, setUsbStatus, setLogStatus, setLogBtn;
    private TextView overlayOffSeg, overlayOnSeg, cruiseIconSeg, cruiseSpeedSeg;
    private final TextView[] themeSegs = new TextView[3];
    private final TextView[] toggleBtns = new TextView[4];

    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            try {
                refreshUi();
            } catch (Throwable t) {
                CanboxService.STATE.logEvent("Ошибка обновления UI: " + t);
            }
            ui.postDelayed(this, 250);
        }
    };

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            if (CanboxService.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                String mode = UiTheme.getMode(ctx);
                if (!mode.equals(thModeAtBuild)) {
                    recreate();
                    return;
                }
            }
            refreshUi();
        }
    };
    private String thModeAtBuild = UiTheme.MODE_DARK;

    private int u(float v) {
        return Math.max(1, Math.round(v * sf));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        th = UiTheme.get(this);
        thModeAtBuild = UiTheme.getMode(this);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        sf = Math.min(dm.widthPixels / 900.0f, dm.heightPixels / 660.0f);
        if (sf <= 0) sf = 1.0f;

        GradientDrawable rootBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{th.rootTop, th.rootBottom});
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(u(14), u(10), u(14), u(8));
        root.setBackground(rootBg);

        headerLeft = new LinearLayout(this);
        headerLeft.setOrientation(LinearLayout.HORIZONTAL);
        headerLeft.setGravity(Gravity.CENTER_VERTICAL);
        headerRight = new LinearLayout(this);
        headerRight.setOrientation(LinearLayout.HORIZONTAL);
        headerRight.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(headerLeft, new LinearLayout.LayoutParams(0, u(42), 1f));
        header.addView(headerRight, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, u(42)));
        root.addView(header);

        contentFrame = new FrameLayout(this);
        LinearLayout.LayoutParams cfLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        cfLp.topMargin = u(8);
        root.addView(contentFrame, cfLp);

        bottomNav = new LinearLayout(this);
        bottomNav.setOrientation(LinearLayout.HORIZONTAL);
        bottomNav.setGravity(Gravity.CENTER_VERTICAL);
        bottomNav.setPadding(0, u(8), 0, 0);
        bottomNav.setBackground(topBorderDrawable());
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, u(54));
        navLp.topMargin = u(8);
        root.addView(bottomNav, navLp);

        setContentView(root);
        selectTab(TAB_HOME);

        if (!CanboxService.running) {
            startCanbox();
        }
    }

    private void selectTab(int t) {
        if (tab == TAB_DIAG && t != TAB_DIAG) setDiagPolling(false);
        tab = t;
        lastMaintSig = "";
        lastTripsSig = "";
        lastDtcSig = "";
        buildHeader();
        buildBottomNav();
        contentFrame.removeAllViews();
        if (t == TAB_HOME) contentFrame.addView(buildHomeTab());
        else if (t == TAB_TRIPS) contentFrame.addView(buildTripsTab());
        else if (t == TAB_TO) contentFrame.addView(buildToTab());
        else if (t == TAB_DIAG) contentFrame.addView(buildDiagTab());
        else if (t == TAB_LOG) contentFrame.addView(buildLogTab());
        else contentFrame.addView(buildSettingsTab());
        if (t == TAB_DIAG) setDiagPolling(true);
        sendLightsState(t == TAB_HOME);
        refreshUi();
    }

    private void buildHeader() {
        headerLeft.removeAllViews();
        headerRight.removeAllViews();
        logBtn = null;
        gearBtn = null;
        ambPill = null;
        ambHomeVal = null;

        if (tab == TAB_LOG || tab == TAB_SET) {
            TextView back = btn("←", 1);
            back.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(20));
            back.setGravity(Gravity.CENTER);
            back.setOnClickListener(v -> selectTab(TAB_HOME));
            headerLeft.addView(back, marginEnd(u(12)));

            LinearLayout titles = new LinearLayout(this);
            titles.setOrientation(LinearLayout.VERTICAL);
            titles.addView(txt(tab == TAB_LOG ? "Журнал событий" : "Настройки", 20, th.txt, true));
            titles.addView(txt(tab == TAB_LOG ? "CAN, TPMS и системные события" : "Тема, оверлеи, автомобиль и разрешения", 12, th.muted, false));
            headerLeft.addView(titles);
        } else {
            TextView title = txt("SUBARU CANTOOL", 18, th.txt, true);
            title.setSingleLine(true);
            title.setLetterSpacing(0.04f);
            headerLeft.addView(title);

            if (tab != TAB_HOME) {
                ambPill = txt("", 13, th.light ? 0xFF0277BD : 0xFF81D4FA, true);
                ambPill.setSingleLine(true);
                ambPill.setBackground(round(th.light ? 0xFFE3F0FF : 0x1481D4FA, 9, th.light ? 0x661565C0 : 0x4D81D4FA, 1));
                ambPill.setPadding(u(10), u(5), u(10), u(5));
                headerLeft.addView(ambPill, marginStart(u(12)));
            }
        }

        canPill = pill("");
        tpmsPill = pill("");
        headerRight.addView(canPill, marginEnd(u(6)));
        headerRight.addView(tpmsPill, marginEnd(u(6)));

        logBtn = iconBtn("LOG", tab == TAB_LOG);
        logBtn.setOnClickListener(v -> selectTab(TAB_LOG));
        headerRight.addView(logBtn, marginEnd(u(6)));

        gearBtn = iconBtn("⚙", tab == TAB_SET);
        gearBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(20));
        gearBtn.setOnClickListener(v -> selectTab(TAB_SET));
        headerRight.addView(gearBtn);
    }

    private void buildBottomNav() {
        bottomNav.removeAllViews();
        boolean mainSection = tab == TAB_HOME || tab == TAB_TRIPS || tab == TAB_TO || tab == TAB_DIAG;
        bottomNav.setVisibility(mainSection ? View.VISIBLE : View.GONE);
        if (!mainSection) return;

        addNavBtn("⌂  Главная", tab == TAB_HOME, 0, 0, v -> selectTab(TAB_HOME));
        addNavBtn("▤  Поездки", tab == TAB_TRIPS, 0, u(8), v -> selectTab(TAB_TRIPS));
        addNavBtn("▦  Диагностика", tab == TAB_DIAG, 0, u(8), v -> selectTab(TAB_DIAG));
        addNavBtn("🔧  ТО", tab == TAB_TO, CanboxService.maintenanceDueCount, u(8), v -> selectTab(TAB_TO));
    }

    private void addNavBtn(String label, boolean on, int badge, int marginStart, View.OnClickListener l) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setGravity(Gravity.CENTER);
        wrap.setBackground(round(on ? th.navActiveBg : th.navBg, 11, on ? th.accentBorder : th.navBorder, 1));

        TextView t = txt(label, 14, on ? th.accent : th.muted, true);
        t.setSingleLine(true);
        wrap.addView(t);
        if (badge > 0) {
            TextView b = txt(String.valueOf(badge), 11, Color.WHITE, true);
            b.setGravity(Gravity.CENTER);
            b.setMinWidth(u(20));
            b.setPadding(u(6), u(1), u(6), u(1));
            b.setBackground(round(0xFFFF3D00, 8, 0, 0));
            wrap.addView(b, marginStart(u(6)));
        }
        wrap.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        lp.setMargins(marginStart, 0, 0, 0);
        bottomNav.addView(wrap, lp);
    }

    private View buildHomeTab() {
        carCard = new FrameLayout(this);
        carCard.setBackground(round(th.panel, 14, th.border, 1));

        LinearLayout carInner = new LinearLayout(this);
        carInner.setOrientation(LinearLayout.HORIZONTAL);
        carInner.setPadding(u(14), u(12), u(12), u(12));
        carCard.addView(carInner, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(0, 0, u(14), 0);
        info.setBackground(dividerRight());
        carInner.addView(info, new LinearLayout.LayoutParams(u(325), LinearLayout.LayoutParams.MATCH_PARENT));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout spLine = new LinearLayout(this);
        spLine.setOrientation(LinearLayout.HORIZONTAL);
        spLine.setGravity(Gravity.BOTTOM);
        speedTv = txt("0", 44, th.txt, true);
        spLine.addView(speedTv);
        spLine.addView(txt("км/ч", 14, th.muted, false), marginStart(u(3)));
        gearTv = txt("?", 30, th.accent, true);
        gearTv.setGravity(Gravity.CENTER);
        gearTv.setBackground(round(th.gearBg, 10, th.accentBorder, 1));
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(u(64), u(46));
        gLp.setMargins(u(10), 0, 0, u(2));
        spLine.addView(gearTv, gLp);
        topRow.addView(spLine, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        rpmTv = txt("0 rpm", 25, th.txt, true);
        topRow.addView(rpmTv);
        info.addView(topRow);

        info.addView(vSpacer());

        LinearLayout ambBox = new LinearLayout(this);
        ambBox.setOrientation(LinearLayout.HORIZONTAL);
        ambBox.setGravity(Gravity.CENTER_VERTICAL);
        ambBox.setPadding(u(14), u(3), u(14), u(3));
        ambBox.setBackground(round(th.light ? 0xFFE3F0FF : 0x1A1E88E5, 10, th.light ? 0x661565C0 : 0x4D81D4FA, 1));
        ambBox.addView(txt("СНАРУЖИ", 14, th.light ? 0xFF0277BD : 0xFF81D4FA, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        ambHomeVal = txt("—", 42, th.light ? 0xFF0277BD : 0xFF81D4FA, true);
        ambBox.addView(ambHomeVal);
        info.addView(ambBox, marginBottom(u(8)));

        tempCool = txt("—", 31, th.txt, true);
        tempOil = txt("—", 31, th.txt, true);
        tempCvt = txt("—", 31, th.txt, true);
        info.addView(tempRow("ОЖ", tempCool), marginBottom(u(8)));
        info.addView(tempRow("МАСЛО ДВС", tempOil), marginBottom(u(8)));
        info.addView(tempRow("CVT", tempCvt));

        info.addView(vSpacer());

        LinearLayout sGrid = new LinearLayout(this);
        sGrid.setOrientation(LinearLayout.VERTICAL);
        stVolt = txt("—", 16.5f, th.txt, true);
        stIllum = txt("—", 16.5f, th.txt, true);
        stWheel = txt("—", 16.5f, th.txt, true);
        stPark = txt("—", 16.5f, th.muted, true);
        addGridRow(sGrid, statChip("Бортсеть", stVolt), statChip("Подсветка", stIllum));
        addGridRow(sGrid, statChip("Угол руля", stWheel), statChip("Габариты", stPark));
        stGas = txt("—", 16.5f, th.green, true);
        stBrake = txt("—", 16.5f, th.txt, true);
        View gasChip = pedalChip("Газ", stGas, false);
        View brakeChip = pedalChip("Тормоз", stBrake, true);
        addGridRow(sGrid, gasChip, brakeChip);
        info.addView(sGrid);

        info.addView(vSpacer());

        LinearLayout lamps = new LinearLayout(this);
        lamps.setOrientation(LinearLayout.HORIZONTAL);
        lampBelt = new LampView(this);
        lampBelt.setIcon("seatbelt_parts", 0.95f);
        lampBrake = new LampView(this);
        lampBrake.setIcon("parking_brake_parts", 0.755f);
        lampCruise = new LampView(this);
        lampCruise.setIcon("cruise_parts", 0.964f);
        LinearLayout.LayoutParams lampLp = new LinearLayout.LayoutParams(0, u(60), 1f);
        lampLp.setMargins(0, 0, u(6), 0);
        lamps.addView(lampBelt, lampLp);
        LinearLayout.LayoutParams lampLp2 = new LinearLayout.LayoutParams(0, u(60), 1f);
        lampLp2.setMargins(0, 0, u(6), 0);
        lamps.addView(lampBrake, lampLp2);
        lamps.addView(lampCruise, new LinearLayout.LayoutParams(0, u(60), 1f));
        info.addView(lamps);

        FrameLayout stageWrap = new FrameLayout(this);
        carInner.addView(stageWrap, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        carStage = new CarStageView(this);
        stageWrap.addView(carStage, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        turnLeftTv = txt("◀", 40, th.lampOffTxt, true);
        turnLeftTv.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams tlLp = new FrameLayout.LayoutParams(u(58), u(80), Gravity.START | Gravity.CENTER_VERTICAL);
        tlLp.leftMargin = u(4);
        stageWrap.addView(turnLeftTv, tlLp);

        turnRightTv = txt("▶", 40, th.lampOffTxt, true);
        turnRightTv.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams trLp = new FrameLayout.LayoutParams(u(58), u(80), Gravity.END | Gravity.CENTER_VERTICAL);
        trLp.rightMargin = u(4);
        stageWrap.addView(turnRightTv, trLp);

        doorBadge = txt("", 12, th.orange, true);
        doorBadge.setBackground(round(th.light ? 0xFFFFF3E0 : 0x24143D00, 8, th.orange, 1));
        doorBadge.setPadding(u(11), u(5), u(11), u(5));
        FrameLayout.LayoutParams dbLp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        dbLp.topMargin = u(14);
        dbLp.rightMargin = u(16);
        carCard.addView(doorBadge, dbLp);
        doorBadge.setVisibility(View.GONE);

        return carCard;
    }

    private View buildTripsTab() {
        CarState s = CanboxService.STATE;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        lLp.setMargins(0, 0, u(12), 0);
        row.addView(left, lLp);

        LinearLayout tankCard = card();
        LinearLayout tankHead = new LinearLayout(this);
        tankHead.setOrientation(LinearLayout.HORIZONTAL);
        tankHead.addView(sectionLabel("ТОПЛИВНЫЙ БАК (" + Math.round(s.tankLiters) + " Л)"),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        tankCard.addView(tankHead);

        LinearLayout fr = new LinearLayout(this);
        fr.setOrientation(LinearLayout.HORIZONTAL);
        fr.setGravity(Gravity.BOTTOM);
        fuelPct = txt("—%", 30, th.txt, true);
        fuelLiters = txt("", 15, th.light ? 0xFFD84315 : 0xFFFFA726, true);
        fr.addView(fuelPct);
        fr.addView(fuelLiters, marginStart(u(6)));
        tankCard.addView(fr, marginTop(u(4)));

        FrameLayout barBg = new FrameLayout(this);
        barBg.setBackground(round(th.gearBg, 4, 0, 0));
        fuelFill = new View(this);
        GradientDrawable fillG = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                th.light ? new int[]{0xFFF9A825, 0xFFF57F17} : new int[]{0xFFFFA726, 0xFFFFD740});
        fillG.setCornerRadius(u(4));
        fuelFill.setBackground(fillG);
        barBg.addView(fuelFill, new FrameLayout.LayoutParams(0, u(9)));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, u(9));
        barLp.topMargin = u(8);
        barLp.bottomMargin = u(8);
        tankCard.addView(barBg, barLp);

        fuelRange = txt("", 14.5f, th.txt, false);
        fuelSmooth = txt("", 14.5f, th.txt, false);
        tankCard.addView(kpiRow("Запас хода:", fuelRange));
        tankCard.addView(kpiRow("Сглажено (сырое):", fuelSmooth));
        left.addView(tankCard, marginBottom(u(10)));

        LinearLayout consCard = card();
        consCard.addView(sectionLabel("РАСХОД ТОПЛИВА"));
        fuelNow = txt("", 14.5f, th.txt, true);
        fuelAvg = txt("", 14.5f, th.txt, true);
        consCard.addView(kpiRow("Сейчас:", fuelNow), marginTop(u(8)));
        consCard.addView(kpiRow("Средний за поездку:", fuelAvg));
        left.addView(consCard, marginBottom(u(10)));

        LinearLayout totCard = card();
        totCard.addView(sectionLabel("ОБЩИЕ СЧЁТЧИКИ"));
        totalOdoTv = txt("", 14.5f, th.txt, true);
        totalMhTv = txt("", 14.5f, th.txt, true);
        driveTimeTv = txt("", 14.5f, th.txt, true);
        totCard.addView(kpiRow("Пробег (интегральный):", totalOdoTv), marginTop(u(8)));
        totCard.addView(kpiRow("Моточасы всего:", totalMhTv));
        totCard.addView(kpiRow("Время в движении (поездка):", driveTimeTv));
        left.addView(totCard, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        row.addView(right, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f));

        LinearLayout curCard = card();
        curCard.addView(sectionLabel("ТЕКУЩАЯ ПОЕЗДКА"));
        tripKpi = txt("—", 28, th.txt, true);
        curCard.addView(tripKpi, marginTop(u(4)));
        tripAvg = txt("", 14.5f, th.txt, true);
        tripNow = txt("", 14.5f, th.txt, true);
        curCard.addView(kpiRow("Средний расход:", tripAvg), marginTop(u(6)));
        curCard.addView(kpiRow("Сейчас:", tripNow));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        mainLogBtn = btn("● Запись CAN-лога", 0);
        mainLogBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(14));
        mainLogBtn.setPadding(u(10), u(10), u(10), u(10));
        mainLogBtn.setOnClickListener(v -> startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_LOG_TOGGLE)));
        btnRow.addView(mainLogBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView resetBtn = btn("Сбросить поездку", 1);
        resetBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(13.5f));
        resetBtn.setPadding(u(10), u(9), u(10), u(9));
        resetBtn.setOnClickListener(v -> {
            startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_RESET_TRIP));
            Toast.makeText(this, "Поездка сохранена в историю и сброшена", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        rLp.setMargins(u(8), 0, 0, 0);
        btnRow.addView(resetBtn, rLp);
        curCard.addView(btnRow, marginTop(u(12)));
        right.addView(curCard, marginBottom(u(10)));

        LinearLayout histCard = card();
        histCard.addView(sectionLabel("ПОСЛЕДНИЕ ПОЕЗДКИ"));
        ScrollView hScroll = new ScrollView(this);
        LinearLayout hWrap = new LinearLayout(this);
        hWrap.setOrientation(LinearLayout.VERTICAL);
        tripsHistoryBox = txt("", 13.5f, th.subTxt, false);
        tripsHistoryBox.setLineSpacing(u(7), 1.1f);
        hWrap.addView(tripsHistoryBox);
        hScroll.addView(hWrap);
        histCard.addView(hScroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        right.addView(histCard, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        return row;
    }

    private View buildToTab() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(sectionLabel("ТЕХНИЧЕСКОЕ ОБСЛУЖИВАНИЕ"), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        toAddBtn = btn("+ Добавить запись", 0);
        toAddBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(13.5f));
        toAddBtn.setOnClickListener(v -> {
            toFormVisible = !toFormVisible;
            refreshToFormVisibility();
        });
        head.addView(toAddBtn);
        col.addView(head, marginBottom(u(8)));

        LinearLayout form = box();
        form.setOrientation(LinearLayout.HORIZONTAL);
        form.setGravity(Gravity.BOTTOM);
        form.setBackground(round(th.box, 12, th.accentBorder, 1));

        LinearLayout f1 = new LinearLayout(this);
        f1.setOrientation(LinearLayout.VERTICAL);
        f1.addView(txt("Что сделано", 11, th.muted, true));
        toTitleIn = input("Замена масла", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        f1.addView(toTitleIn, marginTop(u(3)));
        LinearLayout.LayoutParams f1Lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f);
        f1Lp.setMargins(0, 0, u(8), 0);
        form.addView(f1, f1Lp);

        LinearLayout f2 = new LinearLayout(this);
        f2.setOrientation(LinearLayout.VERTICAL);
        f2.addView(txt("Интервал, км", 11, th.muted, true));
        toIntervalIn = input("5000", InputType.TYPE_CLASS_NUMBER);
        f2.addView(toIntervalIn, marginTop(u(3)));
        LinearLayout.LayoutParams f2Lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        f2Lp.setMargins(0, 0, u(8), 0);
        form.addView(f2, f2Lp);

        TextView save = btn("Сохранить", 0);
        save.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(14));
        save.setPadding(u(14), u(7), u(14), u(7));
        save.setOnClickListener(v -> saveMaintenanceItem());
        form.addView(save, marginEnd(u(6)));

        TextView cancel = btn("✕", 1);
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(14));
        cancel.setPadding(u(12), u(7), u(12), u(7));
        cancel.setOnClickListener(v -> {
            toFormVisible = false;
            refreshToFormVisibility();
        });
        form.addView(cancel);
        form.setTag("to_form");
        col.addView(form, marginBottom(u(10)));

        ScrollView scroll = new ScrollView(this);
        maintList = new LinearLayout(this);
        maintList.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(maintList);
        col.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        refreshToFormVisibility();
        rebuildMaintenanceList(true);
        return col;
    }

    private void refreshToFormVisibility() {
        if (contentFrame == null) return;
        View form = contentFrame.findViewWithTag("to_form");
        if (form != null) form.setVisibility(toFormVisible ? View.VISIBLE : View.GONE);
        if (toAddBtn != null) toAddBtn.setText(toFormVisible ? "Скрыть форму" : "+ Добавить запись");
    }

    private void saveMaintenanceItem() {
        String title = toTitleIn.getText().toString().trim();
        String kmStr = toIntervalIn.getText().toString().trim();
        if (title.isEmpty()) {
            Toast.makeText(this, "Введите название работ (например, Замена масла)", Toast.LENGTH_SHORT).show();
            return;
        }
        int km;
        try {
            km = Integer.parseInt(kmStr);
        } catch (Exception e) {
            km = 0;
        }
        if (km < 50 || km > 500000) {
            Toast.makeText(this, "Введите интервал в км (от 50 до 500000)", Toast.LENGTH_SHORT).show();
            return;
        }
        CarState s = CanboxService.STATE;
        MaintenanceStore.add(this, title, km, s.totalOdometerKm, s.totalMotohours);
        s.logEvent(String.format(Locale.US, "ТО: добавлена запись «%s» (интервал %d км, пробег %.0f км)", title, km, s.totalOdometerKm));
        toTitleIn.setText("");
        toIntervalIn.setText("5000");
        toFormVisible = false;
        refreshToFormVisibility();
        startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_STATE_CHANGED));
        rebuildMaintenanceList(true);
        Toast.makeText(this, "Запись ТО сохранена", Toast.LENGTH_SHORT).show();
    }

    private void rebuildMaintenanceList(boolean force) {
        if (maintList == null) return;
        CarState s = CanboxService.STATE;
        List<MaintenanceItem> items = MaintenanceStore.loadCached(this, 1500);
        StringBuilder sig = new StringBuilder();
        sig.append(items.size()).append('|').append(CanboxService.toWarnKm);
        for (MaintenanceItem it : items) {
            sig.append(';').append(it.id).append(':').append(it.status(s.totalOdometerKm, CanboxService.toWarnKm))
                    .append(':').append(Math.round(it.remainingKm(s.totalOdometerKm)))
                    .append(':').append(Math.round(it.elapsedMotohours(s.totalMotohours) * 10));
        }
        String cur = sig.toString();
        if (!force && cur.equals(lastMaintSig)) return;
        lastMaintSig = cur;

        maintList.removeAllViews();
        if (items.isEmpty()) {
            TextView empty = txt("Записей ТО пока нет.\nНажмите «+ Добавить запись», укажите что сделано и интервал в км — отсчёт пробега и моточасов начнётся автоматически.",
                    14, th.muted, false);
            empty.setGravity(Gravity.CENTER);
            empty.setLineSpacing(u(5), 1.15f);
            empty.setPadding(u(20), u(30), u(20), u(20));
            maintList.addView(empty);
            return;
        }
        for (MaintenanceItem it : items) {
            maintList.addView(buildMaintCard(it), marginBottom(u(8)));
        }
    }

    private View buildMaintCard(MaintenanceItem it) {
        CarState s = CanboxService.STATE;
        int st = it.status(s.totalOdometerKm, CanboxService.toWarnKm);
        double rem = it.remainingKm(s.totalOdometerKm);
        double driven = it.drivenKm(s.totalOdometerKm);
        double mh = it.elapsedMotohours(s.totalMotohours);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(u(12), u(9), u(12), u(9));
        int borderCol = st == MaintenanceItem.OVERDUE ? 0xA6FF3D00
                : (st == MaintenanceItem.SOON ? 0x99FFA726 : th.border);
        if (th.light) {
            borderCol = st == MaintenanceItem.OVERDUE ? th.red : (st == MaintenanceItem.SOON ? 0xFFE68A00 : th.border);
        }
        card.setBackground(round(th.panel, 12, borderCol, 1));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(txt(it.title, 16, th.txt, true), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        String tagTxt;
        int tagCol;
        if (st == MaintenanceItem.OVERDUE) {
            tagTxt = String.format(Locale.US, "ПРОСРОЧЕНО НА %.0f КМ", -rem);
            tagCol = th.light ? th.red : 0xFFFF8A65;
        } else if (st == MaintenanceItem.SOON) {
            tagTxt = String.format(Locale.US, "СКОРО ТО • ОСТАЛОСЬ %.0f КМ", rem);
            tagCol = th.amber;
        } else {
            tagTxt = String.format(Locale.US, "В НОРМЕ • ОСТАЛОСЬ %.0f КМ", rem);
            tagCol = th.green;
        }
        TextView tag = txt(tagTxt, 11, tagCol, true);
        tag.setPadding(u(8), u(2), u(8), u(2));
        tag.setBackground(round((tagCol & 0x00FFFFFF) | 0x1A000000, 7, 0, 0));
        top.addView(tag);
        card.addView(top);

        FrameLayout barBg = new FrameLayout(this);
        barBg.setBackground(round(th.gearBg, 3, 0, 0));
        View fill = new View(this);
        int barCol = st == MaintenanceItem.OVERDUE ? (th.light ? th.red : 0xFFFF3D00) : (st == MaintenanceItem.SOON ? th.amber : th.green);
        fill.setBackground(round(barCol, 3, 0, 0));
        barBg.addView(fill, new FrameLayout.LayoutParams(0, u(6)));
        barBg.post(() -> {
            float ratio = (float) it.remainingRatio(s.totalOdometerKm);
            FrameLayout.LayoutParams fp = (FrameLayout.LayoutParams) fill.getLayoutParams();
            fp.width = Math.round(barBg.getWidth() * ratio);
            fill.setLayoutParams(fp);
        });
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, u(6));
        bLp.topMargin = u(7);
        bLp.bottomMargin = u(6);
        card.addView(barBg, bLp);

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.HORIZONTAL);
        meta.setGravity(Gravity.CENTER_VERTICAL);

        String remCol = st == MaintenanceItem.OVERDUE ? (th.light ? "#D81B3C" : "#FF8A65")
                : (st == MaintenanceItem.SOON ? (th.light ? "#B26A00" : "#FFD740") : colorHex(th.txt));
        String metaHtml = String.format(Locale.US,
                "Осталось <b><font color='%s'>%.0f км</font></b> из %s км • Пройдено %s км",
                remCol, rem, fmtKm(it.intervalKm), fmtKm(Math.round(driven)));
        TextView mTv = new TextView(this);
        mTv.setText(android.text.Html.fromHtml(metaHtml));
        mTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(12.5f));
        mTv.setTextColor(th.subTxt);
        mTv.setSingleLine(true);
        meta.addView(mTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView mhTv = txt(String.format(Locale.US, "Моточасы: %.1f ч", mh), 12.5f, th.txt, false);
        mhTv.setSingleLine(true);
        meta.addView(mhTv, marginEnd(u(10)));

        TextView done = smallBtn("Выполнено");
        done.setOnClickListener(v -> {
            it.reset(CanboxService.STATE.totalOdometerKm, CanboxService.STATE.totalMotohours, System.currentTimeMillis());
            MaintenanceStore.update(this, it);
            CanboxService.STATE.logEvent("ТО: «" + it.title + "» отмечено выполненным, отсчёт и моточасы сброшены");
            startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_STATE_CHANGED));
            rebuildMaintenanceList(true);
        });
        meta.addView(done, marginEnd(u(6)));

        TextView del = smallBtn("✕");
        del.setOnClickListener(v -> {
            MaintenanceStore.delete(this, it.id);
            CanboxService.STATE.logEvent("ТО: запись «" + it.title + "» удалена");
            startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_STATE_CHANGED));
            rebuildMaintenanceList(true);
        });
        meta.addView(del);
        card.addView(meta);
        return card;
    }

    private View buildDiagTab() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.05f);
        lLp.setMargins(0, 0, u(12), 0);
        row.addView(left, lLp);

        LinearLayout wheelCard = card();
        wheelCard.addView(sectionLabel("СКОРОСТИ КОЛЁС (CAN 0x0D4)"));
        String[] wNames = {"ПЛ", "ПР", "ЗЛ", "ЗП"};
        LinearLayout wGrid = new LinearLayout(this);
        wGrid.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < 2; r++) {
            LinearLayout wr = new LinearLayout(this);
            wr.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 2; c++) {
                int idx = r * 2 + c;
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.HORIZONTAL);
                cell.setGravity(Gravity.CENTER_VERTICAL);
                cell.setPadding(u(10), u(7), u(10), u(7));
                cell.setBackground(round(th.box, 8, th.boxBorder, 1));
                cell.addView(txt(wNames[idx], 14, th.muted, true), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                wheelTvs[idx] = txt("—", 18, th.txt, true);
                cell.addView(wheelTvs[idx]);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                clp.setMargins(c == 0 ? 0 : u(4), u(4), c == 1 ? 0 : u(4), u(2));
                wr.addView(cell, clp);
            }
            wGrid.addView(wr);
        }
        wheelCard.addView(wGrid, marginTop(u(4)));
        wheelSpreadTv = txt("Разброс: —", 12.5f, th.subTxt, false);
        wheelCard.addView(wheelSpreadTv, marginTop(u(6)));
        wheelStatusTv = txt("", 11.5f, th.muted, false);
        wheelCard.addView(wheelStatusTv, marginTop(u(2)));
        left.addView(wheelCard, marginBottom(u(10)));

        LinearLayout ssmCard = card();
        LinearLayout ssmHead = new LinearLayout(this);
        ssmHead.setOrientation(LinearLayout.HORIZONTAL);
        ssmHead.setGravity(Gravity.CENTER_VERTICAL);
        ssmHead.addView(sectionLabel("ПАРАМЕТРЫ SSM4 (UDS 0x22)"), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        diagPollBtn = smallBtn("ВКЛ");
        diagPollBtn.setOnClickListener(v -> setDiagPolling(!CanboxService.DIAG.isPolling()));
        ssmHead.addView(diagPollBtn);
        ssmCard.addView(ssmHead);

        ScrollView ssmScroll = new ScrollView(this);
        diagParamBox = new LinearLayout(this);
        diagParamBox.setOrientation(LinearLayout.VERTICAL);
        ssmScroll.addView(diagParamBox);
        ssmCard.addView(ssmScroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        diagPollStatus = txt("", 11.5f, th.muted, false);
        ssmCard.addView(diagPollStatus, marginTop(u(4)));
        left.addView(ssmCard, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout right = card();
        row.addView(right, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.5f));

        LinearLayout dtcHead = new LinearLayout(this);
        dtcHead.setOrientation(LinearLayout.HORIZONTAL);
        dtcHead.setGravity(Gravity.CENTER_VERTICAL);
        dtcHead.addView(sectionLabel("СКАНЕР ОШИБОК (DTC)"), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        diagReadBtn = btn("Считать ошибки", 0);
        diagReadBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(12.5f));
        diagReadBtn.setOnClickListener(v -> {
            startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_DIAG_READ_DTCS));
            Toast.makeText(this, "Чтение ошибок ЭБУ и CVT...", Toast.LENGTH_SHORT).show();
        });
        dtcHead.addView(diagReadBtn, marginEnd(u(6)));

        diagClearBtn = btn("Сбросить", 2);
        diagClearBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(12.5f));
        diagClearBtn.setOnClickListener(v -> {
            CarState s = CanboxService.STATE;
            if (s.speedKmh >= 1.0f) {
                Toast.makeText(this, "Сброс ошибок возможен только на стоящей машине", Toast.LENGTH_SHORT).show();
                return;
            }
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Сброс ошибок")
                    .setMessage("Стереть все диагностические коды (DTC) и стоп-кадры в ЭБУ и CVT?")
                    .setPositiveButton("Сбросить", (d, w) -> startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_DIAG_CLEAR_DTCS)))
                    .setNegativeButton("Отмена", null)
                    .show();
        });
        dtcHead.addView(diagClearBtn);
        right.addView(dtcHead);

        diagDtcStatus = txt("Нажмите «Считать ошибки» для сканирования ЭБУ, CVT и BIU.", 12, th.subTxt, false);
        right.addView(diagDtcStatus, marginTop(u(6)));
        diagClearStatus = txt("База описаний: " + CanboxService.DTC_DICT.size() + " кодов • Сброс доступен на месте", 11, th.muted, false);
        right.addView(diagClearStatus, marginTop(u(2)));

        ScrollView dtcScroll = new ScrollView(this);
        diagDtcList = new LinearLayout(this);
        diagDtcList.setOrientation(LinearLayout.VERTICAL);
        dtcScroll.addView(diagDtcList);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        scLp.topMargin = u(8);
        right.addView(dtcScroll, scLp);

        LinearLayout ffBox = box();
        ffBox.addView(txt("Стоп-кадр (нажмите «Кадр» у ошибки):", 11.5f, th.accent, true));
        diagFreezeTv = txt("—", 11.5f, th.subTxt, false);
        diagFreezeTv.setTextIsSelectable(true);
        diagFreezeTv.setPadding(0, u(4), 0, 0);
        ffBox.addView(diagFreezeTv);
        right.addView(ffBox, marginTop(u(8)));

        return row;
    }

    private void setDiagPolling(boolean en) {
        startService(new Intent(this, CanboxService.class)
                .setAction(CanboxService.ACTION_DIAG_POLL)
                .putExtra(CanboxService.EXTRA_ENABLED, en));
        if (diagPollBtn != null) diagPollBtn.setText(en ? "ВКЛ" : "ВЫКЛ");
    }

    private void updateDiagUi() {
        CarState s = CanboxService.STATE;
        float minW = Float.MAX_VALUE, maxW = 0f;
        for (int i = 0; i < 4; i++) {
            float v = s.wheelSpeedKmh[i];
            wheelTvs[i].setText(s.wheelSpeedValid ? String.format(Locale.US, "%.1f", v) : "—");
            if (s.wheelSpeedValid) {
                if (v < minW) minW = v;
                if (v > maxW) maxW = v;
            }
        }
        if (s.wheelSpeedValid) {
            float spread = maxW - minW;
            wheelSpreadTv.setText(String.format(Locale.US, "Разброс: %.1f км/ч", spread));
            wheelSpreadTv.setTextColor(spread > 3.0f && maxW > 10f ? th.amber : th.subTxt);
            wheelStatusTv.setText(spread > 3.0f && maxW > 10f ? "⚠ Заметная разница скоростей колёс" : "✓ Скорости колёс в норме");
        } else {
            wheelSpreadTv.setText("Разброс: —");
            wheelStatusTv.setText("Ожидание кадров 0x0D4");
        }

        if (++diagTick % 4 != 0) return;

        diagPollBtn.setText(CanboxService.DIAG.isPolling() ? "ВКЛ" : "ВЫКЛ");
        diagPollStatus.setText(CanboxService.DIAG.getStatus());
        List<String[]> rows = CanboxService.DIAG.getParamRows();
        if (diagParamBox.getChildCount() != rows.size()) {
            diagParamBox.removeAllViews();
            for (String[] r : rows) {
                LinearLayout lr = new LinearLayout(this);
                lr.setOrientation(LinearLayout.HORIZONTAL);
                lr.setGravity(Gravity.CENTER_VERTICAL);
                lr.setPadding(0, u(3), 0, u(3));
                lr.addView(txt(r[0] + " • " + r[1], 12.5f, th.subTxt, false), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                TextView val = txt("", 13, th.txt, true);
                lr.addView(val);
                diagParamBox.addView(lr);
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            LinearLayout lr = (LinearLayout) diagParamBox.getChildAt(i);
            TextView lbl = (TextView) lr.getChildAt(0);
            TextView val = (TextView) lr.getChildAt(1);
            String[] r = rows.get(i);
            lbl.setText(r[0] + " • " + r[1]);
            val.setText(r[2]);
            boolean err = r[2].startsWith("NRC") || r[2].contains("таймаут") || r[2].contains("NRC");
            val.setTextColor(err ? th.amber : th.txt);
        }

        Ssm4Client diag = CanboxService.DIAG;
        List<Ssm4Client.DtcEntry> list = diag.getDtcs();
        boolean busy = diag.isBusy();
        diagReadBtn.setText(busy ? "Ожидание..." : "Считать ошибки");
        diagDtcStatus.setText(diag.getStatus());
        String clr = diag.getClearResult();
        diagClearStatus.setText(clr.isEmpty()
                ? "База описаний: " + CanboxService.DTC_DICT.size() + " кодов • Сброс доступен на месте"
                : clr);
        diagClearStatus.setTextColor(clr.contains("сброшены") ? th.green : th.muted);
        diagFreezeTv.setText(diag.getFreezeText().isEmpty() ? "—" : diag.getFreezeText());

        StringBuilder sig = new StringBuilder();
        for (Ssm4Client.DtcEntry e : list) sig.append(e.block).append(e.code).append(e.status).append(';');
        String curSig = sig.toString();
        if (!curSig.equals(lastDtcSig)) {
            lastDtcSig = curSig;
            diagDtcList.removeAllViews();
            if (list.isEmpty()) {
                TextView empty = txt(diag.isDtcScanComplete() ? "✓ Ошибок не обнаружено" : "Список ошибок пуст", 14,
                        diag.isDtcScanComplete() ? th.green : th.muted, true);
                empty.setPadding(0, u(14), 0, u(10));
                diagDtcList.addView(empty);
            } else {
                for (int i = 0; i < list.size(); i++) {
                    final int idx = i;
                    Ssm4Client.DtcEntry e = list.get(i);
                    LinearLayout item = new LinearLayout(this);
                    item.setOrientation(LinearLayout.HORIZONTAL);
                    item.setGravity(Gravity.CENTER_VERTICAL);
                    item.setPadding(u(10), u(7), u(10), u(7));
                    item.setBackground(round(th.box, 9, th.boxBorder, 1));

                    TextView code = txt(e.code, 15, (e.status & 0x01) != 0 ? th.red : th.amber, true);
                    code.setMinWidth(u(62));
                    item.addView(code);

                    LinearLayout mid = new LinearLayout(this);
                    mid.setOrientation(LinearLayout.VERTICAL);
                    mid.addView(txt(CanboxService.DTC_DICT.lookup(e.code), 12.5f, th.txt, false));
                    mid.addView(txt(e.block + " • " + DtcDictionary.statusText(e.status), 11, th.muted, false), marginTop(u(1)));
                    item.addView(mid, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                    TextView ff = smallBtn("Кадр");
                    ff.setOnClickListener(v -> startService(new Intent(this, CanboxService.class)
                            .setAction(CanboxService.ACTION_DIAG_FREEZE).putExtra(CanboxService.EXTRA_VALUE, idx)));
                    LinearLayout.LayoutParams flp = marginStart(u(6));
                    item.addView(ff, flp);

                    diagDtcList.addView(item, marginBottom(u(6)));
                }
            }
        }
    }

    private View buildLogTab() {
        LinearLayout p = panel(null);
        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = txt("ЖУРНАЛ СОБЫТИЙ И ДИАГНОСТИЧЕСКИЙ СРЕЗ", 14, th.subTxt, true);
        headRow.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        autoScrollBtn = btn("Автопрокрутка: ВКЛ", 1);
        autoScrollBtn.setOnClickListener(v -> {
            autoScroll = !autoScroll;
            autoScrollBtn.setText("Автопрокрутка: " + (autoScroll ? "ВКЛ" : "ВЫКЛ"));
        });
        headRow.addView(autoScrollBtn, marginEnd(u(8)));

        TextView copy = btn("Копировать", 1);
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && logConsole != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Subaru CAN log", logConsole.getText()));
                Toast.makeText(this, "Журнал скопирован в буфер обмена", Toast.LENGTH_SHORT).show();
            }
        });
        headRow.addView(copy, marginEnd(u(8)));

        TextView clear = btn("Очистить", 1);
        clear.setOnClickListener(v -> {
            CanboxService.STATE.clearEventLog();
            CanboxService.STATE.logEvent("Журнал очищен");
            refreshUi();
        });
        headRow.addView(clear, marginEnd(u(8)));

        TextView rec = btn("● Запись CAN-лога", 0);
        rec.setOnClickListener(v -> startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_LOG_TOGGLE)));
        headRow.addView(rec);

        p.addView(headRow, marginBottom(u(10)));

        logScroll = new ScrollView(this);
        logScroll.setBackground(round(th.light ? 0xFFFFFFFF : 0xFF0A0D12, 12, th.border, 1));
        logConsole = txt("", 13, th.light ? 0xFF263238 : 0xFFB8C4D4, false);
        logConsole.setTypeface(Typeface.MONOSPACE);
        logConsole.setLineSpacing(u(3), 1.15f);
        logConsole.setPadding(u(14), u(12), u(14), u(12));
        logConsole.setTextIsSelectable(true);
        logScroll.addView(logConsole);
        p.addView(logScroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        return p;
    }

    private View buildSettingsTab() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        ScrollView leftScroll = new ScrollView(this);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        leftScroll.addView(left);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.08f);
        lLp.setMargins(0, 0, u(12), 0);
        row.addView(leftScroll, lLp);

        LinearLayout themeCard = card();
        themeCard.addView(txt("Оформление и оверлеи", 14, th.txt, true));
        themeCard.addView(txt("Тема интерфейса", 14, th.txt, false), marginTop(u(10)));
        themeCard.addView(txt("«Система» автоматически следует теме Android на магнитоле", 11.5f, th.muted, false), marginTop(u(2)));

        LinearLayout themeSeg = segContainer();
        String mode = UiTheme.getMode(this);
        themeSegs[0] = segBtn("Тёмная", UiTheme.MODE_DARK.equals(mode), v -> setThemeMode(UiTheme.MODE_DARK));
        themeSegs[1] = segBtn("Светлая", UiTheme.MODE_LIGHT.equals(mode), v -> setThemeMode(UiTheme.MODE_LIGHT));
        themeSegs[2] = segBtn("Система", UiTheme.MODE_SYSTEM.equals(mode), v -> setThemeMode(UiTheme.MODE_SYSTEM));
        themeSeg.addView(themeSegs[0], new LinearLayout.LayoutParams(0, u(32), 1f));
        themeSeg.addView(themeSegs[1], new LinearLayout.LayoutParams(0, u(32), 1f));
        themeSeg.addView(themeSegs[2], new LinearLayout.LayoutParams(0, u(32), 1f));
        themeCard.addView(themeSeg, marginTop(u(8)));
        left.addView(themeCard, marginBottom(u(10)));

        String[][] feats = {
                {"Динамические линии ЗХ", "steer"},
                {"Всплывающее окно климата", "climate"},
                {"Открытые двери", "doors"},
                {"Давление в шинах (TPMS)", "tpms"}
        };
        for (int i = 0; i < feats.length; i++) {
            final String which = feats[i][1];
            final int idx = i;
            LinearLayout f = compactBox();
            f.setOrientation(LinearLayout.HORIZONTAL);
            f.setGravity(Gravity.CENTER_VERTICAL);
            f.addView(txt(feats[i][0], 14.5f, th.txt, false), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            if ("steer".equals(which)) {
                TextView calBtn = smallBtn("Калибровка");
                calBtn.setOnClickListener(v -> {
                    if (!Settings.canDrawOverlays(this)) {
                        requestOverlayPermission();
                        return;
                    }
                    startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_CALIBRATE_REVERSE));
                    Toast.makeText(this, "Панель калибровки открыта поверх экрана — включите R и совместите линии с метками", Toast.LENGTH_LONG).show();
                });
                f.addView(calBtn, marginEnd(u(8)));
            }

            TextView testBtn = smallBtn("Тест");
            testBtn.setOnClickListener(v -> runTwTest(which));
            f.addView(testBtn, marginEnd(u(8)));

            TextView tog = smallBtn("ВКЛ");
            tog.setMinWidth(u(56));
            tog.setOnClickListener(v -> {
                boolean cur = getToggle(which);
                if (!cur && !Settings.canDrawOverlays(this)) {
                    requestOverlayPermission();
                    return;
                }
                startService(new Intent(this, CanboxService.class)
                        .setAction(CanboxService.ACTION_TW_TOGGLE)
                        .putExtra(CanboxService.EXTRA_WHICH, which)
                        .putExtra(CanboxService.EXTRA_ENABLED, true));
            });
            toggleBtns[idx] = tog;
            f.addView(tog);
            left.addView(f, marginBottom(u(8)));
        }

        LinearLayout ovBox = compactBox();
        ovBox.setOrientation(LinearLayout.HORIZONTAL);
        ovBox.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout ovTxt = new LinearLayout(this);
        ovTxt.setOrientation(LinearLayout.VERTICAL);
        ovTxt.addView(txt("Плавающий оверлей", 14.5f, th.txt, false));
        ovTxt.addView(txt("По умолчанию выключен", 11.5f, th.muted, false));
        ovBox.addView(ovTxt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout ovSeg = segContainer();
        overlayOffSeg = segBtn("ВЫКЛ", !CanboxService.overlayRequested, v -> setOverlayEnabled(false));
        overlayOnSeg = segBtn("ВКЛ", CanboxService.overlayRequested, v -> setOverlayEnabled(true));
        ovSeg.addView(overlayOffSeg, new LinearLayout.LayoutParams(u(64), u(30)));
        ovSeg.addView(overlayOnSeg, new LinearLayout.LayoutParams(u(64), u(30)));
        ovBox.addView(ovSeg);
        left.addView(ovBox, marginBottom(u(8)));

        LinearLayout cruiseBox = compactBox();
        cruiseBox.setOrientation(LinearLayout.HORIZONTAL);
        cruiseBox.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout cruiseTxt = new LinearLayout(this);
        cruiseTxt.setOrientation(LinearLayout.VERTICAL);
        cruiseTxt.addView(txt("Круиз-контроль на Главной", 14.5f, th.txt, false));
        cruiseTxt.addView(txt("Заданная скорость читается из ЭБУ ($10E3)", 11.5f, th.muted, false));
        cruiseBox.addView(cruiseTxt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout cruiseSeg = segContainer();
        boolean csMode = CanboxService.cruiseSpeedMode;
        cruiseIconSeg = segBtn("Иконка", !csMode, v -> setCruiseSpeedMode(false));
        cruiseSpeedSeg = segBtn("Скорость", csMode, v -> setCruiseSpeedMode(true));
        cruiseSeg.addView(cruiseIconSeg, new LinearLayout.LayoutParams(u(70), u(30)));
        cruiseSeg.addView(cruiseSpeedSeg, new LinearLayout.LayoutParams(u(78), u(30)));
        cruiseBox.addView(cruiseSeg);
        left.addView(cruiseBox, marginBottom(u(8)));

        LinearLayout diagBox = compactBox();
        diagBox.setOrientation(LinearLayout.VERTICAL);
        diagBox.addView(txt("Состояние оверлеев", 12.5f, th.accent, true));
        setOverlayDiag = txt("", 11.5f, th.muted, false);
        setOverlayDiag.setLineSpacing(u(3), 1.1f);
        diagBox.addView(setOverlayDiag, marginTop(u(4)));
        left.addView(diagBox);

        ScrollView rightScroll = new ScrollView(this);
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        rightScroll.addView(right);
        row.addView(rightScroll, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        right.addView(sectionLabel("АВТОМОБИЛЬ И ТО"), marginBottom(u(8)));

        LinearLayout tankBox = compactBox();
        tankBox.addView(settingNumberRow("Объём топливного бака, л", null,
                String.format(Locale.US, "%.0f", CanboxService.STATE.tankLiters), "Сохранить", v -> {
                    EditText in = (EditText) ((LinearLayout) v.getParent()).getChildAt(1);
                    try {
                        float val = Float.parseFloat(in.getText().toString().trim());
                        startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_SET_TANK).putExtra(CanboxService.EXTRA_TANK_L, val));
                        Toast.makeText(this, "Объём бака: " + val + " л", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Введите число (например 55)", Toast.LENGTH_SHORT).show();
                    }
                }));
        right.addView(tankBox, marginBottom(u(8)));

        LinearLayout odoBox = compactBox();
        odoBox.addView(settingNumberRow("Одометр по приборке, км", "Стартовое значение для счётчика",
                String.format(Locale.US, "%.0f", CanboxService.STATE.totalOdometerKm), "Сохранить", v -> {
                    EditText in = (EditText) ((LinearLayout) v.getParent()).getChildAt(1);
                    try {
                        float val = Float.parseFloat(in.getText().toString().trim().replace(" ", ""));
                        startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_SET_ODOMETER).putExtra(CanboxService.EXTRA_VALUE, val));
                        Toast.makeText(this, "Одометр установлен: " + Math.round(val) + " км", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Введите пробег в км (например 207133)", Toast.LENGTH_SHORT).show();
                    }
                }));
        right.addView(odoBox, marginBottom(u(8)));

        LinearLayout warnBox = compactBox();
        warnBox.addView(settingNumberRow("Предупреждение ТО, км", "«Скоро ТО» и уведомление",
                String.valueOf(CanboxService.toWarnKm), "Сохранить", v -> {
                    EditText in = (EditText) ((LinearLayout) v.getParent()).getChildAt(1);
                    try {
                        int val = Integer.parseInt(in.getText().toString().trim());
                        startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_SET_TO_WARN).putExtra(CanboxService.EXTRA_VALUE, val));
                        Toast.makeText(this, "Порог предупреждения ТО: " + val + " км", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Введите число (например 500)", Toast.LENGTH_SHORT).show();
                    }
                }));
        right.addView(warnBox, marginBottom(u(12)));

        right.addView(sectionLabel("РАЗРЕШЕНИЯ И ДАННЫЕ"), marginBottom(u(8)));

        LinearLayout permBox = compactBox();
        permBox.setOrientation(LinearLayout.HORIZONTAL);
        permBox.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout permTxt = new LinearLayout(this);
        permTxt.setOrientation(LinearLayout.VERTICAL);
        permTxt.addView(txt("Показ поверх других окон", 14, th.txt, false));
        setPermStatus = txt("", 12.5f, th.green, true);
        permTxt.addView(setPermStatus, marginTop(u(2)));
        permBox.addView(permTxt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView openPerm = smallBtn("Открыть");
        openPerm.setOnClickListener(v -> requestOverlayPermission());
        permBox.addView(openPerm);
        right.addView(permBox, marginBottom(u(8)));

        LinearLayout usbBox = compactBox();
        usbBox.setOrientation(LinearLayout.VERTICAL);
        usbBox.addView(txt("Доступ к USB (OpenPort / TPMS)", 14, th.txt, false));
        setUsbStatus = txt("", 12.5f, th.green, true);
        usbBox.addView(setUsbStatus, marginTop(u(2)));
        right.addView(usbBox, marginBottom(u(8)));

        LinearLayout logBox = compactBox();
        logBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout logTop = new LinearLayout(this);
        logTop.setOrientation(LinearLayout.HORIZONTAL);
        logTop.setGravity(Gravity.CENTER_VERTICAL);
        logTop.addView(txt("Журнал событий и CAN-лог", 14, th.txt, false), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView openLog = smallBtn("Открыть LOG");
        openLog.setOnClickListener(v -> selectTab(TAB_LOG));
        logTop.addView(openLog);
        logBox.addView(logTop);

        LinearLayout logRecRow = new LinearLayout(this);
        logRecRow.setOrientation(LinearLayout.HORIZONTAL);
        logRecRow.setGravity(Gravity.CENTER_VERTICAL);
        setLogStatus = txt("", 11.5f, th.muted, false);
        setLogStatus.setSingleLine(true);
        logRecRow.addView(setLogStatus, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        setLogBtn = smallBtn("● Запись");
        setLogBtn.setOnClickListener(v -> startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_LOG_TOGGLE)));
        logRecRow.addView(setLogBtn);
        logBox.addView(logRecRow, marginTop(u(8)));
        right.addView(logBox, marginBottom(u(8)));

        LinearLayout about = compactBox();
        about.setOrientation(LinearLayout.VERTICAL);
        about.addView(txt("SUBARU CANTOOL v2.6", 13, th.txt, true));
        about.addView(txt("Forester SJ 2014 (дорестайл, FB20 + TR580) • OpenPort 2.0 + USB TPMS", 11.5f, th.muted, false), marginTop(u(2)));
        right.addView(about);

        return row;
    }

    private void setThemeMode(String mode) {
        UiTheme.setMode(this, mode);
        startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_STATE_CHANGED));
        recreate();
    }

    private void setOverlayEnabled(boolean en) {
        if (en && !Settings.canDrawOverlays(this)) {
            requestOverlayPermission();
            return;
        }
        startService(new Intent(this, CanboxService.class)
                .setAction(CanboxService.ACTION_SET_OVERLAY_ENABLED)
                .putExtra(CanboxService.EXTRA_ENABLED, en));
        overlayOffSeg.setBackground(round(!en ? th.accentBorder : Color.TRANSPARENT, 7, 0, 0));
        overlayOffSeg.setTextColor(!en ? Color.WHITE : th.muted);
        overlayOnSeg.setBackground(round(en ? th.accentBorder : Color.TRANSPARENT, 7, 0, 0));
        overlayOnSeg.setTextColor(en ? Color.WHITE : th.muted);
    }

    private void setCruiseSpeedMode(boolean en) {
        startService(new Intent(this, CanboxService.class)
                .setAction(CanboxService.ACTION_SET_CRUISE_MODE)
                .putExtra(CanboxService.EXTRA_ENABLED, en));
        cruiseIconSeg.setBackground(round(!en ? th.accentBorder : Color.TRANSPARENT, 7, 0, 0));
        cruiseIconSeg.setTextColor(!en ? Color.WHITE : th.muted);
        cruiseSpeedSeg.setBackground(round(en ? th.accentBorder : Color.TRANSPARENT, 7, 0, 0));
        cruiseSpeedSeg.setTextColor(en ? Color.WHITE : th.muted);
    }

    private void refreshUi() {
        CarState s = CanboxService.STATE;
        boolean connected = CanboxService.running && (System.currentTimeMillis() - s.lastSeen[0x141] < 2500 || s.framesPerSec > 0);

        if (canPill != null) {
            canPill.setText((connected ? "● " : "○ ") + "CAN • " + s.framesPerSec + " кадр/с");
            canPill.setTextColor(connected ? th.txt : (th.light ? th.red : 0xFFFF8A80));
        }
        if (tpmsPill != null) {
            boolean tp = s.tpms.usbConnected;
            boolean waiting = tp && s.tpms.seenCount() == 0 && s.tpms.lastRxMs > 0
                    && (System.currentTimeMillis() - s.tpms.lastRxMs > 60000);
            String label = !tp ? (s.tpms.chip.isEmpty() ? "нет" : s.tpms.chip)
                    : (waiting ? "ожидание датчиков" : (s.tpms.chip.isEmpty() ? "USB" : s.tpms.chip));
            tpmsPill.setText((tp ? "● " : "○ ") + "TPMS • " + label);
            tpmsPill.setTextColor(!tp ? th.muted : (waiting ? th.amber : th.txt));
        }
        if (ambPill != null) {
            ambPill.setText("СНАРУЖИ " + (s.ambientValid ? String.format(Locale.US, "%.1f°", s.ambientExactC) : "—"));
        }
        if (ambHomeVal != null) {
            ambHomeVal.setText(s.ambientValid ? String.format(Locale.US, "%.1f°", s.ambientExactC) : "—");
        }

        if (tab == TAB_HOME) {
            speedTv.setText(String.format(Locale.US, "%.0f", s.speedKmh));
            gearTv.setText(s.gear);
            rpmTv.setText(s.rpm + " rpm");
            tempCool.setText(s.coolantTemp + "°");
            tempCool.setTextColor(th.fluidColor(s.coolantTemp));
            tempOil.setText(s.oilTempValid ? s.oilTempC + "°" : "—");
            if (s.oilTempValid) tempOil.setTextColor(th.fluidColor(s.oilTempC));
            tempCvt.setText(s.cvtTempValid ? s.cvtTempC + "°" : "—");
            if (s.cvtTempValid) tempCvt.setTextColor(th.fluidColor(s.cvtTempC));

            stVolt.setText(s.vbattMv >= 0 ? String.format(Locale.US, "%.1f В", s.vbattMv / 1000.0) : "—");
            stIllum.setText(s.illumPct + "%");
            stWheel.setText(String.format(Locale.US, "%+.1f°", s.wheelDeg));
            boolean parkOn = s.parkLights == 1 || s.nearLights == 1;
            stPark.setText(parkOn ? "ВКЛ" : "выкл");
            stPark.setTextColor(parkOn ? th.amber : th.muted);

            boolean blinkOn = (System.currentTimeMillis() % 900L) < 480L;
            updateTurnArrow(turnLeftTv, s.turnLeft == 1 || s.hazard == 1, blinkOn);
            updateTurnArrow(turnRightTv, s.turnRight == 1 || s.hazard == 1, blinkOn);

            stGas.setText(s.gasPedalPct >= 0 ? s.gasPedalPct + "%" : "—");
            stBrake.setText(s.brakePedalPct >= 0 ? s.brakePedalPct + "%" : "—");
            stBrake.setTextColor(s.brakePedalPct > 2 ? (th.light ? th.red : 0xFFFF8A80) : th.txt);
            updatePedalBar(gasFill, s.gasPedalPct);
            updatePedalBar(brakeFill, s.brakePedalPct);

            lampBelt.setState(s.beltDriver == 0 ? LampView.RED : LampView.OFF,
                    s.beltDriver == 0 ? "РЕМЕНЬ\nНЕ ПРИСТЁГНУТ" : "РЕМЕНЬ\nПРИСТЁГНУТ");
            lampBrake.setState(s.parkBrake == 1 ? LampView.RED : LampView.OFF,
                    s.parkBrake == 1 ? "РУЧНИК\nВКЛЮЧЁН" : "РУЧНИК\nВЫКЛЮЧЕН");
            int cState = s.cruiseActive == 1 ? LampView.GREEN : (s.cruiseOn == 1 ? LampView.AMBER : LampView.OFF);
            lampCruise.setValueText(CanboxService.cruiseSpeedMode
                    ? (s.cruiseSetSpeed > 0 ? String.valueOf(s.cruiseSetSpeed) : "—") : null, "км/ч");
            lampCruise.setState(cState, CanboxService.cruiseSpeedMode
                    ? (s.cruiseActive == 1 ? "КРУИЗ АКТИВЕН" : (s.cruiseOn == 1 ? "КРУИЗ ВКЛ" : "КРУИЗ ВЫКЛ"))
                    : (s.cruiseActive == 1 ? "КРУИЗ\nАКТИВЕН" : (s.cruiseOn == 1 ? "КРУИЗ ВКЛ\nЖДЁТ SET" : "КРУИЗ\nВЫКЛЮЧЕН")));

            carStage.setCarData(s.nearLights == 1, s.parkLights == 1, s.doorsMask);
            carStage.setTpms(s.tpms);

            if (s.doorsMask != 0) {
                carCard.setBackground(round(th.panel, 14, th.orange, 1.5f));
                doorBadge.setVisibility(View.VISIBLE);
                StringBuilder names = new StringBuilder("⚠ Открыты: ");
                String[] dn = {"ПЛ", "ПР", "ЗЛ", "ЗП", "Багажник"};
                for (int i = 0; i < 5; i++) {
                    if ((s.doorsMask & (1 << i)) != 0) {
                        if (names.length() > 12) names.append(", ");
                        names.append(dn[i]);
                    }
                }
                doorBadge.setText(names.toString());
            } else {
                carCard.setBackground(round(th.panel, 14, th.border, 1));
                doorBadge.setVisibility(View.GONE);
            }
        } else if (tab == TAB_TRIPS) {
            fuelPct.setText(Math.round(s.fuelPct) + "%");
            fuelLiters.setText(String.format(Locale.US, "~%.1f л", s.tankLiters * s.fuelPct / 100.0));
            fuelRange.setText(s.rangeText());
            fuelSmooth.setText(String.format(Locale.US, "%.0f%% (%.0f%%)", s.fuelPct, s.rawFuelPct));
            FrameLayout.LayoutParams fLp = (FrameLayout.LayoutParams) fuelFill.getLayoutParams();
            int barW = ((View) fuelFill.getParent()).getWidth();
            if (barW > 0) {
                fLp.width = (int) (barW * Math.max(0, Math.min(100, s.fuelPct)) / 100.0f);
                fuelFill.setLayoutParams(fLp);
            }
            fuelNow.setText(s.fuelText());
            fuelAvg.setText(s.tripDistKm >= 0.05 ? String.format(Locale.US, "%.1f л/100км", s.tripAvgL100()) : "—");
            totalOdoTv.setText(String.format(Locale.US, "%s км", fmtKm(Math.round(s.totalOdometerKm))));
            totalMhTv.setText(String.format(Locale.US, "%.1f ч", s.totalMotohours));
            driveTimeTv.setText(fmtDuration(s.driveTimeSec));

            tripKpi.setText(String.format(Locale.US, "%.1f км / %.2f л", s.tripDistKm, s.tripFuelL));
            tripAvg.setText(s.tripDistKm >= 0.05 ? String.format(Locale.US, "%.1f л/100км", s.tripAvgL100()) : "—");
            tripNow.setText(s.fuelText());
            mainLogBtn.setText(CanboxService.logging ? "■ Стоп (" + CanboxService.loggedFrames + ")" : "● Запись CAN-лога");

            if (++refreshTick % 4 == 0) {
                List<TripHistory.Entry> hist = TripHistory.loadCached(this, 1500);
                StringBuilder sb = new StringBuilder();
                for (TripHistory.Entry e : hist) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(String.format(Locale.US, "%-16s  %.1f км • %.1f л/100км",
                            TripHistory.formatDate(e.endAtMs), e.distKm, e.avgL100));
                }
                String cur = sb.toString();
                if (!cur.equals(lastTripsSig)) {
                    lastTripsSig = cur;
                    tripsHistoryBox.setText(cur.isEmpty() ? "Поездок пока нет — они появятся после остановки двигателя или сброса поездки." : cur);
                }
            }
        } else if (tab == TAB_TO) {
            rebuildMaintenanceList(false);
        } else if (tab == TAB_DIAG) {
            updateDiagUi();
        } else if (tab == TAB_LOG) {
            if (logConsole != null && ++logTick % 4 == 0) {
                String ev = s.getEventLog();
                String text = ev + (ev.isEmpty() ? "" : "\n\n") + "--- ТЕКУЩИЙ СРЕЗ СОСТОЯНИЯ ---\n" + s.snapshot();
                if (!text.equals(lastLogText)) {
                    lastLogText = text;
                    logConsole.setText(text);
                    if (autoScroll) logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
                }
            }
        } else if (tab == TAB_SET) {
            setToggle(0, CanboxService.reverseLinesEnabled);
            setToggle(1, CanboxService.climatePopupEnabled);
            setToggle(2, CanboxService.doorPopupEnabled);
            setToggle(3, CanboxService.tpmsPopupEnabled);
            setOverlayDiag.setText(s.twDiag);
            boolean perm = Settings.canDrawOverlays(this);
            setPermStatus.setText(perm ? "✓ Разрешено" : "✗ Требуется разрешение");
            setPermStatus.setTextColor(perm ? th.green : th.red);
            setUsbStatus.setText(s.tpms.usbConnected ? "✓ OpenPort / TPMS подключены" : "Ожидание USB-устройств");
            setUsbStatus.setTextColor(s.tpms.usbConnected ? th.green : th.muted);
            setLogBtn.setText(CanboxService.logging ? "■ Стоп (" + CanboxService.loggedFrames + ")" : "● Запись");
            setLogStatus.setText(CanboxService.logging ? "Идёт запись CSV..." : "can_drive_log.csv • Остановлена");
        }
    }

    private boolean getToggle(String which) {
        switch (which) {
            case "steer": return CanboxService.reverseLinesEnabled;
            case "climate": return CanboxService.climatePopupEnabled;
            case "doors": return CanboxService.doorPopupEnabled;
            default: return CanboxService.tpmsPopupEnabled;
        }
    }

    private void setToggle(int idx, boolean en) {
        TextView b = toggleBtns[idx];
        if (b == null) return;
        b.setText(en ? "ВКЛ" : "ВЫКЛ");
        b.setTextColor(en ? Color.WHITE : th.muted);
        b.setBackground(round(en ? th.accentBorder : th.gearBg, 8, en ? th.accentBorder : th.border, 1));
    }

    private void runTwTest(String test) {
        startService(new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_TW_TEST).putExtra(CanboxService.EXTRA_TEST, test));
        Toast.makeText(this, "Тест запущен (по одному за раз)", Toast.LENGTH_SHORT).show();
    }

    private void startCanbox() {
        Intent i = new Intent(this, CanboxService.class).setAction(CanboxService.ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
    }

    private void requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= 23) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        }
    }

    private TextView txt(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(sp));
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private TextView sectionLabel(String s) {
        TextView tv = txt(s, 12.5f, th.subTxt, true);
        tv.setLetterSpacing(0.06f);
        return tv;
    }

    private LinearLayout panel(String title) {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(u(14), u(12), u(14), u(12));
        p.setBackground(round(th.panel, 14, th.border, 1));
        if (title != null && !title.isEmpty()) {
            p.addView(sectionLabel(title), marginBottom(u(10)));
        }
        return p;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(u(14), u(12), u(14), u(12));
        c.setBackground(round(th.panel, 14, th.border, 1));
        return c;
    }

    private LinearLayout box() {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(u(12), u(10), u(12), u(10));
        b.setBackground(round(th.box, 12, th.boxBorder, 1));
        return b;
    }

    private LinearLayout compactBox() {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(u(12), u(8), u(12), u(8));
        b.setBackground(round(th.box, 11, th.boxBorder, 1));
        return b;
    }

    private LinearLayout segContainer() {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.HORIZONTAL);
        g.setPadding(u(3), u(3), u(3), u(3));
        g.setBackground(round(th.gearBg, 9, th.border, 1));
        return g;
    }

    private TextView segBtn(String s, boolean on, View.OnClickListener l) {
        TextView t = txt(s, 12.5f, on ? Color.WHITE : th.muted, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(on ? th.accentBorder : Color.TRANSPARENT, 7, 0, 0));
        t.setOnClickListener(l);
        return t;
    }

    private EditText input(String text, int inputType) {
        EditText in = new EditText(this);
        in.setText(text);
        in.setInputType(inputType);
        in.setTextColor(th.txt);
        in.setHintTextColor(th.muted);
        in.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(14));
        in.setSingleLine(true);
        in.setPadding(u(10), 0, u(10), 0);
        in.setBackground(round(th.inputBg, 8, th.border, 1));
        in.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, u(36)));
        return in;
    }

    private View settingNumberRow(String label, String sub, String value, String btnText, View.OnClickListener saveListener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout lbls = new LinearLayout(this);
        lbls.setOrientation(LinearLayout.VERTICAL);
        lbls.addView(txt(label, 14, th.txt, false));
        if (sub != null) lbls.addView(txt(sub, 11.5f, th.muted, false), marginTop(u(1)));
        row.addView(lbls, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        EditText in = input(value, InputType.TYPE_CLASS_NUMBER);
        in.setGravity(Gravity.CENTER);
        row.addView(in, new LinearLayout.LayoutParams(u(100), u(34)));

        TextView save = smallBtn(btnText);
        save.setOnClickListener(saveListener);
        LinearLayout.LayoutParams sLp = marginStart(u(6));
        row.addView(save, sLp);
        return row;
    }

    private TextView smallBtn(String s) {
        TextView b = txt(s, 12, th.subTxt, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(u(10), u(5), u(10), u(5));
        b.setBackground(round(th.gearBg, 8, th.border, 1));
        return b;
    }

    private GradientDrawable round(int color, float rad, int stroke, float sw) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(u(rad));
        if (stroke != 0 && sw > 0) g.setStroke(u(sw), stroke);
        return g;
    }

    private Drawable dividerRight() {
        return new Drawable() {
            private final android.graphics.Paint p = new android.graphics.Paint();
            @Override public void draw(android.graphics.Canvas c) {
                p.setColor(th.divider);
                p.setStrokeWidth(u(1));
                c.drawLine(getBounds().right - u(1), 0, getBounds().right - u(1), getBounds().bottom, p);
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(android.graphics.ColorFilter f) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private Drawable topBorderDrawable() {
        return new Drawable() {
            private final android.graphics.Paint p = new android.graphics.Paint();
            @Override public void draw(android.graphics.Canvas c) {
                p.setColor(th.divider);
                p.setStrokeWidth(u(1));
                c.drawLine(0, 0, getBounds().right, 0, p);
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(android.graphics.ColorFilter f) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private void addGridRow(LinearLayout grid, View left, View right) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lpL = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lpL.setMargins(0, 0, u(6), u(6));
        LinearLayout.LayoutParams lpR = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lpR.setMargins(u(6), 0, 0, u(6));
        row.addView(left, lpL);
        row.addView(right, lpR);
        grid.addView(row);
    }

    private View vSpacer() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, 0, 1f));
        return v;
    }

    private View tempRow(String k, TextView val) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(u(14), u(6), u(14), u(6));
        b.setBackground(round(th.box, 10, th.boxBorder, 1));
        b.addView(txt(k, 15.5f, th.muted, true), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        b.addView(val);
        return b;
    }

    private View statChip(String k, TextView val) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(u(12), u(6), u(12), u(6));
        c.setBackground(round(th.box, 9, th.boxBorder, 1));
        c.addView(txt(k, 15, th.muted, false), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        c.addView(val);
        return c;
    }

    private View pedalChip(String label, TextView val, boolean isBrake) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(u(12), u(5), u(12), u(6));
        c.setBackground(round(th.box, 9, th.boxBorder, 1));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(txt(label, 15, th.muted, false), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(val);
        c.addView(top);

        FrameLayout barBg = new FrameLayout(this);
        barBg.setBackground(round(th.gearBg, 2, 0, 0));
        View fill = new View(this);
        fill.setBackground(round(isBrake ? (th.light ? 0xFFD81B3C : 0xFFFF5252) : (th.light ? 0xFF1B8A4A : 0xFF00E676), 2, 0, 0));
        barBg.addView(fill, new FrameLayout.LayoutParams(0, u(4)));
        if (isBrake) brakeFill = fill; else gasFill = fill;
        c.addView(barBg, marginTop(u(5)));
        return c;
    }

    private View kpiRow(String k, TextView val) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, u(3), 0, u(3));
        r.addView(txt(k, 14.5f, th.subTxt, false), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(val);
        return r;
    }

    private TextView pill(String s) {
        TextView t = txt(s, 12, th.txt, true);
        t.setSingleLine(true);
        t.setBackground(round(th.panelSolid, 9, th.border, 1));
        t.setPadding(u(9), u(7), u(9), u(7));
        return t;
    }

    private TextView btn(String s, int style) {
        TextView b = txt(s, 12.5f, style == 0 ? Color.WHITE : (style == 2 ? th.red : th.subTxt), true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(u(11), u(8), u(11), u(8));
        if (style == 0) b.setBackground(round(th.light ? 0xFF2E7D32 : 0xFF2E7D32, 10, 0xFF43A047, 1));
        else if (style == 2) b.setBackground(round(0x1FFF5252, 10, 0x73FF5252, 1));
        else b.setBackground(round(th.box, 9, th.boxBorder, 1));
        return b;
    }

    private TextView iconBtn(String s, boolean active) {
        TextView b = txt(s, 12, active ? th.accent : th.subTxt, true);
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(u(36));
        b.setBackground(round(active ? th.accentBg : th.box, 9, active ? th.accentBorder : th.boxBorder, 1));
        b.setPadding(u(8), 0, u(8), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, u(36));
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout.LayoutParams marginEnd(int m) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, m, 0);
        return lp;
    }

    private LinearLayout.LayoutParams marginStart(int m) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(m, 0, 0, 0);
        return lp;
    }

    private LinearLayout.LayoutParams marginTop(int m) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = m;
        return lp;
    }

    private LinearLayout.LayoutParams marginBottom(int m) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = m;
        return lp;
    }

    private void updateTurnArrow(TextView tv, boolean active, boolean blinkOn) {
        if (active) {
            int col = th.light ? 0xFF1B8A4A : 0xFF69F0AE;
            tv.setTextColor(blinkOn ? col : (th.light ? 0x551B8A4A : 0x5569F0AE));
            tv.setBackground(round(blinkOn ? 0x3369F0AE : 0x1169F0AE, 12, blinkOn ? 0x8869F0AE : 0x3369F0AE, 1.5f));
        } else {
            tv.setTextColor(th.lampOffTxt);
            tv.setBackground(round(th.light ? 0x0A182230 : 0x0DFFFFFF, 12, 0, 0));
        }
    }

    private void sendLightsState(boolean en) {
        startService(new Intent(this, CanboxService.class)
                .setAction(CanboxService.ACTION_DIAG_LIGHTS)
                .putExtra(CanboxService.EXTRA_ENABLED, en));
    }

    private void updatePedalBar(View fill, int pct) {
        if (fill == null || !(fill.getParent() instanceof View)) return;
        View parent = (View) fill.getParent();
        if (!parent.isAttachedToWindow()) return;
        int w = parent.getWidth();
        if (w <= 0) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) fill.getLayoutParams();
        lp.width = Math.round(w * Math.max(0, Math.min(100, pct)) / 100.0f);
        fill.setLayoutParams(lp);
    }

    private static String fmtKm(long km) {
        String s = String.valueOf(Math.abs(km));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0) sb.append(' ');
            sb.append(s.charAt(i));
        }
        return (km < 0 ? "−" : "") + sb;
    }

    private static String fmtDuration(double sec) {
        long total = Math.round(sec);
        long h = total / 3600;
        long m = (total % 3600) / 60;
        if (h > 0) return String.format(Locale.US, "%d ч %02d мин", h, m);
        return String.format(Locale.US, "%d мин %02d с", m, total % 60);
    }

    private static String colorHex(int c) {
        return String.format(Locale.US, "#%06X", c & 0xFFFFFF);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!CanboxService.running) startCanbox();
        if (tab == TAB_DIAG) setDiagPolling(true);
        sendLightsState(tab == TAB_HOME);
        ui.post(refresher);
        IntentFilter f = new IntentFilter(CanboxService.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(stateReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(stateReceiver, f);
    }

    @Override
    protected void onPause() {
        if (tab == TAB_DIAG) setDiagPolling(false);
        sendLightsState(false);
        ui.removeCallbacks(refresher);
        try { unregisterReceiver(stateReceiver); } catch (Exception ignored) {}
        super.onPause();
    }
}
