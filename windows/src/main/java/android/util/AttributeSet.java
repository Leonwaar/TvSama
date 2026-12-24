package android.util;

public interface AttributeSet {
    default int getAttributeCount() { return 0; }
    default String getAttributeValue(String namespace, String name) { return null; }
}
