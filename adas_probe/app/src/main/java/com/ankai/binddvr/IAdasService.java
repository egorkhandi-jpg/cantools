package com.ankai.binddvr;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

import com.ankai.coreadas.AdasConfig;

/**
 * AIDL-эквивалент com.ankai.binddvr.IAdasService, восстановлен реверсом bdCarDvr.apk.
 * Коды транзакций (порядок объявления в оригинальном AIDL):
 * 1 S(Z) 2 x()Z 3 V(FF) 4 N(AdasConfig) 5 z()AdasConfig 6 y(Z) 7 r()Z 8 e()Z
 * 9 o(I)I 10 g(I)Z 11 B(I,IAdasServiceCallback) 12 l(I,IAdasServiceCallback)I 13 a(Bundle)Bundle
 */
public interface IAdasService extends IInterface {
    String DESCRIPTOR = "com.ankai.binddvr.IAdasService";

    void S(boolean v) throws RemoteException;
    boolean x() throws RemoteException;
    void V(float v1, float v2) throws RemoteException;
    void N(AdasConfig cfg) throws RemoteException;
    AdasConfig z() throws RemoteException;
    void y(boolean v) throws RemoteException;
    boolean r() throws RemoteException;
    boolean e() throws RemoteException;
    int o(int v) throws RemoteException;
    boolean g(int v) throws RemoteException;
    void B(int v, IAdasServiceCallback cb) throws RemoteException;
    int l(int v, IAdasServiceCallback cb) throws RemoteException;
    Bundle a(Bundle b) throws RemoteException;

    abstract class Stub extends Binder implements IAdasService {
        public Stub() { attachInterface(this, DESCRIPTOR); }

        public static IAdasService asInterface(IBinder obj) {
            if (obj == null) return null;
            IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
            if (iin instanceof IAdasService) return (IAdasService) iin;
            return new Proxy(obj);
        }

