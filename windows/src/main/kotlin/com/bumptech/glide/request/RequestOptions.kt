package com.bumptech.glide.request

import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy

class RequestOptions {
    internal var width = 0
    internal var height = 0
    internal var format = DecodeFormat.DEFAULT
    internal var diskCache = DiskCacheStrategy.AUTOMATIC
    internal var skipMemory = false
    fun override(width: Int, height: Int) = apply { this.width = width; this.height = height }
    fun override(size: Int) = override(size, size)
    fun format(format: DecodeFormat) = apply { this.format = format }
    fun diskCacheStrategy(strategy: DiskCacheStrategy) = apply { diskCache = strategy }
    fun skipMemoryCache(skip: Boolean) = apply { skipMemory = skip }
    fun centerCrop() = this
    fun fitCenter() = this
    fun dontAnimate() = this
}
