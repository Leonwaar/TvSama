package android.media;

/** Volume : celui du lecteur TvSama (le PC n'a pas de volume « média » distinct). */
public class AudioManager {
    public static final int STREAM_MUSIC = 3, STREAM_SYSTEM = 1, STREAM_NOTIFICATION = 5;
    public static final int ADJUST_RAISE = 1, ADJUST_LOWER = -1, ADJUST_SAME = 0, ADJUST_MUTE = -100, ADJUST_UNMUTE = 100, ADJUST_TOGGLE_MUTE = 101;
    public static final int FLAG_SHOW_UI = 1, FLAG_PLAY_SOUND = 4;
    public static final int AUDIOFOCUS_GAIN = 1, AUDIOFOCUS_LOSS = -1, AUDIOFOCUS_LOSS_TRANSIENT = -2, AUDIOFOCUS_REQUEST_GRANTED = 1;
    public static final String ACTION_AUDIO_BECOMING_NOISY = "android.media.AUDIO_BECOMING_NOISY";
    public void adjustStreamVolume(int streamType, int direction, int flags) { android.desktop.DesktopRuntime.adjustVolume(direction, (flags & FLAG_SHOW_UI) != 0); }
    public void adjustVolume(int direction, int flags) { adjustStreamVolume(STREAM_MUSIC, direction, flags); }
    public void setStreamVolume(int streamType, int index, int flags) { android.desktop.DesktopRuntime.setVolume(index, (flags & FLAG_SHOW_UI) != 0); }
    public int getStreamVolume(int streamType) { return android.desktop.DesktopRuntime.volume(); }
    public int getStreamMaxVolume(int streamType) { return 15; }
    public int getStreamMinVolume(int streamType) { return 0; }
    public boolean isStreamMute(int streamType) { return android.desktop.DesktopRuntime.volume() == 0; }
    public boolean isMusicActive() { return false; }
    public int requestAudioFocus(Object request) { return AUDIOFOCUS_REQUEST_GRANTED; }
    public int abandonAudioFocusRequest(Object request) { return AUDIOFOCUS_REQUEST_GRANTED; }
    public String getProperty(String key) { return null; }
}
