package com.ankai.coreadas;

import android.os.Parcel;
import android.os.Parcelable;

public class AdasConfig implements Parcelable {
    public int a;            // isCalibCredible
    public float b, c;       // x, y (vanishing point)
    public float d, e;       // vehicleHeight, vehicleWidth
    public int f, g, h, i;   // ldw/fcw/ped/dfw sensitivity
    public int j, k, l, m;   // ldw/fcw/ped/dfw minVelocity
    public int n, o, p, q, r; // isLdw/isFcw/isStopgo/isPed/isDfw enable

    public AdasConfig() {}

    protected AdasConfig(Parcel in) {
        a = in.readInt();
        b = in.readFloat();
        c = in.readFloat();
        d = in.readFloat();
        e = in.readFloat();
        f = in.readInt();
        g = in.readInt();
        h = in.readInt();
        i = in.readInt();
        j = in.readInt();
        k = in.readInt();
        l = in.readInt();
        m = in.readInt();
        n = in.readInt();
        o = in.readInt();
        p = in.readInt();
        q = in.readInt();
        r = in.readInt();
    }

    @Override public void writeToParcel(Parcel dest, int flags) {
        dest.writeInt(a);
        dest.writeFloat(b);
        dest.writeFloat(c);
        dest.writeFloat(d);
        dest.writeFloat(e);
        dest.writeInt(f); dest.writeInt(g); dest.writeInt(h); dest.writeInt(i);
        dest.writeInt(j); dest.writeInt(k); dest.writeInt(l); dest.writeInt(m);
        dest.writeInt(n); dest.writeInt(o); dest.writeInt(p); dest.writeInt(q);
        dest.writeInt(r);
    }

    @Override public int describeContents() { return 0; }

    public static final Creator<AdasConfig> CREATOR = new Creator<AdasConfig>() {
        @Override public AdasConfig createFromParcel(Parcel in) { return new AdasConfig(in); }
        @Override public AdasConfig[] newArray(int size) { return new AdasConfig[size]; }
    };

    @Override public String toString() {
        return "AdasConfig{isCalibCredible=" + a + ", x=" + b + ", y=" + c
                + ", vh=" + d + ", vw=" + e
                + ", sens=" + f + "/" + g + "/" + h + "/" + i
                + ", minVel=" + j + "/" + k + "/" + l + "/" + m
                + ", en=" + n + "/" + o + "/" + p + "/" + q + "/" + r + "}";
    }
}
