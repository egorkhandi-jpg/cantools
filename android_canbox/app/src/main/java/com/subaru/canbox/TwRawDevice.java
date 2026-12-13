package com.subaru.canbox;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import java.io.FileDescriptor;

public final class TwRawDevice {
    public volatile boolean opened = false;
    public volatile String status = "Не открыто";
    public volatile long sentCount = 0;
    public volatile long lastWriteRet = -1;

    private FileDescriptor fd;

    public synchronized boolean open() {
        close();
        try {
            fd = Os.open("/dev/tw", OsConstants.O_RDWR | OsConstants.O_NONBLOCK, 0);
            opened = true;
            status = "raw /dev/tw открыт";
            return true;
        } catch (ErrnoException e) {
            opened = false;
            status = "raw open: " + e.getMessage() + " (errno=" + e.errno + ")";
            return false;
        } catch (Throwable t) {
            opened = false;
            status = "raw open: " + t;
            return false;
        }
    }

    public synchronized int writeSmsg(int what, byte[] payload) {
        if (!opened || fd == null) return -1;
        byte[] buf = TwProtocol.buildSmsg(what, payload);
        try {
            int n = Os.write(fd, buf, 0, buf.length);
            lastWriteRet = n;
            if (n == buf.length) {
                sentCount++;
            } else {
                status = "raw write ret=" + n + " (ожидалось " + buf.length + ")";
            }
            return n;
        } catch (ErrnoException e) {
            lastWriteRet = -e.errno;
            status = "raw write: " + e.getMessage() + " (errno=" + e.errno + ")";
            return -e.errno;
        } catch (Throwable t) {
            status = "raw write: " + t;
            return -1;
        }
    }

    public synchronized void close() {
        if (fd != null) {
            try { Os.close(fd); } catch (Throwable ignored) {}
            fd = null;
        }
        opened = false;
    }
}
