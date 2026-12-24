package androidx.activity.result.contract

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.desktop.DesktopRuntime
import android.net.Uri
import androidx.activity.result.ActivityResult

/** Contrat Android ; sur le bureau, [desktopLaunch] remplace l'activité système (sélecteur de fichiers…). */
abstract class ActivityResultContract<I, O> {
    abstract fun createIntent(context: Context, input: I): Intent
    abstract fun parseResult(resultCode: Int, intent: Intent?): O
    open fun desktopLaunch(context: Context, input: I, deliver: (O) -> Unit) {
        DesktopRuntime.launchForResult(context, createIntent(context, input)) { code, data -> deliver(parseResult(code, data)) }
    }
}

object ActivityResultContracts {
    class StartActivityForResult : ActivityResultContract<Intent, ActivityResult>() {
        override fun createIntent(context: Context, input: Intent) = input
        override fun parseResult(resultCode: Int, intent: Intent?) = ActivityResult(resultCode, intent)
    }
    class RequestPermission : ActivityResultContract<String, Boolean>() {
        override fun createIntent(context: Context, input: String) = Intent("androidx.activity.result.contract.action.REQUEST_PERMISSIONS")
        override fun parseResult(resultCode: Int, intent: Intent?) = resultCode == Activity.RESULT_OK
        override fun desktopLaunch(context: Context, input: String, deliver: (Boolean) -> Unit) {
            DesktopRuntime.post { deliver(context.checkSelfPermission(input) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
        }
    }
    class RequestMultiplePermissions : ActivityResultContract<Array<String>, Map<String, Boolean>>() {
        override fun createIntent(context: Context, input: Array<String>) = Intent("androidx.activity.result.contract.action.REQUEST_PERMISSIONS")
        override fun parseResult(resultCode: Int, intent: Intent?) = emptyMap<String, Boolean>()
        override fun desktopLaunch(context: Context, input: Array<String>, deliver: (Map<String, Boolean>) -> Unit) {
            DesktopRuntime.post { deliver(input.associateWith { context.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }) }
        }
    }
    open class CreateDocument(private val mimeType: String) : ActivityResultContract<String, Uri?>() {
        override fun createIntent(context: Context, input: String) = Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mimeType).putExtra(Intent.EXTRA_TITLE, input)
        override fun parseResult(resultCode: Int, intent: Intent?) = intent?.data
        override fun desktopLaunch(context: Context, input: String, deliver: (Uri?) -> Unit) {
            DesktopRuntime.chooseFile(save = true, suggestedName = input, mimeTypes = arrayOf(mimeType)) { deliver(it?.let(Uri::fromFile)) }
        }
    }
    open class OpenDocument : ActivityResultContract<Array<String>, Uri?>() {
        override fun createIntent(context: Context, input: Array<String>) = Intent(Intent.ACTION_OPEN_DOCUMENT).putExtra(Intent.EXTRA_MIME_TYPES, input).setType("*/*")
        override fun parseResult(resultCode: Int, intent: Intent?) = intent?.data
        override fun desktopLaunch(context: Context, input: Array<String>, deliver: (Uri?) -> Unit) {
            DesktopRuntime.chooseFile(save = false, suggestedName = null, mimeTypes = input) { deliver(it?.let(Uri::fromFile)) }
        }
    }
    open class GetContent : ActivityResultContract<String, Uri?>() {
        override fun createIntent(context: Context, input: String) = Intent(Intent.ACTION_GET_CONTENT).setType(input)
        override fun parseResult(resultCode: Int, intent: Intent?) = intent?.data
        override fun desktopLaunch(context: Context, input: String, deliver: (Uri?) -> Unit) {
            DesktopRuntime.chooseFile(save = false, suggestedName = null, mimeTypes = arrayOf(input)) { deliver(it?.let(Uri::fromFile)) }
        }
    }
    open class OpenDocumentTree : ActivityResultContract<Uri?, Uri?>() {
        override fun createIntent(context: Context, input: Uri?) = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        override fun parseResult(resultCode: Int, intent: Intent?) = intent?.data
        override fun desktopLaunch(context: Context, input: Uri?, deliver: (Uri?) -> Unit) {
            DesktopRuntime.chooseDirectory { deliver(it?.let(Uri::fromFile)) }
        }
    }
}
