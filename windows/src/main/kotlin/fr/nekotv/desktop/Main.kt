package fr.nekotv.desktop

import android.desktop.DesktopRuntime
import android.desktop.Paths
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import fr.nekotv.MainActivity
import kotlinx.coroutines.delay
import java.awt.EventQueue
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.io.File

private val DEBUG_KEYS = System.getProperty("tvsama.debugKeys") == "true"

/** Largeur et hauteur de référence de l'interface TV (1080p à 2× : 960 × 540 dp). */
private const val TV_WIDTH_DP = 960f
private const val TV_HEIGHT_DP = 540f

fun main(args: Array<String>) {
    System.setProperty("file.encoding", "UTF-8")
    System.setProperty("skiko.renderApi", System.getProperty("skiko.renderApi") ?: if (Paths.isWindows()) "DIRECT3D" else "OPENGL")
    // The first reading of the PC's memory loads a native library of Java: 2.7 s under Windows
    // (Wine), on the interface thread at the first frame (LowResourceDevice). Read now, alongside the rest.
    Thread({ runCatching { android.app.ActivityManager().getMemoryInfo(android.app.ActivityManager.MemoryInfo()) } }, "memory-warmup")
        .apply { isDaemon = true }.start()
    Paths.root()
    IconExport.windowIcon // starts making the window icon on its own thread
    Paths.portableDir()?.let(fr.nekotv.PortableUpdate::cleanUp)
    CrashReports.install()
    DesktopJournal.install()
    UiWatchdog.install()
    SystemTrust.install() // avant toute connexion HTTPS
    NativeLibraries.install()
    DesktopRuntime.versionName = fr.nekotv.BuildConfig.VERSION_NAME
    DesktopRuntime.versionCode = fr.nekotv.BuildConfig.VERSION_CODE
    // Lanceur jpackage (TvSama.exe) : il donne son chemin ; sinon, la commande du processus.
    DesktopRuntime.executable = System.getProperty("jpackage.app-path")?.let(::File)
        ?: ProcessHandle.current().info().command().map(::File).orElse(null)
    DesktopIntegration.install()
    HorizontalScroll.install() // pavé tactile : geste horizontal sous Linux
    fr.nekotv.desktop.web.JcefWeb.install()
    if (!Paths.isWindows() && System.getProperty("tvsama.web.early") == "true") fr.nekotv.desktop.web.JcefWeb.startBlocking()
    // Lien de liaison passé en argument (tvsama://pair/…) : même entrée que l'intent Android.
    val launchIntent = android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
        args.firstOrNull { it.startsWith("tvsama://") }?.let { data = android.net.Uri.parse(it) }
    }
    EventQueue.invokeAndWait { DesktopRuntime.startApplication() }
    application {
        var activity by remember { mutableStateOf<MainActivity?>(null) }
        LaunchedEffect(Unit) { activity = DesktopRuntime.launch(MainActivity::class.java, launchIntent) as MainActivity }
        if (activity != null && DesktopRuntime.activityStack.isEmpty()) return@application
        DesktopRuntime.exitApplication = {
            android.webkit.CookieManager.getInstance().flush()
            fr.nekotv.desktop.web.JcefWeb.shutdown()
            exitApplication()
        }
        val state = rememberWindowState(placement = WindowPlacement.Maximized, size = DpSize(1280.dp, 720.dp), position = WindowPosition(Alignment.Center))
        val fullscreen by DesktopRuntime.fullscreen
        val pip by DesktopRuntime.pictureInPicture
        val title by DesktopRuntime.title
        // Ready in the background (see IconExport.windowIcon): the window does not wait for it.
        var windowIcon by remember { mutableStateOf<androidx.compose.ui.graphics.painter.Painter?>(null) }
        LaunchedEffect(Unit) {
            val image = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { IconExport.windowIcon.get() }.getOrNull() }
                ?: return@LaunchedEffect
            windowIcon = androidx.compose.ui.graphics.painter.BitmapPainter(image.toComposeImageBitmap())
        }
        var userFullscreen by remember { mutableStateOf(false) }
        var placementBeforePip by remember { mutableStateOf<WindowPlacement?>(null) }
        // F11 is the viewer's choice and lasts until F11 again: leaving the player's full screen (its
        // button, its end, Back) gives back the window F11 left, even when F11 was pressed while playing.
        LaunchedEffect(fullscreen, userFullscreen, pip) {
            if (pip) return@LaunchedEffect
            state.placement = if (WindowFullscreen.full(fullscreen, userFullscreen)) WindowPlacement.Fullscreen else WindowPlacement.Maximized
        }
        Window(
            onCloseRequest = { activity?.let { DesktopRuntime.finish(it) } ?: exitApplication() },
            state = state,
            title = title,
            icon = windowIcon,
            alwaysOnTop = pip,
        ) {
            // Image dans l'image : petite fenêtre 16:9 toujours visible en bas à droite (voir PipWindow).
            LaunchedEffect(pip) {
                if (pip) { placementBeforePip = state.placement; PipWindow.enter(window, state) }
                else placementBeforePip?.let { PipWindow.leave(window, state, it); placementBeforePip = null }
            }
            // Once the first frames are drawn: which renderer the PC really gave (see RenderCheck).
            LaunchedEffect(window) { delay(4_000); runCatching { RenderCheck.report(window) } }
            DisposableEffect(window) {
                DesktopRuntime.minimizer = { state.isMinimized = true }
                DesktopIntegration.attach(window)
                WindowFrame.apply(window)
                // Le cadre est recréé en plein écran et en image dans l'image : on le repeint.
                val reframe = object : java.awt.event.WindowAdapter() {
                    override fun windowOpened(e: WindowEvent?) = WindowFrame.apply(window)
                    override fun windowStateChanged(e: WindowEvent?) = WindowFrame.apply(window)
                }
                window.addWindowListener(reframe)
                window.addWindowStateListener(reframe)
                window.toFront()
                window.requestFocus()
                val focus = object : WindowFocusListener {
                    override fun windowGainedFocus(e: WindowEvent?) { top()?.let(::resume) }
                    override fun windowLostFocus(e: WindowEvent?) {}
                }
                window.addWindowFocusListener(focus)
                // Comme Activity.dispatchKeyEvent sur Android : l'activité voit chaque touche avant l'interface.
                val keys = java.awt.KeyEventDispatcher { event ->
                    val owner = event.component?.let { javax.swing.SwingUtilities.getWindowAncestor(it) ?: it as? java.awt.Window }
                    if (owner !== window) false
                    // Ctrl + / Ctrl − / Ctrl 0 : taille de l'interface, avant l'activité.
                    else if (!pip && DesktopZoom.handle(event)) true
                    else top()?.let { routeKey(it, event, onToggleFullscreen = { userFullscreen = !userFullscreen }) } ?: false
                }
                java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keys)
                onDispose {
                    window.removeWindowFocusListener(focus)
                    window.removeWindowListener(reframe)
                    window.removeWindowStateListener(reframe)
                    java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keys)
                }
            }
            // Fenêtre réduite : l'activité passe en arrière-plan (ON_STOP), comme sur Android.
            LaunchedEffect(state.isMinimized) { top()?.let { if (state.isMinimized) stop(it) else resume(it) } }
            // Comme la pile d'activités d'Android : seule la dernière ouverte est affichée.
            val current = DesktopRuntime.activityStack.lastOrNull { it is ComponentActivity } as? ComponentActivity
            if (current != null) key(current) { Host(current, pip) { DesktopRuntime.leavePictureInPicture() } }
        }
    }
}

