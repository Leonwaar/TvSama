package androidx.core.view

import android.view.View

object ViewCompat {
    @JvmStatic fun setOnApplyWindowInsetsListener(view: View, listener: ((View, WindowInsetsCompat) -> WindowInsetsCompat)?) {}
    @JvmStatic fun requestApplyInsets(view: View) {}
}

class WindowInsetsCompat {
    object Type {
        @JvmStatic fun systemBars() = 7
        @JvmStatic fun statusBars() = 1
        @JvmStatic fun navigationBars() = 2
        @JvmStatic fun ime() = 8
        @JvmStatic fun displayCutout() = 128
    }
    fun getInsets(type: Int) = Insets.NONE
    fun isVisible(type: Int) = false
    class Insets(val left: Int, val top: Int, val right: Int, val bottom: Int) { companion object { val NONE = Insets(0, 0, 0, 0) } }
}
