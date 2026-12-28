package android.desktop

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.util.DisplayMetrics
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Système « Android » du bureau : application, activité au premier plan, services, alarmes,
 * notifications, presse-papiers, fenêtre. L'état visible (plein écran, messages, dialogues)
 * est en état Compose pour que la fenêtre (fr.nekotv.desktop) le reflète.
 */
object DesktopRuntime {
    /** Classe Application du manifeste Android (StreamFlixApp). */
    @Volatile var applicationClassName = "com.streamflixreborn.streamflix.StreamFlixApp"
    private val app: Application by lazy {
        runCatching { Class.forName(applicationClassName).getDeclaredConstructor().newInstance() as Application }
            .getOrElse { object : Application() {} }
    }
    @JvmStatic fun application(): Application = app
    fun startApplication() { app.onCreate() }

    // ---- Paquet ----
    @Volatile var versionName: String = "v0"
    @Volatile var versionCode: Int = 0
    @Volatile var executable: File? = null
    private val appInfo by lazy {
        ApplicationInfo().apply {
            dataDir = Paths.root().path
            sourceDir = executable?.path ?: Paths.root().path
            publicSourceDir = sourceDir
            nativeLibraryDir = Paths.dir("lib").path
        }
    }
    @JvmStatic fun applicationInfo(): ApplicationInfo = appInfo
    @JvmStatic fun packageInfo(): PackageInfo = PackageInfo().apply {
        versionName = this@DesktopRuntime.versionName
        versionCode = this@DesktopRuntime.versionCode
        applicationInfo = appInfo
        firstInstallTime = Paths.root().lastModified()
        lastUpdateTime = executable?.lastModified() ?: firstInstallTime
    }
    private val pm = PackageManager()
    @JvmStatic fun packageManager(): PackageManager = pm
    private val resolver = ContentResolver()
    @JvmStatic fun contentResolver(): ContentResolver = resolver
    @JvmStatic fun checkPermission(permission: String): Int = PackageManager.PERMISSION_GRANTED

