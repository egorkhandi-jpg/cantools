package com.ankai.coreadas;

import android.os.Parcel;
import android.os.Parcelable;

public class RectInt implements Parcelable {
    public int a, b, c, d;

    public RectInt() {}

    protected RectInt(Parcel in) {
        a = in.readInt();
        b = in.readInt();
        c = in.readInt();
        d = in.readInt();
    }

    @Override public void writeToParcel(Parcel dest, int flags) {
        dest.writeInt(a);
        dest.writeInt(b);
        dest.writeInt(c);
        dest.writeInt(d);
    }

    @Override public int describeContents() { return 0; }

    public static final Creator<RectInt> CREATOR = new Creator<RectInt>() {
        @Override public RectInt createFromParcel(Parcel in) { return new RectInt(in); }
        @Override public RectInt[] newArray(int size) { return new RectInt[size]; }
    };

    @Override public String toString() {
        return "RectInt{" + a + "," + b + "," + c + "," + d + "}";
    }
}
