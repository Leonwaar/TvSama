package android.view;

/** KeyEvent Android, construit par la fenêtre du bureau depuis le clavier (flèches = croix directionnelle). */
public class KeyEvent extends InputEvent {
    public static final int ACTION_DOWN = 0, ACTION_UP = 1, ACTION_MULTIPLE = 2;
    public static final int META_SHIFT_ON = 1, META_ALT_ON = 2, META_CTRL_ON = 0x1000, META_META_ON = 0x10000;
    public static final int FLAG_LONG_PRESS = 0x80, FLAG_CANCELED = 0x20, FLAG_FROM_SYSTEM = 8, FLAG_SOFT_KEYBOARD = 2;
    public static final int KEYCODE_UNKNOWN = 0, KEYCODE_SOFT_LEFT = 1, KEYCODE_SOFT_RIGHT = 2, KEYCODE_HOME = 3, KEYCODE_BACK = 4,
        KEYCODE_CALL = 5, KEYCODE_ENDCALL = 6, KEYCODE_0 = 7, KEYCODE_1 = 8, KEYCODE_2 = 9, KEYCODE_3 = 10, KEYCODE_4 = 11,
        KEYCODE_5 = 12, KEYCODE_6 = 13, KEYCODE_7 = 14, KEYCODE_8 = 15, KEYCODE_9 = 16, KEYCODE_STAR = 17, KEYCODE_POUND = 18,
        KEYCODE_DPAD_UP = 19, KEYCODE_DPAD_DOWN = 20, KEYCODE_DPAD_LEFT = 21, KEYCODE_DPAD_RIGHT = 22, KEYCODE_DPAD_CENTER = 23,
        KEYCODE_VOLUME_UP = 24, KEYCODE_VOLUME_DOWN = 25, KEYCODE_POWER = 26, KEYCODE_CAMERA = 27, KEYCODE_CLEAR = 28,
        KEYCODE_A = 29, KEYCODE_B = 30, KEYCODE_C = 31, KEYCODE_D = 32, KEYCODE_E = 33, KEYCODE_F = 34, KEYCODE_G = 35,
        KEYCODE_H = 36, KEYCODE_I = 37, KEYCODE_J = 38, KEYCODE_K = 39, KEYCODE_L = 40, KEYCODE_M = 41, KEYCODE_N = 42,
        KEYCODE_O = 43, KEYCODE_P = 44, KEYCODE_Q = 45, KEYCODE_R = 46, KEYCODE_S = 47, KEYCODE_T = 48, KEYCODE_U = 49,
        KEYCODE_V = 50, KEYCODE_W = 51, KEYCODE_X = 52, KEYCODE_Y = 53, KEYCODE_Z = 54, KEYCODE_COMMA = 55, KEYCODE_PERIOD = 56,
        KEYCODE_ALT_LEFT = 57, KEYCODE_ALT_RIGHT = 58, KEYCODE_SHIFT_LEFT = 59, KEYCODE_SHIFT_RIGHT = 60, KEYCODE_TAB = 61,
        KEYCODE_SPACE = 62, KEYCODE_EXPLORER = 64, KEYCODE_ENVELOPE = 65, KEYCODE_ENTER = 66, KEYCODE_DEL = 67, KEYCODE_GRAVE = 68,
        KEYCODE_MINUS = 69, KEYCODE_EQUALS = 70, KEYCODE_LEFT_BRACKET = 71, KEYCODE_RIGHT_BRACKET = 72, KEYCODE_BACKSLASH = 73,
        KEYCODE_SEMICOLON = 74, KEYCODE_APOSTROPHE = 75, KEYCODE_SLASH = 76, KEYCODE_AT = 77, KEYCODE_MENU = 82,
        KEYCODE_NOTIFICATION = 83, KEYCODE_SEARCH = 84, KEYCODE_MEDIA_PLAY_PAUSE = 85, KEYCODE_MEDIA_STOP = 86,
        KEYCODE_MEDIA_NEXT = 87, KEYCODE_MEDIA_PREVIOUS = 88, KEYCODE_MEDIA_REWIND = 89, KEYCODE_MEDIA_FAST_FORWARD = 90,
        KEYCODE_MUTE = 91, KEYCODE_PAGE_UP = 92, KEYCODE_PAGE_DOWN = 93, KEYCODE_BUTTON_A = 96, KEYCODE_BUTTON_B = 97,
        KEYCODE_BUTTON_X = 99, KEYCODE_BUTTON_Y = 100, KEYCODE_BUTTON_START = 108, KEYCODE_BUTTON_SELECT = 109,
        KEYCODE_ESCAPE = 111, KEYCODE_FORWARD_DEL = 112, KEYCODE_CTRL_LEFT = 113, KEYCODE_CTRL_RIGHT = 114,
        KEYCODE_MOVE_HOME = 122, KEYCODE_MOVE_END = 123, KEYCODE_INSERT = 124, KEYCODE_FORWARD = 125,
        KEYCODE_MEDIA_PLAY = 126, KEYCODE_MEDIA_PAUSE = 127, KEYCODE_F1 = 131, KEYCODE_F2 = 132, KEYCODE_F3 = 133, KEYCODE_F4 = 134,
        KEYCODE_F5 = 135, KEYCODE_F6 = 136, KEYCODE_F7 = 137, KEYCODE_F8 = 138, KEYCODE_F9 = 139, KEYCODE_F10 = 140,
        KEYCODE_F11 = 141, KEYCODE_F12 = 142, KEYCODE_NUMPAD_0 = 144, KEYCODE_NUMPAD_ENTER = 160, KEYCODE_VOLUME_MUTE = 164,
        KEYCODE_INFO = 165, KEYCODE_CHANNEL_UP = 166, KEYCODE_CHANNEL_DOWN = 167, KEYCODE_GUIDE = 172, KEYCODE_DVR = 173,
        KEYCODE_SETTINGS = 176, KEYCODE_CAPTIONS = 175, KEYCODE_PROG_RED = 183, KEYCODE_PROG_GREEN = 184,
        KEYCODE_PROG_YELLOW = 185, KEYCODE_PROG_BLUE = 186, KEYCODE_LANGUAGE_SWITCH = 204, KEYCODE_ASSIST = 219,
        KEYCODE_MEDIA_AUDIO_TRACK = 222, KEYCODE_TV_INPUT = 178, KEYCODE_MEDIA_SKIP_FORWARD = 272, KEYCODE_MEDIA_SKIP_BACKWARD = 273,
        KEYCODE_MEDIA_STEP_FORWARD = 274, KEYCODE_MEDIA_STEP_BACKWARD = 275, KEYCODE_DPAD_UP_LEFT = 268, KEYCODE_DPAD_DOWN_LEFT = 269,
        KEYCODE_DPAD_UP_RIGHT = 270, KEYCODE_DPAD_DOWN_RIGHT = 271;

