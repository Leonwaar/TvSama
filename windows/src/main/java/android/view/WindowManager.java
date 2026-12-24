package android.view;

public interface WindowManager {
    Display getDefaultDisplay();
    default void addView(View view, ViewGroup.LayoutParams params) {}
    default void removeView(View view) {}
    default void removeViewImmediate(View view) {}
    default void updateViewLayout(View view, ViewGroup.LayoutParams params) {}

    class LayoutParams extends ViewGroup.LayoutParams {
        public static final int FLAG_KEEP_SCREEN_ON = 0x80, FLAG_FULLSCREEN = 0x400, FLAG_NOT_FOCUSABLE = 8, FLAG_NOT_TOUCHABLE = 0x10,
            FLAG_LAYOUT_NO_LIMITS = 0x200, FLAG_SECURE = 0x2000, FLAG_HARDWARE_ACCELERATED = 0x1000000, FLAG_DIM_BEHIND = 2,
            FLAG_TRANSLUCENT_STATUS = 0x4000000, FLAG_TRANSLUCENT_NAVIGATION = 0x8000000, FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS = 0x80000000,
            FLAG_SHOW_WHEN_LOCKED = 0x80000, FLAG_TURN_SCREEN_ON = 0x200000, FLAG_NOT_TOUCH_MODAL = 0x20, FLAG_ALT_FOCUSABLE_IM = 0x20000;
        public static final int LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT = 0, LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES = 1,
            LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER = 2, LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS = 3;
        public static final int TYPE_APPLICATION = 2, TYPE_APPLICATION_OVERLAY = 2038, TYPE_APPLICATION_PANEL = 1000;
        public static final int SOFT_INPUT_ADJUST_RESIZE = 16, SOFT_INPUT_ADJUST_PAN = 32, SOFT_INPUT_STATE_HIDDEN = 2, SOFT_INPUT_STATE_ALWAYS_HIDDEN = 3, SOFT_INPUT_STATE_VISIBLE = 4, SOFT_INPUT_STATE_ALWAYS_VISIBLE = 5, SOFT_INPUT_STATE_UNSPECIFIED = 0;
        public static final float BRIGHTNESS_OVERRIDE_NONE = -1f;
        public int flags, type = TYPE_APPLICATION, gravity, x, y, format, softInputMode, layoutInDisplayCutoutMode, preferredDisplayModeId;
        public float alpha = 1f, dimAmount, screenBrightness = BRIGHTNESS_OVERRIDE_NONE, preferredRefreshRate;
        public LayoutParams() { super(MATCH_PARENT, MATCH_PARENT); }
        public LayoutParams(int w, int h) { super(w, h); }
        public LayoutParams(int w, int h, int type, int flags, int format) { super(w, h); this.type = type; this.flags = flags; this.format = format; }
    }
}
