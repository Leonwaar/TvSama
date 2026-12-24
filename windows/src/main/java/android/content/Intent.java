package android.content;

import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

public class Intent implements Parcelable, Cloneable {
    public static final String ACTION_MY_PACKAGE_REPLACED = "android.intent.action.MY_PACKAGE_REPLACED";
    public static final String ACTION_VIEW = "android.intent.action.VIEW", ACTION_MAIN = "android.intent.action.MAIN",
        ACTION_SEND = "android.intent.action.SEND", ACTION_SENDTO = "android.intent.action.SENDTO",
        ACTION_GET_CONTENT = "android.intent.action.GET_CONTENT", ACTION_OPEN_DOCUMENT = "android.intent.action.OPEN_DOCUMENT",
        ACTION_OPEN_DOCUMENT_TREE = "android.intent.action.OPEN_DOCUMENT_TREE", ACTION_CREATE_DOCUMENT = "android.intent.action.CREATE_DOCUMENT",
        ACTION_INSTALL_PACKAGE = "android.intent.action.INSTALL_PACKAGE", ACTION_BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED",
        ACTION_SCREEN_OFF = "android.intent.action.SCREEN_OFF", ACTION_SCREEN_ON = "android.intent.action.SCREEN_ON",
        ACTION_MEDIA_BUTTON = "android.intent.action.MEDIA_BUTTON", ACTION_CHOOSER = "android.intent.action.CHOOSER";
    public static final String CATEGORY_DEFAULT = "android.intent.category.DEFAULT", CATEGORY_BROWSABLE = "android.intent.category.BROWSABLE",
        CATEGORY_LAUNCHER = "android.intent.category.LAUNCHER", CATEGORY_LEANBACK_LAUNCHER = "android.intent.category.LEANBACK_LAUNCHER",
        CATEGORY_OPENABLE = "android.intent.category.OPENABLE";
    public static final String EXTRA_TEXT = "android.intent.extra.TEXT", EXTRA_SUBJECT = "android.intent.extra.SUBJECT",
        EXTRA_STREAM = "android.intent.extra.STREAM", EXTRA_TITLE = "android.intent.extra.TITLE",
        EXTRA_MIME_TYPES = "android.intent.extra.MIME_TYPES", EXTRA_ALLOW_MULTIPLE = "android.intent.extra.ALLOW_MULTIPLE",
        EXTRA_NOT_UNKNOWN_SOURCE = "android.intent.extra.NOT_UNKNOWN_SOURCE", EXTRA_INTENT = "android.intent.extra.INTENT";
    public static final int FLAG_ACTIVITY_NEW_TASK = 0x10000000, FLAG_ACTIVITY_CLEAR_TOP = 0x04000000,
        FLAG_ACTIVITY_SINGLE_TOP = 0x20000000, FLAG_ACTIVITY_CLEAR_TASK = 0x00008000, FLAG_ACTIVITY_NO_HISTORY = 0x40000000,
        FLAG_ACTIVITY_REORDER_TO_FRONT = 0x00020000, FLAG_ACTIVITY_NO_ANIMATION = 0x00010000,
        FLAG_GRANT_READ_URI_PERMISSION = 1, FLAG_GRANT_WRITE_URI_PERMISSION = 2, FLAG_GRANT_PERSISTABLE_URI_PERMISSION = 0x40,
        FLAG_RECEIVER_FOREGROUND = 0x10000000, FLAG_INCLUDE_STOPPED_PACKAGES = 0x20;

    private String action;
    private Uri data;
    private String type;
    private ComponentName component;
    private String pkg;
    private int flags;
    private Bundle extras;
    private final Set<String> categories = new LinkedHashSet<>();

    public Intent() {}
    public Intent(String action) { this.action = action; }
    public Intent(String action, Uri uri) { this.action = action; this.data = uri; }
    public Intent(Context packageContext, Class<?> cls) { this.component = new ComponentName(packageContext, cls); }
    public Intent(String action, Uri uri, Context packageContext, Class<?> cls) { this(packageContext, cls); this.action = action; this.data = uri; }
    public Intent(Intent o) {
        if (o == null) return;
        action = o.action; data = o.data; type = o.type; component = o.component; pkg = o.pkg; flags = o.flags;
        if (o.extras != null) extras = new Bundle(o.extras);
        categories.addAll(o.categories);
    }
    public static Intent createChooser(Intent target, CharSequence title) { return new Intent(ACTION_CHOOSER).putExtra(EXTRA_INTENT, target); }

