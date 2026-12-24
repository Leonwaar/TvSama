package androidx.compose.ui.graphics

/** Image Skia → ImageBitmap Compose (rendu sans copie supplémentaire). */
fun asComposeImageBitmapCompat(image: org.jetbrains.skia.Image): ImageBitmap = image.toComposeImageBitmap()
