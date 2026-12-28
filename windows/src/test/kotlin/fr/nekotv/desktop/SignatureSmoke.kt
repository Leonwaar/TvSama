package fr.nekotv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.EncodedImageFormat

/** Rendu du logo (grand et compact) et des oreilles, une pose par colonne : args = fichier PNG [densité]. */
fun main(args: Array<String>) {
    val density = args.getOrNull(1)?.toFloatOrNull() ?: 3f
    val scene = ImageComposeScene((800 * density).toInt(), (150 * density).toInt(), Density(density)) {
        Column(Modifier.background(Color(0xFF141414)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for (compact in listOf(false, true)) Row(horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                // À côté, une boîte de 48 dp comme celles de l'en-tête : le logo doit être centré sur elle.
                androidx.compose.foundation.layout.Box(Modifier.size(48.dp).background(Color(0xFF333333)))
                for (frame in 0..3) fr.nekotv.BrandLockup(compact = compact, frame = frame)
            }
        }
    }
    val image = scene.render()
    java.io.File(args[0]).writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    scene.close()
}
