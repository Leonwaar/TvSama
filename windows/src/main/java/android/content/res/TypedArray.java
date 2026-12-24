package android.content.res;

public class TypedArray implements AutoCloseable {
    public int getColor(int index, int def) { return def; }
    public int getInt(int index, int def) { return def; }
    public int getInteger(int index, int def) { return def; }
    public boolean getBoolean(int index, boolean def) { return def; }
    public float getDimension(int index, float def) { return def; }
    public int getDimensionPixelSize(int index, int def) { return def; }
    public int getResourceId(int index, int def) { return def; }
    public float getFloat(int index, float def) { return def; }
    public String getString(int index) { return null; }
    public CharSequence getText(int index) { return null; }
    public boolean hasValue(int index) { return false; }
    public int length() { return 0; }
    public void recycle() {}
    @Override public void close() {}
}
