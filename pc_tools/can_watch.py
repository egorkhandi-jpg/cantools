import ctypes, sys, time, os
from ctypes import c_ulong, byref
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from can_sniff import J2534, find_j2534_drivers, pick_driver

def main():
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    ids = set(int(x, 16) for x in args[0].split(',')) if args else None
    dur = float(args[1]) if len(args) > 1 else 10.0
    show_all = '--all' in sys.argv

    _, dll = pick_driver(find_j2534_drivers())
    j = J2534(dll)
    assert j.connect(5, 500000) == 0
    assert j.set_pass_all_filter(5) == 0
    print(f"Слушаю {dur:.0f} с. IDs: {sorted(hex(x) for x in ids) if ids else 'ALL'}")
    last = {}
    t0 = time.time()
    try:
        while time.time() - t0 < dur:
            for ts, cid, data in j.read(100, 100):
                if ids is not None and cid not in ids:
                    continue
                prev = last.get(cid)
                if prev is None:
                    last[cid] = data
                    if show_all:
                        print(f"[{time.time()-t0:5.2f}] 0x{cid:03X} INIT: {data.hex(' ').upper()}")
                    continue
                if data == prev:
                    continue
                diffs = []
                for i in range(min(len(prev), len(data))):
                    if prev[i] != data[i]:
                        b_diff = prev[i] ^ data[i]
                        bits = [f"b{k}({(prev[i]>>k)&1}->{(data[i]>>k)&1})" for k in range(8) if (b_diff >> k) & 1]
                        diffs.append(f"B{i}: {prev[i]:02X}->{data[i]:02X} [{', '.join(bits)}]")
                last[cid] = data
                print(f"[{time.time()-t0:5.2f}] 0x{cid:03X}: {data.hex(' ').upper()}  | {'; '.join(diffs)}")
    except KeyboardInterrupt:
        pass
    finally:
        j.close()
        print("Готово. Уникальных ID видено:", len(last))

if __name__ == '__main__':
    main()
