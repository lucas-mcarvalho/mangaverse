package com.mangaverse.mobile.ui

import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.Row
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mangaverse.mobile.app
import com.mangaverse.mobile.data.CoverModel
import eu.kanade.tachiyomi.network.HttpException

/** Estado de uma carga assíncrona com "tentar de novo". */
class Load<T> {
    var data by mutableStateOf<T?>(null)
    var error by mutableStateOf<String?>(null)
    /** A exceção por trás de [error], para telas que tratam algum caso à parte. */
    var cause by mutableStateOf<Throwable?>(null)
    var loading by mutableStateOf(true)
    internal var tick by mutableIntStateOf(0)
    fun reload() { tick++ }
}

@Composable
fun <T> rememberLoad(vararg keys: Any?, block: suspend () -> T): Load<T> {
    val state = remember(*keys) { Load<T>() }
    LaunchedEffect(*keys, state.tick) {
        state.loading = true
        state.error = null
        try {
            state.data = block()
        } catch (e: Exception) {
            state.cause = e
            state.error = e.friendly()
        }
        state.loading = false
    }
    return state
}

@Composable
fun <T> LoadView(load: Load<T>, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val data = load.data
    when {
        data != null -> content(data)
        load.error != null -> ErrorBox(load.error!!, modifier) { load.reload() }
        else -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AccentLight) }
    }
}

@Composable
fun ErrorBox(message: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = Muted, textAlign = TextAlign.Center)
        if (onRetry != null) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onRetry, colors = ButtonDefaults.buttonColors(contentColor = Color.White, containerColor = Surface2)) { Text("Tentar novamente") }
        }
    }
}

@Composable
fun Cover(sourceId: Long, url: String?, modifier: Modifier = Modifier, onLoaded: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(5.dp)
    val context = androidx.compose.ui.platform.LocalContext.current
    Box(modifier.aspectRatio(2f / 3f).clip(shape).background(Surface2).border(1.dp, Color.White.copy(.12f), shape), contentAlignment = Alignment.Center) {
        Text("MV", fontFamily = DisplayFace, color = Muted, fontSize = 16.sp)
        if (!url.isNullOrBlank()) {
            val request = remember(context, sourceId, url) {
                ImageRequest.Builder(context).data(CoverModel(sourceId, url)).crossfade(180).build()
            }
            AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onSuccess = onLoaded?.let { done -> { done() } })
        }
    }
}

/**
 * Capa com título, usada nas grades e fileiras; abre a página do título, e a capa voa até o cabeçalho dela. [coverModifier]
 * e [textAlpha] servem à troca entre grade e lista. [onContinue]: atalho que sobe na capa com o mouse parado.
 */
@Composable
fun TitleCard(
    title: String, sourceId: Long, cover: String?, subtitle: String? = null, progress: Float? = null, badge: String? = null,
    width: Dp? = null, modifier: Modifier = Modifier, coverModifier: Modifier = Modifier, textAlpha: () -> Float = { 1f },
    onContinue: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val tap = flyingTap(sourceId, cover, onClick)
    Column(modifier.then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()).coverTap(tap.onClick)) {
        TitleCover(title, sourceId, cover, progress, badge, tap.place(Modifier.fillMaxWidth()).then(coverModifier), onContinue)
        Column(Modifier.graphicsLayer { alpha = textAlpha() }) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp))
            if (subtitle != null) Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, color = Muted, modifier = Modifier.padding(horizontal = 2.dp))
            Spacer(Modifier.size(4.dp))
        }
    }
}

/** O mesmo título em uma linha, para a biblioteca em lista. */
@Composable
fun TitleLine(
    title: String, sourceId: Long, cover: String?, subtitle: String? = null, progress: Float? = null, badge: String? = null,
    coverModifier: Modifier = Modifier, textAlpha: () -> Float = { 1f }, onContinue: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val tap = flyingTap(sourceId, cover, onClick)
    Row(Modifier.fillMaxWidth().coverTap(tap.onClick).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        TitleCover(title, sourceId, cover, null, null, tap.place(Modifier.width(56.dp)).then(coverModifier), null)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp).graphicsLayer { alpha = textAlpha() }) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
            if (subtitle != null) Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 2.dp))
            if (progress != null && progress > 0f) ReadingBar(progress, Modifier.padding(top = 6.dp))
        }
        if (badge != null) NewBadge(badge, "$sourceId:$title", Modifier.graphicsLayer { alpha = textAlpha() })
        if (onContinue != null) IconButton(onContinue) { Icon(Icons.Default.PlayArrow, "Continuar a ler $title", tint = AccentLight) }
    }
}

