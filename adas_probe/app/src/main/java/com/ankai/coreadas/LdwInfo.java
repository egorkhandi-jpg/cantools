package com.ankai.coreadas;

import android.os.Parcel;
import android.os.Parcelable;

public class LdwInfo implements Parcelable {
    public int a;
    public LaneInfo b;  // left
    public LaneInfo c;  // right

    public LdwInfo() {}

    protected LdwInfo(Parcel in) {
        a = in.readInt();
        b = in.readParcelable(LaneInfo.class.getClassLoader());
        c = in.readParcelable(LaneInfo.class.getClassLoader());
    }

    @Override public void writeToParcel(Parcel dest, int flags) {
        dest.writeInt(a);
        dest.writeParcelable(b, flags);
        dest.writeParcelable(c, flags);
    }

    @Override public int describeContents() { return 0; }

    public static final Creator<LdwInfo> CREATOR = new Creator<LdwInfo>() {
        @Override public LdwInfo createFromParcel(Parcel in) { return new LdwInfo(in); }
        @Override public LdwInfo[] newArray(int size) { return new LdwInfo[size]; }
    };

    @Override public String toString() {
        return "LdwInfo{a=" + a + ", L=" + b + ", R=" + c + "}";
    }
}
