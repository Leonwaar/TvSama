package fr.nekotv.desktop

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import javax.imageio.ImageIO

/**
 * Icône de l'application (la sorcière de tvsama_icon, comme le lanceur Android), en image AWT pour la
 * zone de notification et en .ico pour l'installateur Windows.
 */
object IconExport {
    private val original: BufferedImage by lazy {
        val path = android.desktop.ResourceIndex.file(fr.nekotv.R.drawable.tvsama_icon) ?: error("Icône introuvable")
        IconExport::class.java.getResourceAsStream("/$path")!!.use { ImageIO.read(it) }
    }

    /**
     * The window's icon, made on a thread of its own as soon as the app starts: read on the
     * interface thread when the window opened, the PNG held it for two seconds under Wine.
     */
    val windowIcon: java.util.concurrent.CompletableFuture<BufferedImage> =
        java.util.concurrent.CompletableFuture.supplyAsync { image(256) }

    /** Fond de l'icône : le noir du lanceur Android (tvsama_icon_background). */
    private val iconBackground = java.awt.Color(0x08, 0x0A, 0x0B)

    /**
     * La sorcière sur un carré noir aux coins arrondis, comme les icônes de Windows 11 : sur fond
     * transparent, sa silhouette blanche disparaissait sur une barre des tâches claire.
     */
    fun image(size: Int): BufferedImage = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).apply {
        createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            color = iconBackground
            val radius = maxOf(2.0, size * .4)
            fill(java.awt.geom.RoundRectangle2D.Double(0.0, 0.0, size.toDouble(), size.toDouble(), radius, radius))
            // Recadrage centré au carré, sans déformer l'image d'origine, avec une marge : le balai
            // touche le bord de l'image et serait coupé par les coins arrondis.
            val image = original
            val side = minOf(image.width, image.height)
            val x = (image.width - side) / 2; val y = (image.height - side) / 2
            val margin = Math.round(size * .07f).coerceAtLeast(1).takeIf { size >= 24 } ?: 0
            drawImage(image, margin, margin, size - margin, size - margin, x, y, x + side, y + side, null)
            dispose()
        }
    }

    /** Fichier .ico avec des images PNG de 16 à 256 px (format accepté depuis Windows Vista). */
    fun writeIco(target: File) {
        val sizes = listOf(16, 24, 32, 48, 64, 128, 256)
        // 256 px en PNG, les autres en bitmap 32 bits (lu par tous les outils, Explorateur compris).
        val pngs = sizes.map { size -> if (size >= 256) ByteArrayOutputStream().also { ImageIO.write(image(size), "png", it) }.toByteArray() else dib(image(size)) }
        target.parentFile?.mkdirs()
        DataOutputStream(target.outputStream().buffered()).use { out ->
            fun short(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
            fun int(v: Int) { short(v and 0xFFFF); short((v shr 16) and 0xFFFF) }
            short(0); short(1); short(sizes.size)
            var offset = 6 + 16 * sizes.size
            sizes.forEachIndexed { i, size ->
                out.write(if (size >= 256) 0 else size); out.write(if (size >= 256) 0 else size)
                out.write(0); out.write(0); short(1); short(32); int(pngs[i].size); int(offset)
                offset += pngs[i].size
            }
            pngs.forEach(out::write)
        }
    }

    /** Image d'icône au format DIB : en-tête BITMAPINFOHEADER, pixels BGRA de bas en haut, masque 1 bit. */
    private fun dib(image: BufferedImage): ByteArray {
        val w = image.width; val h = image.height
        val maskRow = ((w + 31) / 32) * 4
        val out = java.nio.ByteBuffer.allocate(40 + w * h * 4 + maskRow * h).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        out.putInt(40).putInt(w).putInt(h * 2).putShort(1).putShort(32).putInt(0).putInt(w * h * 4 + maskRow * h)
            .putInt(0).putInt(0).putInt(0).putInt(0)
        for (y in h - 1 downTo 0) for (x in 0 until w) {
            val argb = image.getRGB(x, y)
            out.put((argb and 0xFF).toByte()).put(((argb shr 8) and 0xFF).toByte()).put(((argb shr 16) and 0xFF).toByte()).put(((argb ushr 24) and 0xFF).toByte())
        }
        for (y in h - 1 downTo 0) {
            val row = ByteArray(maskRow)
            for (x in 0 until w) if ((image.getRGB(x, y) ushr 24) == 0) row[x / 8] = (row[x / 8].toInt() or (0x80 shr (x % 8))).toByte()
            out.put(row)
        }
        return out.array()
    }

    @JvmStatic fun main(args: Array<String>) {
        val ico = File(args.getOrNull(0) ?: "build/icon/tvsama.ico")
        writeIco(ico)
        ImageIO.write(image(512), "png", File(ico.parentFile, "tvsama.png"))
        println("Icône : ${ico.path}")
    }
}
