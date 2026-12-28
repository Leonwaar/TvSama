package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Statistiques d'usage : un identifiant aléatoire gardé, l'appareil, la version et le temps au premier plan. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UsageStatsTest {
    @Test fun sansAdresseAuBuildRienNEstEnvoye() {
        assertFalse(UsageStats.configured(""))
        assertFalse(UsageStats.configured("http://exemple.fr/ping"))
        assertTrue(UsageStats.configured("https://tvsama-stats.exemple.workers.dev/ping"))
    }

    @Test fun niLesBuildsNiLesEssaisNeComptentCommeDesAppareils() {
        val none = { _: String -> null as String? }
        assertFalse(UsageStats.automated(none, none, "Xiaomi/mitv/AXSO0:11/user/release-keys"))
        // GitHub Actions : une machine neuve à chaque build.
        assertTrue(UsageStats.automated({ if (it == "GITHUB_ACTIONS") "true" else null }, none, ""))
        assertTrue(UsageStats.automated({ if (it == "CI") "true" else null }, none, ""))
        assertTrue(UsageStats.automated(none, { if (it == "tvsama.stats") "off" else null }, ""))
        assertTrue(UsageStats.automated({ if (it == "TVSAMA_STATS") "off" else null }, none, ""))
        assertTrue(UsageStats.automated(none, none, "robolectric"))
    }

    @Test fun lIdentifiantEstTireUneFoisPuisGarde() {
        var draws = 0
        val draw = { draws++; "nouveau-$draws" }
        assertEquals("nouveau-1", UsageStats.installId(null, draw))
        assertEquals("nouveau-2", UsageStats.installId("", draw))
        assertEquals("ancien", UsageStats.installId("ancien", draw))
        assertEquals(2, draws)
    }

    @Test fun plateformeEtModele() {
        assertEquals("windows", UsageStats.platformOf("PC Windows", false, "Windows 11"))
        assertEquals("linux", UsageStats.platformOf("PC Linux", false, "Linux"))
        assertEquals("android-tv", UsageStats.platformOf("MiTV-AXSO0", true, "Linux"))
        assertEquals("android", UsageStats.platformOf("Pixel 8", false, "Linux"))
        assertEquals("Xiaomi MiTV-AXSO0", UsageStats.modelOf("xiaomi", "MiTV-AXSO0"))
        assertEquals("Samsung SM-S911B", UsageStats.modelOf("samsung", "SM-S911B"))
        assertEquals("Google Pixel 8", UsageStats.modelOf("Google", "Pixel 8"))
        assertEquals("PC Linux", UsageStats.modelOf("Microsoft", "PC Linux"))
        assertTrue(UsageStats.modelOf("A", "x".repeat(80)).length <= 40)
    }

    @Test fun leMessageNeContientQueSixChamps() {
        val json = org.json.JSONObject(UsageStats.payload(UsageStats.Ping("2f1c…", "android-tv", "Xiaomi MiTV", "v2.0.4", 5_400, 1_798_000_000)))
        assertEquals(setOf("id", "platform", "model", "version", "usage", "since"), json.keys().asSequence().toSet())
        assertEquals(5_400L, json.getLong("usage"))
        assertEquals(1_798_000_000L, json.getLong("since"))
    }

    @Test fun lIdentifiantResteLeMemeApresUneReinstallation() {
        // Même identifiant système (gardé par Android après effacement des données ou réinstallation) : même appareil.
        val a = UsageStats.stableId("8f3a2b1c9d0e7f65")
        assertEquals(a, UsageStats.stableId("8f3a2b1c9d0e7f65"))
        assertTrue(a != UsageStats.stableId("8f3a2b1c9d0e7f66"))
        // Un UUID de version 5 que le service accepte, sans la valeur d'origine.
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-5[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$").matches(a))
        assertFalse(a.replace("-", "").contains("8f3a2b1c"))
    }

    @Test fun auPlusUnMessageParHeure() {
        val hour = 60L * 60 * 1000
        val now = 1_800_000_000_000L
        assertTrue(UsageStats.due(0, now))                    // jamais envoyé
        assertFalse(UsageStats.due(now - 10 * 60_000, now))   // il y a 10 minutes
        assertTrue(UsageStats.due(now - hour, now))
        assertTrue(UsageStats.due(now + hour, now))           // l'horloge a reculé
    }

    @Test fun uneDureeAuPremierPlanEstBornee() {
        assertEquals(90_000L, UsageStats.stretch(1_000, 91_000))
        assertEquals(0L, UsageStats.stretch(91_000, 1_000))
        assertEquals(UsageStats.MAX_STRETCH_MS, UsageStats.stretch(0, 3 * UsageStats.MAX_STRETCH_MS))
    }

    @Test fun leTempsAuPremierPlanSAdditionne() {
        val context: android.content.Context = org.robolectric.RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("usage_stats", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        UsageStats.record(context, hidden = true)             // jamais affichée : rien
        assertEquals(0L, prefs.getLong("usage_ms", 0))
        UsageStats.shown(); Thread.sleep(30); UsageStats.record(context, hidden = true, sync = true)
        val first = prefs.getLong("usage_ms", 0)
        assertTrue(first in 30..2_000)
        UsageStats.record(context, hidden = true)             // déjà cachée : rien de plus
        assertEquals(first, prefs.getLong("usage_ms", 0))
        UsageStats.shown(); Thread.sleep(20); UsageStats.record(context, hidden = false, sync = true)
        assertTrue(prefs.getLong("usage_ms", 0) >= first + 20)
        UsageStats.record(context, hidden = true, sync = true)
    }
}
