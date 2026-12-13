# -*- coding: utf-8 -*-
"""
CAN-сниффер для Tactrix OpenPort 2.0 (J2534) — Subaru Forester SJ.
Снимает кадры CAN (OBD пины 6/14, 500 кбит/с) и пишет в CSV + консоль.
Проверка CAN ID вашей машины против cars/subaru_sj.c и xlsx.

ЗАПУСК (важно — разрядность!):
  py -3-32 can_sniff.py            <- принудительно 32-битный Python
  py can_sniff.py                  <- тот Python, что в PATH по умолчанию
  python can_sniff.py              <- как есть
Опции: --summary (только сводка), --driver N (выбрать драйвер из списка по номеру)

ТРЕБУЕТСЯ: J2534-драйвер Tactrix OpenPort 2.0 (tactrix.com, раздел Downloads).
DashSSM работает через свой протокол и драйвер НЕ ставит — нужен отдельно.
"""
import ctypes, sys, csv, time, winreg
from ctypes import (c_ulong, c_char_p, byref, POINTER, Structure, WinDLL)
os_imported = True
import os
try:
    os.system('chcp 65001 >nul')   # UTF-8 в консоли, чтобы не было кракозябр
except Exception:
    pass

PROTOCOL_CAN = 5
PROTOCOL_ISO15765 = 6
CAN_BAUD = 500000
PASS_FILTER = 1

class PASSTHRU_MSG(Structure):
    _fields_ = [("ProtocolID", c_ulong), ("RxStatus", c_ulong),
                ("TxFlags", c_ulong), ("Timestamp", c_ulong),
                ("DataSize", c_ulong), ("ExtraDataIndex", c_ulong),
                ("Data", ctypes.c_ubyte * 4128)]

def find_j2534_drivers():
    """Все зарегистрированные J2534-драйверы (32- и 64-бит ветки реестра)."""
    found = []
    seen = set()
    for sub in (r"SOFTWARE\PassThruSupport.04.04",
                r"SOFTWARE\WOW6432Node\PassThruSupport.04.04"):
        try:
            k = winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, sub)
        except OSError:
            continue
        i = 0
        while True:
            try:
                name = winreg.EnumKey(k, i); i += 1
            except OSError:
                break
            try:
                sk = winreg.OpenKey(k, name)
                dll, _ = winreg.QueryValueEx(sk, "FunctionLibrary")
                key = (name, dll)
                if key not in seen:
                    seen.add(key); found.append(key)
            except OSError:
                pass
    return found

def pick_driver(drivers, prefer_idx=None):
    if prefer_idx is not None and 0 <= prefer_idx < len(drivers):
        return drivers[prefer_idx]
    for name, dll in drivers:                       # 1) Tactrix / OpenPort
        low = (name + ' ' + dll).lower()
        if 'tactrix' in low or 'openport' in low or 'op20' in low:
            return (name, dll)
    for name, dll in drivers:                       # 2) что угодно с 'can'
        if 'can' in name.lower():
            return (name, dll)
    return drivers[0] if drivers else (None, None)

class J2534:
    def __init__(self, dll_path):
        self.lib = WinDLL(dll_path)
        self.lib.PassThruOpen.restype = c_ulong
        self.lib.PassThruOpen.argtypes = [c_char_p, POINTER(c_ulong)]
        self.lib.PassThruConnect.restype = c_ulong
        self.dev = c_ulong(0)
        r = self.lib.PassThruOpen(None, byref(self.dev))
        if r != 0: raise RuntimeError(f"PassThruOpen failed: {r}")

    def connect(self, proto, baud):
        self.ch = c_ulong(0)
        return self.lib.PassThruConnect(self.dev, proto, 0, baud, byref(self.ch))

    def set_pass_all_filter(self, proto):
        # Для CAN: маска ID из 4 нулевых байт => пропускать ВСЕ кадры
        mask = PASSTHRU_MSG(); pat = PASSTHRU_MSG()
        mask.ProtocolID = pat.ProtocolID = proto
        mask.DataSize = 4; pat.DataSize = 4
        for i in range(4):
            mask.Data[i] = 0x00; pat.Data[i] = 0x00
        fid = c_ulong(0)
        return self.lib.PassThruStartMsgFilter(self.ch, PASS_FILTER,
                                        ctypes.byref(mask), ctypes.byref(pat),
                                        None, ctypes.byref(fid))

    def read(self, n=100, timeout=100):
        msgs = (PASSTHRU_MSG * n)()
        num = c_ulong(n)
        self.lib.PassThruReadMsgs(self.ch, msgs, ctypes.byref(num), timeout)
        out = []
        for i in range(num.value):
            m = msgs[i]
            if m.DataSize >= 4:
                can_id = int.from_bytes(bytes(m.Data[0:4]), 'big') & 0x1FFFFFFF
                payload = bytes(m.Data[4:m.DataSize])
                out.append((m.Timestamp, can_id, payload))
        return out

    def close(self):
        try: self.lib.PassThruDisconnect(self.ch)
        except Exception: pass
        try: self.lib.PassThruClose(self.dev)
        except Exception: pass

