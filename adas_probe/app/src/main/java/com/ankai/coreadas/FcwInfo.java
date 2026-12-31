package com.ankai.coreadas;

import android.os.Parcel;
import android.os.Parcelable;

public class FcwInfo implements Parcelable {
    public int a, b;
    public CarInfo[] c;

    public FcwInfo() {}

    protected FcwInfo(Parcel in) {
        a = in.readInt();
        b = in.readInt();
        c = in.createTypedArray(CarInfo.CREATOR);
    }

    @Override public void writeToParcel(Parcel dest, int flags) {
        dest.writeInt(a);
        dest.writeInt(b);
        dest.writeTypedArray(c, flags);
    }

    @Override public int describeContents() { return 0; }

    public static final Creator<FcwInfo> CREATOR = new Creator<FcwInfo>() {
        @Override public FcwInfo createFromParcel(Parcel in) { return new FcwInfo(in); }
        @Override public FcwInfo[] newArray(int size) { return new FcwInfo[size]; }
    };

    @Override public String toString() {
        return "FcwInfo{a=" + a + ", b=" + b + ", cars=" + (c == null ? 0 : c.length) + "}";
    }
}
