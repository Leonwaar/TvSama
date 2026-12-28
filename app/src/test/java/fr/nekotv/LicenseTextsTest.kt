package fr.nekotv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Crédits et licences : chaque fichier annoncé existe, et les mentions obligatoires sont là. */
class LicenseTextsTest {
    private val folder = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }
    private fun read(path: String) = File(folder, path).takeIf { it.isFile }?.readText()

    @Test fun chaqueLicenceListeeEstFournie() {
        for ((file, _) in LicenseTexts.FILES) assertTrue("licences/$file absent", File(folder, "licenses/$file").isFile)
        val thirdParty = read("licenses/THIRD-PARTY.txt")!!
        for ((file, _) in LicenseTexts.FILES.drop(2)) assertTrue("$file non cité dans THIRD-PARTY.txt", thirdParty.contains(file))
    }

    @Test fun lesMentionsObligatoiresSontPresentes() {
        val notice = read("licenses/NOTICE.txt")!!
        assertTrue(notice.contains("Ce produit utilise l'API TMDB mais n'est ni approuvé ni certifié par TMDB."))
        assertTrue(notice.contains("Information courtesy of IMDb (https://www.imdb.com). Used with permission."))
        assertTrue(notice.contains("CC BY-SA 4.0"))
        assertTrue(notice.contains("GPL"))
        val thirdParty = read("licenses/THIRD-PARTY.txt")!!
        for (component in listOf("Streamflix Reborn", "vlcj", "libVLC", "libtorrent4j", "FFmpeg", "Rhino", "Roboto"))
            assertTrue("$component absent des crédits", thirdParty.contains(component))
    }

    @Test fun lesTextesSontDecoupesEnParagraphes() {
        val paragraphs = LicenseTexts.paragraphs(::read)
        assertEquals(LicenseTexts.FILES.size, paragraphs.count { it.heading })
        assertTrue(paragraphs.size > 200)
        // Les textes de licence sont remis en forme ; les crédits gardent leurs retours à la ligne.
        val gpl = paragraphs.dropWhile { it.text != "GNU GPL, version 3" }.drop(1).take(10)
        assertTrue(gpl.none { it.text.contains('\n') })
        assertTrue(paragraphs.any { !it.heading && it.text.contains("\n  Apache 2.0") })
    }
}
