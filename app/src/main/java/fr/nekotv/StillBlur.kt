package fr.nekotv

import android.content.Context

/**
 * « Flouter l'aperçu », réglé série par série : l'image des épisodes pas encore vus est floutée
 * pour ne rien dévoiler. Le choix est gardé sous l'identifiant IMDb de la série et sous son titre
 * (une copie du site sans identifiant retrouve le même choix).
 */
internal object StillBlur {
    private const val PREFS = "tvsama_still_blur"

    fun keys(anime: Anime): List<String> = listOfNotNull(
        anime.imdbId?.takeIf { it.isNotBlank() }?.let { "imdb:$it" },
        "title:" + CatalogIdentity.title(CatalogIdentity.seriesTitle(anime.title)) + "|" + (CatalogIdentity.effectiveYear(anime) ?: ""))

    fun isOn(context: Context, anime: Anime): Boolean {
        val prefs = context.getSharedPreferences(PREFS, 0)
        return keys(anime).firstOrNull { prefs.contains(it) }?.let { prefs.getBoolean(it, false) } ?: false
    }

    fun set(context: Context, anime: Anime, on: Boolean) {
        val edit = context.getSharedPreferences(PREFS, 0).edit()
        keys(anime).forEach { edit.putBoolean(it, on) }
        edit.apply()
    }

    /** Decode size of a blurred still: small enough to blur in a few microseconds, big enough to stay smooth once stretched. */
    const val DECODE_WIDTH = 64
    const val DECODE_HEIGHT = 36
    private const val RADIUS = 4

    /**
     * A soft blur (three box passes, close to a Gaussian) of ARGB pixels: smooth, not the squares a
     * tiny picture stretched on the screen gave. Plain arithmetic: the same on every Android version
     * and on the PC, no shader for the projector's GPU.
     */
    fun soften(pixels: IntArray, width: Int, height: Int, radius: Int = RADIUS, passes: Int = 3): IntArray {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return pixels
        var current = pixels.copyOf(width * height)
        var scratch = IntArray(width * height)
        repeat(passes) {
            boxPass(current, scratch, width, height, radius, horizontal = true)
            boxPass(scratch, current, width, height, radius, horizontal = false)
        }
        return current
    }

    private fun boxPass(source: IntArray, target: IntArray, width: Int, height: Int, radius: Int, horizontal: Boolean) {
        val lines = if (horizontal) height else width
        val length = if (horizontal) width else height
        val window = 2 * radius + 1
        for (line in 0 until lines) {
            fun at(i: Int): Int {
                val p = i.coerceIn(0, length - 1)
                return source[if (horizontal) line * width + p else p * width + line]
            }
            var a = 0; var r = 0; var g = 0; var b = 0
            for (i in -radius..radius) { val c = at(i); a += c ushr 24; r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF }
            for (i in 0 until length) {
                target[if (horizontal) line * width + i else i * width + line] =
                    ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                val out = at(i - radius); val inc = at(i + radius + 1)
                a += (inc ushr 24) - (out ushr 24)
                r += ((inc shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                g += ((inc shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                b += (inc and 0xFF) - (out and 0xFF)
            }
        }
    }

    /** A blurred copy of a decoded still. */
    fun soften(bitmap: android.graphics.Bitmap): android.graphics.Bitmap {
        val w = bitmap.width; val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        // The decoder may hand a larger picture than asked: the blur keeps the same share of its width.
        return android.graphics.Bitmap.createBitmap(soften(pixels, w, h, radius = maxOf(2, w * RADIUS / DECODE_WIDTH)), w, h,
            android.graphics.Bitmap.Config.ARGB_8888)
    }
}
