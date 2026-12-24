package fr.nekotv.desktop

import android.desktop.DesktopRuntime
import android.desktop.Paths
import java.awt.FileDialog
import java.awt.Frame
import java.awt.SystemTray
import java.awt.TrayIcon
import java.io.File
import javax.swing.JFileChooser

/** Liens entre la couche Android et Windows : notifications, fenêtres de fichiers, liens externes. */
internal object DesktopIntegration {
    @Volatile private var window: java.awt.Window? = null
    private var tray: TrayIcon? = null
    private var trayClick: (() -> Unit)? = null

    fun install() {
        DesktopRuntime.notifier = { title, text, onClick -> DesktopRuntime.post { notify(title, text, onClick) } }
        DesktopRuntime.fileChooser = { save, suggestedName, mimeTypes, deliver -> DesktopRuntime.post { chooseFile(save, suggestedName, mimeTypes, deliver) } }
        DesktopRuntime.directoryChooser = { deliver -> DesktopRuntime.post { chooseDirectory(deliver) } }
    }

    fun attach(window: java.awt.Window) { this.window = window }

    /** Notification Windows (centre de notifications) ; sans zone de notification, un message dans l'appli. */
    private fun notify(title: String, text: String, onClick: (() -> Unit)?) {
        val icon = runCatching { trayIcon() }.getOrNull()
        if (icon == null) { DesktopRuntime.toast(listOf(title, text).filter { it.isNotBlank() }.joinToString(" · "), true); return }
        trayClick = onClick
        icon.displayMessage(title, text, TrayIcon.MessageType.NONE)
    }

    private fun trayIcon(): TrayIcon? {
        tray?.let { return it }
        if (!SystemTray.isSupported()) return null
        val image = IconExport.image(64)
        return TrayIcon(image, "TvSama").apply {
            isImageAutoSize = true
            addActionListener {
                (window as? Frame)?.apply { if (state == Frame.ICONIFIED) state = Frame.NORMAL; toFront(); requestFocus() }
                trayClick?.invoke(); trayClick = null
            }
            SystemTray.getSystemTray().add(this)
            tray = this
        }
    }

    private fun extensionFor(mime: String): String? = when {
        mime.contains("json") -> "json"
        mime.startsWith("video/") -> null
        mime.contains("zip") -> "zip"
        mime.startsWith("text/") -> "txt"
        else -> null
    }

    private fun chooseFile(save: Boolean, suggestedName: String?, mimeTypes: Array<String>, deliver: (File?) -> Unit) {
        val frame = window as? Frame
        val dialog = FileDialog(frame, if (save) "Enregistrer" else "Ouvrir", if (save) FileDialog.SAVE else FileDialog.LOAD)
        val extensions = mimeTypes.mapNotNull(::extensionFor).distinct()
        dialog.directory = System.getProperty("user.home") + File.separator + if (Paths.isWindows()) "Documents" else ""
        suggestedName?.let { dialog.file = it }
        if (!save && extensions.isNotEmpty()) {
            dialog.setFilenameFilter { _, name -> extensions.any { name.endsWith(".$it", true) } }
            if (Paths.isWindows()) dialog.file = extensions.joinToString(";") { "*.$it" }
        }
        dialog.isVisible = true
        val file = dialog.file?.let { File(dialog.directory, it) }
        deliver(file)
    }

    private fun chooseDirectory(deliver: (File?) -> Unit) {
        val chooser = JFileChooser().apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            dialogTitle = "Choisir un dossier"
        }
        deliver(if (chooser.showOpenDialog(window) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null)
    }
}
