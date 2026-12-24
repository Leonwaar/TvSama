package androidx.core.graphics

import android.graphics.Bitmap

fun createBitmap(width: Int, height: Int, config: Bitmap.Config = Bitmap.Config.ARGB_8888): Bitmap = Bitmap.createBitmap(width, height, config)
operator fun Bitmap.set(x: Int, y: Int, color: Int) = setPixel(x, y, color)
operator fun Bitmap.get(x: Int, y: Int): Int = getPixel(x, y)
