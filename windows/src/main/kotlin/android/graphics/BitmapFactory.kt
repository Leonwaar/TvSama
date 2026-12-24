package android.graphics

import androidx.compose.ui.graphics.toComposeImageBitmap
import java.io.File
import java.io.InputStream

object BitmapFactory {
    class Options {
        @JvmField var inJustDecodeBounds = false
        @JvmField var inSampleSize = 1
        @JvmField var inPreferredConfig: Bitmap.Config = Bitmap.Config.ARGB_8888
        @JvmField var outWidth = 0
        @JvmField var outHeight = 0
        @JvmField var outMimeType: String? = null
        @JvmField var inMutable = false
        @JvmField var inScaled = true
        @JvmField var inDensity = 0
        @JvmField var inTargetDensity = 0
    }

    @JvmStatic @JvmOverloads fun decodeByteArray(data: ByteArray, offset: Int, length: Int, opts: Options? = null): Bitmap? = runCatching {
        val bytes = if (offset == 0 && length == data.size) data else data.copyOfRange(offset, offset + length)
        val image = org.jetbrains.skia.Image.makeFromEncoded(bytes)
        opts?.outWidth = image.width
        opts?.outHeight = image.height
        if (opts?.inJustDecodeBounds == true) return null
        val sample = (opts?.inSampleSize ?: 1).coerceAtLeast(1)
        if (sample > 1) {
            val w = (image.width / sample).coerceAtLeast(1); val h = (image.height / sample).coerceAtLeast(1)
            val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(w, h)
            surface.canvas.drawImageRect(image, org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()))
            Bitmap.fromImageBitmap(surface.makeImageSnapshot().toComposeImageBitmap())
        } else Bitmap.fromImageBitmap(image.toComposeImageBitmap())
    }.getOrNull()
    @JvmStatic @JvmOverloads fun decodeStream(stream: InputStream?, outPadding: Rect? = null, opts: Options? = null): Bitmap? {
        val bytes = stream?.readBytes() ?: return null
        return decodeByteArray(bytes, 0, bytes.size, opts)
    }
    @JvmStatic @JvmOverloads fun decodeFile(pathName: String, opts: Options? = null): Bitmap? =
        runCatching { File(pathName).readBytes() }.getOrNull()?.let { decodeByteArray(it, 0, it.size, opts) }
    @JvmStatic fun decodeResource(res: android.content.res.Resources, id: Int): Bitmap? = runCatching { decodeStream(res.openRawResource(id)) }.getOrNull()
}
