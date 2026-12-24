package android.content.res;

import android.desktop.ResourceIndex;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.List;

public class Resources {
    private static final Resources SYSTEM = new Resources();
    private final AssetManager assets = new AssetManager();
    public static Resources getSystem() { return SYSTEM; }

    public static class NotFoundException extends RuntimeException {
        public NotFoundException() {}
        public NotFoundException(String name) { super(name); }
    }

    public final class Theme {
        public void applyStyle(int resId, boolean force) {}
        public TypedArray obtainStyledAttributes(int[] attrs) { return new TypedArray(); }
        public TypedArray obtainStyledAttributes(int resid, int[] attrs) { return new TypedArray(); }
        public boolean resolveAttribute(int resid, TypedValue outValue, boolean resolveRefs) { return false; }
        public Resources getResources() { return Resources.this; }
    }
    public final Theme newTheme() { return new Theme(); }

    private Object require(int id) {
        Object v = ResourceIndex.value(id);
        if (v == null) throw new NotFoundException("Resource ID #0x" + Integer.toHexString(id));
        return v;
    }
    public CharSequence getText(int id) { return getString(id); }
    public CharSequence getText(int id, CharSequence def) { Object v = ResourceIndex.value(id); return v == null ? def : v.toString(); }
    public String getString(int id) { return require(id).toString(); }
    public String getString(int id, Object... formatArgs) { return String.format(getConfiguration().getLocales().get(0), getString(id), formatArgs); }
    public String getQuantityString(int id, int quantity) {
        Object v = require(id);
        if (v instanceof JSONObject) {
            JSONObject plural = (JSONObject) v;
            String form = quantity == 0 && plural.has("zero") ? "zero" : quantity == 1 && plural.has("one") ? "one" : "other";
            return plural.optString(form, plural.optString("other", ""));
        }
        return v.toString();
    }
    public String getQuantityString(int id, int quantity, Object... formatArgs) { return String.format(getQuantityString(id, quantity), formatArgs); }
    public CharSequence getQuantityText(int id, int quantity) { return getQuantityString(id, quantity); }
    public String[] getStringArray(int id) { List<String> l = ResourceIndex.stringArray(require(id)); return l.toArray(new String[0]); }
    public CharSequence[] getTextArray(int id) { return getStringArray(id); }
    public int[] getIntArray(int id) { String[] s = getStringArray(id); int[] out = new int[s.length]; for (int i = 0; i < s.length; i++) out[i] = Integer.parseInt(s[i].trim()); return out; }
    public int getColor(int id) { return getColor(id, null); }
    public int getColor(int id, Theme theme) {
        Object v = require(id);
        return v instanceof Number ? ((Number) v).intValue() : android.graphics.Color.parseColor(v.toString());
    }
    public ColorStateList getColorStateList(int id) { return ColorStateList.valueOf(getColor(id)); }
    public ColorStateList getColorStateList(int id, Theme theme) { return getColorStateList(id); }
    public float getDimension(int id) {
        Object v = require(id);
        return TypedValue.parseDimension(v.toString(), getDisplayMetrics());
    }
    public int getDimensionPixelSize(int id) { return Math.round(getDimension(id)); }
    public int getDimensionPixelOffset(int id) { return (int) getDimension(id); }
    public int getInteger(int id) { Object v = require(id); return v instanceof Number ? ((Number) v).intValue() : Integer.parseInt(v.toString().trim()); }
    public boolean getBoolean(int id) { Object v = require(id); return v instanceof Boolean ? (Boolean) v : Boolean.parseBoolean(v.toString().trim()); }
    public float getFloat(int id) { Object v = require(id); return v instanceof Number ? ((Number) v).floatValue() : Float.parseFloat(v.toString().trim()); }
    public Drawable getDrawable(int id) { return getDrawable(id, null); }
    public Drawable getDrawable(int id, Theme theme) { return Drawable.fromResource(id); }
    public InputStream openRawResource(int id) {
        String path = ResourceIndex.file(id);
        InputStream in = path == null ? null : Resources.class.getResourceAsStream("/" + path);
        if (in == null) throw new NotFoundException("Resource ID #0x" + Integer.toHexString(id));
        return in;
    }
    public InputStream openRawResource(int id, TypedValue value) { return openRawResource(id); }
    public int getIdentifier(String name, String defType, String defPackage) {
        String type = defType, entry = name;
        int colon = entry.indexOf(':'); if (colon >= 0) entry = entry.substring(colon + 1);
        int slash = entry.indexOf('/'); if (slash >= 0) { type = entry.substring(0, slash); entry = entry.substring(slash + 1); }
        return ResourceIndex.idOf(type, entry);
    }
    public String getResourceEntryName(int id) { String[] tn = ResourceIndex.typeAndName(id); if (tn == null) throw new NotFoundException(); return tn[1]; }
    public String getResourceTypeName(int id) { String[] tn = ResourceIndex.typeAndName(id); if (tn == null) throw new NotFoundException(); return tn[0]; }
    public String getResourceName(int id) { String[] tn = ResourceIndex.typeAndName(id); if (tn == null) throw new NotFoundException(); return "fr.nekotv:" + tn[0] + "/" + tn[1]; }
    public String getResourcePackageName(int id) { return "fr.nekotv"; }
    public DisplayMetrics getDisplayMetrics() { return android.desktop.DesktopRuntime.displayMetrics(); }
    public Configuration getConfiguration() { return android.desktop.DesktopRuntime.configuration(); }
    public AssetManager getAssets() { return assets; }
    public void updateConfiguration(Configuration config, DisplayMetrics metrics) {}
}
