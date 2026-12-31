package subaru.adasmock;

import android.app.Service;
import android.content.Intent;
import android.graphics.Point;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;

import com.ankai.binddvr.IAdasService;
import com.ankai.binddvr.IAdasServiceCallback;
import com.ankai.coreadas.AdasConfig;
import com.ankai.coreadas.CarInfo;
import com.ankai.coreadas.FcwInfo;
import com.ankai.coreadas.LaneInfo;
import com.ankai.coreadas.LdwInfo;
import com.ankai.coreadas.ProcessResult;
import com.ankai.coreadas.RectInt;

import java.util.ArrayList;
import java.util.List;

/**
 * Мок IAdasService: имитирует прошивочный ADAS-сервис Ankai.
 * Гоняет fake ProcessResult подписчикам (код 11/B) раз в 100 мс.
 * Если adas_probe увидит кадры — реверснутый контракт верен.
 */
public class MockAdasService extends Service {
    private final List<IAdasServiceCallback> subs = new ArrayList<>();
    private final Handler h = new Handler(Looper.getMainLooper());
    private int frame;
    private AdasConfig cfg = new AdasConfig();

    private final IAdasService.Stub binder = new IAdasService.Stub() {
        @Override public void S(boolean v) { log("S(" + v + ")"); }

        @Override public boolean x() { log("x()"); return true; }

        @Override public void V(float v1, float v2) { log("V(" + v1 + ", " + v2 + ")"); }

        @Override public void N(AdasConfig c) { cfg = c; log("N(" + c + ")"); }

        @Override public AdasConfig z() { log("z()"); return cfg; }

        @Override public void y(boolean v) { log("y(" + v + ")"); }

        @Override public boolean r() { log("r()"); return true; }

        @Override public boolean e() { log("e()"); return true; }

        @Override public int o(int v) { log("o(" + v + ")"); return v * 2; }

        @Override public boolean g(int v) { log("g(" + v + ")"); return v != 0; }

        @Override public void B(int v, IAdasServiceCallback cb) {
            log("B(" + v + ", cb)");
            if (cb != null && !subs.contains(cb)) {
                subs.add(cb);
                try { cb.J(true); } catch (RemoteException ignored) {}
            }
        }

        @Override public int l(int v, IAdasServiceCallback cb) {
            log("l(" + v + ", cb)");
            B(v, cb);
            return subs.size();
        }

        @Override public Bundle a(Bundle b) {
            log("a(" + (b == null ? "null" : b.toString()) + ")");
            Bundle r = new Bundle();
            r.putString("mock", "hello-from-mock");
            return r;
        }
    };

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            frame++;
            if (frame == 1 || frame % 100 == 0) log("tick frame=" + frame + " subs=" + subs.size());
            ProcessResult pr = makeFrame(frame);
            for (IAdasServiceCallback cb : new ArrayList<>(subs)) {
                try { cb.E(pr); } catch (RemoteException e) { subs.remove(cb); }
            }
            h.postDelayed(this, 100);
        }
    };

    private ProcessResult makeFrame(int n) {
        ProcessResult pr = new ProcessResult();
        pr.a = n;

        LaneInfo left = new LaneInfo();
        left.a = 1;
        left.b = new Point[]{new Point(100 + n % 20, 400), new Point(220, 300), new Point(300, 200)};
        LaneInfo right = new LaneInfo();
        right.a = 1;
        right.b = new Point[]{new Point(500 - n % 20, 400), new Point(420, 300), new Point(360, 200)};

        LdwInfo ldw = new LdwInfo();
        ldw.a = n % 7 == 0 ? 2 : 1;
        ldw.b = left;
        ldw.c = right;

        CarInfo car = new CarInfo();
        car.a = 25.5f;   // дистанция, м
        car.b = 60.0f;   // скорость объекта
        car.c = -5.0f;
        car.d = 1;
        car.e = new RectInt();
        car.e.a = 280; car.e.b = 220; car.e.c = 340; car.e.d = 300;

        FcwInfo fcw = new FcwInfo();
        fcw.a = n % 11 == 0 ? 2 : 0;
        fcw.b = 1;
        fcw.c = new CarInfo[]{car};

        pr.b = cfg;
        pr.c = ldw;
        pr.d = fcw;
        return pr;
    }

    @Override public void onCreate() {
        super.onCreate();
        cfg.a = 1; cfg.b = 320f; cfg.c = 180f; cfg.d = 1.5f; cfg.e = 1.8f;
        cfg.f = 2; cfg.g = 2; cfg.h = 2; cfg.i = 2;
        cfg.j = 60; cfg.k = 30; cfg.l = 20; cfg.m = 30;
        cfg.n = 1; cfg.o = 1; cfg.p = 1; cfg.q = 1; cfg.r = 1;
        log("mock created");
    }

    @Override public IBinder onBind(Intent intent) {
        log("onBind: " + intent + " subs=" + subs.size());
        // запускаем поток кадров при первом подписчике
        h.removeCallbacks(ticker);
        h.postDelayed(ticker, 100);
        return binder;
    }

    private void log(String s) {
        android.util.Log.i("AdasMock", s);
    }
}
