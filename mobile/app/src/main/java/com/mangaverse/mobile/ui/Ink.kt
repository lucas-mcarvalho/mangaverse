package com.mangaverse.mobile.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas as Drawing
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.mobile.R

val DisplayFace = FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD))

@Composable
fun Masthead() {
    Text(
        buildAnnotatedString {
            append("MANGA")
            withStyle(SpanStyle(color = AccentLight)) { append("VERSE") }
        },
        fontFamily = DisplayFace, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic,
        fontSize = 24.sp, letterSpacing = (-.8).sp, maxLines = 1,
    )
}

/** Retícula e corte diagonal, com a área de texto à esquerda livre. */
fun Modifier.inkPanel(): Modifier = drawWithCache {
    val tint = AccentLight
    val w = size.width
    val h = size.height
    val cut = Path().apply {
        moveTo(w * .68f, 0f)
        lineTo(w, 0f)
        lineTo(w, h)
        lineTo(w * .51f, h)
        close()
    }
    val dots = Path().apply {
        val step = 7.dp.toPx()
        for (y in 0..(h / step).toInt()) {
            for (x in 0..(w * .45f / step).toInt()) {
                val center = Offset(w - (x + .5f * (y % 2)) * step, y * step)
                addOval(androidx.compose.ui.geometry.Rect(center, step * .18f * (1f - x * step / (w * .45f))))
            }
        }
    }
    onDrawBehind {
        drawPath(cut, tint.copy(.13f))
        drawPath(dots, tint.copy(.5f))
        drawLine(tint, Offset(w * .68f, 0f), Offset(w * .51f, h), 3.dp.toPx())
    }
}

@Composable
fun Modifier.coverTap(onClick: () -> Unit): Modifier {
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .96f else 1f, spring(.75f, 750f), label = "Toque na capa")
    return graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = touch, indication = ripple(), onClick = onClick)
}

enum class Pose { WAVE, POINT, SEARCH, READ }

@Composable
fun Nori(pose: Pose, modifier: Modifier) {
    val sheet = ImageBitmap.imageResource(R.drawable.nori)
    val side = sheet.width / 2
    Drawing(modifier) {
        drawImage(
            sheet, srcOffset = IntOffset(pose.ordinal % 2 * side, pose.ordinal / 2 * side),
            srcSize = IntSize(side, side), dstSize = IntSize(size.width.toInt(), size.height.toInt()),
        )
    }
}
