package fr.nekotv

/**
 * The credits and licences shown in the settings, from the files of assets/licenses (also copied
 * next to the Windows and Linux packages). Cut into paragraphs, so that the list lays out only the
 * few on screen, even on a projector: the full texts are more than 150 kB.
 */
internal object LicenseTexts {
    data class Paragraph(val text: String, val heading: Boolean = false)

    /** File and title, in reading order: credits first, then the full texts of the licences. */
    val FILES = listOf(
        "NOTICE.txt" to "TvSama",
        "THIRD-PARTY.txt" to "Composants tiers",
        "Apache-2.0.txt" to "Licence Apache 2.0",
        "GPL-3.0.txt" to "GNU GPL, version 3",
        "GPL-2.0.txt" to "GNU GPL, version 2",
        "LGPL-2.1.txt" to "GNU LGPL, version 2.1",
        "MPL-2.0.txt" to "Mozilla Public License 2.0",
        "MIT.txt" to "Licence MIT",
        "BSD-3-Clause.txt" to "Licence BSD à 3 clauses",
        "BSL-1.0.txt" to "Boost Software License 1.0",
        "OFL-1.1.txt" to "SIL Open Font License 1.1",
    )

    /** The credits keep their line breaks; the licence texts, wrapped at 70-80 columns, are reflowed to the dialog's width. */
    fun paragraphs(read: (String) -> String?): List<Paragraph> = FILES.flatMapIndexed { index, (file, title) ->
        val text = read("licenses/$file") ?: return@flatMapIndexed emptyList()
        val keepLines = index < 2
        listOf(Paragraph(title, heading = true)) + text.replace("\r\n", "\n").split(Regex("\n\\s*\n"))
            .map { it.trimEnd() }.filter { it.isNotBlank() }
            .map { Paragraph(if (keepLines) it.trimStart('\n') else it.lines().joinToString(" ") { line -> line.trim() }) }
    }
}
