package android.graphics

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.io.OutputStream

/**
 * Bitmap ARGB en mémoire. Converti une seule fois en ImageBitmap Compose pour l'affichage ;
 * une image décodée (affiche, bannière) garde directement son ImageBitmap.
 */
class Bitmap private constructor(
    private val w: Int,
    private val h: Int,
    initialConfig: Config,
    private var pixels: IntArray?,
    private var decoded: ImageBitmap?,
) {
    enum class Config { ALPHA_8, RGB_565, ARGB_4444, ARGB_8888, RGBA_F16, HARDWARE, RGBA_1010102 }
    enum class CompressFormat { JPEG, PNG, WEBP, WEBP_LOSSY, WEBP_LOSSLESS }

    var config: Config = initialConfig
    @Volatile private var composeImage: ImageBitmap? = decoded
    private var recycled = false
    var density: Int = 160

    val width: Int get() = w
    val height: Int get() = h
    val byteCount: Int get() = w * h * 4
    val allocationByteCount: Int get() = byteCount
    val isRecycled: Boolean get() = recycled
    fun recycle() { recycled = true; pixels = null; composeImage = null; decoded = null }
    fun hasAlpha(): Boolean = config != Config.RGB_565
    val isMutable: Boolean get() = pixels != null

    private fun ensurePixels(): IntArray {
        pixels?.let { return it }
        val image = decoded ?: return IntArray(w * h).also { pixels = it }
        val buffer = IntArray(w * h)
        image.readPixels(buffer, 0, 0, w, h)
        pixels = buffer
        return buffer
    }
    fun getPixel(x: Int, y: Int): Int = ensurePixels()[y * w + x]
    fun setPixel(x: Int, y: Int, color: Int) { ensurePixels()[y * w + x] = color; composeImage = null; decoded = null }
    fun getPixels(out: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
        val src = ensurePixels()
        for (row in 0 until height) System.arraycopy(src, (y + row) * w + x, out, offset + row * stride, width)
    }
    fun setPixels(source: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
        val dst = ensurePixels()
        for (row in 0 until height) System.arraycopy(source, offset + row * stride, dst, (y + row) * w + x, width)
        composeImage = null; decoded = null
    }
    fun eraseColor(color: Int) { java.util.Arrays.fill(ensurePixels(), color); composeImage = null; decoded = null }

    /** Image Compose de ce bitmap (mise en cache). */
    fun toImageBitmap(): ImageBitmap {
        composeImage?.let { return it }
        val image = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, w, h, ensurePixels(), 0, w)
        return image.toComposeImageBitmap().also { composeImage = it }
    }
    fun toBufferedImage(): java.awt.image.BufferedImage {
        val image = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, w, h, ensurePixels(), 0, w)
        return image
    }

    fun compress(format: CompressFormat, quality: Int, stream: OutputStream): Boolean = runCatching {
        val type = when (format) { CompressFormat.JPEG -> "jpg"; else -> "png" }
        val image = if (type == "jpg") java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB).also {
            it.setRGB(0, 0, w, h, ensurePixels(), 0, w)
        } else toBufferedImage()
        javax.imageio.ImageIO.write(image, type, stream)
    }.getOrDefault(false)

    fun copy(config: Config, isMutable: Boolean): Bitmap = Bitmap(w, h, config, ensurePixels().copyOf(), null)
    fun sameAs(other: Bitmap?): Boolean = other != null && other.w == w && other.h == h && other.ensurePixels().contentEquals(ensurePixels())

    companion object {
        @JvmStatic fun createBitmap(width: Int, height: Int, config: Config): Bitmap = Bitmap(width, height, config, IntArray(width * height), null)
        @JvmStatic fun createBitmap(colors: IntArray, width: Int, height: Int, config: Config): Bitmap = Bitmap(width, height, config, colors.copyOf(width * height), null)
        @JvmStatic fun createBitmap(source: Bitmap): Bitmap = source.copy(source.config, true)
        @JvmStatic fun createBitmap(source: Bitmap, x: Int, y: Int, width: Int, height: Int): Bitmap {
            val out = IntArray(width * height)
            source.getPixels(out, 0, width, x, y, width, height)
            return Bitmap(width, height, source.config, out, null)
        }
        @JvmStatic fun createScaledBitmap(src: Bitmap, dstWidth: Int, dstHeight: Int, filter: Boolean): Bitmap {
            val scaled = java.awt.image.BufferedImage(dstWidth, dstHeight, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            val g = scaled.createGraphics()
            if (filter) g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(src.toBufferedImage(), 0, 0, dstWidth, dstHeight, null)
            g.dispose()
            return fromBufferedImage(scaled)
        }
        @JvmStatic fun fromBufferedImage(image: java.awt.image.BufferedImage): Bitmap {
            val out = IntArray(image.width * image.height)
            image.getRGB(0, 0, image.width, image.height, out, 0, image.width)
            return Bitmap(image.width, image.height, Config.ARGB_8888, out, null)
        }
        /** Image déjà décodée par Skia (affiches) : pas de copie des pixels. */
        @JvmStatic fun fromImageBitmap(image: ImageBitmap): Bitmap = Bitmap(image.width, image.height, Config.ARGB_8888, null, image)
    }
}