/** The window is in full screen while the player asks for it, or while F11 is on. */
internal object WindowFullscreen {
    fun full(player: Boolean, f11: Boolean) = player || f11
}

private fun top(): ComponentActivity? = DesktopRuntime.activityStack.lastOrNull { it is ComponentActivity } as? ComponentActivity

private fun stop(activity: ComponentActivity) {
    if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
    activity.desktopLifecycle(Lifecycle.Event.ON_PAUSE)
    DesktopRuntime.callLifecycle(activity, "onPause")
    activity.desktopLifecycle(Lifecycle.Event.ON_STOP)
    DesktopRuntime.callLifecycle(activity, "onStop")
}

private fun resume(activity: ComponentActivity) {
    if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
    activity.desktopLifecycle(Lifecycle.Event.ON_START)
    DesktopRuntime.callLifecycle(activity, "onStart")
    activity.desktopLifecycle(Lifecycle.Event.ON_RESUME)
    DesktopRuntime.callLifecycle(activity, "onResume")
}

@Composable
private fun Host(activity: ComponentActivity, pip: Boolean, leavePip: () -> Unit) {
    val screenDensity = LocalDensity.current
    var sizePx by remember { mutableStateOf(androidx.compose.ui.unit.IntSize(1920, 1080)) }
    // Même grille que sur la télévision : la fenêtre est vue comme un écran de 960 × 540 dp, que la
    // taille de l'interface (DesktopZoom, 75 % par défaut sur PC) agrandit.
    val zoom = DesktopZoom.percent.intValue / 100f
    val density = remember(sizePx, screenDensity, zoom) {
        val fit = minOf(sizePx.width / TV_WIDTH_DP, sizePx.height / TV_HEIGHT_DP)
        // Comme une télévision : toute l'interface tient dans la fenêtre, quelle que soit sa taille.
        Density(if (pip) fit.coerceAtLeast(.3f) else (fit * zoom).coerceIn(.5f, 4f), 1f)
    }
    val refresh = remember { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode.refreshRate.toFloat() }
    LaunchedEffect(sizePx, density) { DesktopRuntime.updateWindow(sizePx.width, sizePx.height, density.density, refresh) }
    val configuration by DesktopRuntime.configurationState
    val fonts = androidx.compose.ui.platform.LocalFontFamilyResolver.current
    remember(fonts) { fr.nekotv.AppFont.registerFallbacks(fonts) }
    val content = activity.desktopContent
    val focusManager = LocalFocusManager.current
    DisposableEffect(focusManager) { HostFocus.manager = focusManager; onDispose { if (HostFocus.manager === focusManager) HostFocus.manager = null } }
    Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged { sizePx = it }
        .onFocusChanged { HostFocus.hasFocus = it.hasFocus }
        // Toute action (souris, clavier) compte comme une interaction, comme dispatchTouchEvent.
        .pointerInput(activity) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    // Ctrl + molette : taille de l'interface, comme dans un navigateur.
                    if (!pip && event.type == androidx.compose.ui.input.pointer.PointerEventType.Scroll && event.keyboardModifiers.isCtrlPressed) {
                        val dy = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                        if (dy != 0f) { DesktopZoom.step(if (dy < 0) +1 else -1); event.changes.forEach { it.consume() }; continue }
                    }
                    val position = event.changes.firstOrNull()?.position
                    val motion = android.view.MotionEvent.obtain(System.currentTimeMillis(), System.currentTimeMillis(),
                        android.view.MotionEvent.ACTION_MOVE, position?.x ?: 0f, position?.y ?: 0f, 0)
                    runCatching { activity.dispatchGenericMotionEvent(motion) }
                    if (pip && event.type == androidx.compose.ui.input.pointer.PointerEventType.Press) leavePip()
                }
            }
        }
        // Flèches non utilisées par l'écran : déplacement du focus, comme la croix directionnelle.
        .onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
            val direction = when (event.key) {
                Key.DirectionUp -> FocusDirection.Up
                Key.DirectionDown -> FocusDirection.Down
                Key.DirectionLeft -> FocusDirection.Left
                Key.DirectionRight -> FocusDirection.Right
                else -> return@onKeyEvent false
            }
            focusManager.moveFocus(direction)
        }) {
        CompositionLocalProvider(
            LocalDensity provides density,
            LocalContext provides activity,
            LocalConfiguration provides configuration,
            LocalLifecycleOwner provides activity,
            LocalViewModelStoreOwner provides activity,
            LocalOnBackPressedDispatcherOwner provides activity,
        ) {
            content?.invoke()
            Overlays()
        }
    }
}

