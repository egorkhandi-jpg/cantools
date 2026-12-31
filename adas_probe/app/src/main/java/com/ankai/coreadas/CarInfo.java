package com.ankai.coreadas;

import android.os.Parcel;
import android.os.Parcelable;

public class CarInfo implements Parcelable {
    public float a, b, c;      // расстояние/скорость/относительная скорость (предположительно)
    public int d;              // тип/состояние
    public RectInt e;          // bounding box

    public CarInfo() {}

    protected CarInfo(Parcel in) {
        a = in.readFloat();
        b = in.readFloat();
        c = in.readFloat();
        d = in.readInt();
        e = in.readParcelable(RectInt.class.getClassLoader());
    }

    @Override public void writeToParcel(Parcel dest, int flags) {
        dest.writeFloat(a);
        dest.writeFloat(b);
        dest.writeFloat(c);
        dest.writeInt(d);
        dest.writeParcelable(e, flags);
    }

    @Override public int describeContents() { return 0; }

    public static final Creator<CarInfo> CREATOR = new Creator<CarInfo>() {
        @Override public CarInfo createFromParcel(Parcel in) { return new CarInfo(in); }
        @Override public CarInfo[] newArray(int size) { return new CarInfo[size]; }
    };

    @Override public String toString() {
        return "CarInfo{" + a + ", " + b + ", " + c + ", d=" + d + ", " + e + "}";
    }
}
