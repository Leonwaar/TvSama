package android.view;

public abstract class InputEvent {
    public abstract long getEventTime();
    public abstract int getSource();
    public abstract int getDeviceId();
    public InputDevice getDevice() { return InputDevice.getDevice(getDeviceId()); }
    public boolean isFromSource(int source) { return (getSource() & source) == source; }
}