    @JvmStatic fun installationId(): String {
        val prefs = Prefs.get("tvsama_desktop")
        return prefs.getString("installation_id", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").take(16)
            .also { prefs.edit().putString("installation_id", it).apply() }
    }
    @JvmStatic fun deviceName(): String = runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()
        ?: System.getenv("COMPUTERNAME") ?: "PC Windows"

    // ---- Fil principal ----
    @JvmStatic fun post(task: Runnable) { java.awt.EventQueue.invokeLater(task) }
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "tvsama-alarms").apply { isDaemon = true } }

    // ---- Écran ----
    private val metrics = DisplayMetrics()
    private val config = Configuration()
    @JvmStatic fun displayMetrics(): DisplayMetrics = metrics
    @JvmStatic fun configuration(): Configuration = config
    val configurationState = mutableStateOf(Configuration(config))
    @Volatile private var refresh = 60f
    @JvmStatic fun refreshRate(): Float = refresh

    /** Mis à jour par la fenêtre : taille en dp, densité, fréquence de l'écran. */
    fun updateWindow(widthPx: Int, heightPx: Int, density: Float, refreshRate: Float) {
        metrics.widthPixels = widthPx; metrics.heightPixels = heightPx
        metrics.density = density; metrics.scaledDensity = density
        metrics.densityDpi = (160 * density).toInt(); metrics.xdpi = 96f * density; metrics.ydpi = 96f * density
        refresh = refreshRate.takeIf { it > 0 } ?: 60f
        val next = Configuration(config).apply {
            screenWidthDp = (widthPx / density).toInt()
            screenHeightDp = (heightPx / density).toInt()
            smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
            densityDpi = metrics.densityDpi
            orientation = if (widthPx >= heightPx) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        }
        if (next != config) {
            config.setTo(next)
            configurationState.value = Configuration(next)
        }
    }

    val fullscreen = mutableStateOf(false)
    @JvmStatic fun setFullscreen(value: Boolean) { post { fullscreen.value = value } }
    @JvmStatic fun systemUiVisibility(flags: Int) { setFullscreen(flags and View.SYSTEM_UI_FLAG_FULLSCREEN != 0) }
    val title = mutableStateOf("TvSama")
    @JvmStatic fun setTitle(value: CharSequence?) { post { title.value = value?.toString()?.takeIf { it.isNotBlank() } ?: "TvSama" } }
    private val screenOnHolders = ConcurrentHashMap.newKeySet<Any>()
    val keepAwake = mutableStateOf(false)
    @JvmStatic fun keepScreenOn(holder: Any, on: Boolean) {
        if (on) screenOnHolders.add(holder) else screenOnHolders.remove(holder)
        post { keepAwake.value = screenOnHolders.isNotEmpty() }
    }
    var minimizer: (() -> Unit)? = null
    @JvmStatic fun minimize() { post { minimizer?.invoke() } }
    private val windowManagerImpl = object : WindowManager { override fun getDefaultDisplay(): Display = Display() }
    @JvmStatic fun windowManager(): WindowManager = windowManagerImpl

    /** Image dans l'image : sur le bureau, petite fenêtre toujours au premier plan. */
    val pictureInPicture = mutableStateOf(false)
    @JvmStatic fun enterPictureInPicture(activity: Activity): Boolean {
        post {
            pictureInPicture.value = true
            activity.onPictureInPictureModeChanged(true, config)
        }
        return true
    }
    fun leavePictureInPicture() {
        if (!pictureInPicture.value) return
        pictureInPicture.value = false
        currentActivity()?.onPictureInPictureModeChanged(false, config)
    }
    @JvmStatic fun pictureInPictureParams(activity: Activity, params: android.app.PictureInPictureParams?) { autoPictureInPicture = params?.isAutoEnterEnabled == true }
    @Volatile var autoPictureInPicture = false

    // ---- Activités ----
    private val activities = ArrayDeque<Activity>()
    val activityStack = mutableStateListOf<Activity>()
    @JvmStatic fun currentActivity(): Activity? = synchronized(activities) { activities.lastOrNull() }
    private val activityClasses = ConcurrentHashMap<String, Class<out Activity>>()
    private val resultCallbacks = ConcurrentHashMap<Activity, (Int, Intent?) -> Unit>()
    var externalActivityHandler: ((Context, Intent) -> Boolean)? = null

    fun launch(activityClass: Class<out Activity>, intent: Intent = Intent()): Activity {
        val activity = activityClass.getDeclaredConstructor().newInstance()
        activity.desktopAttach(intent)
        synchronized(activities) { activities.addLast(activity) }
        activityStack.add(activity)
        (activity as? androidx.activity.ComponentActivity)?.desktopLifecycle(androidx.lifecycle.Lifecycle.Event.ON_CREATE)
        activity.javaClass.getDeclaredMethodRecursive("onCreate", android.os.Bundle::class.java)?.invoke(activity, null)
        (activity as? androidx.activity.ComponentActivity)?.let {
            it.desktopLifecycle(androidx.lifecycle.Lifecycle.Event.ON_START)
            it.desktopLifecycle(androidx.lifecycle.Lifecycle.Event.ON_RESUME)
        }
        activity.javaClass.getDeclaredMethodRecursive("onStart")?.invoke(activity)
        activity.javaClass.getDeclaredMethodRecursive("onResume")?.invoke(activity)
        return activity
    }

    private fun Class<*>.getDeclaredMethodRecursive(name: String, vararg types: Class<*>): java.lang.reflect.Method? {
        var c: Class<*>? = this
        while (c != null) {
            runCatching { return c.getDeclaredMethod(name, *types).apply { isAccessible = true } }
            c = c.superclass
        }
        return null
    }
    fun callLifecycle(activity: Activity, name: String) { activity.javaClass.getDeclaredMethodRecursive(name)?.invoke(activity) }

    @JvmStatic fun finish(activity: Activity) {
        post {
            val removed = synchronized(activities) { activities.remove(activity) }
            if (!removed) return@post
            activityStack.remove(activity)
            callLifecycle(activity, "onPause")
            callLifecycle(activity, "onStop")
            (activity as? androidx.activity.ComponentActivity)?.desktopLifecycle(androidx.lifecycle.Lifecycle.Event.ON_DESTROY)
            callLifecycle(activity, "onDestroy")
            resultCallbacks.remove(activity)?.invoke(activity.desktopResultCode(), activity.desktopResultData())
            if (synchronized(activities) { activities.isEmpty() }) exitApplication?.invoke()
        }
    }
    var exitApplication: (() -> Unit)? = null

    @JvmStatic fun startActivity(context: Context, intent: Intent, options: android.os.Bundle?) {
        val component = intent.component?.className
        if (component != null) {
            val current = currentActivity()
            if (current != null && current.javaClass.name == component) {
                post { current.javaClass.getDeclaredMethodRecursive("onNewIntent", Intent::class.java)?.invoke(current, intent) }
                return
            }
            val cls = runCatching { Class.forName(component) }.getOrNull()
            if (cls != null && Activity::class.java.isAssignableFrom(cls)) {
                @Suppress("UNCHECKED_CAST") post { launch(cls as Class<out Activity>, intent) }
                return
            }
        }
        if (externalActivityHandler?.invoke(context, intent) == true) return
        // A web page (ACTION_VIEW http/https): the system's browser, as on Android.
        val link = intent.data?.toString()
        if (intent.action == Intent.ACTION_VIEW && fr.nekotv.desktop.DesktopBrowser.canOpen(link)) { fr.nekotv.desktop.DesktopBrowser.open(link!!); return }
        android.util.Log.w("TvSama", "Aucune activité pour $intent")
    }

    @JvmStatic fun startActivityForResult(activity: Activity, intent: Intent, requestCode: Int) {
        launchForResult(activity, intent) { code, data ->
            activity.javaClass.getDeclaredMethodRecursive("onActivityResult", Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!, Intent::class.java)
                ?.invoke(activity, requestCode, code, data)
        }
    }

    /** Résultat d'une activité : une activité TvSama (rare) ou un équivalent bureau (paramètres…). */
    fun launchForResult(context: Context, intent: Intent, deliver: (Int, Intent?) -> Unit) {
        val component = intent.component?.className
        val cls = component?.let { runCatching { Class.forName(it) }.getOrNull() }
        if (cls != null && Activity::class.java.isAssignableFrom(cls)) {
            post {
                @Suppress("UNCHECKED_CAST") val launched = launch(cls as Class<out Activity>, intent)
                resultCallbacks[launched] = deliver
            }
            return
        }
        val handled = externalActivityHandler?.invoke(context, intent) == true
        post { deliver(if (handled) Activity.RESULT_OK else Activity.RESULT_CANCELED, null) }
    }

    // ---- Services ----
    private val services = ConcurrentHashMap<String, Service>()
    private var nextStartId = 1
    @JvmStatic fun startService(context: Context, intent: Intent): ComponentName? {
        val name = intent.component?.className ?: return null
        post {
            val service = services.getOrPut(name) {
                (Class.forName(name).getDeclaredConstructor().newInstance() as Service).also { it.onCreate() }
            }
            runCatching { service.onStartCommand(intent, 0, nextStartId++) }
                .onFailure { android.util.Log.e("TvSama", "Service $name", it) }
        }
        return intent.component
    }
    @JvmStatic fun stopService(intent: Intent): Boolean {
        val service = services.remove(intent.component?.className ?: return false) ?: return false
        post { service.onDestroy() }
        return true
    }
    @JvmStatic fun stopService(service: Service) {
        if (services.values.remove(service)) post { service.onDestroy(); stopForeground(service, true) }
    }

    // ---- Diffusions et alarmes ----
    private val receivers = ConcurrentHashMap<BroadcastReceiver, IntentFilter>()
    @JvmStatic fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter) { if (receiver != null) receivers[receiver] = filter }
    @JvmStatic fun unregisterReceiver(receiver: BroadcastReceiver?) { if (receiver != null) receivers.remove(receiver) }
    @JvmStatic fun sendBroadcast(context: Context, intent: Intent) {
        post {
            val explicit = intent.component?.className
            if (explicit != null) {
                runCatching { (Class.forName(explicit).getDeclaredConstructor().newInstance() as BroadcastReceiver).onReceive(app, intent) }
                    .onFailure { android.util.Log.e("TvSama", "Diffusion $explicit", it) }
                return@post
            }
            receivers.filter { (_, f) -> intent.action != null && f.hasAction(intent.action) }.keys.forEach { it.onReceive(context, intent) }
        }
    }
    private data class AlarmKey(val action: String?, val data: String?, val component: String?)
    private fun key(intent: Intent) = AlarmKey(intent.action, intent.dataString, intent.component?.className)
    private val alarms = ConcurrentHashMap<AlarmKey, ScheduledFuture<*>>()
    @JvmStatic fun scheduleAlarm(atMillis: Long, operation: PendingIntent) {
        val k = key(operation.intent)
        alarms.remove(k)?.cancel(false)
        alarms[k] = timer.schedule({ alarms.remove(k); operation.send() }, (atMillis - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
    }
    @JvmStatic fun hasAlarm(intent: Intent): Boolean = alarms.containsKey(key(intent))
    @JvmStatic fun cancelAlarm(intent: Intent) { alarms.remove(key(intent))?.cancel(false) }

    // ---- Notifications (zone de notification Windows) ----
    var notifier: ((title: String, text: String, onClick: (() -> Unit)?) -> Unit)? = null
    val foreground = mutableStateListOf<Pair<Int, Notification>>()
    @JvmStatic fun notify(tag: String?, id: Int, notification: Notification) {
        if (notification.ongoing || notification.progressMax > 0) return
        val click = notification.contentIntent?.let { pending -> { pending.send() } }
        notifier?.invoke(notification.title?.toString().orEmpty(), notification.text?.toString().orEmpty(), click)
    }
    @JvmStatic fun cancelNotification(tag: String?, id: Int) {}
    @JvmStatic fun foregroundNotification(service: Service, id: Int, notification: Notification) {
        post { foreground.removeAll { it.first == id }; foreground.add(id to notification) }
    }
    @JvmStatic fun stopForeground(service: Service, remove: Boolean) {}

    // ---- Messages et dialogues ----
    data class ToastMessage(val text: String, val long: Boolean, val id: Long = System.nanoTime())
    val toasts = mutableStateListOf<ToastMessage>()
    @JvmStatic fun toast(text: String, long: Boolean) { post { toasts.add(ToastMessage(text, long)) } }
    data class AlertState(val dialog: AlertDialog, val title: CharSequence?, val message: CharSequence?,
                          val positive: AlertDialog.Builder.Action?, val negative: AlertDialog.Builder.Action?, val neutral: AlertDialog.Builder.Action?)
    val alerts = mutableStateListOf<AlertState>()
    @JvmStatic fun alert(dialog: AlertDialog, title: CharSequence?, message: CharSequence?, positive: AlertDialog.Builder.Action?,
                         negative: AlertDialog.Builder.Action?, neutral: AlertDialog.Builder.Action?) {
        post { alerts.add(AlertState(dialog, title, message, positive, negative, neutral)) }
    }
    @JvmStatic fun dismissAlert(dialog: AlertDialog) { post { alerts.removeAll { it.dialog === dialog } } }

    // ---- Volume ----
    @Volatile var volumeLevel = 15
    val volumeListeners = java.util.concurrent.CopyOnWriteArrayList<(Int, Boolean) -> Unit>()
    @JvmStatic fun volume(): Int = volumeLevel
    @JvmStatic fun setVolume(index: Int, showUi: Boolean) { volumeLevel = index.coerceIn(0, 15); volumeListeners.forEach { it(volumeLevel, showUi) } }
    @JvmStatic fun adjustVolume(direction: Int, showUi: Boolean) {
        when (direction) {
            android.media.AudioManager.ADJUST_MUTE -> setVolume(0, showUi)
            android.media.AudioManager.ADJUST_UNMUTE -> setVolume(maxOf(volumeLevel, 8), showUi)
            else -> setVolume(volumeLevel + direction, showUi)
        }
    }

    // ---- Fichiers ----
    var fileChooser: ((save: Boolean, suggestedName: String?, mimeTypes: Array<String>, (File?) -> Unit) -> Unit)? = null
    fun chooseFile(save: Boolean, suggestedName: String?, mimeTypes: Array<String>, deliver: (File?) -> Unit) {
        val chooser = fileChooser
        if (chooser == null) post { deliver(null) } else chooser(save, suggestedName, mimeTypes, deliver)
    }
    var directoryChooser: (((File?) -> Unit) -> Unit)? = null
    fun chooseDirectory(deliver: (File?) -> Unit) { directoryChooser?.invoke(deliver) ?: post { deliver(null) } }

    // ---- Services système ----
    private val serviceInstances = ConcurrentHashMap<String, Any>()
    private val serviceClasses = mapOf<Class<*>, String>(
        android.app.ActivityManager::class.java to Context.ACTIVITY_SERVICE,
        android.app.AlarmManager::class.java to Context.ALARM_SERVICE,
        android.media.AudioManager::class.java to Context.AUDIO_SERVICE,
        android.content.ClipboardManager::class.java to Context.CLIPBOARD_SERVICE,
        android.net.ConnectivityManager::class.java to Context.CONNECTIVITY_SERVICE,
        android.view.inputmethod.InputMethodManager::class.java to Context.INPUT_METHOD_SERVICE,
        android.app.NotificationManager::class.java to Context.NOTIFICATION_SERVICE,
        android.os.PowerManager::class.java to Context.POWER_SERVICE,
        android.app.UiModeManager::class.java to Context.UI_MODE_SERVICE,
        android.net.wifi.WifiManager::class.java to Context.WIFI_SERVICE,
        WindowManager::class.java to Context.WINDOW_SERVICE,
    )
    @JvmStatic fun systemServiceName(cls: Class<*>): String? = serviceClasses[cls]
    @JvmStatic fun systemService(cls: Class<*>): Any? = serviceClasses[cls]?.let { systemService(it) }
    @JvmStatic fun systemService(name: String): Any? = serviceInstances.getOrPut(name) {
        when (name) {
            Context.ACTIVITY_SERVICE -> android.app.ActivityManager()
            Context.ALARM_SERVICE -> android.app.AlarmManager()
            Context.AUDIO_SERVICE -> android.media.AudioManager()
            Context.CLIPBOARD_SERVICE -> android.content.ClipboardManager()
            Context.CONNECTIVITY_SERVICE -> android.net.ConnectivityManager()
            Context.INPUT_METHOD_SERVICE -> android.view.inputmethod.InputMethodManager()
            Context.NOTIFICATION_SERVICE -> android.app.NotificationManager()
            Context.POWER_SERVICE -> android.os.PowerManager()
            Context.UI_MODE_SERVICE -> android.app.UiModeManager()
            Context.WIFI_SERVICE -> android.net.wifi.WifiManager()
            Context.WINDOW_SERVICE -> windowManagerImpl
            else -> return null
        }
    }
}
