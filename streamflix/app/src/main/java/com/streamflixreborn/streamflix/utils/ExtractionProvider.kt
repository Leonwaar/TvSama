package com.streamflixreborn.streamflix.utils

import com.streamflixreborn.streamflix.providers.Provider
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.currentCoroutineContext

/** Each extraction keeps its provider across suspensions without changing app preferences. */
class ExtractionProvider(val provider: Provider) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ExtractionProvider>
}

suspend fun extractionProvider(): Provider? =
    currentCoroutineContext()[ExtractionProvider]?.provider ?: UserPreferences.currentProvider
