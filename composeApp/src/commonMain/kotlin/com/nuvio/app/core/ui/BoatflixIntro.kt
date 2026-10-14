package com.nuvio.app.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.boatflix_intro_skip

internal const val BoatflixIntroDurationMillis = 2400
private val IntroGold = Color(0xFFE9BE63)

/** A finite, local vector sequence. Animated reads only invalidate draw/layers. */
@Composable
fun BoatflixIntro(onFinished: () -> Unit, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(0f) }
    val finish = rememberUpdatedState(onFinished)
    val focus = remember { FocusRequester() }
    val textMeasurer = rememberTextMeasurer(cacheSize = 2)
    PlatformBackHandler(enabled = true) { finish.value() }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        if ((coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f) {
            progress.snapTo(0.65f)
            delay(180)
        } else {
            progress.animateTo(1f, tween(BoatflixIntroDurationMillis, easing = LinearEasing))
        }
        finish.value()
    }
    Box(
        modifier = modifier.fillMaxSize()
            .testTag("boatflix_intro")
            .graphicsLayer { alpha = 1f - introPhase(progress.value, 0.86f, 1f) }
            .background(Color(0xFF050608))
            .focusRequester(focus)
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.key in listOf(Key.Enter, Key.DirectionCenter, Key.Escape, Key.Spacebar)) {
                    finish.value(); true
                } else false
            }
            .focusable()
            .clickable(onClickLabel = stringResource(Res.string.boatflix_intro_skip)) { finish.value() }
            .semantics { contentDescription = "BOATFLIX" }
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val fontSize = (size.width / (9.8f * density * fontScale)).coerceIn(26f, 92f).sp
                val title = textMeasurer.measure("BOATFLIX", TextStyle(
                    fontSize = fontSize, fontWeight = FontWeight.Black, letterSpacing = 3.sp,
                ))
                val origin = Offset((size.width - title.size.width) / 2f, (size.height - title.size.height) / 2f)
                val titleBrush = Brush.verticalGradient(listOf(Color(0xFFFFF1CE), IntroGold, Color(0xFFB57B28)), 0f, title.size.height.toFloat())
                val glow = Brush.radialGradient(listOf(IntroGold.copy(alpha = 0.13f), Color.Transparent), center, size.minDimension * 0.65f)
                val emblemY = origin.y - 46.dp.toPx()
                val unit = 1.dp.toPx()
                val sails = listOf(
                    Path().apply {
                        moveTo(center.x - 4 * unit, emblemY - 28 * unit)
                        lineTo(center.x - 27 * unit, emblemY + 13 * unit)
                        lineTo(center.x - 4 * unit, emblemY + 13 * unit)
                        close()
                    },
                    Path().apply {
                        moveTo(center.x + 4 * unit, emblemY - 20 * unit)
                        lineTo(center.x + 25 * unit, emblemY + 13 * unit)
                        lineTo(center.x + 4 * unit, emblemY + 13 * unit)
                        close()
                    },
                    Path().apply {
                        moveTo(center.x, emblemY - 32 * unit)
                        lineTo(center.x, emblemY + 21 * unit)
                        moveTo(center.x - 34 * unit, emblemY + 20 * unit)
                        cubicTo(center.x - 18 * unit, emblemY + 37 * unit, center.x + 18 * unit, emblemY + 37 * unit, center.x + 34 * unit, emblemY + 20 * unit)
                    },
                )
                onDrawBehind {
                    val p = progress.value
                    val reveal = introPhase(p, 0.12f, 0.53f)
                    drawRect(glow, alpha = introPhase(p, 0f, 0.35f))
                    sails.forEachIndexed { index, sail ->
                        drawPath(sail, IntroGold, alpha = introPhase(p, index * 0.035f, 0.25f) * (1f - introPhase(p, 0.56f, 0.8f)), style = Stroke(2.dp.toPx()))
                    }
                    val half = title.size.width * reveal / 2f
                    clipRect(center.x - half, origin.y, center.x + half, origin.y + title.size.height) {
                        drawText(title, brush = titleBrush, topLeft = origin, alpha = reveal)
                    }
                    if (p > 0.45f && p < 0.83f) {
                        val x = origin.x - title.size.width * 0.15f + title.size.width * 1.3f * introPhase(p, 0.45f, 0.83f)
                        clipRect(x, origin.y, x + title.size.width * 0.065f, origin.y + title.size.height) {
                            drawText(title, color = Color.White, topLeft = origin, alpha = 0.45f)
                        }
                    }
                    val lineWidth = title.size.width * 0.4f * reveal
                    val y = origin.y + title.size.height + 14.dp.toPx()
                    drawLine(IntroGold.copy(alpha = 0.55f * reveal), Offset(center.x - lineWidth / 2f, y), Offset(center.x + lineWidth / 2f, y), 1.dp.toPx())
                }
            },
    ) {
        Text(stringResource(Res.string.boatflix_intro_skip), color = Color.White.copy(alpha = 0.55f),
            fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp))
    }
}

private fun introPhase(value: Float, start: Float, end: Float): Float =
    ((value - start) / (end - start)).coerceIn(0f, 1f)
