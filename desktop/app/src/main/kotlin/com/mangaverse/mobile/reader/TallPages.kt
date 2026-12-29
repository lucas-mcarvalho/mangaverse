package com.mangaverse.mobile.reader

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.size.Size
import com.mangaverse.mobile.data.PageKeyer
import com.mangaverse.mobile.data.PageModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import java.io.File

/**
 * Tiras longas de manhwa/webtoon (ex.: 720 × 30000 px) passam do tamanho máximo de imagem que a placa de vídeo desenha.
 * Essas páginas são lidas do disco e desenhadas em fatias.
 */
class SliceRect(private val width: Int, val top: Int, val bottom: Int) {
    fun width() = width
    fun height() = bottom - top
}

sealed interface PageLayout {
    /** Página comum: o Coil desenha inteira. */
    data object Normal : PageLayout

    /** Página alta: [slices] fatias de até [sliceHeight] px (na resolução original). */
    class Tall(val file: File, val width: Int, val height: Int, val sliceHeight: Int) : PageLayout {
        val slices: Int get() = (height + sliceHeight - 1) / sliceHeight
        fun sliceRect(k: Int) = SliceRect(width, k * sliceHeight, minOf(height, (k + 1) * sliceHeight))

        fun decode(k: Int, targetWidth: Int): ImageBitmap? = runCatching {
            val r = sliceRect(k)
            val w = targetWidth.coerceIn(1, width * 2)
            val h = (r.height().toLong() * w / width).toInt().coerceAtLeast(1)
            TallCache.use(file) { image ->
                Surface.makeRasterN32Premul(w, h).use { s ->
                    s.canvas.drawImageRect(
                        image, org.jetbrains.skia.Rect.makeLTRB(0f, r.top.toFloat(), width.toFloat(), r.bottom.toFloat()),
                        org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()), SamplingMode.CATMULL_ROM, Paint(), true,
                    )
                    s.makeImageSnapshot().use { it.toComposeImageBitmap() }
                }
            }
        }.getOrNull()
    }
}

/** As duas últimas tiras abertas ficam decodificadas: rolar de uma fatia para a outra não lê o arquivo de novo. */
private object TallCache {
    private val images = object : LinkedHashMap<File, Image>(4, .75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<File, Image>): Boolean = (size > 2).also { if (it) eldest.value.close() }
    }

    @Synchronized
    fun <T> use(file: File, block: (Image) -> T): T = block(images.getOrPut(file) { Image.makeFromEncoded(file.readBytes()).let(::raster) })

    private fun raster(lazy: Image): Image = lazy.use {
        Bitmap().use { b ->
            b.allocN32Pixels(it.width, it.height)
            check(it.readPixels(b)) { "imagem ilegível" }
            b.setImmutable()
            Image.makeFromBitmap(b)
        }
    }
}

/** Proporção (altura ÷ largura) a partir da qual a página é tratada como tira longa. */
const val TALL_RATIO = 3f

/** Altura de cada fatia, em px da imagem original. */
private const val SLICE = 2048

/** Arquivo da página no computador (baixada ou no cache de imagens) e decide se ela precisa de fatias. */
suspend fun probePage(context: Context, model: Any): PageLayout = withContext(Dispatchers.IO) {
    val file = when (model) {
        is File -> model
        is PageModel -> {
            val platform = PlatformContext.INSTANCE
            val loader = SingletonImageLoader.get(platform)
            val cache = loader.diskCache ?: return@withContext PageLayout.Normal
            val key = PageKeyer.key(model, Options(platform))
            if (cache.openSnapshot(key)?.use { true } != true) {
                loader.execute(ImageRequest.Builder(platform).data(model).size(Size(64, 64)).memoryCachePolicy(CachePolicy.DISABLED).build())
            }
            cache.openSnapshot(key)?.use { it.data.toFile() } ?: return@withContext PageLayout.Normal
        }
        else -> return@withContext PageLayout.Normal
    }
    val (w, h) = Data.makeFromBytes(file.readBytes()).use { d -> Codec.makeFromData(d).use { it.width to it.height } }
    if (w <= 0 || h <= 0 || h < w * TALL_RATIO) PageLayout.Normal else PageLayout.Tall(file, w, h, SLICE.coerceAtMost(maxOf(w * 2, 1024)))
}
