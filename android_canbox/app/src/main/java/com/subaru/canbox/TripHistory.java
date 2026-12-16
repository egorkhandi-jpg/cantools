package com.subaru.canbox;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class TripHistory {
    private static final String KEY = "trip_history_v1";
    private static final int MAX_TRIPS = 20;
    private static volatile List<Entry> cache;
    private static volatile long cacheAtMs;

    public static List<Entry> loadCached(Context ctx, long ttlMs) {
        List<Entry> c = cache;
        if (c != null && System.currentTimeMillis() - cacheAtMs < ttlMs) return c;
        c = load(ctx);
        cache = c;
        cacheAtMs = System.currentTimeMillis();
        return c;
    }

    private static void invalidate() {
        cache = null;
    }

    public static final class Entry {
        public long endAtMs;
        public double distKm;
        public double fuelL;
        public double avgL100;
    }

    private TripHistory() {}

    public static synchronized void addTrip(Context ctx, double distKm, double fuelL, long endAtMs) {
        if (distKm < 0.2 || fuelL <= 0) return;
        List<Entry> list = load(ctx);
        Entry e = new Entry();
        e.endAtMs = endAtMs;
        e.distKm = distKm;
        e.fuelL = fuelL;
        e.avgL100 = fuelL / distKm * 100.0;
        list.add(0, e);
        while (list.size() > MAX_TRIPS) list.remove(list.size() - 1);
        save(ctx, list);
    }

    public static synchronized List<Entry> load(Context ctx) {
        List<Entry> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(ctx).getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Entry e = new Entry();
                e.endAtMs = o.getLong("t");
                e.distKm = o.getDouble("d");
                e.fuelL = o.getDouble("f");
                e.avgL100 = o.getDouble("a");
                list.add(e);
            }
        } catch (Exception ignored) {}
        return list;
    }

    private static void save(Context ctx, List<Entry> list) {
        JSONArray arr = new JSONArray();
        for (Entry e : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("t", e.endAtMs);
                o.put("d", e.distKm);
                o.put("f", e.fuelL);
                o.put("a", e.avgL100);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply();
        invalidate();
    }

    public static String formatDate(long ms) {
        long now = System.currentTimeMillis();
        SimpleDateFormat dayFmt = new SimpleDateFormat("yyyyDDD", Locale.US);
        String d1 = dayFmt.format(new Date(ms));
        String dToday = dayFmt.format(new Date(now));
        String dYesterday = dayFmt.format(new Date(now - 86400000L));
        String time = new SimpleDateFormat("HH:mm", Locale.US).format(new Date(ms));
        if (d1.equals(dToday)) return "Сегодня, " + time;
        if (d1.equals(dYesterday)) return "Вчера, " + time;
        return new SimpleDateFormat("dd.MM, HH:mm", Locale.US).format(new Date(ms));
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("canbox_prefs", Context.MODE_PRIVATE);
    }
}
