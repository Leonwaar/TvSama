package androidx.activity.compose

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

fun ComponentActivity.setContent(parent: CompositionContext? = null, content: @Composable () -> Unit) {
    desktopContent = content
}

val LocalOnBackPressedDispatcherOwner = staticCompositionLocalOf<androidx.activity.OnBackPressedDispatcherOwner?> { null }

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val currentOnBack = rememberUpdatedState(onBack)
    val callback = remember { object : OnBackPressedCallback(enabled) { override fun handleOnBackPressed() { currentOnBack.value() } } }
    SideEffect { callback.isEnabled = enabled }
    val dispatcher: OnBackPressedDispatcher? = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
        ?: (LocalContext.current as? ComponentActivity)?.onBackPressedDispatcher
    DisposableEffect(dispatcher) {
        dispatcher?.addCallback(callback)
        onDispose { callback.remove() }
    }
}

@Composable
fun <I, O> rememberLauncherForActivityResult(contract: ActivityResultContract<I, O>, onResult: (O) -> Unit): ActivityResultLauncher<I> {
    val context: Context = LocalContext.current
    val currentOnResult = rememberUpdatedState(onResult)
    val currentContract = rememberUpdatedState(contract)
    return remember(context) {
        object : ActivityResultLauncher<I>() {
            override val contract: ActivityResultContract<I, *> get() = currentContract.value
            override fun launch(input: I, options: Any?) { currentContract.value.desktopLaunch(context, input) { currentOnResult.value(it) } }
            override fun unregister() {}
        }
    }
}