def main():
    summary_only = '--summary' in sys.argv
    drv_arg = None
    for i, a in enumerate(sys.argv):
        if a == '--driver' and i+1 < len(sys.argv):
            drv_arg = int(sys.argv[i+1])

    drivers = find_j2534_drivers()
    if not drivers:
        print("J2534-драйверы не найдены в реестре.")
        print("Установите Tactrix OpenPort 2.0 J2534 driver (tactrix.com -> Downloads).")
        sys.exit(1)
    print("Найденные J2534-драйверы:")
    for i, (n, d) in enumerate(drivers):
        print(f"  [{i}] {n}\n      {d}")
    name, dll = pick_driver(drivers, drv_arg)
    print(f"\nВыбран: {name}\nDLL:    {dll}")
    bits = ctypes.sizeof(ctypes.c_void_p) * 8
    print(f"Python: {bits}-бит (если ошибка загрузки DLL — запустите {bits%32+32 if False else ''}"
          f"py -3-{32 if bits==64 else 64} can_sniff.py)")
    try:
        j = J2534(dll)
    except Exception as e:
        print(f"Не загрузился DLL/устройство: {e}")
        print("Обычно это несовпадение разрядности Python и драйвера. "
              "Для 32-битного драйвера нужен 32-битный Python: py -3-32 can_sniff.py")
        sys.exit(1)

    proto = PROTOCOL_CAN
    r = j.connect(PROTOCOL_CAN, CAN_BAUD)
    if r != 0:
        print(f"raw CAN не открылся (код {r}). Пробую ISO15765...")
        proto = PROTOCOL_ISO15765
        r = j.connect(PROTOCOL_ISO15765, CAN_BAUD)
        if r != 0:
            print(f"И ISO15765 не открылся (код {r}).")
            print("Проверьте: 1) OpenPort подключён, 2) это TACTRIX-драйвер, "
                  "3) разрядность Python совпадает с драйвером.")
            j.close(); sys.exit(1)
    print(f"Канал открыт (proto={proto}), 500k.")
    fr = j.set_pass_all_filter(proto)
    print(f"Фильтр pass-all: {'ok' if fr==0 else f'код {fr}'}")
    seconds = 0
    for i, a in enumerate(sys.argv):
        if a == '--seconds' and i+1 < len(sys.argv):
            seconds = int(sys.argv[i+1])
    if seconds: print(f"Авто-стоп через {seconds} с.")
    print("Слушаю... Ctrl+C — стоп\n")

    csvf = open('can_log.csv', 'w', newline='')
    w = csv.writer(csvf); w.writerow(['t_ms', 'id_hex', 'dlc', 'data_hex'])
    seen = {}; t0 = time.time(); last_err = 0; n = 0
    try:
        while True:
            for ts, cid, data in j.read():
                seen.setdefault(cid, [0, data]); seen[cid][0] += 1; seen[cid][1] = data; n += 1
                w.writerow([ts, f"{cid:03X}", len(data), data.hex(' ').upper()])
                if not summary_only:
                    print(f"{(time.time()-t0):7.2f}s  ID {cid:03X}  [{len(data)}]  {data.hex(' ').upper()}")
            if seconds and (time.time() - t0) >= seconds: break
            time.sleep(0.01)
    except KeyboardInterrupt:
        pass
    finally:
        csvf.close(); j.close()
    print(f"\nПринято кадров: {n}")

    print("\n===== СВОДКА: уникальные ID =====")
    for cid in sorted(seen):
        cnt, data = seen[cid]
        print(f"0x{cid:03X}  {cnt:>8}  {data.hex(' ').upper()}")
    print(f"\nВсего ID: {len(seen)}. Лог: can_log.csv")
    expected = {0x002:'руль',0x0D1:'скорость',0x140:'напряжение',0x141:'тахо',
                0x148:'передача',0x152:'свет',0x281:'климат',0x282:'ремень',
                0x360:'темп',0x374:'двери',0x376:'подсветка',0x6D0:'омыватель',0x6D1:'одометр'}
    print("\n===== Сверка с subaru_sj.c =====")
    for cid, desc in expected.items():
        mark = "ЕСТЬ" if cid in seen else "нет (может быть на кузовной шине)"
        print(f"  0x{cid:03X} {desc:<12} {mark}")

if __name__ == '__main__':
    main()
