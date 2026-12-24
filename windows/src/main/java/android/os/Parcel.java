package android.os;

public final class Parcel {
    private Parcel() {}
    public static Parcel obtain() { return new Parcel(); }
    public void recycle() {}
}
