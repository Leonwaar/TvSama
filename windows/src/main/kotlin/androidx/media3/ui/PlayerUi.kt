package androidx.media3.ui

import android.graphics.Typeface

/** Constantes de mise à l'échelle du lecteur (mêmes valeurs que Media3). */
object AspectRatioFrameLayout {
    const val RESIZE_MODE_FIT = 0
    const val RESIZE_MODE_FIXED_WIDTH = 1
    const val RESIZE_MODE_FIXED_HEIGHT = 2
    const val RESIZE_MODE_FILL = 3
    const val RESIZE_MODE_ZOOM = 4
}

/** Style des sous-titres, comme Media3. */
class CaptionStyleCompat(
    @JvmField val foregroundColor: Int,
    @JvmField val backgroundColor: Int,
    @JvmField val windowColor: Int,
    @JvmField val edgeType: Int,
    @JvmField val edgeColor: Int,
    @JvmField val typeface: Typeface?,
) {
    companion object {
        const val EDGE_TYPE_NONE = 0
        const val EDGE_TYPE_OUTLINE = 1
        const val EDGE_TYPE_DROP_SHADOW = 2
        const val EDGE_TYPE_RAISED = 3
        const val EDGE_TYPE_DEPRESSED = 4
        const val USE_TRACK_COLOR_SETTINGS = 1
        @JvmField val DEFAULT = CaptionStyleCompat(android.graphics.Color.WHITE, android.graphics.Color.BLACK,
            android.graphics.Color.TRANSPARENT, EDGE_TYPE_NONE, android.graphics.Color.WHITE, null)
    }
}
