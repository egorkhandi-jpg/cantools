# -*- coding: utf-8 -*-
"""Сканер стандартных OBD-II PID через Tactrix OpenPort 2.0 (J2534, ISO15765).
Запуск: py -3-32 obd_scan.py [--watch]"""
import ctypes, sys, time, os
from ctypes import c_ulong, byref, POINTER, WinDLL
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from can_sniff import find_j2534_drivers, pick_driver, PASSTHRU_MSG

PROTOCOL_ISO15765 = 6
CAN_BAUD = 500000
FLOW_CONTROL_FILTER = 3
ISO15765_FRAME_PAD = 0x00000040

def make_msg(can_id, payload, pad=True):
    m = PASSTHRU_MSG()
    m.ProtocolID = PROTOCOL_ISO15765
    m.TxFlags = ISO15765_FRAME_PAD if pad else 0
    m.DataSize = 4 + len(payload)
    m.Data[0:4] = can_id.to_bytes(4, 'big')
    for i, b in enumerate(payload):
        m.Data[4 + i] = b
    return m

class Obd:
    def __init__(self):
        drivers = find_j2534_drivers()
        name, dll = pick_driver(drivers)
        print(f"Драйвер: {name}\nDLL: {dll}")
        self.lib = WinDLL(dll)
        self.lib.PassThruOpen.restype = c_ulong
        self.lib.PassThruOpen.argtypes = [ctypes.c_char_p, POINTER(c_ulong)]
        self.dev = c_ulong(0)
        r = self.lib.PassThruOpen(None, byref(self.dev))
        if r != 0:
            raise RuntimeError(f"PassThruOpen error {r} (проверь, не занят ли OpenPort другой программой)")
        self.ch = c_ulong(0)
        r = self.lib.PassThruConnect(self.dev, PROTOCOL_ISO15765, 0, CAN_BAUD, byref(self.ch))
        if r != 0:
            r = self.lib.PassThruConnect(self.dev, PROTOCOL_ISO15765, ISO15765_FRAME_PAD, CAN_BAUD, byref(self.ch))
        if r != 0:
            self.lib.PassThruClose(self.dev)
            raise RuntimeError(f"PassThruConnect(ISO15765) error {r}")
        mask = make_msg(0x7FF, [], pad=False); mask.DataSize = 4
        pat  = make_msg(0x7E8, [], pad=False); pat.DataSize = 4
        fc   = make_msg(0x7E0, [], pad=False); fc.DataSize = 4
        fid = c_ulong(0)
        r = self.lib.PassThruStartMsgFilter(self.ch, FLOW_CONTROL_FILTER, byref(mask), byref(pat), byref(fc), byref(fid))
        if r != 0:
            print(f"Предупреждение: FlowControlFilter вернул {r}")
        self.filter_id = fid

    def request(self, mode, pid=None, tx_id=0x7E0, timeout=250):
        payload = [mode] if pid is None else [mode, pid]
        n = len(payload)
        msg = make_msg(tx_id, [n] + payload, pad=True)
        cnt = c_ulong(1)
        r = self.lib.PassThruWriteMsgs(self.ch, byref(msg), byref(cnt), 100)
        if r != 0:
            if '--debug' in sys.argv:
                print(f"  [dbg] WriteMsgs(mode={mode:02X}, pid={pid}) error {r}, cnt={cnt.value}")
            return None, f"WriteMsgs error {r}"

        frames = []
        t0 = time.time()
        expected_cf = False
        while (time.time() - t0) * 1000 < timeout:
            msgs = (PASSTHRU_MSG * 16)()
            num = c_ulong(16)
            rr = self.lib.PassThruReadMsgs(self.ch, msgs, byref(num), 50)
            if '--debug' in sys.argv and rr not in (0, 0x16):
                print(f"  [dbg] ReadMsgs ret={rr:#x} num={num.value}")
            for i in range(num.value):
                m = msgs[i]
                if '--debug' in sys.argv:
                    print(f"  [dbg] RX st={m.RxStatus:#x} id={int.from_bytes(bytes(m.Data[0:4]), 'big'):#x} data={bytes(m.Data[4:m.DataSize]).hex(' ')}")
                if m.RxStatus & 0x01:  # TX echo
                    continue
                if m.DataSize < 5:
                    continue
                rx_id = int.from_bytes(bytes(m.Data[0:4]), 'big')
                d = bytes(m.Data[4:m.DataSize])
                pci = d[0]
                ftype = pci >> 4
                if ftype == 0:  # Single Frame
                    ln = pci & 0x0F
                    return rx_id, d[1:1 + ln]
                elif ftype == 1:  # First Frame
                    total = ((pci & 0x0F) << 8) | d[1]
                    buf = bytearray(d[2:])
                    expected_cf = (total, buf, rx_id)
                elif ftype == 2 and expected_cf:  # Consecutive Frame
                    total, buf, rid = expected_cf
                    buf.extend(d[1:])
                    if len(buf) >= total:
                        return rid, bytes(buf[:total])
                    expected_cf = (total, buf, rid)
        return None, None

    def close(self):
        try:
            if self.filter_id:
                self.lib.PassThruStopMsgFilter(self.ch, self.filter_id)
        except Exception:
            pass
        try: self.lib.PassThruDisconnect(self.ch)
        except Exception: pass
        try: self.lib.PassThruClose(self.dev)
        except Exception: pass

