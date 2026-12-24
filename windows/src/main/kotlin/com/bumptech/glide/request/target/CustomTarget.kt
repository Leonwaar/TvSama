package com.bumptech.glide.request.target

import android.graphics.drawable.Drawable
import com.bumptech.glide.request.transition.Transition

abstract class CustomTarget<T>(val width: Int = SIZE_ORIGINAL, val height: Int = SIZE_ORIGINAL) {
    abstract fun onResourceReady(resource: T, transition: Transition<in T>?)
    abstract fun onLoadCleared(placeholder: Drawable?)
    open fun onLoadFailed(errorDrawable: Drawable?) {}
    open fun onLoadStarted(placeholder: Drawable?) {}
    companion object { const val SIZE_ORIGINAL = Int.MIN_VALUE }
}