    private final long downTime, eventTime;
    private final int action, keyCode, repeatCount, metaState, flags;
    private final char unicode;
    private boolean canceled;

    public KeyEvent(int action, int code) { this(0, 0, action, code, 0); }
    public KeyEvent(long downTime, long eventTime, int action, int code, int repeat) { this(downTime, eventTime, action, code, repeat, 0); }
    public KeyEvent(long downTime, long eventTime, int action, int code, int repeat, int metaState) { this(downTime, eventTime, action, code, repeat, metaState, 0, '\0'); }
    public KeyEvent(long downTime, long eventTime, int action, int code, int repeat, int metaState, int flags, char unicode) {
        this.downTime = downTime; this.eventTime = eventTime; this.action = action; this.keyCode = code;
        this.repeatCount = repeat; this.metaState = metaState; this.flags = flags; this.unicode = unicode;
    }
    public KeyEvent(KeyEvent origEvent, long eventTime, int newRepeat) {
        this(origEvent.downTime, eventTime, origEvent.action, origEvent.keyCode, newRepeat, origEvent.metaState, origEvent.flags, origEvent.unicode);
    }
    public static KeyEvent changeAction(KeyEvent event, int action) {
        return new KeyEvent(event.downTime, event.eventTime, action, event.keyCode, event.repeatCount, event.metaState, event.flags, event.unicode);
    }
    public final int getAction() { return action; }
    public final int getKeyCode() { return keyCode; }
    public final int getRepeatCount() { return repeatCount; }
    public final int getMetaState() { return metaState; }
    public final int getModifiers() { return metaState; }
    public final int getFlags() { return flags; }
    public final long getDownTime() { return downTime; }
    @Override public final long getEventTime() { return eventTime; }
    public final boolean isLongPress() { return (flags & FLAG_LONG_PRESS) != 0; }
    public final boolean isCanceled() { return canceled || (flags & FLAG_CANCELED) != 0; }
    public final void cancel() { canceled = true; }
    public final boolean isShiftPressed() { return (metaState & META_SHIFT_ON) != 0; }
    public final boolean isAltPressed() { return (metaState & META_ALT_ON) != 0; }
    public final boolean isCtrlPressed() { return (metaState & META_CTRL_ON) != 0; }
    public final boolean isMetaPressed() { return (metaState & META_META_ON) != 0; }
    public final boolean hasNoModifiers() { return metaState == 0; }
    public final boolean hasModifiers(int modifiers) { return (metaState & modifiers) == modifiers; }
    public final boolean isSystem() { return keyCode == KEYCODE_HOME || keyCode == KEYCODE_BACK || keyCode == KEYCODE_VOLUME_UP || keyCode == KEYCODE_VOLUME_DOWN || keyCode == KEYCODE_MUTE; }
    public int getUnicodeChar() { return unicode; }
    public int getUnicodeChar(int metaState) { return unicode; }
    public char getDisplayLabel() { return Character.toUpperCase(unicode); }
    public final int getScanCode() { return 0; }
    @Override public final int getSource() { return InputDevice.SOURCE_KEYBOARD; }
    @Override public final int getDeviceId() { return 1; }
    public final int getKeyCharacterMap() { return 0; }
    public static boolean isGamepadButton(int keyCode) { return keyCode >= KEYCODE_BUTTON_A && keyCode <= 110; }
    public static boolean isMediaSessionKey(int keyCode) { return keyCode == KEYCODE_MEDIA_PLAY || keyCode == KEYCODE_MEDIA_PAUSE || keyCode == KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KEYCODE_MEDIA_NEXT || keyCode == KEYCODE_MEDIA_PREVIOUS || keyCode == KEYCODE_MEDIA_STOP; }
    public static String keyCodeToString(int keyCode) { return "KEYCODE_" + keyCode; }
    public static int getMaxKeyCode() { return 316; }
    @Override public String toString() { return "KeyEvent { action=" + action + ", keyCode=" + keyCode + ", repeatCount=" + repeatCount + " }"; }

    public interface Callback {
        boolean onKeyDown(int keyCode, KeyEvent event);
        boolean onKeyLongPress(int keyCode, KeyEvent event);
        boolean onKeyUp(int keyCode, KeyEvent event);
        boolean onKeyMultiple(int keyCode, int count, KeyEvent event);
    }
}