        @Override public IBinder asBinder() { return this; }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            switch (code) {
                case 1: {
                    data.enforceInterface(DESCRIPTOR);
                    boolean v = data.readInt() != 0;
                    S(v);
                    reply.writeNoException();
                    return true;
                }
                case 2: {
                    data.enforceInterface(DESCRIPTOR);
                    boolean r = x();
                    reply.writeNoException();
                    reply.writeInt(r ? 1 : 0);
                    return true;
                }
                case 3: {
                    data.enforceInterface(DESCRIPTOR);
                    float v1 = data.readFloat();
                    float v2 = data.readFloat();
                    V(v1, v2);
                    reply.writeNoException();
                    return true;
                }
                case 4: {
                    data.enforceInterface(DESCRIPTOR);
                    AdasConfig cfg = null;
                    if (data.readInt() != 0) cfg = AdasConfig.CREATOR.createFromParcel(data);
                    N(cfg);
                    reply.writeNoException();
                    return true;
                }
                case 5: {
                    data.enforceInterface(DESCRIPTOR);
                    AdasConfig r = z();
                    reply.writeNoException();
                    if (r != null) { reply.writeInt(1); r.writeToParcel(reply, 1); }
                    else reply.writeInt(0);
                    return true;
                }
                case 6: {
                    data.enforceInterface(DESCRIPTOR);
                    boolean v = data.readInt() != 0;
                    y(v);
                    reply.writeNoException();
                    return true;
                }
                case 7: {
                    data.enforceInterface(DESCRIPTOR);
                    boolean r = r();
                    reply.writeNoException();
                    reply.writeInt(r ? 1 : 0);
                    return true;
                }
                case 8: {
                    data.enforceInterface(DESCRIPTOR);
                    boolean r = e();
                    reply.writeNoException();
                    reply.writeInt(r ? 1 : 0);
                    return true;
                }
                case 9: {
                    data.enforceInterface(DESCRIPTOR);
                    int v = data.readInt();
                    int r = o(v);
                    reply.writeNoException();
                    reply.writeInt(r);
                    return true;
                }
                case 10: {
                    data.enforceInterface(DESCRIPTOR);
                    int v = data.readInt();
                    boolean r = g(v);
                    reply.writeNoException();
                    reply.writeInt(r ? 1 : 0);
                    return true;
                }
                case 11: {
                    data.enforceInterface(DESCRIPTOR);
                    int v = data.readInt();
                    IAdasServiceCallback cb = IAdasServiceCallback.Stub.asInterface(data.readStrongBinder());
                    B(v, cb);
                    reply.writeNoException();
                    return true;
                }
                case 12: {
                    data.enforceInterface(DESCRIPTOR);
                    int v = data.readInt();
                    IAdasServiceCallback cb = IAdasServiceCallback.Stub.asInterface(data.readStrongBinder());
                    int r = l(v, cb);
                    reply.writeNoException();
                    reply.writeInt(r);
                    return true;
                }
                case 13: {
                    data.enforceInterface(DESCRIPTOR);
                    Bundle b = null;
                    if (data.readInt() != 0) b = Bundle.CREATOR.createFromParcel(data);
                    Bundle r = a(b);
                    reply.writeNoException();
                    if (r != null) { reply.writeInt(1); r.writeToParcel(reply, 1); }
                    else reply.writeInt(0);
                    return true;
                }
            }
            return super.onTransact(code, data, reply, flags);
        }
    }

    class Proxy implements IAdasService {
        private final IBinder mRemote;
        Proxy(IBinder remote) { mRemote = remote; }

        @Override public IBinder asBinder() { return mRemote; }

        @Override public void S(boolean v) throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(v ? 1 : 0);
                mRemote.transact(1, data, reply, 0);
                reply.readException();
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public boolean x() throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                mRemote.transact(2, data, reply, 0);
                reply.readException();
                return reply.readInt() != 0;
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public void V(float v1, float v2) throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeFloat(v1);
                data.writeFloat(v2);
                mRemote.transact(3, data, reply, 0);
                reply.readException();
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public void N(AdasConfig cfg) throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                if (cfg != null) { data.writeInt(1); cfg.writeToParcel(data, 0); }
                else data.writeInt(0);
                mRemote.transact(4, data, reply, 0);
                reply.readException();
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public AdasConfig z() throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                mRemote.transact(5, data, reply, 0);
                reply.readException();
                if (reply.readInt() != 0) return AdasConfig.CREATOR.createFromParcel(reply);
                return null;
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public void y(boolean v) throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(v ? 1 : 0);
                mRemote.transact(6, data, reply, 0);
                reply.readException();
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public boolean r() throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                mRemote.transact(7, data, reply, 0);
                reply.readException();
                return reply.readInt() != 0;
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public boolean e() throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                mRemote.transact(8, data, reply, 0);
                reply.readException();
                return reply.readInt() != 0;
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public int o(int v) throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(v);
                mRemote.transact(9, data, reply, 0);
                reply.readException();
                return reply.readInt();
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public boolean g(int v) throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(v);
                mRemote.transact(10, data, reply, 0);
                reply.readException();
                return reply.readInt() != 0;
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public void B(int v, IAdasServiceCallback cb) throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(v);
                data.writeStrongBinder(cb == null ? null : cb.asBinder());
                mRemote.transact(11, data, reply, 0);
                reply.readException();
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public int l(int v, IAdasServiceCallback cb) throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(v);
                data.writeStrongBinder(cb == null ? null : cb.asBinder());
                mRemote.transact(12, data, reply, 0);
                reply.readException();
                return reply.readInt();
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public Bundle a(Bundle b) throws RemoteException {
            Parcel data = Parcel.obtain(); Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                if (b != null) { data.writeInt(1); b.writeToParcel(data, 0); }
                else data.writeInt(0);
                mRemote.transact(13, data, reply, 0);
                reply.readException();
                if (reply.readInt() != 0) return Bundle.CREATOR.createFromParcel(reply);
                return null;
            } finally { data.recycle(); reply.recycle(); }
        }
    }
}
