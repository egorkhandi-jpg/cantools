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
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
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
    public static volatile boolean doorPopupEnabled = true;
    public static volatile boolean tpmsPopupEnabled = true;
    public static volatile boolean cruiseSpeedMode = true;
    public static volatile boolean testingReverse = false;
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

    private DoorPopupView doorPopup;
    private WindowManager.LayoutParams doorLp;
    private boolean doorAdded = false;
    private int lastDoorMask = -1;

    private TpmsPopupView tpmsPopup;
    private WindowManager.LayoutParams tpmsLp;
    private boolean tpmsAdded = false;
    private int lastTpmsSeen = 0;
    private boolean lastTpmsAlarm = false;
    private boolean tpmsDemoMode = false;
    private long tpmsDemoUntil = 0;
    private final TpmsProtocol.State demoTpms = new TpmsProtocol.State();

    private NoticePopupView noticePopup;
    private WindowManager.LayoutParams noticeLp;
    private boolean noticeAdded = false;

    private long lastCanFrameAt = 0;
    private long lastTripSaveAt = 0;
    private long lastDiagAt = 0;
    private long lastMaintCheckAt = 0;
    private long lastEngineRunMs = 0;

    private final TwBridge tw = new TwBridge(this);

    private final ArrayBlockingQueue<String> logQueue = new ArrayBlockingQueue<>(LOG_QUEUE_CAP);
    private volatile boolean logThreadRunning = false;
    private Thread logThread;
    private long logStartMs = 0;
    private SharedPreferences prefs;

    private final Runnable hideClimateRunnable = () -> hideClimatePopup();
    private final Runnable hideTpmsRunnable = () -> hideTpmsPopup();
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
                if (doorAdded) hideDoorPopup();
                if (tpmsAdded) hideTpmsPopup();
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
                    if (doorAdded) hideDoorPopup();
                    if (tpmsAdded) hideTpmsPopup();
                    if (noticeAdded) hideNoticePopup();
                } else {
                    if (overlayAdded && overlay != null) {
                        overlay.setVisibility(android.view.View.VISIBLE);
                        boolean connected = running && (now - lastCanFrameAt < 2500);
                        overlay.update(STATE, connected);
                    }
                    int mask = testingDoors ? testDoorMask : STATE.doorsMask;
                    if (canOverlay && doorPopupEnabled && mask != 0) {
                        if (!doorAdded || mask != lastDoorMask) showDoorPopup(mask);
                    } else if (doorAdded) {
                        hideDoorPopup();
                    }
                    updateTpmsAutoPopup(canOverlay);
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
        doorPopupEnabled = prefs.getBoolean("ui_door_popup", true);
        tpmsPopupEnabled = prefs.getBoolean("ui_tpms_popup", true);
        cruiseSpeedMode = prefs.getBoolean("ui_cruise_speed", true);
        overlayRequested = prefs.getBoolean("overlay_enabled", false);
        toWarnKm = prefs.getInt("to_warn_km", 500);
        STATE.totalOdometerKm = prefs.getFloat("odometer_base_km", 0f) + prefs.getFloat("odometer_acc_km", 0f);
        STATE.totalMotohours = prefs.getFloat("motohours_total", 0f);
        STATE.tpms.enabled = tpmsPopupEnabled;
        reverseGeom.copyFrom(ReverseGeometry.decode(prefs.getString("reverse_geom_v1", null)));
        logPath = new File(getExternalFilesDir(null), "can_drive_log.csv").getAbsolutePath();
        try {
            DTC_DICT.load(getAssets().open("dtc_ru.csv"));
        } catch (Exception ignored) {}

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
            } else if ("doors".equals(which)) {
                doorPopupEnabled = en;
                prefs.edit().putBoolean("ui_door_popup", en).apply();
                if (!en) ui.post(this::hideDoorPopup);
            } else if ("tpms".equals(which)) {
                tpmsPopupEnabled = en;
                STATE.tpms.enabled = en;
                prefs.edit().putBoolean("ui_tpms_popup", en).apply();
                if (!en) ui.post(this::hideTpmsPopup);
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
                } else if ("doors".equals(test)) {
                    new Thread(this::runDoorTest, "door-test").start();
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
        syncOverlay();
        return START_STICKY;
    }

    private synchronized void ensureWorkersStarted() {
        if (running) return;
        running = true;
        STATE.status = "Запуск...";
        STATE.tpms.enabled = tpmsPopupEnabled;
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

    private void runDoorTest() {
        if (testingDoors) return;
        testingDoors = true;
        STATE.status = "Тест дверей: передняя левая (1.5 с)...";
        notifyStateChanged();
        testDoorMask = 0x01;
        sleep(1500);
        STATE.status = "Тест дверей: передняя левая + багажник (1.5 с)...";
        notifyStateChanged();
        testDoorMask = 0x11;
        sleep(1500);
        testDoorMask = 0;
        testingDoors = false;
        STATE.status = "Тест дверей завершён";
        notifyStateChanged();
    }

    private void showDoorPopup(int mask) {
        if (doorPopup == null) {
            doorPopup = new DoorPopupView(this);
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            doorLp = new WindowManager.LayoutParams(
                    (int) (dm.widthPixels * 0.62f),
                    (int) (dm.heightPixels * 0.56f),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            doorLp.gravity = Gravity.CENTER;
        }
        doorPopup.updateDoors(mask, STATE);
        lastDoorMask = mask;
        try {
            if (!doorAdded) {
                wm.addView(doorPopup, doorLp);
                doorAdded = true;
            }
        } catch (Exception e) {
            STATE.status = "Ошибка попапа дверей: " + e.getMessage();
        }
    }

    private void hideDoorPopup() {
        if (doorAdded && doorPopup != null) {
            try { wm.removeView(doorPopup); } catch (Exception ignored) {}
            doorAdded = false;
        }
        lastDoorMask = -1;
    }

    private void runTpmsTest() {
        if (STATE.tpms.seenCount() > 0) {
            tpmsDemoMode = false;
            STATE.status = "Показ живых данных TPMS (6 с)";
            showTpmsPopup(false, 6000);
            return;
        }
        demoTpms.wheels[0].seen = true;
        demoTpms.wheels[0].kpa = 230;
        demoTpms.wheels[0].tempC = 24;
        demoTpms.wheels[0].rawBat = 30;
        demoTpms.wheels[1].seen = true;
        demoTpms.wheels[1].kpa = 230;
        demoTpms.wheels[1].tempC = 25;
        demoTpms.wheels[1].rawBat = 30;
        demoTpms.wheels[2].seen = true;
        demoTpms.wheels[2].kpa = 220;
        demoTpms.wheels[2].tempC = 23;
        demoTpms.wheels[2].rawBat = 29;
        demoTpms.wheels[3].seen = true;
        demoTpms.wheels[3].kpa = 158;
        demoTpms.wheels[3].tempC = 24;
        demoTpms.wheels[3].rawBat = 28;
        tpmsDemoMode = true;
        tpmsDemoUntil = System.currentTimeMillis() + 6000;
        STATE.status = "Демо TPMS (6 с): ЗП 1.6 бар — пример тревоги";
        showTpmsPopup(true, 6000);
    }

    private void updateTpmsAutoPopup(boolean canOverlay) {
        if (tpmsDemoMode) {
            if (System.currentTimeMillis() > tpmsDemoUntil) {
                tpmsDemoMode = false;
                hideTpmsPopup();
            } else if (tpmsPopup != null) {
                tpmsPopup.updateState(demoTpms, true);
            }
            return;
        }
        int seenNow = STATE.tpms.seenCount();
        boolean alarmNow = STATE.tpms.hasAlarm();
        if (canOverlay && tpmsPopupEnabled && !"R".equals(STATE.gear)) {
            if ((seenNow > lastTpmsSeen && seenNow > 0) || (alarmNow && !lastTpmsAlarm)) {
                showTpmsPopup(false, alarmNow ? 8000 : 6000);
            } else if (tpmsAdded && tpmsPopup != null) {
                tpmsPopup.updateState(STATE.tpms, false);
            }
        } else if (tpmsAdded && !tpmsDemoMode) {
            hideTpmsPopup();
        }
        lastTpmsSeen = seenNow;
        lastTpmsAlarm = alarmNow;
    }

    private void showTpmsPopup(boolean demo, long durationMs) {
        if (!Settings.canDrawOverlays(this) || "R".equals(STATE.gear)) return;
        if (tpmsPopup == null) {
            tpmsPopup = new TpmsPopupView(this);
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            tpmsLp = new WindowManager.LayoutParams(
                    (int) (dm.widthPixels * 0.50f),
                    (int) (dm.heightPixels * 0.65f),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            tpmsLp.gravity = Gravity.CENTER;
        }
        tpmsPopup.updateState(demo ? demoTpms : STATE.tpms, demo);
        if (!demo) {
            tpmsPopup.setCarLights(STATE.nearLights == 1, STATE.parkLights == 1, STATE.doorsMask);
        } else {
            tpmsPopup.setCarLights(false, false, 0);
        }
        try {
            if (!tpmsAdded) {
                wm.addView(tpmsPopup, tpmsLp);
                tpmsAdded = true;
            }
            ui.removeCallbacks(hideTpmsRunnable);
            ui.postDelayed(hideTpmsRunnable, durationMs);
        } catch (Exception e) {
            STATE.tpms.status = "Ошибка попапа TPMS: " + e.getMessage();
        }
    }

    private void hideTpmsPopup() {
        ui.removeCallbacks(hideTpmsRunnable);
        if (tpmsAdded && tpmsPopup != null) {
            try { wm.removeView(tpmsPopup); } catch (Exception ignored) {}
            tpmsAdded = false;
        }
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
            int cw = (int) (dm.widthPixels * 0.60f);
            climateLp = new WindowManager.LayoutParams(
                    cw,
                    (int) (cw * (352.0f / 768.0f)),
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
        if (doorPopup != null) doorPopup.setTheme(t);
        if (tpmsPopup != null) tpmsPopup.setTheme(t);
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
            hideDoorPopup();
            hideTpmsPopup();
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
        ui.removeCallbacks(overlayTick);
        ui.removeCallbacks(hideClimateRunnable);
        ui.removeCallbacks(hideTpmsRunnable);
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
        hideDoorPopup();
        hideTpmsPopup();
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
        if (!loggedSpareFrame && frame != null && frame.length == 10 && (frame[3] & 0xFF) == TpmsProtocol.ID_SPARE) {
            loggedSpareFrame = true;
            STATE.logEvent("TPMS: служебный кадр ID=0x05 (без датчика запаски): " + CarState.hex(frame, frame.length));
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
        STATE.twStatus = "Отключена (EACCES)";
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
                doorPopupEnabled ? "ВКЛ" : "ВЫКЛ", doorAdded ? "экран" : "скрыт",
                testingDoors ? testDoorMask : STATE.doorsMask,
                STATE.tpms.compactLine(),
                STATE.gear, testingReverse ? testWheelDeg : STATE.wheelDeg);
    }

    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
