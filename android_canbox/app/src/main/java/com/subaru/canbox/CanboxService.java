package com.subaru.canbox;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;

public final class CanboxService extends Service implements OpenPortClient.Listener, TwBridge.Listener, TpmsClient.Listener {
    public static final String ACTION_START = "com.subaru.canbox.START";
    public static final String ACTION_STOP = "com.subaru.canbox.STOP";
    public static final String ACTION_OVERLAY = "com.subaru.canbox.OVERLAY";
    public static final String ACTION_USB_PERMISSION = "com.subaru.canbox.USB_PERMISSION";
    public static final String ACTION_TPMS_USB_PERMISSION = "com.subaru.canbox.TPMS_USB_PERMISSION";
    public static final String ACTION_RESET_TRIP = "com.subaru.canbox.RESET_TRIP";
    public static final String ACTION_LOG_TOGGLE = "com.subaru.canbox.LOG_TOGGLE";
    public static final String ACTION_SET_TANK = "com.subaru.canbox.SET_TANK";
    public static final String ACTION_TW_TOGGLE = "com.subaru.canbox.TW_TOGGLE";
    public static final String ACTION_TW_TEST = "com.subaru.canbox.TW_TEST";
    public static final String ACTION_STATE_CHANGED = "com.subaru.canbox.STATE_CHANGED";
    public static final String ACTION_SET_OVERLAY_ENABLED = "com.subaru.canbox.SET_OVERLAY_ENABLED";
    public static final String ACTION_SET_ODOMETER = "com.subaru.canbox.SET_ODOMETER";
    public static final String ACTION_SET_TO_WARN = "com.subaru.canbox.SET_TO_WARN";
    public static final String ACTION_SET_CRUISE_MODE = "com.subaru.canbox.SET_CRUISE_MODE";
    public static final String ACTION_CALIBRATE_REVERSE = "com.subaru.canbox.CALIBRATE_REVERSE";
    public static final String ACTION_DIAG_POLL = "com.subaru.canbox.DIAG_POLL";
    public static final String ACTION_DIAG_READ_DTCS = "com.subaru.canbox.DIAG_READ_DTCS";
    public static final String ACTION_DIAG_CLEAR_DTCS = "com.subaru.canbox.DIAG_CLEAR_DTCS";
    public static final String ACTION_DIAG_FREEZE = "com.subaru.canbox.DIAG_FREEZE";
    public static final String ACTION_DIAG_LIGHTS = "com.subaru.canbox.DIAG_LIGHTS";
    public static final String ACTION_SPEEDCAM_UPDATE = "com.subaru.canbox.SPEEDCAM_UPDATE";
    public static final String ACTION_SET_SPEEDCAM_URL = "com.subaru.canbox.SET_SPEEDCAM_URL";
    public static final String ACTION_SET_SPEEDCAM_ANTIRADAR = "com.subaru.canbox.SET_SPEEDCAM_ANTIRADAR";
    public static final String ACTION_SPEEDCAM_IMPORT = "com.subaru.canbox.SPEEDCAM_IMPORT";
    public static final String ACTION_SPEEDCAM_TEST = "com.subaru.canbox.SPEEDCAM_TEST";
    public static final String ACTION_LOG_148 = "com.subaru.canbox.LOG_148";
    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_TANK_L = "tank_l";
    public static final String EXTRA_VALUE = "value";
    public static final String EXTRA_WHICH = "which";
    public static final String EXTRA_ENABLED = "enabled";
    public static final String EXTRA_TEST = "test";
    public static final CarState STATE = new CarState();
    public static final DtcDictionary DTC_DICT = new DtcDictionary();
    private static volatile OpenPortClient activeClient = null;
    public static final Ssm4Client DIAG = new Ssm4Client((id, data, len) -> {
        OpenPortClient c = activeClient;
        if (c != null) c.sendCanFrame(id, data, len);
    });

    static {
        DIAG.setLogSink(msg -> STATE.logEvent(msg));
    }

    public static volatile boolean overlayRequested = false;
    public static volatile boolean mainTabLights = false;
    public static volatile int maintenanceDueCount = 0;
    public static volatile int toWarnKm = 500;
    public static volatile boolean running = false;
    public static volatile boolean logging = false;
    public static volatile long loggedFrames = 0;
    public static volatile String logPath = "";
    public static volatile boolean reverseLinesEnabled = true;
    public static volatile boolean climatePopupEnabled = true;
    public static volatile boolean cruiseSpeedMode = true;
    public static volatile boolean testingReverse = false;
    public static volatile String speedcamInfo = "SpeedCam: база не загружена";
    public static volatile boolean scAntiradar = false;
    private static volatile float testWheelDeg = 0f;
    private static volatile boolean testingDoors = false;
    private static volatile int testDoorMask = 0;

    private static final String PREFS = "canbox_prefs";
    private static final int LOG_QUEUE_CAP = 16384;

    private UsbManager usbManager;
    private OpenPortClient client;
    private Thread worker;
    private TpmsClient tpmsClient;
    private Thread tpmsWorker;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private OverlayView overlay;
    private boolean overlayAdded = false;

    private ReverseLinesView reverseLines;
    private WindowManager.LayoutParams reverseLp;
    private boolean reverseAdded = false;
    private final ReverseGate reverseGate = new ReverseGate();
    private final ReverseGeometry reverseGeom = new ReverseGeometry();
    private boolean calibratingReverse = false;
    private float calibTestWheelDeg = 0f;
    private ReverseCalibPanel calibPanel;
    private WindowManager.LayoutParams calibLp;
    private boolean calibPanelAdded = false;

    private ClimatePopupView climatePopup;
    private WindowManager.LayoutParams climateLp;
    private boolean climateAdded = false;
    private byte[] lastClimateUiPayload = null;

    // демо TPMS (кнопка «Тест» на вкладке TPMS): показывается на вкладке 6 с
    private static final TpmsProtocol.State demoTpms = new TpmsProtocol.State();
    private static volatile long tpmsDemoUntil = 0;

    private NoticePopupView noticePopup;
    private WindowManager.LayoutParams noticeLp;
    private boolean noticeAdded = false;

    private long lastCanFrameAt = 0;
    private long lastTripSaveAt = 0;
    private long lastDiagAt = 0;
    private long lastMaintCheckAt = 0;
    private long lastEngineRunMs = 0;

    // SpeedCam
    private final SpeedcamStore speedcams = new SpeedcamStore();
    private volatile boolean scLoaded = false;
    private long lastScTickAt = 0;
    private volatile android.location.Location lastLoc;
    private boolean locStarted = false;
    private android.media.ToneGenerator toneGen;
    private long lastScBeepAt = 0;
    private int lastScWarnIdx = -1;
    private boolean scNoBaseLogged = false;
    private boolean scNoGpsLogged = false;
    private volatile boolean scDemo = false;
    private long scDemoUntil = 0;
    private static final long SC_AUTOCHECK_MS = 7L * 24 * 3600 * 1000;
    private static final long SC_BEEP_REPEAT_MS = 5000;

