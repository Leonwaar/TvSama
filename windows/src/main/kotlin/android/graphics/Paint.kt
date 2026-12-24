package android.graphics

open class Paint @JvmOverloads constructor(flags: Int = 0) {
    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    enum class Cap { BUTT, ROUND, SQUARE }
    enum class Join { MITER, ROUND, BEVEL }
    enum class Align { LEFT, CENTER, RIGHT }
    var color: Int = Color.BLACK
    var style: Style = Style.FILL
    var strokeWidth: Float = 0f
    var strokeCap: Cap = Cap.BUTT
    var strokeJoin: Join = Join.MITER
    var textSize: Float = 12f
    var textAlign: Align = Align.LEFT
    var isAntiAlias: Boolean = flags and ANTI_ALIAS_FLAG != 0
    var isFakeBoldText: Boolean = false
    var typeface: Typeface? = null
    var alpha: Int
        get() = Color.alpha(color)
        set(value) { color = (color and 0xFFFFFF) or (value shl 24) }
    fun setARGB(a: Int, r: Int, g: Int, b: Int) { color = Color.argb(a, r, g, b) }
    fun measureText(text: String): Float = text.length * textSize * 0.55f
    fun setShadowLayer(radius: Float, dx: Float, dy: Float, shadowColor: Int) {}
    companion object {
        const val ANTI_ALIAS_FLAG = 1
        const val FILTER_BITMAP_FLAG = 2
        const val DITHER_FLAG = 4
    }
}

class Typeface private constructor(val name: String, val style: Int) {
    companion object {
        const val NORMAL = 0
        const val BOLD = 1
        const val ITALIC = 2
        const val BOLD_ITALIC = 3
        @JvmField val DEFAULT = Typeface("sans-serif", NORMAL)
        @JvmField val DEFAULT_BOLD = Typeface("sans-serif", BOLD)
        @JvmField val SANS_SERIF = Typeface("sans-serif", NORMAL)
        @JvmField val SERIF = Typeface("serif", NORMAL)
        @JvmField val MONOSPACE = Typeface("monospace", NORMAL)
        @JvmStatic fun create(family: String?, style: Int) = Typeface(family ?: "sans-serif", style)
        @JvmStatic fun create(family: Typeface?, style: Int) = Typeface(family?.name ?: "sans-serif", style)
        @JvmStatic fun defaultFromStyle(style: Int) = Typeface("sans-serif", style)
    }
}

/** Canvas qui dessine dans un Bitmap avec Java2D (QR codes, petites incrustations). */
open class Canvas() {
    private var target: Bitmap? = null
    constructor(bitmap: Bitmap) : this() { target = bitmap }
    open val width: Int get() = target?.width ?: 0
    open val height: Int get() = target?.height ?: 0
    private fun <T> draw(block: (java.awt.Graphics2D) -> T): T? {
        val bitmap = target ?: return null
        val image = bitmap.toBufferedImage()
        val g = image.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        val result = block(g)
        g.dispose()
        val pixels = IntArray(image.width * image.height)
        image.getRGB(0, 0, image.width, image.height, pixels, 0, image.width)
        bitmap.setPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
        return result
    }
    private fun java.awt.Graphics2D.apply(paint: Paint) {
        color = java.awt.Color(paint.color, true)
        stroke = java.awt.BasicStroke(paint.strokeWidth.coerceAtLeast(1f))
    }
    private fun shape(g: java.awt.Graphics2D, shape: java.awt.Shape, paint: Paint) {
        g.apply(paint)
        if (paint.style != Paint.Style.STROKE) g.fill(shape)
        if (paint.style != Paint.Style.FILL) g.draw(shape)
    }
    open fun drawColor(color: Int) { draw { g -> g.color = java.awt.Color(color, true); g.fillRect(0, 0, width, height) } }
    open fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) { draw { shape(it, java.awt.geom.Rectangle2D.Float(left, top, right - left, bottom - top), paint) } }
    open fun drawRect(rect: RectF, paint: Paint) = drawRect(rect.left, rect.top, rect.right, rect.bottom, paint)
    open fun drawRect(rect: Rect, paint: Paint) = drawRect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), paint)
    open fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) { draw { shape(it, java.awt.geom.RoundRectangle2D.Float(rect.left, rect.top, rect.width(), rect.height(), rx * 2, ry * 2), paint) } }
    open fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) { draw { shape(it, java.awt.geom.Ellipse2D.Float(cx - radius, cy - radius, radius * 2, radius * 2), paint) } }
    open fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) { draw { it.apply(paint); it.draw(java.awt.geom.Line2D.Float(startX, startY, stopX, stopY)) } }
    open fun drawPath(path: Path, paint: Paint) { draw { shape(it, path.shape(), paint) } }
    open fun drawText(text: String, x: Float, y: Float, paint: Paint) { draw { it.apply(paint); it.font = it.font.deriveFont(paint.textSize); it.drawString(text, x, y) } }
    open fun drawBitmap(bitmap: Bitmap, left: Float, top: Float, paint: Paint?) { draw { it.drawImage(bitmap.toBufferedImage(), left.toInt(), top.toInt(), null) } }
    open fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: Rect, paint: Paint?) { draw { it.drawImage(bitmap.toBufferedImage(), dst.left, dst.top, dst.width(), dst.height(), null) } }
    open fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: RectF, paint: Paint?) { draw { it.drawImage(bitmap.toBufferedImage(), dst.left.toInt(), dst.top.toInt(), dst.width().toInt(), dst.height().toInt(), null) } }
    open fun save(): Int = 1
    open fun restore() {}
    open fun restoreToCount(count: Int) {}
    open fun translate(dx: Float, dy: Float) {}
    open fun scale(sx: Float, sy: Float) {}
    open fun rotate(degrees: Float) {}
    open fun clipRect(left: Float, top: Float, right: Float, bottom: Float): Boolean = true
    open fun clipRect(rect: RectF): Boolean = true
    open fun clipRect(rect: Rect): Boolean = true
}
