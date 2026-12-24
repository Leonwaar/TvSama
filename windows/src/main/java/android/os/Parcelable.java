package android.os;

public interface Parcelable {
    int PARCELABLE_WRITE_RETURN_VALUE = 1;
    int CONTENTS_FILE_DESCRIPTOR = 1;
    default int describeContents() { return 0; }
    default void writeToParcel(Parcel dest, int flags) {}
    interface Creator<T> { T createFromParcel(Parcel source); T[] newArray(int size); }
}
