package com.mangaverse.mobile.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as BitmapCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import coil3.compose.asPainter
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import com.mangaverse.mobile.data.CoverModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Cópia pequena de uma capa ou página (lado maior com [side] px) para ler os pontos. `null` se a imagem não abrir. */
suspend fun smallImage(context: Context, model: Any, side: Int): ImageBitmap? = withContext(Dispatchers.Default) {
    try {
        val request = ImageRequest.Builder(context).data(model).size(side).memoryCachePolicy(CachePolicy.DISABLED).allowHardware(false).build()
        val image = (context.imageLoader.execute(request) as? SuccessResult)?.image ?: return@withContext null
        val k = side.toFloat() / maxOf(image.width, image.height, 1)
        val w = (image.width * k).toInt().coerceAtLeast(1)
        val h = (image.height * k).toInt().coerceAtLeast(1)
        val painter = image.asPainter(context)
        ImageBitmap(w, h).also { copy ->
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, BitmapCanvas(copy), Size(w.toFloat(), h.toFloat())) {
                drawRect(Color.White)
                with(painter) { draw(size) }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

fun ImageBitmap.pixels(): IntArray = IntArray(width * height).also { readPixels(it) }

private val colors = ConcurrentHashMap<String, Color>()

/** Cor que mais aparece na capa, escurecida para o texto claro continuar legível. `null` até a capa carregar ([ready]) ou se ela for cinza. */
@Composable
fun rememberCoverColor(sourceId: Long, url: String?, ready: Boolean): Color? {
    val context = LocalContext.current
    var color by remember(url) { mutableStateOf(url?.let { colors[it] }) }
    LaunchedEffect(url, ready) {
        if (url.isNullOrBlank() || !ready || color != null) return@LaunchedEffect
        val found = smallImage(context, CoverModel(sourceId, url), 32)?.let { dominantColor(it.pixels()) } ?: return@LaunchedEffect
        if (colors.size > 300) colors.clear()
        colors[url] = found
        color = found
    }
    return color
}

/** Média por matiz: a cor viva de um canto não se perde no cinza do resto. `null` em capas preto e branco. */
internal fun dominantColor(pixels: IntArray): Color? {
    val weight = FloatArray(12)
    val sum = Array(12) { FloatArray(3) }
    for (p in pixels) {
        val r = p shr 16 and 255
        val g = p shr 8 and 255
        val b = p and 255
        val max = maxOf(r, g, b)
        val chroma = (max - minOf(r, g, b)).toFloat()
        if (chroma < 24) continue
        val hue = when (max) {
            r -> ((g - b) / chroma + 6) % 6
            g -> (b - r) / chroma + 2
            else -> (r - g) / chroma + 4
        }
        val bin = (hue * 2).toInt() % 12
        weight[bin] += chroma
        sum[bin][0] += r * chroma
        sum[bin][1] += g * chroma
        sum[bin][2] += b * chroma
    }
    val best = weight.indices.maxBy { weight[it] }
    if (weight[best] == 0f) return null
    val rgb = sum[best].map { it / weight[best] }
    val k = minOf(1f, 150f / rgb.max()) / 255f
    return Color(rgb[0] * k, rgb[1] * k, rgb[2] * k)
}
