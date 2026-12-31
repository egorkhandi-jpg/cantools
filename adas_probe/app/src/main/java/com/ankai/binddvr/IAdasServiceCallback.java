package com.ankai.binddvr;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

import com.ankai.coreadas.ProcessResult;

/**
 * AIDL-эквивалент com.ankai.binddvr.IAdasServiceCallback.
 * Коды: 1 J(Z) 2 E(ProcessResult) 3 C(I) 4 q(ZZ) 5 c(I) 6 b(I)
 */
public interface IAdasServiceCallback extends IInterface {
    String DESCRIPTOR = "com.ankai.binddvr.IAdasServiceCallback";

    void J(boolean v) throws RemoteException;
    void E(ProcessResult r) throws RemoteException;
    void C(int v) throws RemoteException;
    void q(boolean v1, boolean v2) throws RemoteException;
    void c(int v) throws RemoteException;
    void b(int v) throws RemoteException;

    abstract class Stub extends Binder implements IAdasServiceCallback {
        public Stub() { attachInterface(this, DESCRIPTOR); }

        public static IAdasServiceCallback asInterface(IBinder obj) {
            if (obj == null) return null;
            IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
            if (iin instanceof IAdasServiceCallback) return (IAdasServiceCallback) iin;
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
                    J(data.readInt() != 0);
                    return true;
                }
                case 2: {
                    data.enforceInterface(DESCRIPTOR);
                    ProcessResult r = null;
                    if (data.readInt() != 0) r = ProcessResult.CREATOR.createFromParcel(data);
                    E(r);
                    return true;
                }
                case 3: {
                    data.enforceInterface(DESCRIPTOR);
                    C(data.readInt());
                    return true;
                }
                case 4: {
                    data.enforceInterface(DESCRIPTOR);
                    boolean v1 = data.readInt() != 0;
                    boolean v2 = data.readInt() != 0;
                    q(v1, v2);
                    return true;
                }
                case 5: {
                    data.enforceInterface(DESCRIPTOR);
                    c(data.readInt());
                    return true;
                }
                case 6: {
                    data.enforceInterface(DESCRIPTOR);
                    b(data.readInt());
                    return true;
                }
            }
            return super.onTransact(code, data, reply, flags);
        }
    }

    class Proxy implements IAdasServiceCallback {
        private final IBinder mRemote;
        Proxy(IBinder remote) { mRemote = remote; }

        @Override public IBinder asBinder() { return mRemote; }

        @Override public void J(boolean v) throws RemoteException {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(v ? 1 : 0);
                mRemote.transact(1, data, null, IBinder.FLAG_ONEWAY);
            } finally { data.recycle(); }
        }

        @Override public void E(ProcessResult r) throws RemoteException {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                if (r != null) { data.writeInt(1); r.writeToParcel(data, 0); }
                else data.writeInt(0);
                mRemote.transact(2, data, null, IBinder.FLAG_ONEWAY);
            } finally { data.recycle(); }
        }

        @Override public void C(int v) throws RemoteException {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(v);
                mRemote.transact(3, data, null, IBinder.FLAG_ONEWAY);
            } finally { data.recycle(); }
        }

        @Override public void q(boolean v1, boolean v2) throws RemoteException {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(v1 ? 1 : 0);
                data.writeInt(v2 ? 1 : 0);
                mRemote.transact(4, data, null, IBinder.FLAG_ONEWAY);
            } finally { data.recycle(); }
        }

        @Override public void c(int v) throws RemoteException {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(v);
                mRemote.transact(5, data, null, IBinder.FLAG_ONEWAY);
            } finally { data.recycle(); }
        }

        @Override public void b(int v) throws RemoteException {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(v);
                mRemote.transact(6, data, null, IBinder.FLAG_ONEWAY);
            } finally { data.recycle(); }
        }
    }
}
