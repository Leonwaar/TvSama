package android.os;

import java.io.Serializable;
import java.util.ArrayList;

public final class Bundle extends BaseBundle implements Parcelable, Cloneable {
    public static final Bundle EMPTY = new Bundle();
    public Bundle() {}
    public Bundle(Bundle other) { if (other != null) map.putAll(other.map); }
    public Bundle(ClassLoader loader) {}
    public Bundle(int capacity) {}
    public void putAll(Bundle other) { map.putAll(other.map); }
    public void putBundle(String key, Bundle value) { map.put(key, value); }
    public Bundle getBundle(String key) { Object v = map.get(key); return v instanceof Bundle ? (Bundle) v : null; }
    public void putParcelable(String key, Parcelable value) { map.put(key, value); }
    @SuppressWarnings("unchecked") public <T extends Parcelable> T getParcelable(String key) { return (T) map.get(key); }
    @SuppressWarnings("unchecked") public <T> T getParcelable(String key, Class<T> clazz) { Object v = map.get(key); return clazz.isInstance(v) ? (T) v : null; }
    public void putParcelableArray(String key, Parcelable[] value) { map.put(key, value); }
    public Parcelable[] getParcelableArray(String key) { Object v = map.get(key); return v instanceof Parcelable[] ? (Parcelable[]) v : null; }
    @SuppressWarnings("unchecked") public <T> T[] getParcelableArray(String key, Class<T> clazz) { Object v = map.get(key); return v instanceof Object[] ? (T[]) v : null; }
    public void putParcelableArrayList(String key, ArrayList<? extends Parcelable> value) { map.put(key, value); }
    @SuppressWarnings("unchecked") public <T extends Parcelable> ArrayList<T> getParcelableArrayList(String key) { return (ArrayList<T>) map.get(key); }
    public void putSerializable(String key, Serializable value) { map.put(key, value); }
    public Serializable getSerializable(String key) { Object v = map.get(key); return v instanceof Serializable ? (Serializable) v : null; }
    public void putStringArrayList(String key, ArrayList<String> value) { map.put(key, value); }
    @SuppressWarnings("unchecked") public ArrayList<String> getStringArrayList(String key) { return (ArrayList<String>) map.get(key); }
    public void putFloat(String key, float value) { map.put(key, value); }
    public float getFloat(String key) { return getFloat(key, 0f); }
    public float getFloat(String key, float def) { Object v = map.get(key); return v instanceof Float ? (Float) v : def; }
    public void putCharSequence(String key, CharSequence value) { map.put(key, value); }
    public CharSequence getCharSequence(String key) { Object v = map.get(key); return v instanceof CharSequence ? (CharSequence) v : null; }
    @Override public Object clone() { return new Bundle(this); }
    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel dest, int flags) {}
    @Override public String toString() { return "Bundle" + map; }
}
