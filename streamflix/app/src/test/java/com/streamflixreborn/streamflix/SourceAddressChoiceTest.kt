package com.streamflixreborn.streamflix

import com.streamflixreborn.streamflix.providers.SourceAddressValidation
import com.streamflixreborn.streamflix.utils.SourceAddresses
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class SourceAddressChoiceTest {
    /** Plain in-memory preferences (this module's tests run without Robolectric). */
    private class MemoryPreferences : android.content.SharedPreferences {
        val values = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(values)
        override fun getString(key: String, defValue: String?) = values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?) = (values[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String, defValue: Int) = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long) = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float) = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = values[key] as? Boolean ?: defValue
        override fun contains(key: String) = key in values
        override fun registerOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): android.content.SharedPreferences.Editor = object : android.content.SharedPreferences.Editor {
            val changes = HashMap<String, Any?>(); val removed = HashSet<String>(); var clear = false
            override fun putString(key: String, value: String?) = apply { changes[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { changes[key] = values?.toSet() }
            override fun putInt(key: String, value: Int) = apply { changes[key] = value }
            override fun putLong(key: String, value: Long) = apply { changes[key] = value }
            override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
            override fun remove(key: String) = apply { removed += key }
            override fun clear() = apply { clear = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { if (clear) values.clear(); removed.forEach { values.remove(it) }; values.putAll(changes) }
        }
    }

    @Before fun prefs() { SourceAddresses.testPreferences = MemoryPreferences() }
    @After fun reset() { SourceAddresses.testPreferences = null }

    @Test fun aTypedAddressIsPinnedAndRoutesTheOldOne() {
        assertTrue(SourceAddresses.update("Movix", "https://movix.old/", "https://movix.new/"))
        SourceAddresses.pinCustom("Movix", "https://movix.new")
        assertEquals("https://movix.new/", SourceAddresses.custom("Movix"))
        assertEquals("les anciens liens suivent la nouvelle adresse", "https://movix.new/film/42", SourceAddresses.rewrite("https://movix.old/film/42"))
        SourceAddresses.unpinCustom("Movix")
        assertNull(SourceAddresses.custom("Movix"))
    }

    @Test fun cachedRoutesFollowEachNewAddressAndEachPreferenceStore() {
        assertEquals("https://site.a/x", SourceAddresses.rewrite("https://site.a/x"))
        assertTrue(SourceAddresses.update("Site", "https://site.a/", "https://site.b/"))
        assertEquals("https://site.b/x", SourceAddresses.rewrite("https://site.a/x"))
        assertTrue(SourceAddresses.update("Site", "https://site.b/", "https://site.c/"))
        assertEquals("une seconde rotation remplace la route mise en cache", "https://site.c/x", SourceAddresses.rewrite("https://site.a/x"))
        assertEquals("https://site.c/x", SourceAddresses.rewrite("https://site.b/x"))
        assertEquals("un hôte sans route reste intact", "https://other.example/x", SourceAddresses.rewrite("https://other.example/x"))
        SourceAddresses.testPreferences = MemoryPreferences()
        assertEquals("un autre magasin de préférences n'hérite pas du cache", "https://site.a/x", SourceAddresses.rewrite("https://site.a/x"))
    }

    @Test fun antiBotPagesAreRecognisedAtTheTopAndExactMarkersAnywhere() {
        val content = "<html><body>" + "x".repeat(200_000)
        assertFalse(com.streamflixreborn.streamflix.utils.SourceWebSession.protectedPage(content))
        assertTrue(com.streamflixreborn.streamflix.utils.SourceWebSession.protectedPage("<title>JUST A MOMENT...</title>"))
        assertTrue(com.streamflixreborn.streamflix.utils.SourceWebSession.protectedPage(content + "<script src=\"/cdn-cgi/challenge-platform/cf-chl-xyz\">"))
    }

    @Test fun theProposedAddressIsClearedOnceApplied() {
        SourceAddresses.rememberPending("Wiflix", "https://flemmix.new/")
        assertEquals("https://flemmix.new/", SourceAddresses.pending("Wiflix"))
        SourceAddresses.clearPending("Wiflix")
        assertNull(SourceAddresses.pending("Wiflix"))
    }

    @Test fun aSourceWithoutCatalogueCheckIsRecognisedByItsNameAndARealSite() {
        val links = (1..12).joinToString("") { "<a href='/film/$it'>Film $it</a>" }
        val site = Jsoup.parse("<html><head><title>Movix - Films et séries</title></head><body>$links</body></html>", "https://movix.new/")
        assertTrue(SourceAddressValidation.brandedSite("Movix", site))
        val parked = Jsoup.parse("<html><head><title>movix.new is for sale</title></head><body><a href='/buy'>Buy</a></body></html>", "https://movix.new/")
        assertFalse("domaine parqué refusé", SourceAddressValidation.brandedSite("Movix", parked))
        val other = Jsoup.parse("<html><head><title>Autre site</title></head><body>$links</body></html>", "https://movix.new/")
        assertFalse(SourceAddressValidation.brandedSite("Movix", other))
    }

    @Test fun onlyHttpsAddressesCanBeChosen() = runBlocking {
        val result = SourceAddressValidation.reach("http://site.example/")
        assertTrue(result is SourceAddressValidation.Reach.Unreachable)
        assertTrue(SourceAddressValidation.reach("pas une adresse") is SourceAddressValidation.Reach.Unreachable)
    }
}