/** Toque que solta a capa para o voo; [place] marca onde ela está. */
private class FlyingTap(private val spot: Array<LayoutCoordinates?>, val onClick: () -> Unit) {
    fun place(modifier: Modifier) = modifier.onPlaced { spot[0] = it }
}

@Composable
private fun flyingTap(sourceId: Long, cover: String?, onClick: () -> Unit): FlyingTap {
    val nav = LocalNav.current
    val spot = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return FlyingTap(spot) { nav.flight.depart(sourceId, cover, spot[0]); onClick() }
}

@Composable
private fun TitleCover(title: String, sourceId: Long, cover: String?, progress: Float?, badge: String?, modifier: Modifier, onContinue: (() -> Unit)?) {
    val tilt = remember { Tilt() }
    Box(modifier.tilt(tilt)) {
        Cover(sourceId, cover, Modifier.fillMaxWidth())
        if (progress != null && progress > 0f) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .7f)))))
            ReadingBar(progress, Modifier.align(Alignment.BottomCenter).padding(6.dp))
        }
        if (badge != null) NewBadge(badge, "$sourceId:$title", Modifier.align(Alignment.TopEnd).padding(6.dp))
        if (onContinue != null) Box(Modifier.matchParentSize().clip(RoundedCornerShape(5.dp)), contentAlignment = Alignment.BottomCenter) {
            AnimatedVisibility(
                tilt.idle,
                enter = fadeIn(Motion.fade(Motion.SHORTCUT)) + slideInVertically(Motion.ease(Motion.SHORTCUT)) { it },
                exit = fadeOut(Motion.fade()) + slideOutVertically(Motion.ease(Motion.SHORTCUT)) { it },
            ) {
                Row(
                    Modifier.fillMaxWidth().background(Accent).clickable(onClick = onContinue).padding(vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.PlayArrow, null, Modifier.size(16.dp), tint = Color.White)
                    Text(" Continuar", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun NewBadge(badge: String, id: String, modifier: Modifier) {
    Text(
        badge, color = Canvas, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.popOnce(id, badge).clip(RoundedCornerShape(3.dp)).background(AccentLight).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun ReadingBar(progress: Float, modifier: Modifier) {
    val fraction by animateFloatAsState(progress.coerceIn(0f, 1f), Motion.ease(Motion.SCREEN), label = "Leitura")
    LinearProgressIndicator(
        progress = { fraction }, color = AccentLight, trackColor = Color.White.copy(alpha = .2f),
        modifier = modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, fontFamily = DisplayFace, fontSize = 20.sp, fontWeight = FontWeight.Black, modifier = modifier.padding(horizontal = 16.dp, vertical = 10.dp))
}

@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    val fill by animateColorAsState(if (selected) AccentLight else Surface2, label = "Filtro")
    val ink by animateColorAsState(if (selected) Canvas else Color(0xFFE1E6EF), label = "Texto do filtro")
    Text(
        text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ink,
        modifier = Modifier.semantics { this.selected = selected }.clip(RoundedCornerShape(8.dp))
            .background(fill).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** Executa [block] de novo sempre que o banco muda (ou as chaves mudam). `null` enquanto carrega. */
@Composable
fun <T> rememberQuery(vararg keys: Any?, block: suspend () -> T): T? {
    val app = androidx.compose.ui.platform.LocalContext.current.app
    val tick by app.db.changes.collectAsState()
    var value by remember(*keys) { mutableStateOf<T?>(null) }
    LaunchedEffect(tick, *keys) { value = runCatching { block() }.getOrNull() ?: value }
    return value
}

@Composable
fun EmptyState(title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Nori(Pose.SEARCH, Modifier.size(104.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, fontFamily = DisplayFace, fontWeight = FontWeight.Black, fontSize = 22.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text, color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            action()
        }
    }
}

fun Throwable.friendly(): String {
    val root = generateSequence(this) { it.cause }.last()
    return when (root) {
        is java.net.UnknownHostException -> "Sem conexão com a internet (ou o site está fora do ar)."
        is HttpException if root.code == 403 -> "O site recusou o acesso (erro 403). Abra o título no site pelo app ou procure outra fonte."
        is java.net.SocketTimeoutException -> "O site demorou demais para responder."
        else -> (message ?: root.message ?: root.javaClass.simpleName)
    }
}