/** Messages (Toast), boîtes de dialogue Android et fenêtres de validation des sites. */
@Composable
private fun Overlays() {
    Box(Modifier.fillMaxSize()) {
        val toast = DesktopRuntime.toasts.firstOrNull()
        if (toast != null) {
            LaunchedEffect(toast.id) { delay(if (toast.long) 3_500 else 2_000); DesktopRuntime.toasts.remove(toast) }
            Text(toast.text, color = Color.White, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp)
                .background(Color(0xE6323232), RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 10.dp))
        }
        DesktopRuntime.alerts.toList().forEach { alert ->
            val view = alert.dialog.desktopView()
            // Le navigateur est une fenêtre native : le bouton reste au-dessus, hors de sa surface.
            if (view != null) Column(Modifier.fillMaxSize().background(Color.Black)) {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { alert.dialog.desktopCancel() },
                        modifier = Modifier.background(Color(0xCC000000), RoundedCornerShape(8.dp))) { Text("Fermer", color = Color.White) }
                }
                DesktopViews.Render(view, Modifier.fillMaxWidth().weight(1f))
            } else AlertDialog(
                onDismissRequest = { alert.dialog.desktopCancel() },
                title = alert.title?.let { { Text(it.toString()) } },
                text = alert.message?.let { { Text(it.toString()) } },
                confirmButton = {
                    alert.positive?.let { TextButton(onClick = { alert.dialog.desktopClick(android.content.DialogInterface.BUTTON_POSITIVE) }) { Text(it.text.toString()) } }
                },
                dismissButton = {
                    Row {
                        alert.neutral?.let { TextButton(onClick = { alert.dialog.desktopClick(android.content.DialogInterface.BUTTON_NEUTRAL) }) { Text(it.text.toString()) } }
                        alert.negative?.let { TextButton(onClick = { alert.dialog.desktopClick(android.content.DialogInterface.BUTTON_NEGATIVE) }) { Text(it.text.toString()) } }
                    }
                })
        }
    }
}

