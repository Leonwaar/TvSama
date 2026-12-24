package fr.nekotv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.compose.ui.use
import java.io.File

/** Rendu hors écran des symboles de l'interface avec les polices embarquées : ./gradlew -p windows fontSmoke */
fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "build/font-smoke.png")
    ImageComposeScene(900, 260, Density(1f)) {
        val fonts = androidx.compose.ui.platform.LocalFontFamilyResolver.current
        androidx.compose.runtime.remember(fonts) { fr.nekotv.AppFont.registerFallbacks(fonts) }
        MaterialTheme(typography = fr.nekotv.AppFont.apply(MaterialTheme.typography)) {
            Column(Modifier.background(Color.Black)) {
                Text("☰ ✓ ✕ ‹ › → ↓ ↻ ⚠ ⛶ ▾ − Accueil", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodyLarge)
                Text("☰ ✓ ✕ ‹ › → ↓ ↻ ⚠ ⛶ ▾ − Accueil", color = Color.White, fontSize = 40.sp, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }.use { scene -> out.writeBytes(scene.render().encodeToData()!!.bytes) }
    println(out.absolutePath)
}
