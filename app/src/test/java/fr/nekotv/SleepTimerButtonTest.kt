package fr.nekotv

import org.junit.Assert.assertEquals
import org.junit.Test

/** Ce que le bouton de minuterie écrit : la durée choisie, puis le temps restant, dans le bouton. */
class SleepTimerButtonTest {
    @Test fun lesDureesDuMenu() {
        assertEquals(listOf("30 min", "1 h", "1 h 30", "2 h", "2 h 30", "3 h"), SleepTimer.options.map(::sleepDuration))
    }

    @Test fun leTempsRestantArrondiALaMinuteSuperieure() {
        assertEquals("1 min", sleepTimeLeft(1))
        assertEquals("1 min", sleepTimeLeft(60_000))
        assertEquals("2 min", sleepTimeLeft(60_001))
        assertEquals("59 min", sleepTimeLeft(59 * 60_000L))
        assertEquals("1 h 00", sleepTimeLeft(60 * 60_000L))
        assertEquals("1 h 05", sleepTimeLeft(64 * 60_000L + 1))
    }
}
