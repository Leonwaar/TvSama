package android.graphics

/** android.graphics.Color : entiers ARGB, comme sur Android. */
class Color {
    companion object {
        const val BLACK: Int = -0x1000000
        const val DKGRAY: Int = -0xbbbbbc
        const val GRAY: Int = -0x777778
        const val LTGRAY: Int = -0x333334
        const val WHITE: Int = -0x1
        const val RED: Int = -0x10000
        const val GREEN: Int = -0xff0100
        const val BLUE: Int = -0xffff01
        const val YELLOW: Int = -0x100
        const val CYAN: Int = -0xff0001
        const val MAGENTA: Int = -0xff01
        const val TRANSPARENT: Int = 0

        @JvmStatic fun alpha(color: Int): Int = color ushr 24
        @JvmStatic fun red(color: Int): Int = (color shr 16) and 0xFF
        @JvmStatic fun green(color: Int): Int = (color shr 8) and 0xFF
        @JvmStatic fun blue(color: Int): Int = color and 0xFF
        @JvmStatic fun rgb(red: Int, green: Int, blue: Int): Int = -0x1000000 or (red shl 16) or (green shl 8) or blue
        @JvmStatic fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
        @JvmStatic fun argb(alpha: Float, red: Float, green: Float, blue: Float): Int =
            argb((alpha * 255f + 0.5f).toInt(), (red * 255f + 0.5f).toInt(), (green * 255f + 0.5f).toInt(), (blue * 255f + 0.5f).toInt())
        @JvmStatic fun rgb(red: Float, green: Float, blue: Float): Int = argb(1f, red, green, blue)
        @JvmStatic fun luminance(color: Int): Float {
            fun lin(c: Int): Double { val v = c / 255.0; return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }
            return (0.2126 * lin(red(color)) + 0.7152 * lin(green(color)) + 0.0722 * lin(blue(color))).toFloat()
        }
        private val names = mapOf("black" to BLACK, "darkgray" to DKGRAY, "gray" to GRAY, "lightgray" to LTGRAY, "white" to WHITE,
            "red" to RED, "green" to GREEN, "blue" to BLUE, "yellow" to YELLOW, "cyan" to CYAN, "magenta" to MAGENTA,
            "aqua" to -0xff0001, "fuchsia" to -0xff01, "darkgrey" to DKGRAY, "grey" to GRAY, "lightgrey" to LTGRAY,
            "lime" to -0xff0100, "maroon" to -0x800000, "navy" to -0xffff80, "olive" to -0x7f8000, "purple" to -0x7fff80,
            "silver" to -0x3f3f40, "teal" to -0xff7f80, "transparent" to 0)
        @JvmStatic fun parseColor(colorString: String): Int {
            if (colorString.startsWith("#")) {
                var color = colorString.substring(1).toLong(16)
                when (colorString.length) {
                    7 -> color = color or 0x00000000ff000000L
                    9 -> {}
                    else -> throw IllegalArgumentException("Unknown color")
                }
                return color.toInt()
            }
            return names[colorString.lowercase()] ?: throw IllegalArgumentException("Unknown color")
        }
        @JvmStatic fun valueOf(color: Int): Color = Color().also { it.value = color }
        @JvmStatic fun HSVToColor(hsv: FloatArray): Int = HSVToColor(0xFF, hsv)
        @JvmStatic fun HSVToColor(alpha: Int, hsv: FloatArray): Int {
            val rgb = java.awt.Color.HSBtoRGB(hsv[0] / 360f, hsv[1], hsv[2])
            return (alpha shl 24) or (rgb and 0xFFFFFF)
        }
        @JvmStatic fun colorToHSV(color: Int, hsv: FloatArray) {
            val out = java.awt.Color.RGBtoHSB(red(color), green(color), blue(color), null)
            hsv[0] = out[0] * 360f; hsv[1] = out[1]; hsv[2] = out[2]
        }
    }
    private var value: Int = BLACK
    fun toArgb(): Int = value
    fun alpha(): Float = alpha(value) / 255f
    fun red(): Float = red(value) / 255f
    fun green(): Float = green(value) / 255f
    fun blue(): Float = blue(value) / 255f
}
