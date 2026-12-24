package android.app;

/** Alarmes tenues par le processus TvSama (rappels du direct) ; elles se déclenchent tant que l'application tourne. */
public class AlarmManager {
    public static final int RTC_WAKEUP = 0, RTC = 1, ELAPSED_REALTIME_WAKEUP = 2, ELAPSED_REALTIME = 3;
    public static final long INTERVAL_FIFTEEN_MINUTES = 900_000L, INTERVAL_HALF_HOUR = 1_800_000L, INTERVAL_HOUR = 3_600_000L, INTERVAL_DAY = 86_400_000L;
    public static final String ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED = "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED";
    private static long toWallClock(int type, long triggerAt) {
        return type == ELAPSED_REALTIME || type == ELAPSED_REALTIME_WAKEUP ? System.currentTimeMillis() + (triggerAt - android.os.SystemClock.elapsedRealtime()) : triggerAt;
    }
    public void set(int type, long triggerAtMillis, PendingIntent operation) { android.desktop.DesktopRuntime.scheduleAlarm(toWallClock(type, triggerAtMillis), operation); }
    public void setExact(int type, long triggerAtMillis, PendingIntent operation) { set(type, triggerAtMillis, operation); }
    public void setExactAndAllowWhileIdle(int type, long triggerAtMillis, PendingIntent operation) { set(type, triggerAtMillis, operation); }
    public void setAndAllowWhileIdle(int type, long triggerAtMillis, PendingIntent operation) { set(type, triggerAtMillis, operation); }
    public void setWindow(int type, long windowStartMillis, long windowLengthMillis, PendingIntent operation) { set(type, windowStartMillis, operation); }
    public void setAlarmClock(AlarmClockInfo info, PendingIntent operation) { set(RTC_WAKEUP, info.getTriggerTime(), operation); }
    public void setRepeating(int type, long triggerAtMillis, long intervalMillis, PendingIntent operation) { set(type, triggerAtMillis, operation); }
    public void setInexactRepeating(int type, long triggerAtMillis, long intervalMillis, PendingIntent operation) { set(type, triggerAtMillis, operation); }
    public void cancel(PendingIntent operation) { if (operation != null) operation.cancel(); }
    public boolean canScheduleExactAlarms() { return true; }
    public static final class AlarmClockInfo {
        private final long triggerTime;
        public AlarmClockInfo(long triggerTime, PendingIntent showIntent) { this.triggerTime = triggerTime; }
        public long getTriggerTime() { return triggerTime; }
    }
}
