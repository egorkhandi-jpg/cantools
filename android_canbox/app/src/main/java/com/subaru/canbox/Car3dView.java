package com.subaru.canbox;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.PixelFormat;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;

import java.io.InputStream;
import java.util.Map;

/**
 * GLSurfaceView с интерактивной GLB-моделью авто. Drag — орбита камеры,
 * щипок — масштаб. WHEN_DIRTY: перерисовка по жестам/анимациям.
 * Загрузка и парсинг — в фоновом потоке (с статическим кэшем модели между
 * пересозданиями Activity), заливка в GL — через queueEvent на GL-потоке.
 * ВАЖНО: не использовать LAYER_TYPE_SOFTWARE — GL при software-слое не композитится.
 */
public final class Car3dView extends GLSurfaceView {
    public interface Listener {
        void onReady();
        void onError(String msg);
    }

    private final Car3dRenderer renderer = new Car3dRenderer();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean attached;
    private static GlbModel cachedModel;
    // жесты
    private float lastX, lastY;
    private float pinchDist = -1f;
    private float yaw = 3.55f, pitch = 0.85f, dist = 7.4f;

    public Car3dView(Context ctx) {
        super(ctx);
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8, 8, 8, 8, 16, 8); // stencil 8 бит — для клипа свечения ламп по линзам
        getHolder().setFormat(PixelFormat.TRANSLUCENT);
        setPreserveEGLContextOnPause(true);
        setRenderer(renderer);
        setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        renderer.setRenderRequester(this::requestRender);
        renderer.setTheme(UiTheme.get(ctx));
        yaw = 0.6f;
        renderer.setCamera(yaw, pitch, dist);
    }

    /** Парсинг GLB один раз за процесс; дальше переиспользуем. */
    private static synchronized GlbModel loadCached(Context ctx, String assetPath) throws Exception {
        if (cachedModel != null) return cachedModel;
        AssetManager am = ctx.getAssets();
        try (InputStream in = am.open(assetPath)) {
            cachedModel = GlbModel.parse(in);
        }
        return cachedModel;
    }

    public static void loadAsync(Context ctx, String assetPath, Car3dView view, Listener l) {
        new Thread(() -> {
            try {
                GlbModel model = loadCached(ctx.getApplicationContext(), assetPath);
                view.ui.post(() -> {
                    if (!view.attached) { l.onError("view detached"); return; }
                    view.queueEvent(() -> {
                        view.renderer.setModel(model);
                        view.requestRender();
                        view.ui.post(() -> { if (view.attached) l.onReady(); });
                    });
                });
            } catch (Throwable t) {
                android.util.Log.e("SubaruCanbox", "GLB: ошибка загрузки", t);
                view.ui.post(() -> l.onError(String.valueOf(t.getMessage())));
            }
        }, "glb-loader").start();
    }

    /** Вызывается один раз, когда GL-поток отрисовал первый непустой кадр (на UI-потоке). */
    public void setFirstFrameListener(Runnable onFirstFrame) {
        queueEvent(() -> renderer.setFirstFrameCallback(onFirstFrame == null ? null : () ->
                ui.post(onFirstFrame)));
    }

    /** Желаемое состояние элементов авто (двери/свет). Пробрасывается в плеер клипов. */
    public void setDesired(Map<VehicleCommand, Boolean> d) {
        queueEvent(() -> {
            renderer.setDesired(d, android.os.SystemClock.uptimeMillis());
            requestRender();
        });
    }

    /** Курс движения (азимут GPS, 0 = север). <0 — недоступен: камера стоит. */
    public void setHeading(float deg) {
        queueEvent(() -> {
            renderer.setHeading(deg);
            requestRender();
        });
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = ev.getX();
                lastY = ev.getY();
                pinchDist = -1f;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (ev.getPointerCount() >= 2) {
                    pinchDist = spacing(ev);
                    lastX = (ev.getX(0) + ev.getX(1)) / 2f;
                    lastY = (ev.getY(0) + ev.getY(1)) / 2f;
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (ev.getPointerCount() >= 2) {
                    float d = spacing(ev);
                    if (pinchDist > 0f && d > 10f) {
                        dist *= pinchDist / d;
                        pinchDist = d;
                        pushCamera();
                    }
                    lastX = (ev.getX(0) + ev.getX(1)) / 2f;
                    lastY = (ev.getY(0) + ev.getY(1)) / 2f;
                } else if (pinchDist < 0f) {
                    float dx = ev.getX() - lastX;
                    float dy = ev.getY() - lastY;
                    lastX = ev.getX();
                    lastY = ev.getY();
                    if (dx != 0f || dy != 0f) {
                        yaw -= dx * 0.008f;
                        pitch += dy * 0.008f;
                        pushCamera();
                        float dYaw = -dx * 0.008f;
                        if (renderer.isFollowing()) {
                            queueEvent(() -> {
                                renderer.addFollowOffset(dYaw);
                                requestRender();
                            });
                        }
                    }
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                pinchDist = -1f;
                if (ev.getPointerCount() - 1 > 0) {
                    lastX = ev.getX(0);
                    lastY = ev.getY(0);
                }
                break;
            case MotionEvent.ACTION_UP:
                pinchDist = -1f;
                break;
            default:
                break;
        }
        return true;
    }

    private static float spacing(MotionEvent ev) {
        float dx = ev.getX(0) - ev.getX(1);
        float dy = ev.getY(0) - ev.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private void pushCamera() {
        float y = yaw, p = pitch, d = dist;
        queueEvent(() -> {
            renderer.setCamera(y, p, d);
            requestRender();
        });
    }
}
