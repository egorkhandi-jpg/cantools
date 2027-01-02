package com.subaru.canbox;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;

/**
 * База камер контроля скорости в формате SpeedCam.txt (Navitel/MapCam):
 * строка "IDX,X,Y,TYPE,SPEED,DirType,Direction // комментарий", X=долгота, Y=широта,
 * SPEED в км/ч (0 — без фиксированного ограничения), Direction в градусах (0=север, по часовой).
 * DirType: 0 — любое направление, 1 — сектор Direction, 2 — Direction и противоположное.
 * Семантика TYPE по mapcam.info (тема «Описание форматов SpeedCam.txt»):
 * 1 статическая камера, 2 встроена в светофор, 3 проезд на красный,
 * 4 средняя скорость (отрезок), 5 мобильная (засада), 101..106 прочие предупреждения.
 * Точки индексируются grid-ячейками 0.01° (~1,1 км).
 * Потокобезопасность: load() собирает всё в локальные массивы и публикует одним
 * volatile-присваиванием снапшота — nearest() из другого потока никогда не видит
 * полусобранное состояние.
 */
public final class SpeedcamStore {
    public static final double CELL_DEG = 0.01;
    public static final double SECTOR_HALF_DEG = 60.0;
    public static final int TYPE_TRAFFIC_LIGHT = 2;
    public static final int TYPE_RED_LIGHT = 3;
    public static final int TYPE_AVG_SPEED = 4;
    public static final int TYPE_MOBILE = 5;
    public static final int TYPE_SPEED_LIMIT_SIGN = 101;

    private static final class Snapshot {
        static final Snapshot EMPTY = new Snapshot(new float[0], new float[0], new int[0],
                new int[0], new int[0], new int[0], new HashMap<>());
        final float[] lat, lon;
        final int[] type, speed, dirType, dir;
        final HashMap<Long, int[]> grid;

        Snapshot(float[] lat, float[] lon, int[] type, int[] speed, int[] dirType, int[] dir,
                 HashMap<Long, int[]> grid) {
            this.lat = lat; this.lon = lon; this.type = type; this.speed = speed;
            this.dirType = dirType; this.dir = dir; this.grid = grid;
        }

        int count() { return lat.length; }
    }

    private volatile Snapshot snapshot = Snapshot.EMPTY;
    private volatile int malformed;

    public int count() { return snapshot.count(); }
    public int malformed() { return malformed; }
    public boolean isLoaded() { return snapshot.count() > 0; }

    public void load(Reader r) throws IOException {
        ArrayList<float[]> pts = new ArrayList<>();
        ArrayList<int[]> meta = new ArrayList<>();
        int bad = 0;
        BufferedReader br = new BufferedReader(r);
        String line;
        while ((line = br.readLine()) != null) {
            int ci = line.indexOf("//");
            if (ci >= 0) line = line.substring(0, ci);
            line = line.trim();
            if (line.isEmpty()) continue;
            String[] f = line.split(",");
            if (f.length < 7) { bad++; continue; }
            try {
                double lo = Double.parseDouble(f[1].trim());
                double la = Double.parseDouble(f[2].trim());
                int tp = Integer.parseInt(f[3].trim());
                int sp = Integer.parseInt(f[4].trim());
                int dt = Integer.parseInt(f[5].trim());
                int dd = Integer.parseInt(f[6].trim());
                if (la < -90 || la > 90 || lo < -180 || lo > 180) { bad++; continue; }
                pts.add(new float[]{(float) la, (float) lo});
                meta.add(new int[]{tp, sp, dt, dd});
            } catch (NumberFormatException e) {
                bad++;
            }
        }
        int n = pts.size();
        float[] la = new float[n];
        float[] lo = new float[n];
        int[] ty = new int[n];
        int[] sp = new int[n];
        int[] dt = new int[n];
        int[] dd = new int[n];
        HashMap<Long, int[]> g = new HashMap<>();
        for (int i = 0; i < n; i++) {
            la[i] = pts.get(i)[0];
            lo[i] = pts.get(i)[1];
            ty[i] = meta.get(i)[0];
            sp[i] = meta.get(i)[1];
            dt[i] = meta.get(i)[2];
            dd[i] = meta.get(i)[3];
            long key = cellKey(la[i], lo[i]);
            int[] arr = g.get(key);
            int[] na = arr == null ? new int[1] : Arrays.copyOf(arr, arr.length + 1);
            na[na.length - 1] = i;
            g.put(key, na);
        }
        malformed = bad;
        snapshot = new Snapshot(la, lo, ty, sp, dt, dd, g);
    }

