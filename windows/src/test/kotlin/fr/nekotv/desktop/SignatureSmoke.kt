package fr.nekotv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.skia.EncodedImageFormat

/** Rendu de la signature et de ses oreilles, une pose par colonne : args = fichier PNG [densité]. */
fun main(args: Array<String>) {
    val density = args.getOrNull(1)?.toFloatOrNull() ?: 3f
    val scene = ImageComposeScene((520 * density).toInt(), (80 * density).toInt(), Density(density)) {
        Row(Modifier.background(Color(0xFF141414)).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for (frame in 0..3) Column {
                Text("TvSama", color = Color.White, fontWeight = FontWeight.Black, fontSize = 25.sp, maxLines = 1)
                fr.nekotv.Signature(ears = true, animated = false, onOpen = {}, frame = frame)
            }
        }
    }
    val image = scene.render()
    java.io.File(args[0]).writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    scene.close()
}
