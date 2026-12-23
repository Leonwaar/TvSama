package com.streamflixreborn.streamflix.providers

/** Alternate titles published by the source for the same media identifier. */
interface MediaAliasesProvider {
    fun aliases(id: String): List<String>
}
