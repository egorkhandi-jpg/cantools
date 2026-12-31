# -*- coding: utf-8 -*-
"""Лаг через фотографирование экранных часов: init + стрим + часы на всех мониторах."""
import sys
import time
import ctypes
import os
from ctypes import wintypes
from datetime import datetime
import tkinter as tk

sys.path.insert(0, r'C:\Users\Egor\Documents\kimi\Workspaces\Can subaru\pc_tools')
from idvr_client import Yz, k32

OUT = r'C:\Users\Egor\AppData\Local\Temp\lagtest3'
os.makedirs(OUT, exist_ok=True)

# ---------- часы на каждом мониторе ----------
root = tk.Tk()
root.withdraw()
user32 = ctypes.windll.user32


class RECT(ctypes.Structure):
    _fields_ = [('left', ctypes.c_long), ('top', ctypes.c_long),
                ('right', ctypes.c_long), ('bottom', ctypes.c_long)]


monitors = []


@ctypes.WINFUNCTYPE(ctypes.c_int, ctypes.c_size_t, ctypes.c_size_t,
                    ctypes.POINTER(RECT), ctypes.c_double)
def _enum(hm, hdc, rc, lp):
    monitors.append((rc.contents.left, rc.contents.top,
                     rc.contents.right - rc.contents.left,
                     rc.contents.bottom - rc.contents.top))
    return 1


user32.EnumDisplayMonitors(0, 0, _enum, 0)
print("мониторы:", monitors)

wins = []
for x, y, w, h in monitors:
    t = tk.Toplevel(root)
    t.overrideredirect(True)
    t.attributes('-topmost', True)
    t.geometry('%dx%d+%d+%d' % (w, h, x, y))
    t.configure(bg='black')
    fs = max(80, min(220, h // 4))
    lbl = tk.Label(t, text='', fg='white', bg='black',
                   font=('Consolas', fs, 'bold'))
    lbl.pack(expand=True)
    wins.append(lbl)


def tick_clock():
    s = datetime.now().strftime('%H:%M:%S')
    for lbl in wins:
        lbl.config(text=s)
    root.after(100, tick_clock)


root.after(50, tick_clock)

# ---------- канал ----------
ch = Yz()
raw = ctypes.create_string_buffer(0x50000 + 512)
off = (-ctypes.addressof(raw)) % 512
buf = (ctypes.c_char * 0x50000).from_buffer(raw, off)


def dump_ring():
    k32.SetFilePointer(ch.h, 0, None, 0)
    cnt = wintypes.DWORD(0)
    k32.ReadFile(ch.h, buf, 0x50000, ctypes.byref(cnt), None)
    return buf.raw[:cnt.value]


def write(data, drain=True):
    blocks = max(1, (len(data) + 511) // 512)
    r = data.ljust(blocks * 512, b"\0")
    keep = ctypes.create_string_buffer(r, len(r))
    cnt = wintypes.DWORD(0)
    k32.SetFilePointer(ch.h, 0, None, 0)
    k32.WriteFile(ch.h, keep, len(r), ctypes.byref(cnt), None)
    if drain:
        ch._rd(0x2200)


def cmd(c, a=0, payload=b""):
    return b"\0\0\0\0" + (0xAA55).to_bytes(2, "little") + c.to_bytes(2, "little") + \
        a.to_bytes(2, "little") + len(payload).to_bytes(2, "little") + \
        (0).to_bytes(2, "little") + payload


def newest_jpeg(data):
    j = data.rfind(b"\xff\xd9")
    if j < 0:
        return None
    i = data.rfind(b"\xff\xd8", 0, j)
    if i < 0:
        return None
    return data[i:j + 2]


print("init...")
for c, a, p in [(0x01, 0, b""), (0x13, 0, bytes(6)), (0x91, 0, b""), (0x00, 0, b""),
                (0x1D, 0, b""), (0x22, 4, b""), (0xFD, 0, b""), (0x1A, 0xFF, b""),
                (0x31, 0, b"")]:
    write(cmd(c, a, p))
_t0 = time.time()
while time.time() - _t0 < 25:
    if dump_ring()[:2] == b"\x55\xaa":
        print("paket 9")
        break
    time.sleep(0.5)
write(cmd(0x01))
time.sleep(1)
print("clock + sample")

rows = []
t0 = time.time()
while time.time() - t0 < 30:
    try:
        root.update()
    except tk.TclError:
        break
    jpg = newest_jpeg(dump_ring())
    pc = datetime.now()
    if jpg:
        fn = os.path.join(OUT, 'f_%s.jpg' % pc.strftime('%H%M%S'))
        open(fn, 'wb').write(jpg)
        rows.append((pc, fn))
    time.sleep(1.0)
print("кадров:", len(rows))
for pc, fn in rows:
    print(pc.strftime('%H:%M:%S'), os.path.basename(fn))
