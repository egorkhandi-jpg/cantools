import ctypes, sys, time, os
from ctypes import c_ulong, byref, WinDLL
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from can_sniff import find_j2534_drivers, pick_driver, PASSTHRU_MSG
from obd_scan import PID_NAMES

class RawObd:
    def __init__(self):
        _, dll = pick_driver(find_j2534_drivers())
        self.lib = WinDLL(dll)
        self.lib.PassThruOpen.restype = c_ulong
        self.lib.PassThruOpen.argtypes = [ctypes.c_char_p, ctypes.POINTER(c_ulong)]
        self.dev = c_ulong(0)
        assert self.lib.PassThruOpen(None, byref(self.dev)) == 0
        self.ch = c_ulong(0)
        assert self.lib.PassThruConnect(self.dev, 5, 0, 500000, byref(self.ch)) == 0
        mask = PASSTHRU_MSG(); mask.ProtocolID = 5; mask.DataSize = 4
        pat = PASSTHRU_MSG(); pat.ProtocolID = 5; pat.DataSize = 4
        self.fid = c_ulong(0)
        self.lib.PassThruStartMsgFilter(self.ch, 1, byref(mask), byref(pat), None, byref(self.fid))

    def send(self, cid, data):
        m = PASSTHRU_MSG(); m.ProtocolID = 5; m.TxFlags = 0; m.DataSize = 4 + len(data)
        m.Data[0:4] = cid.to_bytes(4, 'big')
        for i, b in enumerate(data): m.Data[4 + i] = b
        cnt = c_ulong(1)
        return self.lib.PassThruWriteMsgs(self.ch, byref(m), byref(cnt), 100)

    def request(self, mode, pid=None, tx_id=0x7E0, timeout=400):
        p = [mode] if pid is None else [mode, pid]
        frame = bytes([len(p)] + p) + b'\x00' * (8 - 1 - len(p))
        time.sleep(0.04)
        self.send(tx_id, frame)
        deadline = time.time() + timeout / 1000.0
        total = None
        buf = bytearray()
        while time.time() < deadline:
            msgs = (PASSTHRU_MSG * 16)()
            num = c_ulong(16)
            self.lib.PassThruReadMsgs(self.ch, msgs, byref(num), 30)
            for i in range(num.value):
                m = msgs[i]
                cid = int.from_bytes(bytes(m.Data[0:4]), 'big')
                if cid == 0x7E0 or cid < 0x7E8 or cid > 0x7EF:
                    continue
                d = bytes(m.Data[4:12])
                if len(d) < 8: d = d + b'\x00' * (8 - len(d))
                ft = d[0] >> 4
                if ft == 0:
                    ln = d[0] & 0x0F
                    resp = bytes(d[1:1 + ln])
                    if resp and resp[0] == mode + 0x40 and (pid is None or (len(resp) > 1 and resp[1] == pid)):
                        return resp
                elif ft == 1:
                    total = ((d[0] & 0x0F) << 8) | d[1]
                    buf = bytearray(d[2:])
                    self.send(tx_id, bytes([0x30, 0x00, 0x00, 0, 0, 0, 0, 0]))
                elif ft == 2 and total is not None:
                    buf.extend(d[1:])
                    if len(buf) >= total:
                        resp = bytes(buf[:total])
                        if resp and resp[0] == mode + 0x40 and (pid is None or (len(resp) > 1 and resp[1] == pid)):
                            return resp
                        total = None
        return None

    def close(self):
        self.lib.PassThruDisconnect(self.ch)
        self.lib.PassThruClose(self.dev)

def main():
    o = RawObd()
    try:
        sup = set()
        for base in range(0, 0xE0, 0x20):
            r = o.request(0x01, base)
            if not r or len(r) < 6:
                print(f"base {base:02X}: нет ответа")
                break
            bits = int.from_bytes(r[2:6], 'big')
            for i in range(1, 33):
                if bits & (1 << (32 - i)):
                    sup.add(base + i)
            if not (bits & 1):
                break
        print(f"Поддерживается PID: {len(sup)} -> {[hex(x) for x in sorted(sup)]}\n")
        print(f"{'PID':<5} {'Параметр':<34} {'Значение':<16} {'Сырые'}")
        print("-" * 75)
        for pid in sorted(sup):
            r = o.request(0x01, pid)
            if not r or len(r) < 2: continue
            data = r[2:]
            if pid in PID_NAMES:
                name, unit, fn = PID_NAMES[pid]
                try:
                    v = fn(data)
                    vs = f"{v:.2f}".rstrip('0').rstrip('.') if isinstance(v, float) else str(v)
                except Exception:
                    vs = data.hex(' ')
                print(f"0x{pid:02X}  {name:<34} {vs + ' ' + unit:<16} {data.hex(' ').upper()}")
            else:
                print(f"0x{pid:02X}  {'(стандартный)':<34} {'':<16} {data.hex(' ').upper()}")
    finally:
        o.close()

if __name__ == '__main__':
    main()
