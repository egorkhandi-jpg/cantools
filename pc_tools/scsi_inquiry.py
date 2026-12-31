# -*- coding: utf-8 -*-
"""SCSI INQUIRY к регистратору (PhysicalDrive1, RTT USB Disk) через SPTI."""
import ctypes
from ctypes import wintypes

GENERIC_READ = 0x80000000
GENERIC_WRITE = 0x40000000
OPEN_EXISTING = 3
IOCTL_SCSI_PASS_THROUGH_DIRECT = 0x4D014
UCHAR = ctypes.c_ubyte

k32 = ctypes.windll.kernel32
k32.CreateFileW.argtypes = [wintypes.LPCWSTR, wintypes.DWORD, wintypes.DWORD,
                            wintypes.LPVOID, wintypes.DWORD, wintypes.DWORD, wintypes.LPVOID]
k32.CreateFileW.restype = wintypes.HANDLE
k32.DeviceIoControl.argtypes = [wintypes.HANDLE, wintypes.DWORD, wintypes.LPVOID, wintypes.DWORD,
                                wintypes.LPVOID, wintypes.DWORD, ctypes.POINTER(wintypes.DWORD), wintypes.LPVOID]
k32.DeviceIoControl.restype = wintypes.BOOL


class SPTD(ctypes.Structure):
    _fields_ = [("Length", wintypes.USHORT), ("ScsiStatus", UCHAR),
                ("PathId", UCHAR), ("TargetId", UCHAR), ("Lun", UCHAR),
                ("CdbLength", UCHAR), ("SenseInfoLength", UCHAR),
                ("DataIn", UCHAR), ("DataTransferLength", wintypes.ULONG),
                ("TimeOutValue", wintypes.ULONG), ("DataBuffer", ctypes.c_void_p),
                ("SenseInfoOffset", wintypes.ULONG), ("Cdb", UCHAR * 16)]


def scsi_cmd(handle, cdb, datalen, datain=1):
    buf = ctypes.create_string_buffer(datalen)
    s = SPTD()
    s.Length = ctypes.sizeof(SPTD)
    s.CdbLength = len(cdb)
    s.DataIn = datain
    s.DataTransferLength = datalen
    s.TimeOutValue = 5
    s.DataBuffer = ctypes.addressof(buf)
    s.SenseInfoOffset = ctypes.sizeof(SPTD)
    for i, b in enumerate(cdb):
        s.Cdb[i] = b
    ret = wintypes.DWORD(0)
    ok = k32.DeviceIoControl(handle, IOCTL_SCSI_PASS_THROUGH_DIRECT,
                             ctypes.byref(s), ctypes.sizeof(s),
                             ctypes.byref(s), ctypes.sizeof(s),
                             ctypes.byref(ret), None)
    if not ok:
        return None, "IOCTL failed %d" % k32.GetLastError()
    if s.ScsiStatus != 0:
        return None, "scsi status %d" % s.ScsiStatus
    return buf.raw[:s.DataTransferLength], None


def main():
    h = k32.CreateFileW("\\\\.\\PhysicalDrive1", GENERIC_READ | GENERIC_WRITE,
                        0, None, OPEN_EXISTING, 0, None)
    if h in (-1, 0, wintypes.HANDLE(-1).value):
        raise OSError("open failed %d" % k32.GetLastError())
    try:
        d, err = scsi_cmd(h, bytes([0x12, 0, 0, 0, 96, 0]), 96)
        if err:
            print("INQUIRY:", err)
            return
        print("vendor :", d[8:16].decode('ascii', 'replace'))
        print("product:", d[16:32].decode('ascii', 'replace'))
        print("rev    :", d[32:36].decode('ascii', 'replace'))
        d, err = scsi_cmd(h, bytes([0x12, 1, 0x00, 0, 252, 0]), 252)
        if not err:
            n = d[3]
            print("VPD pages:", [hex(b) for b in d[4:4 + n]])
        for pg in (0x80, 0x83):
            d, err = scsi_cmd(h, bytes([0x12, 1, pg, 0, 252, 0]), 252)
            print(hex(pg), err if err else repr(d[4:4 + d[3]]))
    finally:
        k32.CloseHandle(h)


if __name__ == "__main__":
    main()
