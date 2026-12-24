package androidx.activity

import android.app.Activity
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

open class ComponentActivity : Activity(), LifecycleOwner, ViewModelStoreOwner, OnBackPressedDispatcherOwner {
    private val registry = LifecycleRegistry.createUnsafe(this)
    override val lifecycle: Lifecycle get() = registry
    override val viewModelStore: ViewModelStore = ViewModelStore()
    // Comme Android 12+ : « Retour » sur le premier écran met l'application en arrière-plan.
    override val onBackPressedDispatcher: OnBackPressedDispatcher = OnBackPressedDispatcher { moveTaskToBack(true) }

    /** Contenu Compose posé par setContent ; la fenêtre du bureau l'affiche. */
    var desktopContent: (@Composable () -> Unit)? by mutableStateOf<(@Composable () -> Unit)?>(null)

    fun desktopLifecycle(event: Lifecycle.Event) { registry.handleLifecycleEvent(event) }

    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState) }
    override fun onBackPressed() { onBackPressedDispatcher.onBackPressed() }
    override fun onDestroy() { super.onDestroy(); viewModelStore.clear() }
}
