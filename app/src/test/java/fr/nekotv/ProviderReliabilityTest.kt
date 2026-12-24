package fr.nekotv

import android.app.Application
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Les sites se rangent d'après ce qu'ils ont réellement fait, d'un lancement à l'autre. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class ProviderReliabilityTest {
    private val prefs get() = RuntimeEnvironment.getApplication().getSharedPreferences("tvsama_settings", 0)
    private val hour = 60 * 60_000L
    private val day = 24 * hour
    private val start = 1_900_000_000_000L
    private fun order(now: Long) = ProviderReliability.arrange(listOf("Mort", "Lent", "Bon"), { it }, { ProviderReliability.get(prefs, it) }, now)

    @Before fun reset() {
        prefs.edit().clear().commit()
        ProviderReliability.anyOkAt = 0
        listOf("Mort", "Lent", "Bon").forEach { ProviderReliability.reset(prefs, it) }
    }

    @Test fun `a site dead for days sleeps then is retried every twelve hours`() {
        var now = start
        ProviderReliability.record(prefs, "Mort", true, now)
        now += 4 * day
        repeat(5) { ProviderReliability.record(prefs, "Bon", true, now); ProviderReliability.record(prefs, "Mort", false, now); now += hour }
        assertEquals(listOf("Lent", "Bon"), order(now))
        assertEquals("réessayé après 12 h", listOf("Lent", "Bon", "Mort"), order(now + 12 * hour))
        // Il répond : réveillé et remis à sa place.
        ProviderReliability.record(prefs, "Mort", true, now + 12 * hour)
        assertEquals(listOf("Mort", "Lent", "Bon"), order(now + 12 * hour))
    }

    @Test fun `a failing site goes behind the working ones`() {
        ProviderReliability.record(prefs, "Bon", true, start)
        repeat(2) { ProviderReliability.record(prefs, "Mort", false, start + it) }
        assertEquals(listOf("Lent", "Bon", "Mort"), order(start + 10))
    }

    @Test fun `failures without any working site are blamed on the network`() {
        repeat(10) { ProviderReliability.record(prefs, "Mort", false, start + it * day) }
        assertEquals(0, ProviderReliability.get(prefs, "Mort").streak)
        assertEquals(listOf("Mort", "Lent", "Bon"), order(start + 11 * day))
    }

    @Test fun `if every site sleeps they are all tried`() {
        var now = start
        listOf("Mort", "Lent", "Bon").forEach { name ->
            repeat(5) { ProviderReliability.anyOkAt = now; ProviderReliability.record(prefs, name, false, now); now += 1 }
        }
        assertEquals(3, order(now + 4 * day).size)
    }

    @Test fun `the record survives a restart and a new address wakes the site`() {
        ProviderReliability.record(prefs, "Bon", true, start)
        repeat(6) { ProviderReliability.record(prefs, "Mort", false, start + it) }
        val saved = prefs.getString("provider_reliability", null)
        assertTrue(saved!!.contains("Mort"))
        ProviderReliability.reset(prefs, "Mort")
        assertEquals(0, ProviderReliability.get(prefs, "Mort").streak)
    }
}