PID_NAMES = {
    0x04: ("Расчётная нагрузка", "%", lambda a: a[0] * 100 / 255),
    0x05: ("Температура ОЖ", "°C", lambda a: a[0] - 40),
    0x06: ("Краткоср. коррекция B1", "%", lambda a: (a[0] - 128) * 100 / 128),
    0x07: ("Долгоср. коррекция B1", "%", lambda a: (a[0] - 128) * 100 / 128),
    0x08: ("Краткоср. коррекция B2", "%", lambda a: (a[0] - 128) * 100 / 128),
    0x09: ("Долгоср. коррекция B2", "%", lambda a: (a[0] - 128) * 100 / 128),
    0x0A: ("Давление топлива", "кПа", lambda a: a[0] * 3),
    0x0B: ("Давление во впуске (MAP)", "кПа", lambda a: a[0]),
    0x0C: ("Обороты двигателя", "об/мин", lambda a: ((a[0] << 8) | a[1]) / 4),
    0x0D: ("Скорость", "км/ч", lambda a: a[0]),
    0x0E: ("Угол опережения зажигания", "°", lambda a: a[0] / 2 - 64),
    0x0F: ("Температура впускного воздуха", "°C", lambda a: a[0] - 40),
    0x10: ("Расход воздуха (MAF)", "г/с", lambda a: ((a[0] << 8) | a[1]) / 100),
    0x11: ("Положение дросселя", "%", lambda a: a[0] * 100 / 255),
    0x14: ("Лямбда B1S1", "В", lambda a: a[0] / 200),
    0x15: ("Лямбда B1S2", "В", lambda a: a[0] / 200),
    0x1F: ("Время работы двигателя", "с", lambda a: (a[0] << 8) | a[1]),
    0x21: ("Пробег с зажжённым MIL", "км", lambda a: (a[0] << 8) | a[1]),
    0x22: ("Давление в рампе (относит.)", "кПа", lambda a: 0.079 * ((a[0] << 8) | a[1])),
    0x2E: ("Продувка адсорбера", "%", lambda a: a[0] * 100 / 255),
    0x2F: ("Уровень топлива", "%", lambda a: a[0] * 100 / 255),
    0x30: ("Прогревов с момента сброса", "", lambda a: a[0]),
    0x31: ("Пробег с момента сброса", "км", lambda a: (a[0] << 8) | a[1]),
    0x33: ("Атмосферное давление", "кПа", lambda a: a[0]),
    0x42: ("Напряжение ЭБУ", "В", lambda a: ((a[0] << 8) | a[1]) / 1000),
    0x43: ("Абсолютная нагрузка", "%", lambda a: ((a[0] << 8) | a[1]) * 100 / 255),
    0x44: ("Лямбда (командная)", "", lambda a: ((a[0] << 8) | a[1]) / 32768),
    0x45: ("Относит. положение дросселя", "%", lambda a: a[0] * 100 / 255),
    0x46: ("Температура наружного воздуха", "°C", lambda a: a[0] - 40),
    0x47: ("Дроссель B", "%", lambda a: a[0] * 100 / 255),
    0x49: ("Педаль газа D", "%", lambda a: a[0] * 100 / 255),
    0x4A: ("Педаль газа E", "%", lambda a: a[0] * 100 / 255),
    0x4C: ("Привод дросселя (команд.)", "%", lambda a: a[0] * 100 / 255),
    0x5C: ("Температура масла", "°C", lambda a: a[0] - 40),
    0x5E: ("Расход топлива", "л/ч", lambda a: ((a[0] << 8) | a[1]) / 20),
    0x61: ("Запрос момента водителем", "%", lambda a: a[0] - 125),
    0x62: ("Фактический момент", "%", lambda a: a[0] - 125),
    0x63: ("Опорный момент двигателя", "Нм", lambda a: (a[0] << 8) | a[1]),
}

