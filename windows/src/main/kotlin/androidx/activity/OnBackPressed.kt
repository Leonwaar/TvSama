package androidx.activity

/** File des gestionnaires « retour » (Échap / retour arrière de la souris sur le bureau). */
abstract class OnBackPressedCallback(enabled: Boolean) {
    @Volatile var isEnabled: Boolean = enabled
    internal var dispatcher: OnBackPressedDispatcher? = null
    abstract fun handleOnBackPressed()
    fun remove() { dispatcher?.remove(this) }
}

class OnBackPressedDispatcher(private val fallback: (() -> Unit)? = null) {
    private val callbacks = ArrayDeque<OnBackPressedCallback>()
    @Synchronized fun addCallback(callback: OnBackPressedCallback) { callback.dispatcher = this; callbacks.addLast(callback) }
    fun addCallback(owner: androidx.lifecycle.LifecycleOwner, callback: OnBackPressedCallback) = addCallback(callback)
    @Synchronized internal fun remove(callback: OnBackPressedCallback) { callbacks.remove(callback) }
    @Synchronized fun hasEnabledCallbacks(): Boolean = callbacks.any { it.isEnabled }
    fun onBackPressed() {
        val handler = synchronized(this) { callbacks.lastOrNull { it.isEnabled } }
        if (handler != null) handler.handleOnBackPressed() else fallback?.invoke()
    }
}

interface OnBackPressedDispatcherOwner : androidx.lifecycle.LifecycleOwner {
    val onBackPressedDispatcher: OnBackPressedDispatcher
}
