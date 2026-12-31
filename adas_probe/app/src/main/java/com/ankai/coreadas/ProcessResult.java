package com.ankai.coreadas;

import android.os.Parcel;
import android.os.Parcelable;

public class ProcessResult implements Parcelable {
    public float a;          // timestamp/confidence
    public AdasConfig b;
    public LdwInfo c;
    public FcwInfo d;

    public ProcessResult() {}

    protected ProcessResult(Parcel in) {
        a = in.readFloat();
        b = in.readParcelable(AdasConfig.class.getClassLoader());
        c = in.readParcelable(LdwInfo.class.getClassLoader());
        d = in.readParcelable(FcwInfo.class.getClassLoader());
    }

    @Override public void writeToParcel(Parcel dest, int flags) {
        dest.writeFloat(a);
        dest.writeParcelable(b, flags);
        dest.writeParcelable(c, flags);
        dest.writeParcelable(d, flags);
    }

    @Override public int describeContents() { return 0; }

    public static final Creator<ProcessResult> CREATOR = new Creator<ProcessResult>() {
        @Override public ProcessResult createFromParcel(Parcel in) { return new ProcessResult(in); }
        @Override public ProcessResult[] newArray(int size) { return new ProcessResult[size]; }
    };

    @Override public String toString() {
        return "ProcessResult{t=" + a + ", ldw=" + c + ", fcw=" + d + "}";
    }
}
