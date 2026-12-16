package com.subaru.canbox;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public final class MaintenanceStore {
    private static final String KEY = "maintenance_items_v1";
    private static volatile List<MaintenanceItem> cache;
    private static volatile long cacheAtMs;

    private MaintenanceStore() {}

    public static List<MaintenanceItem> loadCached(Context ctx, long ttlMs) {
        List<MaintenanceItem> c = cache;
        if (c != null && System.currentTimeMillis() - cacheAtMs < ttlMs) return c;
        c = load(ctx);
        cache = c;
        cacheAtMs = System.currentTimeMillis();
        return c;
    }

    private static void invalidate() {
        cache = null;
    }

    public static synchronized List<MaintenanceItem> load(Context ctx) {
        List<MaintenanceItem> list = new ArrayList<>();
        String raw = prefs(ctx).getString(KEY, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                MaintenanceItem it = new MaintenanceItem(
                        o.getLong("id"),
                        o.getString("title"),
                        o.getInt("intervalKm"),
                        o.getDouble("startOdoKm"),
                        o.getDouble("startMh"),
                        o.getLong("createdAt"));
                it.warned = o.optBoolean("warned", false);
                list.add(it);
            }
        } catch (Exception ignored) {}
        return list;
    }

    public static synchronized void save(Context ctx, List<MaintenanceItem> items) {
        JSONArray arr = new JSONArray();
        for (MaintenanceItem it : items) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", it.id);
                o.put("title", it.title);
                o.put("intervalKm", it.intervalKm);
                o.put("startOdoKm", it.startOdoKm);
                o.put("startMh", it.startMotohours);
                o.put("createdAt", it.createdAtMs);
                o.put("warned", it.warned);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply();
        invalidate();
    }

    public static synchronized MaintenanceItem add(Context ctx, String title, int intervalKm, double odoKm, double mh) {
        List<MaintenanceItem> list = load(ctx);
        long id = System.currentTimeMillis();
        MaintenanceItem it = new MaintenanceItem(id, title, intervalKm, odoKm, mh, id);
        list.add(it);
        save(ctx, list);
        return it;
    }

    public static synchronized void update(Context ctx, MaintenanceItem updated) {
        List<MaintenanceItem> list = load(ctx);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == updated.id) {
                list.set(i, updated);
                break;
            }
        }
        save(ctx, list);
    }

    public static synchronized void delete(Context ctx, long id) {
        List<MaintenanceItem> list = load(ctx);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id == id) list.remove(i);
        }
        save(ctx, list);
    }

    public static int dueCount(List<MaintenanceItem> items, double odoKm, int warnKm) {
        return MaintenanceItem.dueCount(items, odoKm, warnKm);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("canbox_prefs", Context.MODE_PRIVATE);
    }
}
