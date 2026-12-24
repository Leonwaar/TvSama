package android.app;

import android.content.Context;

public class Notification {
    public static final String CATEGORY_REMINDER = "reminder", CATEGORY_PROGRESS = "progress", CATEGORY_SERVICE = "service",
        CATEGORY_TRANSPORT = "transport", CATEGORY_EVENT = "event", CATEGORY_ALARM = "alarm", CATEGORY_STATUS = "status";
    public static final int PRIORITY_DEFAULT = 0, PRIORITY_LOW = -1, PRIORITY_MIN = -2, PRIORITY_HIGH = 1, PRIORITY_MAX = 2;
    public static final int VISIBILITY_PUBLIC = 1, VISIBILITY_PRIVATE = 0, VISIBILITY_SECRET = -1;
    public static final int FLAG_ONGOING_EVENT = 2, FLAG_AUTO_CANCEL = 16, FLAG_FOREGROUND_SERVICE = 64, FLAG_NO_CLEAR = 32;
    public static final int FOREGROUND_SERVICE_IMMEDIATE = 1, FOREGROUND_SERVICE_DEFAULT = 0;
    public String channelId;
    public CharSequence title, text, subText;
    public int smallIcon, priority, progressMax, progress, flags;
    public boolean progressIndeterminate, ongoing, autoCancel, silent;
    public String category;
    public PendingIntent contentIntent;
    public long when = System.currentTimeMillis();

    public static class Builder {
        protected final Notification n = new Notification();
        public Builder(Context context, String channelId) { n.channelId = channelId; }
        @Deprecated public Builder(Context context) {}
        public Builder setSmallIcon(int icon) { n.smallIcon = icon; return this; }
        public Builder setContentTitle(CharSequence title) { n.title = title; return this; }
        public Builder setContentText(CharSequence text) { n.text = text; return this; }
        public Builder setSubText(CharSequence text) { n.subText = text; return this; }
        public Builder setCategory(String category) { n.category = category; return this; }
        public Builder setAutoCancel(boolean v) { n.autoCancel = v; return this; }
        public Builder setOngoing(boolean v) { n.ongoing = v; return this; }
        public Builder setOnlyAlertOnce(boolean v) { n.silent = v; return this; }
        public Builder setSilent(boolean v) { n.silent = v; return this; }
        public Builder setContentIntent(PendingIntent intent) { n.contentIntent = intent; return this; }
        public Builder setDeleteIntent(PendingIntent intent) { return this; }
        public Builder setProgress(int max, int progress, boolean indeterminate) { n.progressMax = max; n.progress = progress; n.progressIndeterminate = indeterminate; return this; }
        public Builder setPriority(int priority) { n.priority = priority; return this; }
        public Builder setVisibility(int visibility) { return this; }
        public Builder setWhen(long when) { n.when = when; return this; }
        public Builder setShowWhen(boolean show) { return this; }
        public Builder setStyle(Object style) { return this; }
        public Builder setColor(int color) { return this; }
        public Builder setLargeIcon(android.graphics.Bitmap icon) { return this; }
        public Builder setForegroundServiceBehavior(int behavior) { return this; }
        public Builder setTimeoutAfter(long durationMs) { return this; }
        public Builder addAction(int icon, CharSequence title, PendingIntent intent) { return this; }
        public Builder setDefaults(int defaults) { return this; }
        public Builder setTicker(CharSequence ticker) { return this; }
        public Notification build() { return n; }
    }
}
