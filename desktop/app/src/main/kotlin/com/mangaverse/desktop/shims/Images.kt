@file:Suppress("PackageDirectoryMismatch")

package androidx.compose.ui.res

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.mangaverse.mobile.R
import org.jetbrains.skia.Image

private val nori: ImageBitmap by lazy {
    Image.makeFromEncoded(R::class.java.getResourceAsStream("/mobile/nori.png")!!.use { it.readBytes() }).toComposeImageBitmap()
}

fun ImageBitmap.Companion.imageResource(id: Int): ImageBitmap = when (id) {
    R.drawable.nori -> nori
    else -> error("imagem $id não existe")
}
