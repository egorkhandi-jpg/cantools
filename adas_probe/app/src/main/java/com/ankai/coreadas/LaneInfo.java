package com.ankai.coreadas;

import android.graphics.Point;
import android.os.Parcel;
import android.os.Parcelable;

public class LaneInfo implements Parcelable {
    public int a;
    public Point[] b;

    public LaneInfo() {}

    protected LaneInfo(Parcel in) {
        a = in.readInt();
        b = in.createTypedArray(Point.CREATOR);
    }

    @Override public void writeToParcel(Parcel dest, int flags) {
        dest.writeInt(a);
        dest.writeTypedArray(b, flags);
    }

    @Override public int describeContents() { return 0; }

    public static final Creator<LaneInfo> CREATOR = new Creator<LaneInfo>() {
        @Override public LaneInfo createFromParcel(Parcel in) { return new LaneInfo(in); }
        @Override public LaneInfo[] newArray(int size) { return new LaneInfo[size]; }
    };

    @Override public String toString() {
        return "LaneInfo{a=" + a + ", pts=" + (b == null ? 0 : b.length) + "}";
    }
}
