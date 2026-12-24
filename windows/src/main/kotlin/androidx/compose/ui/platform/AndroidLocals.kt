package androidx.compose.ui.platform

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.compositionLocalOf

/** Equivalents bureau des CompositionLocal Android : fournis par la fenêtre (DesktopHost). */
val LocalContext = staticCompositionLocalOf<Context> { android.desktop.DesktopRuntime.application() }
val LocalConfiguration = compositionLocalOf<Configuration> { android.desktop.DesktopRuntime.configuration() }
val LocalView = staticCompositionLocalOf<android.view.View> { android.view.View(android.desktop.DesktopRuntime.application()) }