def supported_set(obd):
    supported = set()
    base = 0x00
    while base <= 0xE0:
        rid, resp = obd.request(0x01, base)
        if not resp or len(resp) < 6 or resp[0] != 0x41:
            break
        bits = int.from_bytes(resp[2:6], 'big')
        for i in range(1, 33):
            if bits & (1 << (32 - i)):
                supported.add(base + i)
        if not (bits & 1):
            break
        base += 0x20
    return supported

def decode_dtc(a, b):
    prefix = "PCBU"[(a >> 6) & 3]
    return f"{prefix}{(a >> 4) & 3:X}{a & 0x0F:X}{b:02X}"

def main():
    watch = '--watch' in sys.argv
    obd = Obd()
    try:
        print("\n=== ИДЕНТИФИКАЦИЯ (Mode 09) ===")
        for pid, label in [(0x02, "VIN"), (0x04, "Calibration ID"), (0x0A, "ECU Name")]:
            rid, resp = obd.request(0x09, pid)
            if resp and resp[0] == 0x49:
                txt = bytes(resp[2:]).split(b'\x00')[0].decode('ascii', 'replace').strip()
                print(f"  {label:<15}: {txt}")
            else:
                print(f"  {label:<15}: нет ответа")

        print("\n=== ОШИБКИ (Mode 03 / 07) ===")
        for mode, label in [(0x03, "Подтверждённые DTC"), (0x07, "Ожидающие DTC")]:
            rid, resp = obd.request(mode)
            if resp and resp[0] == mode + 0x40:
                codes = [decode_dtc(resp[i], resp[i+1]) for i in range(1, len(resp) - 1, 2)
                         if resp[i] != 0 or resp[i+1] != 0]
                print(f"  {label:<22}: {', '.join(codes) if codes else 'нет'}")

        print("\n=== ПОДДЕРЖИВАЕМЫЕ PID (Mode 01) ===")
        sup = supported_set(obd)
        print(f"Всего поддерживается PID: {len(sup)}")

        def show_live():
            rows = []
            for pid in sorted(sup):
                rid, resp = obd.request(0x01, pid, timeout=150)
                if not resp or len(resp) < 2 or resp[0] != 0x41 or resp[1] != pid:
                    continue
                data = resp[2:]
                if pid in PID_NAMES:
                    name, unit, fn = PID_NAMES[pid]
                    try:
                        val = fn(data)
                        sval = f"{val:.2f}".rstrip('0').rstrip('.') if isinstance(val, float) else str(val)
                    except Exception:
                        sval = data.hex(' ')
                    rows.append((f"0x{pid:02X}", name, f"{sval} {unit}".strip(), data.hex(' ').upper()))
                else:
                    rows.append((f"0x{pid:02X}", "(стандартный PID)", "", data.hex(' ').upper()))
            return rows

        rows = show_live()
        print(f"\n{'PID':<6} {'Параметр':<34} {'Значение':<16} {'Сырые байты'}")
        print("-" * 78)
        for pid_s, name, val, raw in rows:
            print(f"{pid_s:<6} {name:<34} {val:<16} {raw}")

        if watch:
            print("\n--- LIVE (Ctrl+C — стоп) ---")
            try:
                while True:
                    time.sleep(1)
                    rows = {r[0]: r for r in show_live()}
                    line = []
                    for k in ("0x0C", "0x0D", "0x05", "0x11", "0x04", "0x42", "0x2F"):
                        if k in rows:
                            line.append(f"{rows[k][1]}: {rows[k][2]}")
                    print(" | ".join(line))
            except KeyboardInterrupt:
                pass
    finally:
        obd.close()

if __name__ == '__main__':
    main()
