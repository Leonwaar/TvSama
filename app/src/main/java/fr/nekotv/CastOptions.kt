package fr.nekotv

import android.content.Context
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider

// Google Cast (Android uniquement) : récepteur par défaut et contexte partagé.

class TvSamaCastOptions : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        .build()
    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

internal fun castContextOrNull(context: Context): CastContext? =
    if (context.isTelevision()) null else runCatching { CastContext.getSharedInstance(context) }.getOrNull()
