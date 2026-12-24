package androidx.compose.ui.viewinterop

import android.content.Context
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

/**
 * AndroidView du bureau : crée la vue une fois puis la confie à DesktopViews, qui sait rendre les
 * vues utilisées par TvSama (ImageView, WebView) avec des composants Compose / Swing.
 */
@Composable
fun <T : View> AndroidView(
    factory: (Context) -> T,
    modifier: Modifier = Modifier,
    onReset: ((T) -> Unit)? = null,
    onRelease: (T) -> Unit = {},
    update: (T) -> Unit = {},
) {
    val context = LocalContext.current
    val view = remember { factory(context) }
    DisposableEffect(view) {
        view.setAttachedToWindow(true)
        onDispose { view.setAttachedToWindow(false); onRelease(view) }
    }
    update(view)
    fr.nekotv.desktop.DesktopViews.Render(view, modifier)
}
