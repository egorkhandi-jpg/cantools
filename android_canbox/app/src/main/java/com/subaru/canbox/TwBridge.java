package com.subaru.canbox;

import android.os.Handler;
import android.os.Looper;
import android.os.Message;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

public final class TwBridge {
    public interface Listener {
        void onTwStatus(String status);
        void onTwMcu(String info);
        void onTwFrame(int what, int arg1, int arg2, Object obj);
    }

    public volatile boolean available = false;
    public volatile String status = "Не инициализирована";
    public volatile String mcuInfo = "?";
    public volatile int mModel = -1;
    public volatile int mCType = 0;
    public volatile long rx266 = 0;
    public volatile long rx1281 = 0;
    public volatile long rx1286 = 0;

    public final TwRawDevice raw = new TwRawDevice();

    private final Listener listener;
    private Object twObj;
    private Method writeMethod;
    private Method closeMethod;
    private Method stopMethod;
    private Handler handler;

    public TwBridge(Listener listener) {
        this.listener = listener;
    }

    public boolean start() {
        close();
        raw.open();
        try {
            Class<?> cls = Class.forName("android.tw.john.TWUtil");
            Constructor<?> ctor = cls.getConstructor(int.class);
            Object obj = ctor.newInstance(0);

            Method openM = cls.getMethod("open", short[].class, int.class);
            int rc = (Integer) openM.invoke(obj, new short[]{
                    TwProtocol.MSG_MCU_VERSION, TwProtocol.MSG_CAN_DATA, TwProtocol.MSG_STEERING, 0
            }, 0);
            if (rc != 0) {
                status = "open(/dev/tw) = " + rc;
                listener.onTwStatus(status);
                try { cls.getMethod("close").invoke(obj); } catch (Exception ignored) {}
                return false;
            }

            handler = new Handler(Looper.getMainLooper()) {
                @Override
                public void handleMessage(Message msg) {
                    try {
                        if (msg.what == TwProtocol.MSG_MCU_VERSION) {
                            rx266++;
                            if (msg.arg1 == 0 && msg.obj instanceof String) {
                                parseMcuVersion((String) msg.obj);
                            }
                        } else if (msg.what == TwProtocol.MSG_CAN_DATA) {
                            rx1281++;
                        } else if (msg.what == TwProtocol.MSG_STEERING) {
                            rx1286++;
                        }
                        listener.onTwFrame(msg.what, msg.arg1, msg.arg2, msg.obj);
                    } catch (Exception ignored) {}
                }
            };
            cls.getMethod("addHandler", String.class, Handler.class).invoke(obj, "Canbox", handler);
            cls.getMethod("start").invoke(obj);

            twObj = obj;
            writeMethod = cls.getMethod("write", int.class, int.class, int.class, Object.class, Object.class);
            closeMethod = cls.getMethod("close");
            stopMethod = cls.getMethod("stop");
            available = true;
            status = "TWUtil активен";
            listener.onTwStatus(status);

            write(TwProtocol.MSG_MCU_VERSION, 255, 0, null);
            return true;
        } catch (Throwable t) {
            available = false;
            status = "Недоступна: " + t.getClass().getSimpleName() + " " + t.getMessage();
            listener.onTwStatus(status);
            return false;
        }
    }

    private void parseMcuVersion(String ver) {
        try {
            String[] parts = ver.split("-");
            if (parts.length >= 3 && parts[2].length() >= 3) {
                mModel = Integer.parseInt(parts[2].substring(0, 2), 16);
                mCType = Integer.parseInt(parts[2].substring(2, 3), 16);
                mcuInfo = ver + " (model=" + mModel + ", ctype=" + mCType + ")";
            } else {
                mcuInfo = ver;
            }
            listener.onTwMcu(mcuInfo);
        } catch (Exception e) {
            mcuInfo = ver;
            listener.onTwMcu(mcuInfo);
        }
    }

    public synchronized int write(int what, int arg1, int arg2, Object obj) {
        if (!available || twObj == null || writeMethod == null) return -1;
        try {
            Object r = writeMethod.invoke(twObj, what, arg1, arg2, obj, null);
            return r instanceof Integer ? (Integer) r : 0;
        } catch (Throwable t) {
            status = "Ошибка write: " + t.getMessage();
            listener.onTwStatus(status);
            return -1;
        }
    }

    public synchronized void close() {
        available = false;
        raw.close();
        if (twObj != null) {
            try { if (stopMethod != null) stopMethod.invoke(twObj); } catch (Throwable ignored) {}
            try { if (closeMethod != null) closeMethod.invoke(twObj); } catch (Throwable ignored) {}
        }
        twObj = null;
        writeMethod = null;
        stopMethod = null;
        closeMethod = null;
        if (handler != null) {
            handler.removeCallbacksAndMessages(null);
            handler = null;
        }
    }
}
