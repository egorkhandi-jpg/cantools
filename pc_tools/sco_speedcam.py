# -*- coding: utf-8 -*-
"""Слияние базы speedcamonline.ru (формат iGo/SpeedCam.txt) в speedcam_rus.txt.

Источник: https://speedcamonline.ru/igo/Rus/ (экспорт «Все типы», вкл. мобильные).
Снапшот от 2025-12-01 (web.archive.org) — живой сайт ушёл на speedcam.pro,
старые URL экспорта отдают 404, поэтому используем архивный снапшот.

Формат строк источника: IDX,X,Y,TYPE,SPEED,DIRTYPE,DIRECTION
(X=долгота, Y=широта — совпадает с нашей базой).
Типы: 1 статическая, 2 в светофоре, 3 проезд на красный, 4 средняя скорость,
5 мобильная. Семантика совпадает с SpeedcamStore.

Дедупликация с существующей базой: окно 150 м; если у существующей записи
SPEED=0, а у новой лимит есть — подставляем лимит, иначе новую запись пропускаем.

Использование: py -3-64 -X utf8 sco_speedcam.py [путь_к_igo_файлу]
"""
import math
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BASE = ROOT / "speedcam_rus.txt"
DEDUP_M = 150.0

# Допустимая территория (РФ + Калининграад): lat 41..78, lon 18..180
LAT_MIN, LAT_MAX = 41.0, 78.0
LON_MIN, LON_MAX = 18.0, 180.0

LINE_RE = re.compile(
    r"^\s*(\d+)\s*,\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*,"
    r"\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(-?\d+)"
)


def hav(lat1, lon1, lat2, lon2):
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(a))


class Grid:
    """Сетка 0.02° (~2,2 км) для дедупликации."""

    CELL = 0.02

    def __init__(self):
        self.cells = {}

    @staticmethod
    def key(lat, lon):
        return (int(lat // Grid.CELL), int(lon // Grid.CELL))

    def add(self, lat, lon, idx):
        self.cells.setdefault(self.key(lat, lon), []).append((lat, lon, idx))

    def near(self, lat, lon):
        ck, cn = self.key(lat, lon)
        for i in (ck - 1, ck, ck + 1):
            for j in (cn - 1, cn, cn + 1):
                yield from self.cells.get((i, j), ())


def parse(path):
    out = []
    for raw in Path(path).read_text(encoding="ascii", errors="replace").splitlines():
        m = LINE_RE.match(raw)
        if not m:
            continue
        lon, lat = float(m.group(2)), float(m.group(3))
        if not (LAT_MIN <= lat <= LAT_MAX and LON_MIN <= lon <= LON_MAX):
            continue
        out.append((lon, lat, int(m.group(4)), int(m.group(5)),
                    int(m.group(6)), int(m.group(7))))
    return out


def main():
    src = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "pc_tools" / "sco_igo_rus_20251201.txt"
    sco = parse(src)
    print(f"sco: валидных строк {len(sco)}")

    base_rows, comments = [], []
    for line in BASE.read_text(encoding="utf-8").splitlines():
        if line.startswith("//") or not line.strip():
            comments.append(line)
            continue
        m = LINE_RE.match(line)
        if not m:
            continue
        base_rows.append([float(m.group(2)), float(m.group(3)), int(m.group(4)),
                          int(m.group(5)), int(m.group(6)), int(m.group(7)), line])
    print(f"base: записей {len(base_rows)}")

    grid = Grid()
    for i, r in enumerate(base_rows):
        grid.add(r[1], r[0], i)

    added = filled = skipped_dup = 0
    for lon, lat, typ, spd, dt, dd in sco:
        hit = None
        for blat, blon, bi in grid.near(lat, lon):
            if hav(lat, lon, blat, blon) <= DEDUP_M:
                hit = bi
                break
        if hit is None:
            grid.add(lat, lon, len(base_rows))
            base_rows.append([lon, lat, typ, spd, dt, dd, None])
            added += 1
        else:
            br = base_rows[hit]
            if br[3] == 0 and spd > 0:
                br[3] = spd
                if br[2] == 0 and typ:
                    br[2] = typ
                filled += 1
            else:
                skipped_dup += 1
    print(f"добавлено: {added}, лимит подставлен: {filled}, "
          f"дубликатов пропущено: {skipped_dup}, итого: {len(base_rows)}")

    comments = [c for c in comments if "OpenStreetMap contributors" in c or not c.strip()]
    header = [
        "// Source: OpenStreetMap (ODbL) + официальные данные ГИБДД"
        " + speedcamonline.ru (speedcam.online), снапшот 2025-12-01",
        "// IDX,X,Y,TYPE,SPEED,DirType,Direction",
    ]
    lines = header + [
        f"{i + 1},{r[0]:.7f},{r[1]:.7f},{r[2]},{r[3]},{r[4]},{r[5]}"
        for i, r in enumerate(base_rows)
    ]
    BASE.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"записано: {BASE} ({len(lines)} строк)")

    # Статистика по коридору Балаково–Ульяновск–Чебоксары
    c = w = 0
    for r in base_rows:
        if 46.8 < r[0] < 48.6 and 51.7 < r[1] < 56.3:
            c += 1
            if r[3] > 0:
                w += 1
    print(f"коридор Балаково–Ульяновск–Чебоксары: {c} всего, {w} с лимитом")


if __name__ == "__main__":
    main()