    public String getAction() { return action; }
    public Intent setAction(String action) { this.action = action; return this; }
    public Uri getData() { return data; }
    public String getDataString() { return data == null ? null : data.toString(); }
    public Intent setData(Uri data) { this.data = data; this.type = null; return this; }
    public String getType() { return type; }
    public Intent setType(String type) { this.type = type; this.data = null; return this; }
    public Intent setDataAndType(Uri data, String type) { this.data = data; this.type = type; return this; }
    public String getScheme() { return data == null ? null : data.getScheme(); }
    public ComponentName getComponent() { return component; }
    public Intent setComponent(ComponentName c) { component = c; return this; }
    public Intent setClass(Context ctx, Class<?> cls) { component = new ComponentName(ctx, cls); return this; }
    public Intent setClassName(String pkg, String cls) { component = new ComponentName(pkg, cls); return this; }
    public Intent setClassName(Context ctx, String cls) { component = new ComponentName(ctx, cls); return this; }
    public String getPackage() { return pkg; }
    public Intent setPackage(String pkg) { this.pkg = pkg; return this; }
    public int getFlags() { return flags; }
    public Intent setFlags(int flags) { this.flags = flags; return this; }
    public Intent addFlags(int flags) { this.flags |= flags; return this; }
    public Intent addCategory(String category) { categories.add(category); return this; }
    public Set<String> getCategories() { return categories.isEmpty() ? null : categories; }
    public boolean hasCategory(String c) { return categories.contains(c); }

    private Bundle ensure() { if (extras == null) extras = new Bundle(); return extras; }
    public Bundle getExtras() { return extras == null ? null : new Bundle(extras); }
    public boolean hasExtra(String name) { return extras != null && extras.containsKey(name); }
    public Intent putExtras(Bundle b) { ensure().putAll(b); return this; }
    public Intent putExtras(Intent src) { if (src.extras != null) ensure().putAll(src.extras); return this; }
    public Intent replaceExtras(Bundle b) { extras = b == null ? null : new Bundle(b); return this; }
    public void removeExtra(String name) { if (extras != null) extras.remove(name); }
    public Intent putExtra(String name, String value) { ensure().putString(name, value); return this; }
    public Intent putExtra(String name, CharSequence value) { ensure().putCharSequence(name, value); return this; }
    public Intent putExtra(String name, int value) { ensure().putInt(name, value); return this; }
    public Intent putExtra(String name, long value) { ensure().putLong(name, value); return this; }
    public Intent putExtra(String name, float value) { ensure().putFloat(name, value); return this; }
    public Intent putExtra(String name, double value) { ensure().putDouble(name, value); return this; }
    public Intent putExtra(String name, boolean value) { ensure().putBoolean(name, value); return this; }
    public Intent putExtra(String name, String[] value) { ensure().putStringArray(name, value); return this; }
    public Intent putExtra(String name, long[] value) { ensure().putLongArray(name, value); return this; }
    public Intent putExtra(String name, int[] value) { ensure().putIntArray(name, value); return this; }
    public Intent putExtra(String name, Bundle value) { ensure().putBundle(name, value); return this; }
    public Intent putExtra(String name, Parcelable value) { ensure().putParcelable(name, value); return this; }
    public Intent putExtra(String name, Parcelable[] value) { ensure().putParcelableArray(name, value); return this; }
    public Intent putExtra(String name, Serializable value) { ensure().putSerializable(name, value); return this; }
    public Intent putStringArrayListExtra(String name, ArrayList<String> value) { ensure().putStringArrayList(name, value); return this; }
    public Intent putParcelableArrayListExtra(String name, ArrayList<? extends Parcelable> value) { ensure().putParcelableArrayList(name, value); return this; }
    public String getStringExtra(String name) { if (extras == null) return null; Object v = extras.get(name); return v == null ? null : v.toString(); }
    public CharSequence getCharSequenceExtra(String name) { return extras == null ? null : extras.getCharSequence(name); }
    public int getIntExtra(String name, int def) { return extras == null ? def : extras.getInt(name, def); }
    public long getLongExtra(String name, long def) { return extras == null ? def : extras.getLong(name, def); }
    public float getFloatExtra(String name, float def) { return extras == null ? def : extras.getFloat(name, def); }
    public double getDoubleExtra(String name, double def) { return extras == null ? def : extras.getDouble(name, def); }
    public boolean getBooleanExtra(String name, boolean def) { return extras == null ? def : extras.getBoolean(name, def); }
    public String[] getStringArrayExtra(String name) { return extras == null ? null : extras.getStringArray(name); }
    public long[] getLongArrayExtra(String name) { return extras == null ? null : extras.getLongArray(name); }
    public ArrayList<String> getStringArrayListExtra(String name) { return extras == null ? null : extras.getStringArrayList(name); }
    public Bundle getBundleExtra(String name) { return extras == null ? null : extras.getBundle(name); }
    public <T extends Parcelable> T getParcelableExtra(String name) { return extras == null ? null : extras.getParcelable(name); }
    public <T> T getParcelableExtra(String name, Class<T> clazz) { return extras == null ? null : extras.getParcelable(name, clazz); }
    public Serializable getSerializableExtra(String name) { return extras == null ? null : extras.getSerializable(name); }
    public <T extends Serializable> T getSerializableExtra(String name, Class<T> clazz) { Serializable v = getSerializableExtra(name); return clazz.isInstance(v) ? clazz.cast(v) : null; }

    @Override public Object clone() { return new Intent(this); }
    @Override public String toString() { return "Intent { act=" + action + " dat=" + data + " cmp=" + component + " }"; }
    public String toUri(int flags) { return toString(); }
    public boolean filterEquals(Intent other) {
        return other != null && java.util.Objects.equals(action, other.action) && java.util.Objects.equals(data, other.data)
            && java.util.Objects.equals(type, other.type) && java.util.Objects.equals(component, other.component);
    }
}
