# -*- coding: utf-8 -*-
"""Чистый прогон: init как в libidvr (initCmdData), точный writeFrameOnce-handshake,
насос кадров с последовательным дочитыванием payload (без lseek посреди кадра)."""
import sys
import time

sys.path.insert(0, r'C:\Users\Egor\Documents\kimi\Workspaces\Can subaru\pc_tools')
from idvr_client import Yz

SS = 512


def write_full(ch, data):
    """writeFrameOnce: lseek(0)+write(ceil(len/512)*512), затем read-ack:
    lseek(0)+read(0x2200), nibble-пump, lseek(0)+read(0x2400)."""
    blocks = max(1, (len(data) + SS - 1) // SS)
    raw = data.ljust(blocks * SS, b"\0")
    import ctypes
    from ctypes import wintypes
    keep = ctypes.create_string_buffer(raw, len(raw))
    cnt = wintypes.DWORD(0)
    from idvr_client import k32
    k32.SetFilePointer(ch.h, 0, None, 0)
    if not k32.WriteFile(ch.h, keep, len(raw), ctypes.byref(cnt), None):
        raise OSError("write %d" % k32.GetLastError())
    # ack-фаза
    ch._rd(0x2200)
    sb = raw[2:8]
    ln = int.from_bytes(raw[10:12], "little") if len(raw) >= 12 else 0
    sl = 0
    while sl < min(ln + 3, len(sb)):
        b = sb[sl]
        n1 = b & 0xF or 0x10
        ch._rd(n1 * SS)
        n2 = (b >> 4) & 0xF or 0x10
        ch._rd(n2 * SS)
        sl += 1
    ch._rd(0x2400)


def cmd(cmd, arg2=0, payload=b""):
    d = bytearray()
    d += (0xAA55).to_bytes(2, "little")
    d += cmd.to_bytes(2, "little")
    d += arg2.to_bytes(2, "little")
    d += len(payload).to_bytes(2, "little")
    d += (0).to_bytes(2, "little")
    d += payload
    return bytes(d)


def me(cmd, a2=0, a3=0):
    d = bytearray()
    d += (0xAA55).to_bytes(2, "little")
    d += (0x00FF).to_bytes(2, "little")
    d += cmd.to_bytes(2, "little")
    d += (8).to_bytes(2, "little")
    d += (0).to_bytes(2, "little")
    d += a2.to_bytes(4, "little")
    d += a3.to_bytes(4, "little")
    return bytes(d)


def main():
    ch = Yz()
    print("=== init (initCmdData, тип 1) ===")
    seq = [cmd(0x31, 0), cmd(0x01), cmd(0x13, 0, bytes(6)), cmd(0x91), cmd(0x00),
           cmd(0x1D), cmd(0xFD), cmd(0x1A, 0xFF), cmd(0x31),
           me(0x8000)]
    for c in seq:
        write_full(ch, c)
    print("9 команд + Me(0x8000) отправлены")

    print("=== старт превью: Me(0x8008) + cmd 2 ===")
    write_full(ch, me(0x8008))
    write_full(ch, cmd(2))

    print("=== насок 40 с ===")
    t0 = time.time()
    packets = 0
    jpegs = 0
    while time.time() - t0 < 40:
        head = ch._rd(SS)
        if head[:2] != b"\x55\xaa":
            time.sleep(0.004)
            continue
        packets += 1
        w = int.from_bytes(head[2:4], "little") & 0xFFF
        h = int.from_bytes(head[4:6], "little") & 0xFFF
        size = int.from_bytes(head[4:8], "little")
        ln = int.from_bytes(head[6:8], "little") + 10
        need = ln if ln > 512 else (8 + size if 512 < 8 + size < 0x40000 else ln)
        blob = head
        if need > 512:
            blob += ch.read_seq(min(need - 512, 0x20000))
        pt = int.from_bytes(head[2:4], "little")
        st = int.from_bytes(head[4:6], "little")
        marks = []
        if blob.find(b"\xff\xd8") >= 0:
            marks.append("FFD8")
        if blob.find(b"\x00\x00\x00\x01") >= 0:
            marks.append("H264")
        print("[%5.1f] type=%#06x sub=%#x w=%d h=%d size=%d %s" %
              (time.time() - t0, pt, st, w, h, size, "+".join(marks)))
        if "FFD8" in marks:
            jpegs += 1
            i = blob.find(b"\xff\xd8")
            j = blob.rfind(b"\xff\xd9")
            if j > i:
                fn = r"C:\Users\Egor\AppData\Local\Temp\yzframe_%03d.jpg" % jpegs
                open(fn, "wb").write(blob[i:j + 2])
                print("   >>> JPEG", fn)
    print("пакетов", packets, "jpeg", jpegs)


if __name__ == "__main__":
    main()
