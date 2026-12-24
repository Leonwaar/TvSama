package android.content.res;

import android.os.LocaleList;

import java.util.Locale;

public final class Configuration {
    public static final int UI_MODE_TYPE_MASK = 0x0f, UI_MODE_TYPE_UNDEFINED = 0, UI_MODE_TYPE_NORMAL = 1, UI_MODE_TYPE_DESK = 2,
        UI_MODE_TYPE_CAR = 3, UI_MODE_TYPE_TELEVISION = 4, UI_MODE_TYPE_APPLIANCE = 5, UI_MODE_TYPE_WATCH = 6, UI_MODE_TYPE_VR_HEADSET = 7;
    public static final int UI_MODE_NIGHT_MASK = 0x30, UI_MODE_NIGHT_UNDEFINED = 0, UI_MODE_NIGHT_NO = 0x10, UI_MODE_NIGHT_YES = 0x20;
    public static final int ORIENTATION_UNDEFINED = 0, ORIENTATION_PORTRAIT = 1, ORIENTATION_LANDSCAPE = 2;
    public static final int KEYBOARD_UNDEFINED = 0, KEYBOARD_NOKEYS = 1, KEYBOARD_QWERTY = 2, KEYBOARD_12KEY = 3;
    public static final int KEYBOARDHIDDEN_UNDEFINED = 0, KEYBOARDHIDDEN_NO = 1, KEYBOARDHIDDEN_YES = 2;
    public static final int HARDKEYBOARDHIDDEN_UNDEFINED = 0, HARDKEYBOARDHIDDEN_NO = 1, HARDKEYBOARDHIDDEN_YES = 2;
    public static final int NAVIGATION_UNDEFINED = 0, NAVIGATION_NONAV = 1, NAVIGATION_DPAD = 2, NAVIGATION_TRACKBALL = 3, NAVIGATION_WHEEL = 4;
    public static final int NAVIGATIONHIDDEN_UNDEFINED = 0, NAVIGATIONHIDDEN_NO = 1, NAVIGATIONHIDDEN_YES = 2;
    public static final int TOUCHSCREEN_UNDEFINED = 0, TOUCHSCREEN_NOTOUCH = 1, TOUCHSCREEN_FINGER = 3;
    public static final int SCREENLAYOUT_SIZE_MASK = 0x0f, SCREENLAYOUT_SIZE_LARGE = 3, SCREENLAYOUT_SIZE_XLARGE = 4;
    public static final int SCREEN_WIDTH_DP_UNDEFINED = 0, SCREEN_HEIGHT_DP_UNDEFINED = 0, SMALLEST_SCREEN_WIDTH_DP_UNDEFINED = 0;

    public int uiMode = UI_MODE_TYPE_TELEVISION | UI_MODE_NIGHT_YES;
    public int orientation = ORIENTATION_LANDSCAPE;
    public int screenWidthDp = 960, screenHeightDp = 540, smallestScreenWidthDp = 540, densityDpi = 160;
    public int keyboard = KEYBOARD_QWERTY, keyboardHidden = KEYBOARDHIDDEN_NO, hardKeyboardHidden = HARDKEYBOARDHIDDEN_NO;
    public int navigation = NAVIGATION_DPAD, navigationHidden = NAVIGATIONHIDDEN_NO;
    public int touchscreen = TOUCHSCREEN_NOTOUCH;
    public int screenLayout = SCREENLAYOUT_SIZE_XLARGE;
    public float fontScale = 1f;
    public Locale locale = Locale.getDefault();

    public Configuration() {}
    public Configuration(Configuration o) { setTo(o); }
    public void setTo(Configuration o) {
        uiMode = o.uiMode; orientation = o.orientation; screenWidthDp = o.screenWidthDp; screenHeightDp = o.screenHeightDp;
        smallestScreenWidthDp = o.smallestScreenWidthDp; densityDpi = o.densityDpi; keyboard = o.keyboard;
        keyboardHidden = o.keyboardHidden; hardKeyboardHidden = o.hardKeyboardHidden; navigation = o.navigation;
        navigationHidden = o.navigationHidden; touchscreen = o.touchscreen; screenLayout = o.screenLayout;
        fontScale = o.fontScale; locale = o.locale;
    }
    public LocaleList getLocales() { return new LocaleList(locale); }
    public void setLocale(Locale l) { locale = l; }
    public void setLocales(LocaleList l) { if (l.size() > 0) locale = l.get(0); }
    public boolean isNightModeActive() { return (uiMode & UI_MODE_NIGHT_MASK) == UI_MODE_NIGHT_YES; }
    public boolean isLayoutSizeAtLeast(int size) { return (screenLayout & SCREENLAYOUT_SIZE_MASK) >= size; }
    public int getLayoutDirection() { return 0; }
    @Override public boolean equals(Object o) {
        if (!(o instanceof Configuration)) return false;
        Configuration c = (Configuration) o;
        return c.uiMode == uiMode && c.orientation == orientation && c.screenWidthDp == screenWidthDp && c.screenHeightDp == screenHeightDp
            && c.smallestScreenWidthDp == smallestScreenWidthDp && c.densityDpi == densityDpi && c.fontScale == fontScale && c.locale.equals(locale);
    }
    @Override public int hashCode() { return java.util.Objects.hash(uiMode, orientation, screenWidthDp, screenHeightDp, smallestScreenWidthDp, densityDpi, fontScale, locale); }
}
