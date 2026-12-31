# -*- coding: utf-8 -*-
"""PC-клиент Ankai/RTT USB-DVR (yzfile) — насос пакетов по реверсу libidvr.

Пакет: 55 AA | тип/ширина u16[2] | высота/флаги u16[4] | размер u32[4] | payload[8..]
Команда->ответ: длина = u16[6]+10, надо вычитать ВЕСЬ пакет, иначе устройство ждёт.
Видео: w=0x500 (1280), h=0x2D0 (720), размер кадра u32[4], MJPEG (FFD8).
"""
import ctypes
import sys
import time
from ctypes import wintypes

k32 = ctypes.windll.kernel32
k32.CreateFileW.argtypes = [wintypes.LPCWSTR, wintypes.DWORD, wintypes.DWORD,
                            wintypes.LPVOID, wintypes.DWORD, wintypes.DWORD, wintypes.LPVOID]
k32.CreateFileW.restype = wintypes.HANDLE
NOBUF = 0x20000000
SS = 512


class Yz:
    def __init__(self, path=r"D:\yzfile"):
        raw = ctypes.create_string_buffer(0x40000 + SS)
        off = (-ctypes.addressof(raw)) % SS
        self.buf = (ctypes.c_char * 0x40000).from_buffer(raw, off)
        self._keep = raw
        self.h = k32.CreateFileW(path, 0xC0000000, 0, None, 3, NOBUF, None)
        if self.h in (-1, 0):
            raise OSError("open failed %d" % k32.GetLastError())

    def _rd(self, n, seek0=True):
        n = (n + SS - 1) // SS * SS
        if seek0:
            k32.SetFilePointer(self.h, 0, None, 0)
        cnt = wintypes.DWORD(0)
        if not k32.ReadFile(self.h, self.buf, n, ctypes.byref(cnt), None):
            raise OSError("read %d" % k32.GetLastError())
        return self.buf.raw[:cnt.value]

    def read_seq(self, n):
        """Последовательное чтение БЕЗ lseek — для дочитывания payload кадра."""
        return self._rd(n, seek0=False)

    def write_cmd(self, cmd, arg2=0, payload=b"", ack=True):
        data = bytearray(0x800)
        data[4:6] = (0xAA55).to_bytes(2, "little")
        data[6:8] = cmd.to_bytes(2, "little")
        data[8:10] = arg2.to_bytes(2, "little")
        data[10:12] = len(payload).to_bytes(2, "little")
        data[14:14 + len(payload)] = payload[:0x800]
        return self._write(bytes(data), ack)

    def write_me(self, cmd, a2=0, a3=0, ack=True):
        """Формат makeCmdAnyMe: [4..5]=55AA [6..7]=00FF [8..9]=cmd [10..11]=8
        [14..17]=a2 [18..21]=a3."""
        data = bytearray(0x800)
        data[4:6] = (0xAA55).to_bytes(2, "little")
        data[6:8] = (0x00FF).to_bytes(2, "little")
        data[8:10] = cmd.to_bytes(2, "little")
        data[10:12] = (8).to_bytes(2, "little")
        data[14:18] = a2.to_bytes(4, "little")
        data[18:22] = a3.to_bytes(4, "little")
        return self._write(bytes(data), ack)

    def _write(self, data, ack):
        blocks = max(1, (len(data) + SS - 1) // SS)
        raw = data[:blocks * SS].ljust(blocks * SS, b"\0")
        keep = ctypes.create_string_buffer(raw, len(raw))
        cnt = wintypes.DWORD(0)
        k32.SetFilePointer(self.h, 0, None, 0)
        if not k32.WriteFile(self.h, keep, len(raw), ctypes.byref(cnt), None):
            raise OSError("write %d" % k32.GetLastError())
        if ack:
            self._handshake(data)
        return cnt.value

    def _handshake(self, cmd):
        """writeFrameOnce handshake: read(0x2200), затем прокачка по нибблам
        байтов cmd[2..7], финальный read(0x2400)."""
        self._rd(0x2200)
        sb = cmd[2:8]
        ln = int.from_bytes(cmd[10:12], "little") if len(cmd) >= 12 else 0
        sl = 0
        while sl < ln + 3 and sl < len(sb):
            b = sb[sl]
            n1 = b & 0xF
            if n1 == 0:
                n1 = 0x10
            self._rd(n1 * SS)
            n2 = (b >> 4) & 0xF
            if n2 == 0:
                n2 = 0x10
            self._rd(n2 * SS)
            sl += 1
        self._rd(0x2400)


def pump(ch, seconds, on_jpeg):
    """Читает пакеты целиком. Возвращает статистику."""
    t0 = time.time()
    packets = 0
    quiet = 0
    while time.time() - t0 < seconds:
        head = ch._rd(SS)
        if len(head) < SS or head[:2] != b"\x55\xaa":
            quiet += 1
            time.sleep(0.004)
            continue
        w = int.from_bytes(head[2:4], "little") & 0xFFF
        h = int.from_bytes(head[4:6], "little") & 0xFFF
        size = int.from_bytes(head[4:8], "little")
        ln = int.from_bytes(head[6:8], "little") + 10   # длина ответа на команду
        total = max(ln, 8 + size if 8 + size < 0x40000 else ln)
        total = min(total, 0x40000)
        rest = b""
        if total > SS:
            rest = ch._rd(total - SS)
        blob = head + rest
        packets += 1
        is_video = (w, h) in ((0x500, 0x2D0), (0x500, 0x2BC), (0x280, 0x1E0)) or \
                   (0 < size < 0x30000 and blob.find(b"\xff\xd8") >= 0 and blob.find(b"\xff\xd9") > blob.find(b"\xff\xd8"))
        print(f"[{time.time()-t0:6.2f}] пакет w={w} h={h} size={size} ln={ln} video={is_video}")
        if is_video:
            i = blob.find(b"\xff\xd8")
            j = blob.rfind(b"\xff\xd9")
            if i >= 0 and j > i:
                on_jpeg(blob[i:j + 2], w, h)
    return packets, quiet


def main():
    ch = Yz(sys.argv[1] if len(sys.argv) > 1 else r"D:\yzfile")
    saved = []

    def on_jpeg(data, w, h):
        fn = r"C:\Users\Egor\AppData\Local\Temp\yzframe_%04d.jpg" % len(saved)
        open(fn, "wb").write(data)
        saved.append(fn)
        print(f"   >>> JPEG {len(data)} байт {w}x{h} -> {fn}")

    print("=== init ===")
    for c, a in [(0x01, 0), (0x13, 0), (0x91, 0), (0x00, 0), (0x1D, 0),
                 (0x22, 4), (0xFD, 0), (0x1A, 0xFF), (0x31, 0)]:
        ch.write_cmd(c, a)
        print(f"cmd {c:#04x} отправлена")
    ch.write_me(0x8000)
    print("me 0x8000 отправлена")
    print("=== поток 40 с ===")
    packets, quiet = pump(ch, 40, on_jpeg)
    print(f"пакетов {packets}, тихих чтений {quiet}, jpeg {len(saved)}")
    k32.CloseHandle(ch.h)


if __name__ == "__main__":
    main()