    private static long cellKey(double la, double lo) {
        int clat = (int) Math.floor(la / CELL_DEG) + 20000;
        int clon = (int) Math.floor(lo / CELL_DEG) + 20000;
        return ((long) clat << 24) | (clon & 0xFFFFFFL);
    }

    public static double distanceM(double lat1, double lon1, double lat2, double lon2) {
        double mid = Math.toRadians((lat1 + lat2) / 2.0);
        double dx = (lon2 - lon1) * Math.cos(mid) * 111320.0;
        double dy = (lat2 - lat1) * 110540.0;
        return Math.sqrt(dx * dx + dy * dy);
    }

    public static double angleDiff(double a, double b) {
        double d = Math.abs(a - b) % 360.0;
        return d > 180.0 ? 360.0 - d : d;
    }

    /**
     * dirType: 0 — любое направление; 1 — сектор ±SECTOR_HALF_DEG вокруг dirDeg;
     * 2 — сектор вокруг dirDeg И вокруг противоположного (dirDeg+180).
     */
    public static boolean inSector(double bearingDeg, int dirTypeV, int dirDeg) {
        if (dirTypeV == 0) return true;
        if (angleDiff(bearingDeg, dirDeg) <= SECTOR_HALF_DEG) return true;
        return dirTypeV == 2 && angleDiff(bearingDeg, dirDeg + 180.0) <= SECTOR_HALF_DEG;
    }

    public static double alertRadiusM(double speedKmh) {
        if (speedKmh <= 60) return 250;
        if (speedKmh <= 90) return 350;
        return 400;
    }

    /**
     * Политика предупреждения (вызывается из CanboxService.speedcamTick).
     * antiradar=true — «антирадар-режим» (решение владельца 2026-12-31): предупреждать
     * о ЛЮБОЙ камере в зоне, включая SPEED=0. Иначе — прежняя логика: мобильная,
     * камера без известного лимита или превышение лимита.
     */
    public static boolean shouldWarn(boolean antiradar, boolean inZone, int camSpeedKmh,
                                     int camType, float speedKmh) {
        if (!inZone) return false;
        if (antiradar) return true;
        boolean mobile = camType == TYPE_MOBILE;
        boolean noLimit = camSpeedKmh <= 0;
        boolean exceed = camSpeedKmh > 0 && speedKmh > camSpeedKmh;
        return mobile || noLimit || exceed;
    }

    public static final class Hit {
        public int index = -1;
        public double distM = Double.MAX_VALUE;
        public int type;
        public int speed;
        public int dirType;
        public int dir;
    }

    /**
     * Ближайшая камера в пределах maxM. bearingDeg &lt; 0 — направление неизвестно,
     * секторный фильтр не применяется (низкая скорость / нет GPS-курса).
     */
    public Hit nearest(double la, double lo, double bearingDeg, double maxM) {
        Snapshot s = snapshot;
        Hit best = new Hit();
        if (s.lat.length == 0) return best;
        int clat = (int) Math.floor(la / CELL_DEG) + 20000;
        int clon = (int) Math.floor(lo / CELL_DEG) + 20000;
        int reach = (int) Math.ceil(maxM / 1100.0) + 1;
        for (int dy = -reach; dy <= reach; dy++) {
            for (int dx = -reach; dx <= reach; dx++) {
                long key = ((long) (clat + dy) << 24) | (((clon + dx) & 0xFFFFFFL));
                int[] arr = s.grid.get(key);
                if (arr == null) continue;
                for (int i : arr) {
                    double d = distanceM(la, lo, s.lat[i], s.lon[i]);
                    if (d > maxM || d >= best.distM) continue;
                    if (bearingDeg >= 0 && !inSector(bearingDeg, s.dirType[i], s.dir[i])) continue;
                    best.index = i;
                    best.distM = d;
                    best.type = s.type[i];
                    best.speed = s.speed[i];
                    best.dirType = s.dirType[i];
                    best.dir = s.dir[i];
                }
            }
        }
        return best;
    }
}
