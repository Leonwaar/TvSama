package android.view;

public final class MotionEvent extends InputEvent {
    public static final int ACTION_MASK = 0xff, ACTION_DOWN = 0, ACTION_UP = 1, ACTION_MOVE = 2, ACTION_CANCEL = 3, ACTION_OUTSIDE = 4,
        ACTION_POINTER_DOWN = 5, ACTION_POINTER_UP = 6, ACTION_HOVER_MOVE = 7, ACTION_SCROLL = 8, ACTION_HOVER_ENTER = 9,
        ACTION_HOVER_EXIT = 10, ACTION_BUTTON_PRESS = 11, ACTION_BUTTON_RELEASE = 12, ACTION_POINTER_INDEX_SHIFT = 8,
        ACTION_POINTER_INDEX_MASK = 0xff00;
    public static final int TOOL_TYPE_UNKNOWN = 0, TOOL_TYPE_FINGER = 1, TOOL_TYPE_STYLUS = 2, TOOL_TYPE_MOUSE = 3, TOOL_TYPE_ERASER = 4;
    public static final int BUTTON_PRIMARY = 1, BUTTON_SECONDARY = 2, BUTTON_TERTIARY = 4, BUTTON_BACK = 8, BUTTON_FORWARD = 16;
    public static final int AXIS_X = 0, AXIS_Y = 1, AXIS_VSCROLL = 9, AXIS_HSCROLL = 10;
    private long downTime, eventTime;
    private int action, source = InputDevice.SOURCE_MOUSE, buttonState, metaState;
    private float x, y, vscroll, hscroll;
    private MotionEvent() {}
    public static MotionEvent obtain(long downTime, long eventTime, int action, float x, float y, int metaState) {
        MotionEvent e = new MotionEvent();
        e.downTime = downTime; e.eventTime = eventTime; e.action = action; e.x = x; e.y = y; e.metaState = metaState;
        return e;
    }
    public static MotionEvent obtain(MotionEvent other) {
        MotionEvent e = obtain(other.downTime, other.eventTime, other.action, other.x, other.y, other.metaState);
        e.source = other.source; e.buttonState = other.buttonState; e.vscroll = other.vscroll; e.hscroll = other.hscroll;
        return e;
    }
    public void recycle() {}
    public static final class PointerProperties { public int id; public int toolType; public PointerProperties() {} }
    public static final class PointerCoords { public float x, y, pressure, size, touchMajor, touchMinor, orientation; public PointerCoords() {} }
    public static MotionEvent obtain(long downTime, long eventTime, int action, int pointerCount, PointerProperties[] properties,
            PointerCoords[] coords, int metaState, int buttonState, float xPrecision, float yPrecision, int deviceId, int edgeFlags,
            int source, int flags) {
        MotionEvent e = obtain(downTime, eventTime, action, coords.length > 0 ? coords[0].x : 0f, coords.length > 0 ? coords[0].y : 0f, metaState);
        e.setSource(source);
        return e;
    }
    public int getAction() { return action; }
    public int getActionMasked() { return action & ACTION_MASK; }
    public int getActionIndex() { return (action & ACTION_POINTER_INDEX_MASK) >> ACTION_POINTER_INDEX_SHIFT; }
    public void setAction(int action) { this.action = action; }
    public float getX() { return x; }
    public float getY() { return y; }
    public float getX(int pointerIndex) { return x; }
    public float getY(int pointerIndex) { return y; }
    public float getRawX() { return x; }
    public float getRawY() { return y; }
    public void setLocation(float x, float y) { this.x = x; this.y = y; }
    public void offsetLocation(float dx, float dy) { x += dx; y += dy; }
    public int getPointerCount() { return 1; }
    public int getPointerId(int index) { return 0; }
    public int findPointerIndex(int id) { return id == 0 ? 0 : -1; }
    public int getToolType(int index) { return TOOL_TYPE_MOUSE; }
    public float getAxisValue(int axis) { return axis == AXIS_X ? x : axis == AXIS_Y ? y : axis == AXIS_VSCROLL ? vscroll : axis == AXIS_HSCROLL ? hscroll : 0f; }
    public void setAxisValue(int axis, float value) { if (axis == AXIS_VSCROLL) vscroll = value; else if (axis == AXIS_HSCROLL) hscroll = value; }
    public int getButtonState() { return buttonState; }
    public void setButtonState(int state) { buttonState = state; }
    public boolean isButtonPressed(int button) { return (buttonState & button) != 0; }
    public int getMetaState() { return metaState; }
    public long getDownTime() { return downTime; }
    @Override public long getEventTime() { return eventTime; }
    @Override public int getSource() { return source; }
    public void setSource(int source) { this.source = source; }
    @Override public int getDeviceId() { return 2; }
    public float getPressure() { return 1f; }
    public float getSize() { return 1f; }
    public int getHistorySize() { return 0; }
    public int getEdgeFlags() { return 0; }
}
