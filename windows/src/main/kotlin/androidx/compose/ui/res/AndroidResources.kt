package androidx.compose.ui.res

import android.desktop.ResourceIndex
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import org.xml.sax.InputSource
import java.util.concurrent.ConcurrentHashMap

/** Ressources Android (R.drawable…, R.string…) lues sur le bureau depuis les dossiers res/ d'origine. */
object AndroidResourceCache {
    private val vectors = ConcurrentHashMap<Int, ImageVector>()
    private val bitmaps = ConcurrentHashMap<Int, androidx.compose.ui.graphics.ImageBitmap>()
    fun path(id: Int): String = ResourceIndex.file(id) ?: error("Ressource introuvable : 0x${id.toString(16)}")
    fun isVector(id: Int) = path(id).endsWith(".xml")
    fun vector(id: Int, density: Density): ImageVector = vectors.getOrPut(id) {
        AndroidResourceCache::class.java.getResourceAsStream("/" + path(id))!!.use { loadXmlImageVector(InputSource(it), density) }
    }
    fun bitmap(id: Int): androidx.compose.ui.graphics.ImageBitmap = bitmaps.getOrPut(id) {
        val bytes = AndroidResourceCache::class.java.getResourceAsStream("/" + path(id))!!.use { it.readBytes() }
        org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
    }
}

@Composable
fun painterResource(id: Int): Painter {
    val density = LocalDensity.current
    return if (AndroidResourceCache.isVector(id)) rememberVectorPainter(remember(id) { AndroidResourceCache.vector(id, density) })
    else remember(id) { BitmapPainter(AndroidResourceCache.bitmap(id)) }
}

@Composable
fun vectorResource(id: Int): ImageVector {
    val density = LocalDensity.current
    return remember(id) { AndroidResourceCache.vector(id, density) }
}

object ImageVectorCompat {
    @JvmStatic fun vectorResource(res: android.content.res.Resources, id: Int, density: Density): ImageVector = AndroidResourceCache.vector(id, density)
}

@Composable
fun stringResource(id: Int): String = LocalContext.current.getString(id)

@Composable
fun stringResource(id: Int, vararg formatArgs: Any): String = LocalContext.current.getString(id, *formatArgs)

@Composable
fun pluralStringResource(id: Int, count: Int): String = LocalContext.current.resources.getQuantityString(id, count)

@Composable
fun pluralStringResource(id: Int, count: Int, vararg formatArgs: Any): String = LocalContext.current.resources.getQuantityString(id, count, *formatArgs)

@Composable
fun stringArrayResource(id: Int): Array<String> = LocalContext.current.resources.getStringArray(id)

@Composable
fun colorResource(id: Int): Color = Color(LocalContext.current.resources.getColor(id, null))

@Composable
fun dimensionResource(id: Int): Dp {
    val density = LocalDensity.current
    return with(density) { LocalContext.current.resources.getDimension(id).toDp() }
}

@Composable
fun integerResource(id: Int): Int = LocalContext.current.resources.getInteger(id)

@Composable
fun booleanResource(id: Int): Boolean = LocalContext.current.resources.getBoolean(id)
