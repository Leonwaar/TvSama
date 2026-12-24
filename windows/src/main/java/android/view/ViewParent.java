package android.view;

public interface ViewParent {
    default ViewParent getParent() { return null; }
    default void requestLayout() {}
    default void requestDisallowInterceptTouchEvent(boolean disallow) {}
}
