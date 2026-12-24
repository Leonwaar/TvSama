package fr.nekotv.desktop

import android.view.View
import android.webkit.WebView
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource

/** Rendu des quelques vues Android que le code partagé place dans Compose (AndroidView). */
object DesktopViews {
    @Composable
    fun Render(view: View, modifier: Modifier) {
        when (view) {
            is WebView -> {
                val component = view.desktopEngine().component()
                if (component != null) SwingPanel(background = Color.Black, factory = { component }, modifier = modifier)
                else Box(modifier)
            }
            is ImageView -> {
                val bitmap = view.imageBitmap
                val description = view.contentDescription?.toString()
                val scale = when (view.scaleType) {
                    ImageView.ScaleType.CENTER_CROP -> ContentScale.Crop
                    ImageView.ScaleType.FIT_XY -> ContentScale.FillBounds
                    else -> ContentScale.Fit
                }
                when {
                    bitmap != null -> Image(remember(bitmap) { bitmap.toImageBitmap() }, description, modifier, contentScale = scale)
                    view.imageResource != 0 -> Image(painterResource(view.imageResource), description, modifier, contentScale = scale)
                    else -> Box(modifier)
                }
            }
            // Mise en page Android (WebViewResolver) : on affiche la WebView qu'elle contient.
            is android.view.ViewGroup -> findWebView(view)?.let { Render(it, modifier) } ?: Box(modifier)
            else -> Box(modifier)
        }
    }

    private fun findWebView(group: android.view.ViewGroup): WebView? {
        for (i in 0 until group.childCount) {
            when (val child = group.getChildAt(i)) {
                is WebView -> return child
                is android.view.ViewGroup -> findWebView(child)?.let { return it }
            }
        }
        return null
    }
}
