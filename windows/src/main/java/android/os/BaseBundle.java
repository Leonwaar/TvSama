package android.os;

import java.util.*;

public class BaseBundle {
    final LinkedHashMap<String, Object> map = new LinkedHashMap<>();
    public int size() { return map.size(); }
    public boolean isEmpty() { return map.isEmpty(); }
    public void clear() { map.clear(); }
    public boolean containsKey(String key) { return map.containsKey(key); }
    public Object get(String key) { return map.get(key); }
    public void remove(String key) { map.remove(key); }
    public Set<String> keySet() { return map.keySet(); }
    public void putString(String key, String value) { map.put(key, value); }
    public String getString(String key) { Object v = map.get(key); return v instanceof String ? (String) v : null; }
    public String getString(String key, String def) { String v = getString(key); return v == null ? def : v; }
    public void putInt(String key, int value) { map.put(key, value); }
    public int getInt(String key) { return getInt(key, 0); }
    public int getInt(String key, int def) { Object v = map.get(key); return v instanceof Integer ? (Integer) v : def; }
    public void putLong(String key, long value) { map.put(key, value); }
    public long getLong(String key) { return getLong(key, 0L); }
    public long getLong(String key, long def) { Object v = map.get(key); return v instanceof Long ? (Long) v : def; }
    public void putDouble(String key, double value) { map.put(key, value); }
    public double getDouble(String key) { return getDouble(key, 0.0); }
    public double getDouble(String key, double def) { Object v = map.get(key); return v instanceof Double ? (Double) v : def; }
    public void putBoolean(String key, boolean value) { map.put(key, value); }
    public boolean getBoolean(String key) { return getBoolean(key, false); }
    public boolean getBoolean(String key, boolean def) { Object v = map.get(key); return v instanceof Boolean ? (Boolean) v : def; }
    public void putStringArray(String key, String[] value) { map.put(key, value); }
    public String[] getStringArray(String key) { Object v = map.get(key); return v instanceof String[] ? (String[]) v : null; }
    public void putLongArray(String key, long[] value) { map.put(key, value); }
    public long[] getLongArray(String key) { Object v = map.get(key); return v instanceof long[] ? (long[]) v : null; }
    public void putIntArray(String key, int[] value) { map.put(key, value); }
    public int[] getIntArray(String key) { Object v = map.get(key); return v instanceof int[] ? (int[]) v : null; }
}
