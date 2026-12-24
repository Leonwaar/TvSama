package android.util;

public class TypedValue {
    public static final int COMPLEX_UNIT_PX = 0, COMPLEX_UNIT_DIP = 1, COMPLEX_UNIT_SP = 2, COMPLEX_UNIT_PT = 3, COMPLEX_UNIT_IN = 4, COMPLEX_UNIT_MM = 5;
    public static final int TYPE_NULL = 0, TYPE_REFERENCE = 1, TYPE_STRING = 3, TYPE_FLOAT = 4, TYPE_DIMENSION = 5, TYPE_INT_DEC = 16, TYPE_INT_COLOR_ARGB8 = 28;
    public int type, data, resourceId;
    public CharSequence string;
    public static float applyDimension(int unit, float value, DisplayMetrics metrics) {
        switch (unit) {
            case COMPLEX_UNIT_PX: return value;
            case COMPLEX_UNIT_DIP: return value * metrics.density;
            case COMPLEX_UNIT_SP: return value * metrics.scaledDensity;
            case COMPLEX_UNIT_PT: return value * metrics.xdpi * (1.0f / 72);
            case COMPLEX_UNIT_IN: return value * metrics.xdpi;
            case COMPLEX_UNIT_MM: return value * metrics.xdpi * (1.0f / 25.4f);
            default: return 0;
        }
    }
    public static float deriveDimension(int unit, float value, DisplayMetrics metrics) { float f = applyDimension(unit, 1f, metrics); return f == 0 ? 0 : value / f; }
    public static float convertPixelsToDimension(int unit, float px, DisplayMetrics metrics) { return deriveDimension(unit, px, metrics); }
    /** Bureau : « 12dp », « 14sp », « 3px ». */
    public static float parseDimension(String text, DisplayMetrics metrics) {
        String t = text.trim();
        String[][] units = { {"dip", "1"}, {"dp", "1"}, {"sp", "2"}, {"px", "0"}, {"pt", "3"}, {"in", "4"}, {"mm", "5"} };
        for (String[] u : units) if (t.endsWith(u[0])) return applyDimension(Integer.parseInt(u[1]), Float.parseFloat(t.substring(0, t.length() - u[0].length())), metrics);
        return Float.parseFloat(t);
    }
    public float getDimension(DisplayMetrics metrics) { return Float.intBitsToFloat(data); }
    public float getFloat() { return Float.intBitsToFloat(data); }
}