/** Focus de l'interface Compose, pour donner le premier focus aux flèches comme la croix d'une télécommande. */
private object HostFocus {
    @Volatile var hasFocus = false
    var manager: androidx.compose.ui.focus.FocusManager? = null
}

private var swallowTyped = false

/**
 * Touches du clavier → touches Android, envoyées à MainActivity.dispatchKeyEvent comme une
 * télécommande. Ce que l'activité laisse passer va à Compose ; Échap fait « Retour », F11 bascule
 * le plein écran.
 */
private fun routeKey(activity: ComponentActivity, event: java.awt.event.KeyEvent, onToggleFullscreen: () -> Unit): Boolean {
    if (event.id == java.awt.event.KeyEvent.KEY_TYPED) return swallowTyped.also { swallowTyped = false }
    if (event.keyCode == java.awt.event.KeyEvent.VK_F11) {
        if (event.id == java.awt.event.KeyEvent.KEY_PRESSED) onToggleFullscreen()
        return true
    }
    val code = androidKeyCode(event.keyCode) ?: return false
    val action = when (event.id) {
        java.awt.event.KeyEvent.KEY_PRESSED -> AndroidKeyEvent.ACTION_DOWN
        java.awt.event.KeyEvent.KEY_RELEASED -> AndroidKeyEvent.ACTION_UP
        else -> return false
    }
    val now = android.os.SystemClock.uptimeMillis()
    val down = KeyTimes.downTime(code, action, now)
    val meta = (if (event.isShiftDown) AndroidKeyEvent.META_SHIFT_ON else 0) or
        (if (event.isControlDown) AndroidKeyEvent.META_CTRL_ON else 0) or (if (event.isAltDown) AndroidKeyEvent.META_ALT_ON else 0)
    val androidEvent = AndroidKeyEvent(down, now, action, code, KeyTimes.repeat(code, action), meta)
    activity.desktopPassedToWindow = false
    val handled = runCatching { activity.dispatchKeyEvent(androidEvent) }.getOrDefault(false)
    if (DEBUG_KEYS) System.err.println("touche $code awt=${event.keyCode} action=$action traitée=$handled fenêtre=${activity.desktopPassedToWindow} focus=${HostFocus.hasFocus}")
    if (!activity.desktopPassedToWindow) {
        if (handled && action == AndroidKeyEvent.ACTION_DOWN) swallowTyped = true
        return handled
    }
    // Laissé à la fenêtre : « Retour » rejoint le répartiteur de BackHandler au relâchement.
    if (code == AndroidKeyEvent.KEYCODE_BACK) {
        if (action == AndroidKeyEvent.ACTION_UP) activity.onBackPressedDispatcher.onBackPressed()
        return true
    }
    // Rien n'a le focus : la première flèche le donne au premier élément, comme sur Android TV.
    val direction = when (code) {
        AndroidKeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
        AndroidKeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
        else -> null
    }
    if (direction != null && !HostFocus.hasFocus) {
        if (action == AndroidKeyEvent.ACTION_DOWN) HostFocus.manager?.let { it.moveFocus(direction) || it.moveFocus(FocusDirection.Next) }
        return true
    }
    return false
}

