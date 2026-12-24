package android.view;

import android.content.Context;

public class ViewConfiguration {
    private static final ViewConfiguration INSTANCE = new ViewConfiguration();
    public static ViewConfiguration get(Context context) { return INSTANCE; }
    public static int getLongPressTimeout() { return 400; }
    public static int getTapTimeout() { return 100; }
    public static int getDoubleTapTimeout() { return 300; }
    public static int getKeyRepeatTimeout() { return 400; }
    public static int getKeyRepeatDelay() { return 50; }
    public static long getGlobalActionKeyTimeout() { return 500; }
    public int getScaledTouchSlop() { return 8; }
    public int getScaledDoubleTapSlop() { return 100; }
    public int getScaledMinimumFlingVelocity() { return 50; }
    public int getScaledMaximumFlingVelocity() { return 8000; }
    public boolean hasPermanentMenuKey() { return false; }
}
