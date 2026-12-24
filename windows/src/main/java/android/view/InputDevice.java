package android.view;

public final class InputDevice {
    public static final int SOURCE_CLASS_MASK = 0xff, SOURCE_CLASS_NONE = 0, SOURCE_CLASS_BUTTON = 1, SOURCE_CLASS_POINTER = 2,
        SOURCE_CLASS_TRACKBALL = 4, SOURCE_CLASS_POSITION = 8, SOURCE_CLASS_JOYSTICK = 16;
    public static final int SOURCE_UNKNOWN = 0, SOURCE_KEYBOARD = 0x101, SOURCE_DPAD = 0x201, SOURCE_GAMEPAD = 0x401,
        SOURCE_TOUCHSCREEN = 0x1002, SOURCE_MOUSE = 0x2002, SOURCE_STYLUS = 0x4002, SOURCE_TOUCHPAD = 0x100008,
        SOURCE_JOYSTICK = 0x1000010, SOURCE_ANY = 0xffffff00;
    public static final int KEYBOARD_TYPE_NONE = 0, KEYBOARD_TYPE_NON_ALPHABETIC = 1, KEYBOARD_TYPE_ALPHABETIC = 2;
    private final int id;
    private InputDevice(int id) { this.id = id; }
    public static InputDevice getDevice(int id) { return new InputDevice(id); }
    public static int[] getDeviceIds() { return new int[] { 1, 2 }; }
    public int getId() { return id; }
    public String getName() { return id == 2 ? "Souris" : "Clavier"; }
    public int getSources() { return id == 2 ? SOURCE_MOUSE : SOURCE_KEYBOARD | SOURCE_DPAD; }
    public boolean supportsSource(int source) { return (getSources() & source) == source; }
    public int getKeyboardType() { return id == 2 ? KEYBOARD_TYPE_NONE : KEYBOARD_TYPE_ALPHABETIC; }
    public boolean isVirtual() { return false; }
    public boolean isExternal() { return true; }
    public int getVendorId() { return 0; }
    public int getProductId() { return 0; }
}