private object KeyTimes {
    private val downs = HashMap<Int, Long>()
    private val repeats = HashMap<Int, Int>()
    fun downTime(code: Int, action: Int, now: Long): Long =
        if (action == AndroidKeyEvent.ACTION_DOWN) downs.getOrPut(code) { now } else (downs.remove(code) ?: now).also { repeats.remove(code) }
    fun repeat(code: Int, action: Int): Int = if (action == AndroidKeyEvent.ACTION_DOWN) repeats.merge(code, 1, Int::plus)!! - 1 else 0
}

private fun androidKeyCode(vk: Int): Int? {
    return when (vk) {
        java.awt.event.KeyEvent.VK_UP -> AndroidKeyEvent.KEYCODE_DPAD_UP
        java.awt.event.KeyEvent.VK_DOWN -> AndroidKeyEvent.KEYCODE_DPAD_DOWN
        java.awt.event.KeyEvent.VK_LEFT -> AndroidKeyEvent.KEYCODE_DPAD_LEFT
        java.awt.event.KeyEvent.VK_RIGHT -> AndroidKeyEvent.KEYCODE_DPAD_RIGHT
        java.awt.event.KeyEvent.VK_ENTER -> AndroidKeyEvent.KEYCODE_ENTER
        java.awt.event.KeyEvent.VK_ESCAPE -> AndroidKeyEvent.KEYCODE_BACK
        java.awt.event.KeyEvent.VK_SPACE -> AndroidKeyEvent.KEYCODE_SPACE
        java.awt.event.KeyEvent.VK_BACK_SPACE -> AndroidKeyEvent.KEYCODE_DEL
        java.awt.event.KeyEvent.VK_DELETE -> AndroidKeyEvent.KEYCODE_FORWARD_DEL
        java.awt.event.KeyEvent.VK_TAB -> AndroidKeyEvent.KEYCODE_TAB
        java.awt.event.KeyEvent.VK_PAGE_UP -> AndroidKeyEvent.KEYCODE_PAGE_UP
        java.awt.event.KeyEvent.VK_PAGE_DOWN -> AndroidKeyEvent.KEYCODE_PAGE_DOWN
        java.awt.event.KeyEvent.VK_HOME -> AndroidKeyEvent.KEYCODE_MOVE_HOME
        java.awt.event.KeyEvent.VK_END -> AndroidKeyEvent.KEYCODE_MOVE_END
        java.awt.event.KeyEvent.VK_CONTEXT_MENU -> AndroidKeyEvent.KEYCODE_MENU
        in java.awt.event.KeyEvent.VK_A..java.awt.event.KeyEvent.VK_Z -> AndroidKeyEvent.KEYCODE_A + (vk - java.awt.event.KeyEvent.VK_A)
        in java.awt.event.KeyEvent.VK_0..java.awt.event.KeyEvent.VK_9 -> AndroidKeyEvent.KEYCODE_0 + (vk - java.awt.event.KeyEvent.VK_0)
        in java.awt.event.KeyEvent.VK_NUMPAD0..java.awt.event.KeyEvent.VK_NUMPAD9 -> AndroidKeyEvent.KEYCODE_NUMPAD_0 + (vk - java.awt.event.KeyEvent.VK_NUMPAD0)
        in java.awt.event.KeyEvent.VK_F1..java.awt.event.KeyEvent.VK_F10 -> AndroidKeyEvent.KEYCODE_F1 + (vk - java.awt.event.KeyEvent.VK_F1)
        else -> null
    }
}
