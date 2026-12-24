package fr.nekotv

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily

/** Police de l'interface. Sur Android : celle du système (Roboto), déjà utilisée par tous les styles. */
internal object AppFont {
    val Sans: FontFamily = FontFamily.SansSerif
    fun apply(typography: Typography): Typography = typography
}
