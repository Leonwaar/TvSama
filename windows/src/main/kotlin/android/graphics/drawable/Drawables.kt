package android.graphics.drawable

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect

abstract class Drawable {
    private val boundsRect = Rect()
    var alpha: Int = 255
    open val intrinsicWidth: Int get() = -1
    open val intrinsicHeight: Int get() = -1
    val bounds: Rect get() = boundsRect
    fun setBounds(left: Int, top: Int, right: Int, bottom: Int) = boundsRect.set(left, top, right, bottom)
    fun setBounds(rect: Rect) = boundsRect.set(rect)
    open fun draw(canvas: Canvas) {}
    open fun setTint(color: Int) {}
    open fun setColorFilter(color: Int, mode: Any?) {}
    open fun mutate(): Drawable = this
    open fun setVisible(visible: Boolean, restart: Boolean): Boolean = true
    open fun invalidateSelf() {}
    companion object {
        /** Ressource Android (vecteur XML ou image) : le chemin dans les ressources Java. */
        @JvmStatic fun fromResource(id: Int): Drawable = ResourceDrawable(id)
    }
}

class ResourceDrawable(val resourceId: Int) : Drawable()

open class ColorDrawable @JvmOverloads constructor(var color: Int = 0) : Drawable()

class BitmapDrawable(@Suppress("UNUSED_PARAMETER") res: android.content.res.Resources?, val bitmap: Bitmap?) : Drawable() {
    constructor(bitmap: Bitmap?) : this(null, bitmap)
    override val intrinsicWidth: Int get() = bitmap?.width ?: -1
    override val intrinsicHeight: Int get() = bitmap?.height ?: -1
}

open class GradientDrawable() : Drawable() {
    enum class Orientation { TOP_BOTTOM, TR_BL, RIGHT_LEFT, BR_TL, BOTTOM_TOP, BL_TR, LEFT_RIGHT, TL_BR }
    constructor(orientation: Orientation, colors: IntArray?) : this() { this.orientation = orientation; this.colors = colors }
    var orientation: Orientation = Orientation.TOP_BOTTOM
    var colors: IntArray? = null
    var cornerRadius: Float = 0f
    var shape: Int = RECTANGLE
    fun setColor(color: Int) { colors = intArrayOf(color, color) }
    fun setStroke(width: Int, color: Int) {}
    fun setCornerRadii(radii: FloatArray?) {}
    fun setGradientType(type: Int) {}
    companion object {
        const val RECTANGLE = 0
        const val OVAL = 1
        const val LINE = 2
        const val RING = 3
        const val LINEAR_GRADIENT = 0
        const val RADIAL_GRADIENT = 1
    }
}

open class LayerDrawable(val layers: Array<Drawable>) : Drawable()
