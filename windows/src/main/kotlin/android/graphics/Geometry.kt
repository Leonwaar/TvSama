package android.graphics

class Rect @JvmOverloads constructor(@JvmField var left: Int = 0, @JvmField var top: Int = 0, @JvmField var right: Int = 0, @JvmField var bottom: Int = 0) {
    constructor(r: Rect) : this(r.left, r.top, r.right, r.bottom)
    fun set(l: Int, t: Int, r: Int, b: Int) { left = l; top = t; right = r; bottom = b }
    fun set(src: Rect) = set(src.left, src.top, src.right, src.bottom)
    fun width() = right - left
    fun height() = bottom - top
    fun centerX() = (left + right) / 2
    fun centerY() = (top + bottom) / 2
    fun contains(x: Int, y: Int) = x >= left && x < right && y >= top && y < bottom
    fun isEmpty() = left >= right || top >= bottom
    fun offset(dx: Int, dy: Int) { left += dx; right += dx; top += dy; bottom += dy }
    fun inset(dx: Int, dy: Int) { left += dx; right -= dx; top += dy; bottom -= dy }
    fun intersect(r: Rect): Boolean { if (left < r.right && r.left < right && top < r.bottom && r.top < bottom) { left = maxOf(left, r.left); top = maxOf(top, r.top); right = minOf(right, r.right); bottom = minOf(bottom, r.bottom); return true }; return false }
    fun setEmpty() = set(0, 0, 0, 0)
    override fun equals(other: Any?) = other is Rect && other.left == left && other.top == top && other.right == right && other.bottom == bottom
    override fun hashCode() = ((left * 31 + top) * 31 + right) * 31 + bottom
    override fun toString() = "Rect($left, $top - $right, $bottom)"
}

class RectF @JvmOverloads constructor(@JvmField var left: Float = 0f, @JvmField var top: Float = 0f, @JvmField var right: Float = 0f, @JvmField var bottom: Float = 0f) {
    constructor(r: Rect) : this(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())
    constructor(r: RectF) : this(r.left, r.top, r.right, r.bottom)
    fun set(l: Float, t: Float, r: Float, b: Float) { left = l; top = t; right = r; bottom = b }
    fun set(src: RectF) = set(src.left, src.top, src.right, src.bottom)
    fun width() = right - left
    fun height() = bottom - top
    fun centerX() = (left + right) / 2f
    fun centerY() = (top + bottom) / 2f
    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
    fun isEmpty() = left >= right || top >= bottom
    fun offset(dx: Float, dy: Float) { left += dx; right += dx; top += dy; bottom += dy }
    fun inset(dx: Float, dy: Float) { left += dx; right -= dx; top += dy; bottom -= dy }
    fun setEmpty() = set(0f, 0f, 0f, 0f)
}

class Point @JvmOverloads constructor(@JvmField var x: Int = 0, @JvmField var y: Int = 0) {
    fun set(x: Int, y: Int) { this.x = x; this.y = y }
}

class PointF @JvmOverloads constructor(@JvmField var x: Float = 0f, @JvmField var y: Float = 0f) {
    fun set(x: Float, y: Float) { this.x = x; this.y = y }
    fun length() = kotlin.math.hypot(x, y)
}

object ImageFormat {
    const val UNKNOWN = 0
    const val RGB_565 = 4
    const val NV16 = 16
    const val NV21 = 17
    const val YUY2 = 20
    const val YV12 = 0x32315659
    const val JPEG = 256
    const val YUV_420_888 = 35
    @JvmStatic fun getBitsPerPixel(format: Int): Int = when (format) { NV21, YV12, YUV_420_888 -> 12; NV16, YUY2, RGB_565 -> 16; else -> -1 }
}

class Path {
    private val path = java.awt.geom.Path2D.Float()
    fun moveTo(x: Float, y: Float) = path.moveTo(x, y)
    fun lineTo(x: Float, y: Float) = path.lineTo(x, y)
    fun quadTo(x1: Float, y1: Float, x2: Float, y2: Float) = path.quadTo(x1, y1, x2, y2)
    fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) = path.curveTo(x1, y1, x2, y2, x3, y3)
    fun close() = path.closePath()
    fun reset() = path.reset()
    fun rewind() = path.reset()
    fun addRect(left: Float, top: Float, right: Float, bottom: Float, dir: Direction) = path.append(java.awt.geom.Rectangle2D.Float(left, top, right - left, bottom - top), false)
    fun addRect(rect: RectF, dir: Direction) = addRect(rect.left, rect.top, rect.right, rect.bottom, dir)
    fun addRoundRect(rect: RectF, rx: Float, ry: Float, dir: Direction) = path.append(java.awt.geom.RoundRectangle2D.Float(rect.left, rect.top, rect.width(), rect.height(), rx * 2, ry * 2), false)
    fun addCircle(x: Float, y: Float, radius: Float, dir: Direction) = path.append(java.awt.geom.Ellipse2D.Float(x - radius, y - radius, radius * 2, radius * 2), false)
    fun isEmpty(): Boolean = path.currentPoint == null
    var fillType: FillType = FillType.WINDING
    internal fun shape(): java.awt.Shape = path
    enum class Direction { CW, CCW }
    enum class FillType { WINDING, EVEN_ODD, INVERSE_WINDING, INVERSE_EVEN_ODD }
}
