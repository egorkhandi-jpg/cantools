#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""ГИБДД (gibdd_kompleksy.xlsx + gibdd_mobilnye_64.xlsx) -> строки speedcam_rus.txt.

Комплексы: TYPE=1 (или 3 при контроле красного), SPEED эвристика по адресу
(город 60 / траса 90) — таблица ГИБДД лимитов не содержит.
Мобильные траектории: прореженные точки (шаг ~1.5 км), TYPE=5, SPEED=0.
Дедупликация с OSM-базой: точки ближе 150 м к существующим пропускаются.
"""
import math
import sys
import openpyxl

def hav(lat1, lon1, lat2, lon2):
    R = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp, dl = math.radians(lat2 - lat1), math.radians(lon2 - lon1)
    a = math.sin(dp/2)**2 + math.cos(p1)*math.cos(p2)*math.sin(dl/2)**2
    return 2 * R * math.asin(math.sqrt(a))

def load_osm(path):
    pts = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("//"):
                continue
            p = line.split("//")[0].split(",")
            if len(p) < 5:
                continue
            try:
                pts.append((float(p[1]), float(p[2])))  # lon, lat
            except ValueError:
                continue
    return pts

def near_any(pts, lon, lat, r):
    # грубая сетка для скорости
    for x, y in pts:
        if abs(x - lon) < 0.01 and abs(y - lat) < 0.01 and hav(lat, lon, y, x) < r:
            return True
    return False

def speed_heuristic(addr):
    a = (addr or "").lower()
    city = ("г.", "пгт", "пос.", " пос ", "с.", " д.", "н.п", "город", "ул.", "пр.", "просп.")
    return 60 if any(k in a for k in city) else 90

def kompleksy(path, osm, out):
    wb = openpyxl.load_workbook(path, read_only=True)
    ws = wb.worksheets[0]
    added = skipped = 0
    idx = 90000001
    for row in ws.iter_rows(values_only=True):
        if not row or row[0] == "Адреса мест установки":
            continue
        lat, lon = row[1], row[2]
        if lat is None or lon is None:
            continue
        try:
            lat = float(str(lat).strip().replace(",", "."))
            lon = float(str(lon).strip().replace(",", "."))
        except ValueError:
            continue
        if not (41.0 < lon < 60.0 and 45.0 < lat < 60.0):
            continue  # Калининград/Крым фильтруем по РФ-основе? оставим широко
        if near_any(osm, lon, lat, 150):
            skipped += 1
            continue
        addr = str(row[0] or "")
        viol = str(row[4] or "").lower()
        typ = 3 if ("красн" in viol and "скорост" not in viol) else 1
        sp = speed_heuristic(addr)
        out.append(f"{idx},{lon:.7f},{lat:.7f},{typ},{sp},0,0 // gibdd: {addr[:60]}")
        idx += 1
        added += 1
    wb.close()
    print(f"kompleksy: добавлено {added}, дубликатов OSM пропущено {skipped}", file=sys.stderr)

def mobilnye(path, osm, out):
    wb = openpyxl.load_workbook(path, read_only=True)
    ws = wb.worksheets[0]
    added = 0
    idx = 95000001
    for row in ws.iter_rows(min_row=3, values_only=True):
        if not row or not row[0]:
            continue
        pts = []
        for tok in str(row[0]).split(";"):
            tok = tok.strip().rstrip(".")
            if not tok:
                continue
            try:
                la, lo = tok.split(",")
                pts.append((float(la.strip()), float(lo.strip())))
            except ValueError:
                continue
        last = None
        for lat, lon in pts:
            if not (41.0 < lon < 60.0 and 45.0 < lat < 60.0):
                continue
            if last and hav(lat, lon, last[0], last[1]) < 1500:
                continue
            if near_any(osm, lon, lat, 200):
                last = (lat, lon)
                continue
            last = (lat, lon)
            out.append(f"{idx},{lon:.7f},{lat:.7f},5,0,0,0 // gibdd-mobile")
            idx += 1
            added += 1
    wb.close()
    print(f"mobilnye: добавлено {added}", file=sys.stderr)

if __name__ == "__main__":
    osm_path, kompl, mobil, dst = sys.argv[1:5]
    osm = load_osm(osm_path)
    print(f"OSM база: {len(osm)} точек", file=sys.stderr)
    new_lines = []
    kompleksy(kompl, osm, new_lines)
    mobilnye(mobil, osm, new_lines)
    with open(osm_path, encoding="utf-8") as f:
        base = f.read().rstrip("\n")
    with open(dst, "w", encoding="utf-8") as f:
        f.write(base + "\n" + "\n".join(new_lines) + "\n")
    print(f"итого новых строк: {len(new_lines)}", file=sys.stderr)
