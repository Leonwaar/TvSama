package android.desktop;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Table des ressources Android, générée à la compilation depuis app/src/main/res et
 * streamflix/app/src/main/res (l'application l'emporte, comme la fusion de ressources Android).
 */
public final class ResourceIndex {
    private ResourceIndex() {}
    private static final Map<Integer, String[]> BY_ID = new HashMap<>();         // id → {type, name}
    private static final Map<String, Integer> BY_NAME = new HashMap<>();         // type/name → id
    private static final Map<String, Map<String, Object>> VALUES = new HashMap<>(); // qualifier → (type/name → valeur)
    private static final Map<String, String> FILES = new HashMap<>();           // type/name → chemin de ressource
    private static volatile boolean loaded;

    private static synchronized void load() {
        if (loaded) return;
        try (InputStream in = ResourceIndex.class.getResourceAsStream("/android-res/index.json")) {
            if (in == null) { loaded = true; return; }
            JSONObject root = new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            JSONObject ids = root.getJSONObject("ids");
            for (String key : ids.keySet()) {
                int id = Integer.parseInt(key);
                String typeName = ids.getString(key);
                int slash = typeName.indexOf('/');
                BY_ID.put(id, new String[] { typeName.substring(0, slash), typeName.substring(slash + 1) });
                BY_NAME.put(typeName, id);
            }
            JSONObject values = root.getJSONObject("values");
            for (String qualifier : values.keySet()) {
                JSONObject table = values.getJSONObject(qualifier);
                Map<String, Object> map = new HashMap<>();
                for (String key : table.keySet()) map.put(key, table.get(key));
                VALUES.put(qualifier, map);
            }
            JSONObject files = root.getJSONObject("files");
            for (String key : files.keySet()) FILES.put(key, files.getString(key));
        } catch (Exception e) {
            android.util.Log.e("TvSama", "Table des ressources illisible", e);
        }
        loaded = true;
    }

    public static String[] typeAndName(int id) { load(); return BY_ID.get(id); }
    public static int idOf(String type, String name) { load(); Integer id = BY_NAME.get(type + "/" + name); return id == null ? 0 : id; }

    /** Qualificatifs essayés dans l'ordre : langue du système puis valeurs par défaut. */
    private static List<String> qualifiers() {
        String lang = Locale.getDefault().getLanguage();
        return lang.isEmpty() ? List.of("") : List.of(lang, "");
    }
    public static Object value(String type, String name) {
        load();
        String key = type + "/" + name;
        for (String q : qualifiers()) {
            Map<String, Object> table = VALUES.get(q);
            if (table != null && table.containsKey(key)) return table.get(key);
        }
        return null;
    }
    public static Object value(int id) {
        String[] tn = typeAndName(id);
        return tn == null ? null : value(tn[0], tn[1]);
    }
    public static String file(int id) {
        String[] tn = typeAndName(id);
        if (tn == null) return null;
        load();
        return FILES.get(tn[0] + "/" + tn[1]);
    }
    public static String file(String type, String name) { load(); return FILES.get(type + "/" + name); }
    public static List<String> stringArray(Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof JSONArray) { JSONArray a = (JSONArray) value; for (int i = 0; i < a.length(); i++) out.add(a.getString(i)); }
        return out;
    }
}
