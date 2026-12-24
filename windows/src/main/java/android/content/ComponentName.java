package android.content;

public final class ComponentName implements Comparable<ComponentName> {
    private final String pkg, cls;
    public ComponentName(String pkg, String cls) { this.pkg = pkg; this.cls = cls; }
    public ComponentName(Context context, String cls) { this(context.getPackageName(), cls); }
    public ComponentName(Context context, Class<?> cls) { this(context.getPackageName(), cls.getName()); }
    public String getPackageName() { return pkg; }
    public String getClassName() { return cls; }
    public String getShortClassName() { return cls.startsWith(pkg) ? cls.substring(pkg.length()) : cls; }
    public String flattenToString() { return pkg + "/" + cls; }
    public String flattenToShortString() { return pkg + "/" + getShortClassName(); }
    public static ComponentName unflattenFromString(String str) { int i = str.indexOf('/'); return i < 0 ? null : new ComponentName(str.substring(0, i), str.substring(i + 1)); }
    @Override public boolean equals(Object o) { return o instanceof ComponentName && ((ComponentName) o).pkg.equals(pkg) && ((ComponentName) o).cls.equals(cls); }
    @Override public int hashCode() { return pkg.hashCode() * 31 + cls.hashCode(); }
    @Override public int compareTo(ComponentName o) { return flattenToString().compareTo(o.flattenToString()); }
    @Override public String toString() { return "ComponentInfo{" + flattenToString() + "}"; }
}
