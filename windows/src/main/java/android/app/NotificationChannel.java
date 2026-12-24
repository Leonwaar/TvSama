package android.app;

public final class NotificationChannel {
    private final String id;
    private CharSequence name;
    private int importance;
    private String description;
    public NotificationChannel(String id, CharSequence name, int importance) { this.id = id; this.name = name; this.importance = importance; }
    public String getId() { return id; }
    public CharSequence getName() { return name; }
    public void setName(CharSequence name) { this.name = name; }
    public int getImportance() { return importance; }
    public void setImportance(int importance) { this.importance = importance; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public void setShowBadge(boolean show) {}
    public void enableVibration(boolean v) {}
    public void enableLights(boolean v) {}
    public void setSound(android.net.Uri sound, Object attributes) {}
    public void setLockscreenVisibility(int v) {}
    public void setBypassDnd(boolean v) {}
}
