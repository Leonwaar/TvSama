package android.util;

import java.util.LinkedHashMap;
import java.util.Map;

public class LruCache<K, V> {
    private final LinkedHashMap<K, V> map = new LinkedHashMap<>(0, 0.75f, true);
    private int size, maxSize;
    public LruCache(int maxSize) { this.maxSize = maxSize; }
    protected int sizeOf(K key, V value) { return 1; }
    protected V create(K key) { return null; }
    protected void entryRemoved(boolean evicted, K key, V oldValue, V newValue) {}
    public final synchronized V get(K key) {
        V v = map.get(key);
        if (v != null) return v;
        V created = create(key);
        if (created != null) put(key, created);
        return created;
    }
    public final synchronized V put(K key, V value) {
        size += sizeOf(key, value);
        V previous = map.put(key, value);
        if (previous != null) { size -= sizeOf(key, previous); entryRemoved(false, key, previous, value); }
        trimToSize(maxSize);
        return previous;
    }
    public final synchronized V remove(K key) { V v = map.remove(key); if (v != null) { size -= sizeOf(key, v); entryRemoved(false, key, v, null); } return v; }
    public synchronized void trimToSize(int max) {
        while (size > max && !map.isEmpty()) {
            Map.Entry<K, V> eldest = map.entrySet().iterator().next();
            map.remove(eldest.getKey());
            size -= sizeOf(eldest.getKey(), eldest.getValue());
            entryRemoved(true, eldest.getKey(), eldest.getValue(), null);
        }
    }
    public final void evictAll() { trimToSize(-1); }
    public final synchronized int size() { return size; }
    public final synchronized int maxSize() { return maxSize; }
    public void resize(int maxSize) { this.maxSize = maxSize; trimToSize(maxSize); }
    public final synchronized Map<K, V> snapshot() { return new LinkedHashMap<>(map); }
}
