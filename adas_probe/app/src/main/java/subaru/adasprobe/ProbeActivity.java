package subaru.adasprobe;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.ankai.binddvr.IAdasService;
import com.ankai.binddvr.IAdasServiceCallback;
import com.ankai.coreadas.ProcessResult;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Пробник ADAS-сервиса прошивки Ankai/TopWay.
 * Биндится к com.ankai.binddvr.IAdasService, дёргает статусы/конфиг,
 * подписывается на ProcessResult, всё пишет на экран и в файл(ы) на диск.
 */
public class ProbeActivity extends Activity {
    private static final String ACTION_ADAS = "com.ankai.binddvr.IAdasService";
    private static final String ACTION_DVR = "com.ankai.binddvr.IDvrService";

    private final Handler h = new Handler(Looper.getMainLooper());
    private final StringBuilder log = new StringBuilder();
    private TextView tv;
    private final List<File> logTargets = new ArrayList<>();

    private IAdasService adas;
    private boolean bound;

    private int frames;
    private long firstFrameMs;

    private final IAdasServiceCallback callback = new IAdasServiceCallback.Stub() {
        @Override public void J(boolean v) {
            line("cb J(Z): " + v);
        }

        @Override public void E(ProcessResult r) {
            frames++;
            if (firstFrameMs == 0) {
                firstFrameMs = System.currentTimeMillis();
                line("cb E(ProcessResult): ПЕРВЫЙ КАДР " + (r == null ? "null" : r.toString()));
            }
            if (frames % 50 == 0) {
                line("cb E: frames=" + frames + " last=" + (r == null ? "null" : r.toString()));
                android.util.Log.i("AdasProbe", "frames=" + frames + " " + r);
            }
        }

        @Override public void C(int v) { line("cb C(I): " + v); }

        @Override public void q(boolean v1, boolean v2) { line("cb q(ZZ): " + v1 + ", " + v2); }

        @Override public void c(int v) { line("cb c(I): " + v); }

        @Override public void b(int v) { line("cb b(I): " + v); }
    };

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            line("onServiceConnected: " + name.flattenToShortString());
            adas = IAdasService.Stub.asInterface(binder);
            bound = true;
            probe();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            line("onServiceDisconnected: " + name.flattenToShortString());
            adas = null;
            bound = false;
        }

        @Override public void onBindingDied(ComponentName name) {
            line("onBindingDied: " + name.flattenToShortString());
        }

        @Override public void onNullBinding(ComponentName name) {
            line("onNullBinding: " + name.flattenToShortString());
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        tv = new TextView(this);
        tv.setTextSize(13f);
        tv.setMovementMethod(new ScrollingMovementMethod());
        tv.setPadding(16, 16, 16, 16);

        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addView(sv);
        setContentView(root);

        collectLogTargets();
        dumpUsbDevices();
        findAndBind();
    }

    private void line(String s) {
        String ts = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String full = ts + " " + s;
        log.append(full).append('\n');
        runOnUiThread(() -> {
            tv.setText(log.toString());
        });
        flushLog();
    }

    private void flushLog() {
        String text = log.toString();
        for (File f : logTargets) {
            try (FileWriter w = new FileWriter(f, false)) {
                w.write(text);
            } catch (Exception ignored) {
            }
        }
    }

    private void collectLogTargets() {
        String[] candidates = {
            Environment.getExternalStorageDirectory() + "/adas_probe_log.txt",
            "/mnt/usbdisk/adas_probe_log.txt",
            "/mnt/usb_storage/adas_probe_log.txt",
            "/mnt/usb0/adas_probe_log.txt",
            "/mnt/usb1/adas_probe_log.txt",
            "/storage/usbdisk/adas_probe_log.txt",
            "/storage/usb0/adas_probe_log.txt",
            "/storage/usb1/adas_probe_log.txt",
            "/mnt/media_rw/usbdisk/adas_probe_log.txt",
        };
        for (String c : candidates) {
            File f = new File(c);
            File dir = f.getParentFile();
            if (dir != null && dir.isDirectory() && dir.canWrite()) {
                logTargets.add(f);
            }
        }
        StringBuilder sb = new StringBuilder("Лог-файлы: ");
        if (logTargets.isEmpty()) sb.append("(нет доступных, только экран)");
        for (File f : logTargets) sb.append(f.getAbsolutePath()).append(" ");
        android.util.Log.i("AdasProbe", sb.toString());
        log.append(sb).append('\n');
    }

    private void dumpUsbDevices() {
        try {
            UsbManager um = (UsbManager) getSystemService(Context.USB_SERVICE);
            if (um == null) {
                line("UsbManager = null");
                return;
            }
            if (um.getDeviceList().isEmpty()) {
                line("USB-устройства: НЕТ");
                return;
            }
            for (UsbDevice d : um.getDeviceList().values()) {
                line(String.format(Locale.US, "USB: vid=%04x pid=%04x class=%d name=%s",
                        d.getVendorId(), d.getProductId(), d.getDeviceClass(), d.getDeviceName()));
            }
        } catch (Throwable t) {
            line("UsbManager ошибка: " + t);
        }
    }

    private void findAndBind() {
        // Ищем оба сервиса через queryIntentServices (implicit intents запрещены с API 21+)
        for (String action : new String[]{ACTION_ADAS, ACTION_DVR}) {
            Intent probe = new Intent(action);
            List<android.content.pm.ResolveInfo> list =
                    getPackageManager().queryIntentServices(probe, 0);
            line("queryIntentServices(" + action + ") -> " + list.size());
            for (android.content.pm.ResolveInfo ri : list) {
                line("  cand: " + ri.serviceInfo.packageName + "/"
                        + ri.serviceInfo.name + " process=" + ri.serviceInfo.processName);
            }
        }

        Intent explicit = null;
        Intent probe = new Intent(ACTION_ADAS);
        List<android.content.pm.ResolveInfo> list =
                getPackageManager().queryIntentServices(probe, 0);
        if (!list.isEmpty()) {
            android.content.pm.ServiceInfo si = list.get(0).serviceInfo;
            explicit = new Intent(ACTION_ADAS);
            explicit.setComponent(new ComponentName(si.packageName, si.name));
        }
        if (explicit == null) {
            // последняя надежда: чистый implicit (упадёт на 5.0+, но попробуем)
            explicit = new Intent(ACTION_ADAS);
        }
        try {
            boolean ok = bindService(explicit, conn, Context.BIND_AUTO_CREATE);
            line("bindService(" + ACTION_ADAS + ") -> " + ok);
        } catch (Throwable t) {
            line("bindService исключение: " + t);
        }
    }

    private void probe() {
        h.post(() -> {
            line("=== PROBE ===");
            try { line("descriptor: " + adas.asBinder().getInterfaceDescriptor()); }
            catch (Throwable t) { line("descriptor ошибка: " + t); }

            safe("x() isX", () -> line("x() = " + adas.x()));
            safe("r() isR", () -> line("r() = " + adas.r()));
            safe("e() isE", () -> line("e() = " + adas.e()));
            safe("z() getConfig", () -> line("z() = " + adas.z()));
            safe("o(0)", () -> line("o(0) = " + adas.o(0)));
            safe("o(1)", () -> line("o(1) = " + adas.o(1)));
            safe("g(0)", () -> line("g(0) = " + adas.g(0)));
            safe("a(Bundle test)", () -> {
                Bundle b = new Bundle();
                b.putString("probe", "hello");
                Bundle r = adas.a(b);
                line("a(Bundle) = " + (r == null ? "null" : r.toString()));
            });

            // подписка: коды 11 (B) и 12 (l) с int-параметром 0/1/2 — пробуем варианты
            for (int channel = 0; channel <= 2; channel++) {
                final int ch = channel;
                safe("l(" + ch + ", cb)", () -> line("l(" + ch + ", cb) = " + adas.l(ch, callback)));
            }
            for (int channel = 0; channel <= 2; channel++) {
                final int ch = channel;
                safe("B(" + ch + ", cb)", () -> { adas.B(ch, callback); line("B(" + ch + ", cb) ok"); });
            }

            // статус через 3 с
            h.postDelayed(() -> {
                line("=== 3 сек: frames=" + frames + " bound=" + bound);
                safe("x()", () -> line("x() повторно = " + adas.x()));
            }, 3000);
        });
    }

    private interface Op { void run() throws Exception; }

    private void safe(String name, Op op) {
        try {
            op.run();
        } catch (Throwable t) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            line(name + " ИСКЛЮЧЕНИЕ: " + sw.toString().split("\n")[0]);
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (bound) {
            try { unbindService(conn); } catch (Throwable ignored) {}
        }
        line("=== STOP: всего кадров " + frames + " ===");
    }
}
