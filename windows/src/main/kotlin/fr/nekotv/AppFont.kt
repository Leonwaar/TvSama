package fr.nekotv

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

/**
 * Police de l'interface sur le bureau : Roboto, celle d'Android, fournie avec l'application, pour
 * que les textes aient la même forme et la même largeur que sur la télévision.
 */
internal object AppFont {
    val Sans: FontFamily = FontFamily(
        Font("fonts/Roboto-Thin.ttf", FontWeight.Thin),
        Font("fonts/Roboto-Light.ttf", FontWeight.Light),
        Font("fonts/Roboto-Regular.ttf", FontWeight.Normal),
        Font("fonts/Roboto-Italic.ttf", FontWeight.Normal, FontStyle.Italic),
        Font("fonts/Roboto-LightItalic.ttf", FontWeight.Light, FontStyle.Italic),
        Font("fonts/Roboto-Medium.ttf", FontWeight.Medium),
        Font("fonts/Roboto-MediumItalic.ttf", FontWeight.Medium, FontStyle.Italic),
        Font("fonts/Roboto-Bold.ttf", FontWeight.Bold),
        Font("fonts/Roboto-BoldItalic.ttf", FontWeight.Bold, FontStyle.Italic),
        Font("fonts/Roboto-Black.ttf", FontWeight.Black),
    )

    /** Polices de repli des symboles absents de Roboto (✓ ✕ ☰ ⚠ → ↻ ⛶…), comme les polices Noto d'Android. */
    private val fallbacks = listOf("NotoSansSymbols2-Regular", "NotoSansSymbols-Regular", "NotoSansMath-Regular")
        .map { FontFamily(Font("fonts/$it.ttf")) }

    /**
     * Skia ne cherche un glyphe manquant que parmi les polices déjà enregistrées : chaque police de
     * repli est mise en page une fois, avec le résolveur de l'interface, avant le premier écran.
     */
    fun registerFallbacks(resolver: FontFamily.Resolver) {
        for (family in fallbacks) runCatching {
            androidx.compose.ui.text.Paragraph("x", TextStyle(fontFamily = family), androidx.compose.ui.unit.Constraints(maxWidth = 100),
                androidx.compose.ui.unit.Density(1f), resolver)
        }
    }

    private fun TextStyle.roboto() = if (fontFamily == null || fontFamily == FontFamily.Default || fontFamily == FontFamily.SansSerif) copy(fontFamily = Sans) else this

    fun apply(t: Typography): Typography = t.copy(
        displayLarge = t.displayLarge.roboto(), displayMedium = t.displayMedium.roboto(), displaySmall = t.displaySmall.roboto(),
        headlineLarge = t.headlineLarge.roboto(), headlineMedium = t.headlineMedium.roboto(), headlineSmall = t.headlineSmall.roboto(),
        titleLarge = t.titleLarge.roboto(), titleMedium = t.titleMedium.roboto(), titleSmall = t.titleSmall.roboto(),
        bodyLarge = t.bodyLarge.roboto(), bodyMedium = t.bodyMedium.roboto(), bodySmall = t.bodySmall.roboto(),
        labelLarge = t.labelLarge.roboto(), labelMedium = t.labelMedium.roboto(), labelSmall = t.labelSmall.roboto(),
    )
}
