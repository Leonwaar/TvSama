package androidx.core.app

import android.app.Notification
import android.content.Context

object NotificationCompat {
    const val PRIORITY_DEFAULT = 0
    const val PRIORITY_LOW = -1
    const val PRIORITY_MIN = -2
    const val PRIORITY_HIGH = 1
    const val PRIORITY_MAX = 2
    const val CATEGORY_PROGRESS = Notification.CATEGORY_PROGRESS
    const val CATEGORY_SERVICE = Notification.CATEGORY_SERVICE
    const val CATEGORY_REMINDER = Notification.CATEGORY_REMINDER
    const val VISIBILITY_PUBLIC = 1
    const val FOREGROUND_SERVICE_IMMEDIATE = 1
    const val FOREGROUND_SERVICE_DEFAULT = 0
    class Builder(context: Context, channelId: String) : Notification.Builder(context, channelId) {
        override fun setSmallIcon(icon: Int): Builder { super.setSmallIcon(icon); return this }
        override fun setContentTitle(title: CharSequence?): Builder { super.setContentTitle(title); return this }
        override fun setContentText(text: CharSequence?): Builder { super.setContentText(text); return this }
        override fun setSubText(text: CharSequence?): Builder { super.setSubText(text); return this }
        override fun setCategory(category: String?): Builder { super.setCategory(category); return this }
        override fun setAutoCancel(v: Boolean): Builder { super.setAutoCancel(v); return this }
        override fun setOngoing(v: Boolean): Builder { super.setOngoing(v); return this }
        override fun setOnlyAlertOnce(v: Boolean): Builder { super.setOnlyAlertOnce(v); return this }
        override fun setSilent(v: Boolean): Builder { super.setSilent(v); return this }
        override fun setContentIntent(intent: android.app.PendingIntent?): Builder { super.setContentIntent(intent); return this }
        override fun setProgress(max: Int, progress: Int, indeterminate: Boolean): Builder { super.setProgress(max, progress, indeterminate); return this }
        override fun setPriority(priority: Int): Builder { super.setPriority(priority); return this }
        override fun setVisibility(visibility: Int): Builder { super.setVisibility(visibility); return this }
        override fun setForegroundServiceBehavior(behavior: Int): Builder { super.setForegroundServiceBehavior(behavior); return this }
        override fun setStyle(style: Any?): Builder { super.setStyle(style); return this }
        override fun addAction(icon: Int, title: CharSequence?, intent: android.app.PendingIntent?): Builder { super.addAction(icon, title, intent); return this }
    }
    class BigTextStyle { fun bigText(text: CharSequence?): BigTextStyle = this }
}
