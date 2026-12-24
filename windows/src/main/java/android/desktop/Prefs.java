package android.desktop;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.*;

/**
 * SharedPreferences du bureau : un fichier JSON par nom (shared_prefs/&lt;nom&gt;.json), lu une
 * fois, écrit en arrière-plan de façon atomique et groupée, comme apply() sur Android.
 */
public final class Prefs implements SharedPreferences {
    private static final Map<String, Prefs> INSTANCES = new ConcurrentHashMap<>();
    private static final ScheduledExecutorService WRITER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "tvsama-prefs"); t.setDaemon(true); return t;
    });
    static {
        Runtime.getRuntime().addShutdownHook(new Thread(Prefs::flushAll, "tvsama-prefs-flush"));
    }

    public static Prefs get(String name) { return INSTANCES.computeIfAbsent(name, Prefs::new); }
    public static void flushAll() { for (Prefs p : INSTANCES.values()) p.writeNow(); }

    private final String name;
    private final File file;
    private final Map<String, Object> values = new ConcurrentHashMap<>();
    private final Map<OnSharedPreferenceChangeListener, Boolean> listeners = Collections.synchronizedMap(new WeakHashMap<>());
    private final Object lock = new Object();
    private boolean dirty;
    private ScheduledFuture<?> pending;

    private Prefs(String name) {
        this.name = name;
        this.file = new File(Paths.dir("shared_prefs"), sanitize(name) + ".json");
        load();
    }
    private static String sanitize(String name) { return name.replaceAll("[^A-Za-z0-9._-]", "_"); }

    private void load() {
        if (!file.isFile()) return;
        try {
            JSONObject root = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            for (String key : root.keySet()) {
                JSONObject entry = root.optJSONObject(key);
                if (entry == null) continue;
                switch (entry.optString("t")) {
                    case "s": values.put(key, entry.getString("v")); break;
                    case "i": values.put(key, entry.getInt("v")); break;
                    case "l": values.put(key, entry.getLong("v")); break;
                    case "f": values.put(key, (float) entry.getDouble("v")); break;
                    case "b": values.put(key, entry.getBoolean("v")); break;
                    case "set": {
                        JSONArray array = entry.getJSONArray("v");
                        Set<String> set = new HashSet<>();
                        for (int i = 0; i < array.length(); i++) set.add(array.getString(i));
                        values.put(key, set);
                        break;
                    }
                    default: break;
                }
            }
        } catch (Exception e) {
            android.util.Log.w("TvSama", "Préférences " + name + " illisibles, conservées à part", e);
            file.renameTo(new File(file.getPath() + ".corrompu-" + System.currentTimeMillis()));
        }
    }

    private void scheduleWrite() {
        synchronized (lock) {
            dirty = true;
            if (pending == null || pending.isDone()) pending = WRITER.schedule(this::writeNow, 400, TimeUnit.MILLISECONDS);
        }
    }

    void writeNow() {
        synchronized (lock) {
            if (!dirty) return;
            dirty = false;
        }
        JSONObject root = new JSONObject();
        for (Map.Entry<String, Object> e : new TreeMap<>(values).entrySet()) {
            Object v = e.getValue();
            JSONObject entry = new JSONObject();
            if (v instanceof String) entry.put("t", "s").put("v", v);
            else if (v instanceof Integer) entry.put("t", "i").put("v", v);
            else if (v instanceof Long) entry.put("t", "l").put("v", v);
            else if (v instanceof Float) entry.put("t", "f").put("v", (double) (Float) v);
            else if (v instanceof Boolean) entry.put("t", "b").put("v", v);
            else if (v instanceof Set) entry.put("t", "set").put("v", new JSONArray((Set<?>) v));
            else continue;
            root.put(e.getKey(), entry);
        }
        try {
            File temp = new File(file.getPath() + ".tmp");
            Files.write(temp.toPath(), root.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            android.util.Log.e("TvSama", "Écriture des préférences " + name + " impossible", e);
        }
    }

    @Override public Map<String, ?> getAll() { return new HashMap<>(values); }
    @Override public String getString(String key, String defValue) { Object v = values.get(key); return v instanceof String ? (String) v : defValue; }
    @SuppressWarnings("unchecked")
    @Override public Set<String> getStringSet(String key, Set<String> defValues) { Object v = values.get(key); return v instanceof Set ? (Set<String>) v : defValues; }
    @Override public int getInt(String key, int defValue) { Object v = values.get(key); if (v == null) return defValue; if (v instanceof Integer) return (Integer) v; throw new ClassCastException(key); }
    @Override public long getLong(String key, long defValue) { Object v = values.get(key); if (v == null) return defValue; if (v instanceof Long) return (Long) v; throw new ClassCastException(key); }
    @Override public float getFloat(String key, float defValue) { Object v = values.get(key); if (v == null) return defValue; if (v instanceof Float) return (Float) v; throw new ClassCastException(key); }
    @Override public boolean getBoolean(String key, boolean defValue) { Object v = values.get(key); if (v == null) return defValue; if (v instanceof Boolean) return (Boolean) v; throw new ClassCastException(key); }
    @Override public boolean contains(String key) { return values.containsKey(key); }
    @Override public Editor edit() { return new EditorImpl(); }
    @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) { listeners.put(listener, Boolean.TRUE); }
    @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) { listeners.remove(listener); }

    private void notifyChanged(List<String> keys) {
        if (keys.isEmpty()) return;
        List<OnSharedPreferenceChangeListener> copy;
        synchronized (listeners) { copy = new ArrayList<>(listeners.keySet()); }
        if (copy.isEmpty()) return;
        Runnable dispatch = () -> { for (String k : keys) for (OnSharedPreferenceChangeListener l : copy) l.onSharedPreferenceChanged(this, k); };
        android.os.Handler.runOnMain(dispatch);
    }

    private final class EditorImpl implements Editor {
        private final Map<String, Object> modified = new HashMap<>();
        private boolean clear;
        private final Object REMOVED = new Object();
        @Override public Editor putString(String key, String value) { modified.put(key, value == null ? REMOVED : value); return this; }
        @Override public Editor putStringSet(String key, Set<String> v) { modified.put(key, v == null ? REMOVED : new HashSet<>(v)); return this; }
        @Override public Editor putInt(String key, int value) { modified.put(key, value); return this; }
        @Override public Editor putLong(String key, long value) { modified.put(key, value); return this; }
        @Override public Editor putFloat(String key, float value) { modified.put(key, value); return this; }
        @Override public Editor putBoolean(String key, boolean value) { modified.put(key, value); return this; }
        @Override public Editor remove(String key) { modified.put(key, REMOVED); return this; }
        @Override public Editor clear() { clear = true; return this; }
        private List<String> applyToMemory() {
            List<String> changed = new ArrayList<>();
            synchronized (values) {
                if (clear) { changed.addAll(values.keySet()); values.clear(); }
                for (Map.Entry<String, Object> e : modified.entrySet()) {
                    Object v = e.getValue();
                    if (v == REMOVED) { if (values.remove(e.getKey()) != null) changed.add(e.getKey()); }
                    else if (!Objects.equals(values.put(e.getKey(), v), v)) changed.add(e.getKey());
                }
            }
            return changed;
        }
        @Override public boolean commit() { List<String> changed = applyToMemory(); if (!changed.isEmpty() || clear) { synchronized (lock) { dirty = true; } writeNow(); } notifyChanged(changed); return true; }
        @Override public void apply() { List<String> changed = applyToMemory(); if (!changed.isEmpty() || clear) scheduleWrite(); notifyChanged(changed); }
    }
}
