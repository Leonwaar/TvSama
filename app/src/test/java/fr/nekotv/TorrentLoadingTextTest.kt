package fr.nekotv

import fr.nekotv.torrent.TorrentSession.StartProgress
import org.junit.Assert.assertEquals
import org.junit.Test

class TorrentLoadingTextTest {
    @Test fun lEcranDeChargementMontreLEtapeEtLeDebit() {
        assertEquals("Recherche des pairs…", torrentStepLabel(StartProgress(StartProgress.Step.Peers)))
        assertEquals("Mise en réserve · 42 %", torrentStepLabel(StartProgress(StartProgress.Step.Buffer, .42f)))
        assertEquals("Version VF · 1,3 Mo/s · 5 pairs · 12 s",
            torrentStepDetails(StartProgress(StartProgress.Step.Buffer, .5f, 1_280_000, 5), "VF", 12))
        assertEquals("Version VF · 84 Ko/s · 1 pair · 20 s",
            torrentStepDetails(StartProgress(StartProgress.Step.Start, 0f, 84_000, 1), "VF", 20))
        assertEquals("Version VF · 3 s", torrentStepDetails(StartProgress(), "VF", 3))
    }
}
