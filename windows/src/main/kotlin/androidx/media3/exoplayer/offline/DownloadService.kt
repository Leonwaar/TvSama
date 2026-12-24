package androidx.media3.exoplayer.offline

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/**
 * Service de téléchargement : sur le bureau il vit dans le processus de l'application, démarré
 * à la première demande, et transmet les demandes à son DownloadManager.
 */
abstract class DownloadService protected constructor(
    foregroundNotificationId: Int,
    foregroundNotificationUpdateInterval: Long,
    channelId: String?,
    channelNameResourceId: Int,
    channelDescriptionResourceId: Int,
) : Service() {
    protected abstract fun getDownloadManager(): DownloadManager
    protected abstract fun getScheduler(): androidx.media3.exoplayer.scheduler.Scheduler?
    protected abstract fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification
    override fun onBind(intent: Intent?): IBinder? = null

    internal fun manager(): DownloadManager = getDownloadManager()
    internal fun desktopAttachBase(context: Context) = attachBaseContext(context)

    companion object {
        private val instances = java.util.concurrent.ConcurrentHashMap<Class<*>, DownloadService>()

        private fun service(context: Context, cls: Class<out DownloadService>): DownloadService =
            instances.getOrPut(cls) {
                cls.getDeclaredConstructor().apply { isAccessible = true }.newInstance().also {
                    it.desktopAttachBase(context.applicationContext ?: context)
                    it.onCreate()
                }
            }

        @JvmStatic fun start(context: Context, cls: Class<out DownloadService>) { service(context, cls).manager().resumeDownloads() }
        @JvmStatic fun startForeground(context: Context, cls: Class<out DownloadService>) = start(context, cls)

        @JvmStatic fun sendAddDownload(context: Context, cls: Class<out DownloadService>, request: DownloadRequest, foreground: Boolean) {
            service(context, cls).manager().addDownload(request)
        }
        @JvmStatic fun sendRemoveDownload(context: Context, cls: Class<out DownloadService>, id: String, foreground: Boolean) {
            service(context, cls).manager().removeDownload(id)
        }
        @JvmStatic fun sendPauseDownloads(context: Context, cls: Class<out DownloadService>, foreground: Boolean) {
            service(context, cls).manager().pauseDownloads()
        }
        @JvmStatic fun sendResumeDownloads(context: Context, cls: Class<out DownloadService>, foreground: Boolean) {
            service(context, cls).manager().resumeDownloads()
        }
    }
}
