package fr.nekotv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import java.text.Normalizer
import java.util.Locale

object SearchHighlighting {
    private val combiningMarks = Regex("\\p{M}")

    private fun foldWithSourceIndices(input: String): Pair<String, List<Int>> {
        val folded = StringBuilder(input.length)
        val map = ArrayList<Int>(input.length)
        for (i in input.indices) {
            val decomposed = Normalizer.normalize(input[i].toString(), Normalizer.Form.NFD)
                .replace(combiningMarks, "")
                .lowercase(Locale.ROOT)
            for (ch in decomposed) {
                folded.append(ch)
                map.add(i)
            }
        }
        return folded.toString() to map
    }

    private fun foldPlain(input: String): String =
        Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace(combiningMarks, "")
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trim()

    fun highlight(text: String, query: String): AnnotatedString {
        if (text.isEmpty() || query.isBlank()) return AnnotatedString(text)

        val (foldedText, sourceIndices) = foldWithSourceIndices(text)
        val normalizedQuery = foldPlain(query)
        if (foldedText.isEmpty() || normalizedQuery.isEmpty() || sourceIndices.isEmpty()) {
            return AnnotatedString(text)
        }

        val highlightRanges = mutableListOf<IntRange>()
        val directStart = foldedText.indexOf(normalizedQuery)
        if (directStart >= 0) {
            val directEnd = (directStart + normalizedQuery.length - 1).coerceAtMost(sourceIndices.lastIndex)
            val origStart = sourceIndices[directStart].coerceIn(0, text.lastIndex)
            val origEnd = sourceIndices[directEnd].coerceIn(origStart, text.lastIndex)
            highlightRanges += origStart..origEnd
        } else {
            val tokens = normalizedQuery.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }
            for (token in tokens) {
                val idx = foldedText.indexOf(token)
                if (idx >= 0) {
                    val endIdx = (idx + token.length - 1).coerceAtMost(sourceIndices.lastIndex)
                    val origStart = sourceIndices[idx].coerceIn(0, text.lastIndex)
                    val origEnd = sourceIndices[endIdx].coerceIn(origStart, text.lastIndex)
                    highlightRanges += origStart..origEnd
                }
            }
        }

        if (highlightRanges.isEmpty()) return AnnotatedString(text)

        val merged = highlightRanges.sortedBy { it.first }.fold(mutableListOf<IntRange>()) { acc, r ->
            if (acc.isEmpty() || r.first > acc.last().last + 1) acc.add(r)
            else acc[acc.lastIndex] = acc.last().first..maxOf(acc.last().last, r.last)
            acc
        }

        val spanStyle = SpanStyle(
            background = Color(0xFFFBC02D),
            color = Color.Black,
            fontWeight = FontWeight.Bold
        )
        return buildAnnotatedString {
            var cursor = 0
            for (range in merged) {
                val start = range.first.coerceIn(cursor, text.length)
                val endExclusive = (range.last + 1).coerceIn(start, text.length)
                if (start > cursor) append(text.substring(cursor, start))
                withStyle(spanStyle) {
                    append(text.substring(start, endExclusive))
                }
                cursor = endExclusive
            }
            if (cursor < text.length) append(text.substring(cursor))
        }
    }
}