    private final TwBridge tw = new TwBridge(this);

    private final ArrayBlockingQueue<String> logQueue = new ArrayBlockingQueue<>(LOG_QUEUE_CAP);
    private volatile boolean logThreadRunning = false;
    private Thread logThread;
    private long logStartMs = 0;
    private SharedPreferences prefs;

    private final Runnable hideClimateRunnable = () -> hideClimatePopup();
    private final Runnable hideNoticeRunnable = () -> hideNoticePopup();

    private final java.util.concurrent.ExecutorService diskExec = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread th = new Thread(r, "canbox-disk");
        th.setDaemon(true);
        return th;
    });
    private long lastErrLogAt = 0;

    private void logThrottled(String prefix, Throwable t) {
        long now = System.currentTimeMillis();
        if (now - lastErrLogAt > 5000) {
            lastErrLogAt = now;
            STATE.logEvent(prefix + t);
        }
    }

    private final Runnable overlayTick = new Runnable() {
        @Override
        public void run() {
            try {
                overlayTickBody();
            } catch (Throwable t) {
                STATE.logEvent("Ошибка цикла оверлея: " + t);
            }
            ui.postDelayed(this, 120);
        }
    };

    private void overlayTickBody() {
            long now = System.currentTimeMillis();
            boolean canOverlay = Settings.canDrawOverlays(CanboxService.this);
            boolean canFresh = now - lastCanFrameAt < 3000;
            boolean gearR = "R".equals(STATE.gear);
            boolean waitingR = canOverlay && reverseLinesEnabled && gearR && canFresh;
            boolean inReverse = calibratingReverse
                    || (canOverlay && reverseGate.update(reverseLinesEnabled, canFresh, gearR, testingReverse, now));

            if (inReverse) {
                if (overlayAdded && overlay != null) overlay.setVisibility(android.view.View.GONE);
                if (climateAdded) hideClimatePopup();
                if (noticeAdded) hideNoticePopup();
                if (!reverseAdded) showReverseLines();
                if (reverseAdded && reverseLines != null) {
                    float deg = calibratingReverse ? calibTestWheelDeg
                            : (testingReverse ? testWheelDeg : STATE.wheelDeg);
                    reverseLines.updateState(deg, STATE.speedKmh);
                }
            } else {
                if (reverseAdded) hideReverseLines();
                if (waitingR) {
                    if (overlayAdded && overlay != null) overlay.setVisibility(android.view.View.GONE);
                    if (climateAdded) hideClimatePopup();
                    if (noticeAdded) hideNoticePopup();
                } else {
                    if (overlayAdded && overlay != null) {
                        overlay.setVisibility(android.view.View.VISIBLE);
                        boolean connected = running && (now - lastCanFrameAt < 2500);
                        overlay.update(STATE, connected);
                    }
                }
            }

            if (running && now - lastTripSaveAt > 5000) {
                lastTripSaveAt = now;
                diskExec.execute(this::saveTrip);
            }
            if (now - lastDiagAt > 2000) {
                lastDiagAt = now;
                updateTwDiag();
            }
            if (running && now - lastMaintCheckAt > 2000) {
                lastMaintCheckAt = now;
                checkEngineStop(now);
                checkMaintenance(now);
            }
            if (now - lastScTickAt >= 1000) {
                lastScTickAt = now;
                speedcamTick(now);
            }
            DIAG.setLightsPolling((mainTabLights || overlayRequested) && !inReverse && !gearR);
            DIAG.setCruisePolling(mainTabLights && cruiseSpeedMode && !inReverse && !gearR);
            DIAG.tick(now, running && canFresh && !inReverse && !gearR);
            STATE.turnLeft = DIAG.biuLights[0];
            STATE.turnRight = DIAG.biuLights[1];
            STATE.hazard = DIAG.biuLights[2];
            STATE.brakeSwitch = DIAG.biuLights[3];
            STATE.cruiseSetSpeed = DIAG.cruiseSetSpeed;
    }

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            String act = intent.getAction();
            if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(act)) {
                UsbDevice d = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (d != null && (OpenPortClient.isOpenPort(d) || TpmsClient.isTpmsAdapter(d))) {
                    ensureWorkersStarted();
                }
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(act)) {
                UsbDevice d = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (d != null && OpenPortClient.isOpenPort(d)) {
                    STATE.status = "OpenPort отключён";
                    synchronized (CanboxService.this) {
                        if (client != null) client.close();
                    }
                }
                if (d != null && TpmsClient.isTpmsAdapter(d)) {
                    STATE.tpms.status = "TPMS адаптер отключён";
                    synchronized (CanboxService.this) {
                        if (tpmsClient != null) tpmsClient.close();
                    }
                }
            } else if (ACTION_USB_PERMISSION.equals(act)) {
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                STATE.status = granted ? "Разрешение USB получено" : "В разрешении USB отказано";
            } else if (ACTION_TPMS_USB_PERMISSION.equals(act)) {
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                STATE.tpms.status = granted ? "Разрешение TPMS USB получено" : "В разрешении TPMS USB отказано";
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        usbManager = (UsbManager) getSystemService(USB_SERVICE);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        STATE.tankLiters = prefs.getFloat("tank_l", 55.0f);
        STATE.tripDistKm = prefs.getFloat("trip_dist", 0f);
        STATE.tripFuelL = prefs.getFloat("trip_fuel", 0f);
        STATE.lastAvgL100 = prefs.getFloat("last_avg", 0f);
        reverseLinesEnabled = prefs.getBoolean("ui_reverse_lines", true);
        climatePopupEnabled = prefs.getBoolean("ui_climate_popup", true);
        cruiseSpeedMode = prefs.getBoolean("ui_cruise_speed", true);
        scAntiradar = prefs.getBoolean("sc_antiradar", false);
        overlayRequested = prefs.getBoolean("overlay_enabled", false);
        toWarnKm = prefs.getInt("to_warn_km", 500);
        STATE.totalOdometerKm = prefs.getFloat("odometer_base_km", 0f) + prefs.getFloat("odometer_acc_km", 0f);
        STATE.totalMotohours = prefs.getFloat("motohours_total", 0f);
        reverseGeom.copyFrom(ReverseGeometry.decode(prefs.getString("reverse_geom_v1", null)));
        logPath = new File(getExternalFilesDir(null), "can_drive_log.csv").getAbsolutePath();
        try {
            DTC_DICT.load(getAssets().open("dtc_ru.csv"));
        } catch (Exception ignored) {}

        loadSpeedcamBase();
        startLocation();
        if (!prefs.getString("sc_url", "").isEmpty()
                && System.currentTimeMillis() - prefs.getLong("sc_last_check", 0) > SC_AUTOCHECK_MS) {
            diskExec.execute(this::downloadSpeedcamBase);
        }

        tw.start();
        STATE.logEvent("Сервис запущен");

        String ch = "canbox";
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(ch, "Subaru CAN", NotificationManager.IMPORTANCE_LOW));
        }
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, ch)
                .setContentTitle("Subaru CAN-box + TPMS")
                .setContentText("CAN OpenPort + TPMS по USB OTG")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(pi)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(1, n);
        }

        IntentFilter f = new IntentFilter();
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        f.addAction(ACTION_USB_PERMISSION);
        f.addAction(ACTION_TPMS_USB_PERMISSION);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(usbReceiver, f, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(usbReceiver, f);
        }
        ui.post(overlayTick);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String act = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(act)) {
            stopAll();
            return START_NOT_STICKY;
        }
        if (ACTION_OVERLAY.equals(act)) {
            overlayRequested = !overlayRequested;
            prefs.edit().putBoolean("overlay_enabled", overlayRequested).apply();
            syncOverlay();
            return START_STICKY;
        }
        if (ACTION_SET_OVERLAY_ENABLED.equals(act)) {
            overlayRequested = intent.getBooleanExtra(EXTRA_ENABLED, false);
            prefs.edit().putBoolean("overlay_enabled", overlayRequested).apply();
            syncOverlay();
            notifyStateChanged();
            return START_STICKY;
        }
        if (ACTION_SET_CRUISE_MODE.equals(act)) {
            cruiseSpeedMode = intent.getBooleanExtra(EXTRA_ENABLED, true);
            prefs.edit().putBoolean("ui_cruise_speed", cruiseSpeedMode).apply();
            notifyStateChanged();
            return START_STICKY;
        }
        if (ACTION_SET_ODOMETER.equals(act)) {
            float base = intent.getFloatExtra(EXTRA_VALUE, 0f);
            if (base >= 0f && base < 2000000f) {
                double acc = STATE.totalOdometerKm - prefs.getFloat("odometer_base_km", 0f);
                if (acc < 0) acc = 0;
                STATE.totalOdometerKm = base + acc;
                prefs.edit().putFloat("odometer_base_km", base).putFloat("odometer_acc_km", (float) acc).apply();
                STATE.logEvent(String.format(Locale.US, "Базовый одометр установлен: %.0f км", base));
                notifyStateChanged();
            }
            return START_STICKY;
        }
        if (ACTION_SET_TO_WARN.equals(act)) {
            int w = intent.getIntExtra(EXTRA_VALUE, 500);
            if (w >= 50 && w <= 10000) {
                toWarnKm = w;
                prefs.edit().putInt("to_warn_km", w).apply();
                notifyStateChanged();
            }
            return START_STICKY;
        }
        if (ACTION_STATE_CHANGED.equals(act)) {
            applyThemeToOverlays();
            notifyStateChanged();
            return START_STICKY;
        }
        if (ACTION_RESET_TRIP.equals(act)) {
            archiveCurrentTrip("сброс пользователем");
            STATE.resetTrip();
            STATE.logEvent("Поездка сброшена пользователем");
            saveTrip();
            notifyStateChanged();
            return START_STICKY;
        }
        if (ACTION_SET_TANK.equals(act)) {
            float v = intent.getFloatExtra(EXTRA_TANK_L, 55.0f);
            if (v >= 20f && v <= 120f) {
                STATE.tankLiters = v;
                prefs.edit().putFloat("tank_l", v).apply();
                notifyStateChanged();
            }
            return START_STICKY;
        }
        if (ACTION_TW_TOGGLE.equals(act)) {
            String which = intent.getStringExtra(EXTRA_WHICH);
            boolean en = intent.getBooleanExtra(EXTRA_ENABLED, true);
            if ("steer".equals(which)) {
                reverseLinesEnabled = en;
                prefs.edit().putBoolean("ui_reverse_lines", en).apply();
            } else if ("climate".equals(which)) {
                climatePopupEnabled = en;
                prefs.edit().putBoolean("ui_climate_popup", en).apply();
                if (!en) ui.post(this::hideClimatePopup);
            }
            notifyStateChanged();
            return START_STICKY;
        }
        if (ACTION_TW_TEST.equals(act)) {
            String test = intent.getStringExtra(EXTRA_TEST);
            if (test != null) {
                if ("steer".equals(test)) {
                    new Thread(this::runReverseTest, "rev-test").start();
                } else if ("climate".equals(test)) {
                    ui.post(() -> {
                        lastClimateUiPayload = null;
                        maybeShowClimatePopup(true);
                    });
                } else if ("tpms".equals(test)) {
                    ui.post(this::runTpmsTest);
                }
            }
            return START_STICKY;
        }
        if (ACTION_LOG_TOGGLE.equals(act)) {
            if (logging) stopLogging();
            else startLogging();
            return START_STICKY;
        }
        if (ACTION_CALIBRATE_REVERSE.equals(act)) {
            ui.post(this::startReverseCalibration);
            return START_STICKY;
        }
        if (ACTION_DIAG_POLL.equals(act)) {
            DIAG.setPolling(intent.getBooleanExtra(EXTRA_ENABLED, false));
            return START_STICKY;
        }
        if (ACTION_DIAG_LIGHTS.equals(act)) {
            mainTabLights = intent.getBooleanExtra(EXTRA_ENABLED, false);
            return START_STICKY;
        }
        if (ACTION_SPEEDCAM_UPDATE.equals(act)) {
            diskExec.execute(this::downloadSpeedcamBase);
            return START_STICKY;
        }
        if (ACTION_SPEEDCAM_IMPORT.equals(act)) {
            String uri = intent.getStringExtra(EXTRA_URI);
            if (uri != null) {
                android.net.Uri u = android.net.Uri.parse(uri);
                diskExec.execute(() -> importSpeedcamBase(u));
            }
            return START_STICKY;
        }
        if (ACTION_SPEEDCAM_TEST.equals(act)) {
            scDemo = true;
            scDemoUntil = System.currentTimeMillis() + 6000;
            CarState s = STATE;
            s.scActive = true;
            s.scLimit = 60;
            s.scDistM = 320;
            s.scExceed = Math.max(1, Math.round(s.speedKmh > 60 ? s.speedKmh - 60 : 12));
            s.scType = 1;
            s.logEvent("SpeedCam: тест — знак 60, 320 м, превышение (6 с)");
            beep();
            notifyStateChanged();
            return START_STICKY;
        }
        if (ACTION_SET_SPEEDCAM_ANTIRADAR.equals(act)) {
            scAntiradar = intent.getBooleanExtra(EXTRA_ENABLED, false);
            prefs.edit().putBoolean("sc_antiradar", scAntiradar).apply();
            STATE.logEvent("SpeedCam: антирадар-режим " + (scAntiradar ? "ВКЛ (предупреждение о любой камере)" : "ВЫКЛ"));
            notifyStateChanged();
            return START_STICKY;
        }
        if (ACTION_SET_SPEEDCAM_URL.equals(act)) {
            String url = intent.getStringExtra(EXTRA_VALUE);
            if (url != null) {
                String u = url.trim();
                prefs.edit().putString("sc_url", u).apply();
                STATE.logEvent("SpeedCam: URL базы сохранён (" + u + ")");
                if (u.startsWith("http://")) {
                    STATE.logEvent("SpeedCam: внимание — http:// блокируется Android 9+ (cleartext), используйте https://");
                }
                notifyStateChanged();
            }
            return START_STICKY;
        }
        if (ACTION_LOG_148.equals(act)) {
            CarState.log148UntilMs = System.currentTimeMillis() + 60000;
            STATE.logEvent("Лог селектора 0x148 включён на 60 с (пишутся только изменения байт)");
            return START_STICKY;
        }
        if (ACTION_DIAG_READ_DTCS.equals(act)) {
            DIAG.requestReadDtcs();
            STATE.logEvent("Диагностика: запрошено чтение ошибок ЭБУ и CVT");
            return START_STICKY;
        }
        if (ACTION_DIAG_CLEAR_DTCS.equals(act)) {
            if (STATE.speedKmh < 1.0f) {
                DIAG.requestClearDtcs();
                STATE.logEvent("Диагностика: запрошен сброс ошибок ЭБУ и CVT");
            } else {
                STATE.status = "Сброс ошибок доступен только на месте";
            }
            return START_STICKY;
        }
        if (ACTION_DIAG_FREEZE.equals(act)) {
            int idx = intent.getIntExtra(EXTRA_VALUE, -1);
            java.util.List<Ssm4Client.DtcEntry> list = DIAG.getDtcs();
            if (idx >= 0 && idx < list.size()) {
                DIAG.requestFreezeFrame(list.get(idx));
            }
            return START_STICKY;
        }
        ensureWorkersStarted();
        startLocation();
        syncOverlay();
        return START_STICKY;
    }

    private synchronized void ensureWorkersStarted() {
        if (running) return;
        running = true;
        STATE.status = "Запуск...";
        worker = new Thread(this::connectionLoop, "op2-worker");
        worker.start();
        tpmsWorker = new Thread(this::tpmsConnectionLoop, "tpms-worker");
        tpmsWorker.start();
    }

    private void runReverseTest() {
        if (testingReverse) return;
        testingReverse = true;
        for (int s = 3; s > 0; s--) {
            STATE.status = "Тест линий ЗХ через " + s + " с (можно включить R)...";
            notifyStateChanged();
            sleep(1000);
        }
        for (int i = 0; i <= 50; i++) {
            testWheelDeg = -250.0f + i * 10.0f;
            sleep(60);
        }
        for (int i = 0; i <= 50; i++) {
            testWheelDeg = 250.0f - i * 10.0f;
            sleep(60);
        }
        testWheelDeg = 0f;
        testingReverse = false;
        STATE.status = "Тест линий ЗХ завершён";
        notifyStateChanged();
    }




    private void runTpmsTest() {
        demoTpms.resetWheels();
        demoTpms.wheels[0].seen = true;
        demoTpms.wheels[0].kpa = 230;
        demoTpms.wheels[0].tempC = 24;
        demoTpms.wheels[1].seen = true;
        demoTpms.wheels[1].kpa = 230;
        demoTpms.wheels[1].tempC = 25;
        demoTpms.wheels[2].seen = true;
        demoTpms.wheels[2].kpa = 220;
        demoTpms.wheels[2].tempC = 23;
        demoTpms.wheels[3].seen = true;
        demoTpms.wheels[3].kpa = 158;
        demoTpms.wheels[3].tempC = 24;
        tpmsDemoUntil = System.currentTimeMillis() + 6000;
        STATE.logEvent("TPMS: демо-режим (6 с) — вкладка TPMS, кнопка моргает красным");
    }

    /** Демо-состояние TPMS для вкладки (null — демо неактивно). */
    public static TpmsProtocol.State tpmsDemoState() {
        return System.currentTimeMillis() < tpmsDemoUntil ? demoTpms : null;
    }




    private void showReverseLines() {
        if (reverseLines == null) {
            reverseLines = new ReverseLinesView(this);
            reverseLp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            reverseLp.gravity = Gravity.TOP | Gravity.START;
            reverseLp.x = 0;
            reverseLp.y = 0;
        }
        reverseLines.setGeometry(reverseGeom);
        try {
            wm.addView(reverseLines, reverseLp);
            reverseAdded = true;
        } catch (Exception e) {
            STATE.status = "Ошибка оверлея ЗХ: " + e.getMessage();
        }
    }

    private void hideReverseLines() {
        if (reverseAdded && reverseLines != null) {
            try { wm.removeView(reverseLines); } catch (Exception ignored) {}
            reverseAdded = false;
        }
    }

    private void startReverseCalibration() {
        if (!Settings.canDrawOverlays(this)) {
            STATE.status = "Нет разрешения на показ поверх других окон";
            return;
        }
        if (calibratingReverse) return;
        testingReverse = false;
        calibratingReverse = true;
        calibTestWheelDeg = 0f;
        reverseGate.reset();
        showReverseLines();
        if (reverseLines != null) reverseLines.setCalibrationMode(true);

        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        calibPanel = new ReverseCalibPanel(this, reverseGeom, new ReverseCalibPanel.Listener() {
            @Override public void onPreview(ReverseGeometry g, float testWheelDeg) {
                reverseGeom.copyFrom(g);
                if (reverseLines != null) reverseLines.setGeometry(reverseGeom);
                calibTestWheelDeg = testWheelDeg;
            }

            @Override public void onSave(ReverseGeometry g) {
                reverseGeom.copyFrom(g);
                prefs.edit().putString("reverse_geom_v1", reverseGeom.encode()).apply();
                STATE.logEvent("Калибровка линий ЗХ сохранена");
                STATE.status = "Калибровка линий ЗХ сохранена";
                stopReverseCalibration();
                notifyStateChanged();
            }

            @Override public void onCancel() {
                reverseGeom.copyFrom(ReverseGeometry.decode(prefs.getString("reverse_geom_v1", null)));
                stopReverseCalibration();
                notifyStateChanged();
            }
        });
        calibLp = new WindowManager.LayoutParams(
                (int) (dm.widthPixels * 0.36f),
                (int) (dm.heightPixels * 0.90f),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        calibLp.gravity = Gravity.TOP | Gravity.START;
        calibLp.x = (int) (dm.widthPixels * 0.02f);
        calibLp.y = (int) (dm.heightPixels * 0.05f);
        try {
            wm.addView(calibPanel, calibLp);
            calibPanelAdded = true;
        } catch (Exception e) {
            STATE.status = "Ошибка панели калибровки: " + e.getMessage();
            stopReverseCalibration();
        }
    }

    private void stopReverseCalibration() {
        calibratingReverse = false;
        calibTestWheelDeg = 0f;
        if (reverseLines != null) {
            reverseLines.setCalibrationMode(false);
            reverseLines.setGeometry(reverseGeom);
        }
        if (calibPanelAdded && calibPanel != null) {
            try { wm.removeView(calibPanel); } catch (Exception ignored) {}
            calibPanelAdded = false;
        }
        calibPanel = null;
        reverseGate.reset();
    }

    private void maybeShowClimatePopup(boolean force) {
        if (!Settings.canDrawOverlays(this) || !climatePopupEnabled || "R".equals(STATE.gear)) return;
        if (STATE.tempLRaw < 0) {
            if (force) STATE.status = "Нет данных климата (0x281)";
            return;
        }
        byte[] cur = TwProtocol.climatePacket(STATE.acOn, STATE.recirc, STATE.dual, STATE.acMax,
                STATE.acRear, STATE.fanSpeed, STATE.climateModeBits, STATE.tempLRaw, STATE.tempRRaw,
                true, false, STATE.autoMode);
        if (!force && java.util.Arrays.equals(cur, lastClimateUiPayload)) return;
        lastClimateUiPayload = cur;

        if (climatePopup == null) {
            climatePopup = new ClimatePopupView(this);
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int[] size = ClimatePopupStyle.popupSize(dm.widthPixels, dm.heightPixels);
            climateLp = new WindowManager.LayoutParams(
                    size[0],
                    size[1],
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            climateLp.gravity = Gravity.CENTER;
        }
        climatePopup.updateState(STATE);
        try {
            if (!climateAdded) {
                wm.addView(climatePopup, climateLp);
                climateAdded = true;
            }
            ui.removeCallbacks(hideClimateRunnable);
            ui.postDelayed(hideClimateRunnable, 3500);
        } catch (Exception e) {
            STATE.status = "Ошибка попапа климата: " + e.getMessage();
        }
    }

    private void hideClimatePopup() {
        ui.removeCallbacks(hideClimateRunnable);
        if (climateAdded && climatePopup != null) {
            try { wm.removeView(climatePopup); } catch (Exception ignored) {}
            climateAdded = false;
        }
    }

    private void connectionLoop() {
        while (running) {
            UsbDevice dev = findDevice();
            if (dev == null) {
                STATE.status = "OpenPort 2.0 не найден в USB";
                sleep(1500);
                continue;
            }
            if (!usbManager.hasPermission(dev)) {
                STATE.status = "Запрос разрешения USB...";
                requestUsbPermission(dev);
                sleep(2500);
                continue;
            }
            OpenPortClient c = new OpenPortClient(usbManager, this);
            synchronized (this) { client = c; }
            activeClient = c;
            try {
                STATE.status = "Подключение к OpenPort...";
                c.open(dev);
                STATE.status = "CAN 500 кбит/с активен";
                STATE.logEvent("OpenPort подключён (" + STATE.firmware + "), CAN 500 кбит/с активен");
                lastCanFrameAt = System.currentTimeMillis();
                c.startReadLoop();
            } catch (Exception e) {
                if (running) STATE.status = "Ошибка: " + e.getMessage();
            } finally {
                c.close();
                synchronized (this) { if (client == c) client = null; }
                if (activeClient == c) activeClient = null;
            }
            if (running) sleep(1500);
        }
        STATE.status = "Остановлено";
    }

    private UsbDevice findDevice() {
        for (UsbDevice d : usbManager.getDeviceList().values()) {
            if (OpenPortClient.isOpenPort(d)) return d;
        }
        return null;
    }

    private void tpmsConnectionLoop() {
        long lastPermReq = 0;
        while (running) {
            UsbDevice dev = findTpmsDevice();
            if (dev == null) {
                if (STATE.tpms.usbConnected) STATE.logEvent("TPMS адаптер пропал из USB");
                STATE.tpms.usbConnected = false;
                STATE.tpms.status = "TPMS: адаптер не найден в USB";
                sleep(2000);
                continue;
            }
            if (!usbManager.hasPermission(dev)) {
                STATE.tpms.status = "TPMS: запрос разрешения USB...";
                long now = System.currentTimeMillis();
                if (now - lastPermReq > 10000) {
                    lastPermReq = now;
                    STATE.logEvent("TPMS: запрос разрешения USB");
                    requestTpmsUsbPermission(dev);
                }
                sleep(2000);
                continue;
            }
            TpmsClient c = new TpmsClient(usbManager, STATE.tpms, this);
            synchronized (this) { tpmsClient = c; }
            try {
                STATE.tpms.status = "TPMS: подключение...";
                c.open(dev);
                STATE.logEvent("TPMS приёмник " + STATE.tpms.chip + " подключён (19200 8N1)");
                c.startReadLoop();
            } catch (Exception e) {
                if (running) {
                    STATE.tpms.status = "TPMS ошибка: " + e.getMessage();
                    STATE.logEvent("TPMS ошибка: " + e.getMessage());
                }
            } finally {
                c.close();
                synchronized (this) { if (tpmsClient == c) tpmsClient = null; }
            }
            if (running) sleep(2000);
        }
    }

    private UsbDevice findTpmsDevice() {
        for (UsbDevice d : usbManager.getDeviceList().values()) {
            if (TpmsClient.isTpmsAdapter(d)) return d;
        }
        return null;
    }

    private void requestTpmsUsbPermission(UsbDevice dev) {
        Intent i = new Intent(ACTION_TPMS_USB_PERMISSION).setPackage(getPackageName());
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        else flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(this, 1, i, flags);
        usbManager.requestPermission(dev, pi);
    }

    private void requestUsbPermission(UsbDevice dev) {
        Intent i = new Intent(ACTION_USB_PERMISSION).setPackage(getPackageName());
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        else flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(this, 0, i, flags);
        usbManager.requestPermission(dev, pi);
    }

    public void syncOverlay() {
        ui.post(() -> {
            applyThemeToOverlays();
            if (overlayRequested && Settings.canDrawOverlays(this)) {
                if (!overlayAdded) {
                    if (overlay == null) overlay = new OverlayView(this, wm);
                    overlay.setTheme(UiTheme.get(this));
                    try {
                        wm.addView(overlay, overlay.getLayoutParamsOverlay());
                        overlayAdded = true;
                    } catch (Exception ignored) {}
                }
            } else if (overlayAdded && overlay != null) {
                try { wm.removeView(overlay); } catch (Exception ignored) {}
                overlayAdded = false;
            }
        });
    }

    private void applyThemeToOverlays() {
        UiTheme t = UiTheme.get(this);
        if (overlay != null) overlay.setTheme(t);
        if (climatePopup != null) climatePopup.setTheme(t);
    }

    private void saveTrip() {
        if (prefs == null) return;
        double acc = STATE.totalOdometerKm - prefs.getFloat("odometer_base_km", 0f);
        prefs.edit()
                .putFloat("trip_dist", (float) STATE.tripDistKm)
                .putFloat("trip_fuel", (float) STATE.tripFuelL)
                .putFloat("last_avg", STATE.lastAvgL100)
                .putFloat("odometer_acc_km", (float) Math.max(0, acc))
                .putFloat("motohours_total", (float) STATE.totalMotohours)
                .apply();
    }

    private void archiveCurrentTrip(String reason) {
        if (STATE.tripDistKm >= 0.3 && STATE.tripFuelL > 0) {
            TripHistory.addTrip(this, STATE.tripDistKm, STATE.tripFuelL, System.currentTimeMillis());
            STATE.logEvent(String.format(Locale.US, "Поездка сохранена в историю (%s): %.1f км, %.2f л",
                    reason, STATE.tripDistKm, STATE.tripFuelL));
        }
    }

    private void checkEngineStop(long now) {
        if (STATE.rpm > 300) {
            lastEngineRunMs = now;
        } else if (lastEngineRunMs > 0 && now - lastEngineRunMs > 15000) {
            lastEngineRunMs = 0;
            if (STATE.tripDistKm >= 0.3) {
                diskExec.execute(() -> {
                    archiveCurrentTrip("остановка двигателя");
                    saveTrip();
                });
                STATE.resetTrip();
                notifyStateChanged();
            }
        }
    }

    private void checkMaintenance(long now) {
        final java.util.List<MaintenanceItem> items = MaintenanceStore.loadCached(this, 2000);
        maintenanceDueCount = MaintenanceStore.dueCount(items, STATE.totalOdometerKm, toWarnKm);
        if (items.isEmpty()) return;
        final double odo = STATE.totalOdometerKm;
        diskExec.execute(() -> {
            for (MaintenanceItem it : items) {
                int st = it.status(odo, toWarnKm);
                if (st != MaintenanceItem.OK && !it.warned) {
                    it.warned = true;
                    MaintenanceStore.update(CanboxService.this, it);
                    double rem = it.remainingKm(odo);
                    String msg = st == MaintenanceItem.OVERDUE
                            ? String.format(Locale.US, "%s: просрочено на %.0f км", it.title, -rem)
                            : String.format(Locale.US, "%s: осталось %.0f км", it.title, rem);
                    STATE.logEvent("ТО: " + msg);
                    boolean overdue = st == MaintenanceItem.OVERDUE;
                    String title = overdue ? "⚠ ТО ПРОСРОЧЕНО" : "⚠ СКОРО ТЕХОБСЛУЖИВАНИЕ";
                    ui.post(() -> {
                        showNotice(title, msg, overdue);
                        notifyStateChanged();
                    });
                }
            }
        });
    }

    private void showNotice(String title, String msg, boolean overdue) {
        if (!Settings.canDrawOverlays(this) || "R".equals(STATE.gear)) return;
        ui.post(() -> {
            if (noticePopup == null) {
                noticePopup = new NoticePopupView(this);
                android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                noticeLp = new WindowManager.LayoutParams(
                        (int) (dm.widthPixels * 0.52f),
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                        PixelFormat.TRANSLUCENT);
                noticeLp.gravity = Gravity.CENTER;
            }
            noticePopup.show(title, msg, overdue);
            try {
                if (!noticeAdded) {
                    wm.addView(noticePopup, noticeLp);
                    noticeAdded = true;
                }
                ui.removeCallbacks(hideNoticeRunnable);
                ui.postDelayed(hideNoticeRunnable, 6000);
            } catch (Exception ignored) {}
        });
    }

    private void hideNoticePopup() {
        ui.removeCallbacks(hideNoticeRunnable);
        if (noticeAdded && noticePopup != null) {
            try { wm.removeView(noticePopup); } catch (Exception ignored) {}
            noticeAdded = false;
        }
    }

    private synchronized void startLogging() {
        if (logging) return;
        File f = new File(getExternalFilesDir(null), "can_drive_log.csv");
        logPath = f.getAbsolutePath();
        loggedFrames = 0;
        logQueue.clear();
        logStartMs = System.currentTimeMillis();
        logThreadRunning = true;
        logThread = new Thread(() -> {
            try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(
                    new FileOutputStream(f, false), StandardCharsets.US_ASCII), 32768)) {
                w.write("t_ms,id_hex,dlc,data_hex\n");
                StringBuilder batch = new StringBuilder(8192);
                long lastFlush = System.currentTimeMillis();
                while (logThreadRunning || !logQueue.isEmpty()) {
                    String line = logQueue.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS);
                    if (line != null) batch.append(line).append('\n');
                    long now = System.currentTimeMillis();
                    if (batch.length() > 16384 || (batch.length() > 0 && now - lastFlush >= 500)) {
                        w.write(batch.toString());
                        w.flush();
                        batch.setLength(0);
                        lastFlush = now;
                    }
                }
                if (batch.length() > 0) w.write(batch.toString());
                w.flush();
            } catch (Exception e) {
                STATE.status = "Ошибка записи лога: " + e.getMessage();
            }
        }, "can-csv-logger");
        logThread.start();
        logging = true;
        STATE.status = "Запись CAN-лога: " + logPath;
        STATE.logEvent("Начата запись CAN-лога в CSV");
        notifyStateChanged();
    }

    private synchronized void stopLogging() {
        if (!logging) return;
        logging = false;
        logThreadRunning = false;
        if (logThread != null) {
            try { logThread.join(2000); } catch (InterruptedException ignored) {}
            logThread = null;
        }
        STATE.status = String.format(Locale.US, "Лог сохранён (%d кадров): %s", loggedFrames, logPath);
        STATE.logEvent(String.format(Locale.US, "Запись CAN-лога остановлена (%d кадров)", loggedFrames));
        notifyStateChanged();
    }

    private void notifyStateChanged() {
        Intent i = new Intent(ACTION_STATE_CHANGED).setPackage(getPackageName());
        sendBroadcast(i);
    }

    private void stopAll() {
        running = false;
        if (logging) stopLogging();
        saveTrip();
        synchronized (this) {
            if (client != null) client.close();
            if (tpmsClient != null) tpmsClient.close();
        }
        overlayRequested = false;
        syncOverlay();
        ui.post(() -> {
            stopReverseCalibration();
            hideReverseLines();
            hideClimatePopup();
            hideNoticePopup();
        });
        stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        running = false;
        if (logging) stopLogging();
        saveTrip();
        tw.close();
        diskExec.shutdown();
        if (locStarted) {
            try {
                android.location.LocationManager lm = (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
                if (lm != null) lm.removeUpdates(locListener);
            } catch (Exception ignored) {}
            locStarted = false;
        }
        if (toneGen != null) {
            try { toneGen.release(); } catch (Exception ignored) {}
            toneGen = null;
        }
        ui.removeCallbacks(overlayTick);
        ui.removeCallbacks(hideClimateRunnable);
        ui.removeCallbacks(hideNoticeRunnable);
        try { unregisterReceiver(usbReceiver); } catch (Exception ignored) {}
        synchronized (this) {
            if (client != null) client.close();
            if (tpmsClient != null) tpmsClient.close();
        }
        if (overlayAdded && overlay != null) {
            try { wm.removeView(overlay); } catch (Exception ignored) {}
            overlayAdded = false;
        }
        stopReverseCalibration();
        reverseGate.reset();
        hideReverseLines();
        hideClimatePopup();
        hideNoticePopup();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onStatus(String status) { STATE.status = status; }
    @Override public void onFirmware(String fw) { STATE.firmware = fw; }
    @Override public void onVbatt(int mv) { STATE.vbattMv = mv; }
    @Override public void onTxIdle() { DIAG.onTxIdle(); }
    @Override public void onTxError(String error) {
        DIAG.onTxError(error);
        STATE.logEvent("CAN TX: " + error);
    }
    @Override public void onCanFrame(int id, byte[] data, int len) {
        long now = System.currentTimeMillis();
        lastCanFrameAt = now;
        STATE.onFrame(id, data, len);
        try {
            DIAG.onCanFrame(id, data, len, now);
        } catch (Throwable t) {
            logThrottled("Ошибка обработки диагностики: ", t);
        }
        if (id == 0x281 && climatePopupEnabled) {
            ui.post(() -> maybeShowClimatePopup(false));
        }

        if (logging) {
            StringBuilder sb = new StringBuilder(40);
            sb.append(now - logStartMs).append(',');
            if (id > 0xFF) sb.append(HEX[(id >> 8) & 0xF]);
            sb.append(HEX[(id >> 4) & 0xF]).append(HEX[id & 0xF]).append(',').append(len).append(',');
            for (int i = 0; i < len; i++) {
                if (i > 0) sb.append(' ');
                int b = data[i] & 0xFF;
                sb.append(HEX[b >> 4]).append(HEX[b & 0xF]);
            }
            if (!logQueue.offer(sb.toString())) {
                STATE.status = "Переполнен буфер записи лога";
            } else {
                loggedFrames++;
            }
        }
    }

    @Override public void onTpmsLog(String msg) {
        STATE.logEvent(msg);
    }

    @Override public boolean isVehicleActive() {
        return STATE.rpm > 300 || STATE.speedKmh > 3.0f;
    }

    private boolean loggedSpareFrame = false;

    @Override public void onTpmsFrame(byte[] frame) {
        if (frame != null && frame.length == 10 && (frame[3] & 0xFF) == TpmsProtocol.ID_SPARE) {
            if (!loggedSpareFrame) {
                loggedSpareFrame = true;
                STATE.logEvent("TPMS: служебный кадр ID=0x05 игнорируется (датчика запаски в комплектации нет)");
            }
            return;
        }
        int prevSeen = STATE.tpms.seenCount();
        boolean prevHs = STATE.tpms.handshaken;
        boolean prevAlarm = STATE.tpms.hasAlarm();
        boolean ok = STATE.tpms.onFrame(frame);
        if (!ok) return;
        if (!prevHs && STATE.tpms.handshaken) STATE.logEvent("TPMS handshake OK");
        if (STATE.tpms.seenCount() > prevSeen) {
            STATE.logEvent("TPMS: получены данные колёс (" + STATE.tpms.seenCount() + "/4)");
        }
        if (!prevAlarm && STATE.tpms.hasAlarm()) {
            STATE.logEvent("TPMS ТРЕВОГА: " + STATE.tpms.compactLine());
        }
    }

    @Override public void onTwStatus(String status) {
        STATE.twStatus = status != null && !status.isEmpty() ? status : "Отключена";
    }

    @Override public void onTwMcu(String info) {
        STATE.twMcu = info;
    }

    @Override public void onTwFrame(int what, int arg1, int arg2, Object obj) {}

    private void updateTwDiag() {
        STATE.twDiag = String.format(Locale.US,
                "ЗХ: %s (%s) | Климат: %s (%s) | Двери: %s (%s, маска=%02X) | %s | АКПП: %s | Руль: %+.1f°",
                reverseLinesEnabled ? "ВКЛ" : "ВЫКЛ", reverseAdded ? "экран" : "скрыт",
                climatePopupEnabled ? "ВКЛ" : "ВЫКЛ", climateAdded ? "экран" : "скрыт",
                testingDoors ? testDoorMask : STATE.doorsMask,
                STATE.tpms.compactLine(),
                STATE.gear, testingReverse ? testWheelDeg : STATE.wheelDeg);
    }

    // ---------- SpeedCam ----------

    // анонимный класс, а не лямбда: на API 23–28 методы onStatusChanged/onProvider*
    // абстрактные, лямбда дала бы AbstractMethodError (minSdk 23)
    private final android.location.LocationListener locListener = new android.location.LocationListener() {
        @Override public void onLocationChanged(android.location.Location loc) {
            if (loc != null && (!loc.hasAccuracy() || loc.getAccuracy() < 100)) lastLoc = loc;
            if (loc != null) {
                STATE.gpsSpeedKmh = loc.getSpeed() * 3.6f;
                STATE.gpsSpeedAtMs = System.currentTimeMillis();
            }
            if (loc != null && loc.hasBearing() && loc.getSpeed() > 1.0f) {
                STATE.headingDeg = loc.getBearing();
            }
        }
        @Override public void onStatusChanged(String provider, int status, android.os.Bundle extras) {}
        @Override public void onProviderEnabled(String provider) {}
        @Override public void onProviderDisabled(String provider) {}
    };

    private void startLocation() {
        if (locStarted) return;
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        try {
            android.location.LocationManager lm = (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null) return;
            android.location.Location last = lm.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER);
            if (last == null) last = lm.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER);
            if (last != null) lastLoc = last;
            lm.requestLocationUpdates(android.location.LocationManager.GPS_PROVIDER, 1000, 5f, locListener, Looper.getMainLooper());
            try {
                lm.requestLocationUpdates(android.location.LocationManager.NETWORK_PROVIDER, 1000, 10f, locListener, Looper.getMainLooper());
            } catch (Exception ignored) {}
            locStarted = true;
        } catch (Exception ignored) {}
    }

    private void loadSpeedcamBase() {
        File f = new File(getFilesDir(), "speedcam_rus.txt");
        if (!f.exists()) {
            File ext = new File(getExternalFilesDir(null), "speedcam_rus.txt");
            if (ext.exists()) f = ext;
        }
        if (!f.exists()) {
            scLoaded = false;
            speedcamInfo = "SpeedCam: файла базы нет (Настройки → обновить)";
            return;
        }
        try (FileReader fr = new FileReader(f)) {
            speedcams.load(fr);
            scLoaded = speedcams.isLoaded();
            speedcamInfo = String.format(Locale.US, "SpeedCam: %d камер%s",
                    speedcams.count(), speedcams.malformed() > 0 ? " (" + speedcams.malformed() + " строк пропущено)" : "");
            if (scLoaded) STATE.logEvent(speedcamInfo);
        } catch (Exception e) {
            scLoaded = false;
            speedcamInfo = "SpeedCam: ошибка чтения базы: " + e.getMessage();
            STATE.logEvent(speedcamInfo);
        }
    }

    private void downloadSpeedcamBase() {
        String url = prefs.getString("sc_url", "");
        if (url.isEmpty()) {
            STATE.logEvent("SpeedCam: URL базы не задан (Настройки)");
            speedcamInfo = "SpeedCam: URL базы не задан";
            notifyStateChanged();
            return;
        }
        HttpURLConnection c = null;
        try {
            STATE.logEvent("SpeedCam: проверка обновления базы…");
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(30000);
            c.setIfModifiedSince(prefs.getLong("sc_last_modified", 0));
            int code = c.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                prefs.edit().putLong("sc_last_check", System.currentTimeMillis()).apply();
                speedcamInfo = "SpeedCam: база актуальна (304)";
                STATE.logEvent(speedcamInfo);
                notifyStateChanged();
                return;
            }
            if (code != HttpURLConnection.HTTP_OK) {
                STATE.logEvent("SpeedCam: HTTP " + code);
                speedcamInfo = "SpeedCam: HTTP " + code;
                notifyStateChanged();
                return;
            }
            File tmp = new File(getFilesDir(), "speedcam_rus.txt.new");
            long total = 0;
            try (InputStream in = c.getInputStream();
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 32L * 1024 * 1024) throw new java.io.IOException("файл больше 32 МБ");
                    out.write(buf, 0, n);
                }
            }
            replaceBaseFile(tmp);
            prefs.edit().putLong("sc_last_modified", c.getLastModified())
                    .putLong("sc_last_check", System.currentTimeMillis()).apply();
            loadSpeedcamBase();
            STATE.logEvent("SpeedCam: база обновлена (" + total / 1024 + " КБ)");
            notifyStateChanged();
        } catch (Exception e) {
            STATE.logEvent("SpeedCam: ошибка загрузки: " + e.getMessage());
            speedcamInfo = "SpeedCam: ошибка загрузки";
            notifyStateChanged();
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Атомарная замена базы: dst → dst.bak, tmp → dst; при сбое откат из .bak. */
    private void replaceBaseFile(File tmp) throws java.io.IOException {
        File dst = new File(getFilesDir(), "speedcam_rus.txt");
        File bak = new File(getFilesDir(), "speedcam_rus.txt.bak");
        if (bak.exists() && !bak.delete()) throw new java.io.IOException("не удалось удалить старый .bak");
        boolean hadDst = dst.exists();
        if (hadDst && !dst.renameTo(bak)) throw new java.io.IOException("не удалось сохранить резервную копию базы");
        if (!tmp.renameTo(dst)) {
            if (hadDst && bak.exists() && !bak.renameTo(dst)) {
                throw new java.io.IOException("сбой замены базы, резервная копия не восстановлена");
            }
            throw new java.io.IOException("не удалось сохранить новый файл базы");
        }
        if (bak.exists()) bak.delete();
    }

    private void importSpeedcamBase(android.net.Uri uri) {
        File tmp = new File(getFilesDir(), "speedcam_rus.txt.new");
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new java.io.IOException("не удалось открыть файл");
            long total = 0;
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 32L * 1024 * 1024) throw new java.io.IOException("файл больше 32 МБ");
                    out.write(buf, 0, n);
                }
            }
            replaceBaseFile(tmp);
            prefs.edit().remove("sc_last_modified").apply();
            loadSpeedcamBase();
            STATE.logEvent("SpeedCam: база импортирована из файла (" + total / 1024 + " КБ)");
            notifyStateChanged();
        } catch (Exception e) {
            tmp.delete();
            STATE.logEvent("SpeedCam: ошибка импорта: " + e.getMessage());
            speedcamInfo = "SpeedCam: ошибка импорта";
            notifyStateChanged();
        }
    }

    private void speedcamTick(long now) {
        CarState s = STATE;
        if (scDemo) {
            if (now > scDemoUntil) {
                scDemo = false;
                s.scActive = false;
            } else {
                return; // тест: держим демо-состояние, не перезаписываем
            }
        }
        if (!scLoaded) {
            if (s.scActive) { s.scActive = false; lastScWarnIdx = -1; }
            if (!scNoBaseLogged) {
                scNoBaseLogged = true;
                s.logEvent("SpeedCam: база не загружена — импортируйте файл (Настройки → «Импорт базы…»)");
            }
            return;
        }
        scNoBaseLogged = false;
        if (lastLoc == null) {
            if (s.scActive) { s.scActive = false; lastScWarnIdx = -1; }
            if (!scNoGpsLogged) {
                scNoGpsLogged = true;
                s.logEvent("SpeedCam: база " + speedcams.count() + " камер, ожидание GPS-фикса…");
            }
            return;
        }
        if (scNoGpsLogged) {
            scNoGpsLogged = false;
            s.logEvent("SpeedCam: GPS-фикс получен (точность "
                    + (lastLoc.hasAccuracy() ? Math.round(lastLoc.getAccuracy()) + " м" : "?") + ")");
        }
        double bearing = (s.speedKmh > 10.0 && lastLoc.hasBearing()) ? lastLoc.getBearing() : -1;
        SpeedcamStore.Hit hit = speedcams.nearest(
                lastLoc.getLatitude(), lastLoc.getLongitude(), bearing, 700);
        boolean near = hit.index >= 0;
        boolean inZone = near && hit.distM <= SpeedcamStore.alertRadiusM(s.speedKmh);
        boolean mobile = hit.type == SpeedcamStore.TYPE_MOBILE;
        boolean noLimit = near && hit.speed <= 0;
        // антирадар-режим (scAntiradar, по умолчанию ВЫКЛ): предупреждать о любой камере
        // в зоне, включая SPEED=0; обычный режим — превышение/мобильная/без лимита
        boolean warn = SpeedcamStore.shouldWarn(scAntiradar, inZone, hit.speed, hit.type, s.speedKmh);
        s.scActive = warn;
        if (near) {
            s.scLimit = hit.speed;
            s.scDistM = (int) Math.round(hit.distM);
            s.scType = hit.type;
            s.scExceed = hit.speed > 0 ? Math.max(0, Math.round(s.speedKmh - hit.speed)) : 0;
        } else {
            s.scDistM = -1;
            s.scLimit = 0;
            s.scExceed = 0;
            s.scType = -1;
        }
        if (warn && hit.index != lastScWarnIdx) {
            lastScWarnIdx = hit.index;
            String msg = "SpeedCam: "
                    + (hit.speed > 0 ? hit.speed + " км/ч, " : "")
                    + Math.round(hit.distM) + " м, "
                    + (mobile ? "мобильная"
                    : (noLimit ? "камера (лимит неизвестен)"
                    : (s.scExceed > 0 ? "превышение +" + s.scExceed
                    : (scAntiradar ? "камера (антирадар)" : "камера"))));
            s.logEvent(msg);
            beep();
            lastScBeepAt = now;
        } else if (warn && now - lastScBeepAt >= SC_BEEP_REPEAT_MS) {
            lastScBeepAt = now;
            beep();
        }
        if (!warn && (!near || hit.index != lastScWarnIdx)) lastScWarnIdx = -1;
    }

    private void beep() {
        try {
            if (toneGen == null) {
                // STREAM_ALARM: громче и не привязан к громкости уведомлений (на магнитолах она часто 0)
                toneGen = new android.media.ToneGenerator(
                        android.media.AudioManager.STREAM_ALARM, 100);
            }
            toneGen.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 180);
            ui.postDelayed(() -> {
                try {
                    if (toneGen != null) toneGen.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 180);
                } catch (Throwable ignored) {}
            }, 240);
        } catch (Throwable ignored) {}
    }

    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
