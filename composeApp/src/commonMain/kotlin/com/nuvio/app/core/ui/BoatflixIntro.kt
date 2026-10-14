package com.nuvio.app.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import co.touchlab.kermit.Logger
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.imageResource
import org.jetbrains.compose.resources.stringResource
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.app_icon_original_transparent
import nuvio.composeapp.generated.resources.boatflix_intro_skip
import kotlin.math.roundToInt

// 2.55 s reveal + 80 ms hold + 180 ms fade matches the supplied 2.81 s sound.
internal const val BoatflixIntroDurationMillis = 2550

/** The shipped BOATFLIX emblem; a small image layer reveals light from left to right. */
@Composable
fun BoatflixIntro(onFinished: () -> Unit, modifier: Modifier = Modifier) {
    val logo = imageResource(Res.drawable.app_icon_original_transparent)
    val progress = remember { Animatable(0f) }
    val opacity = remember { Animatable(1f) }
    val finish = rememberUpdatedState(onFinished)
    val focus = remember { FocusRequester() }
    val sound = LocalIntroSoundPlayer.current ?: rememberPlatformIntroSoundPlayer()
    val audioReady = remember(sound) { CompletableDeferred<Unit>() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var finished by remember { mutableStateOf(false) }
    fun finishOnce() { if (!finished) { finished = true; sound.close(); finish.value() } }
    DisposableEffect(sound, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) sound.close()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); sound.close() }
    }
    LaunchedEffect(sound) {
        try {
            val wav = withContext(Dispatchers.Default) { Res.readBytes("files/boatflix_intro.wav") }
            sound.play(wav)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // An unavailable sound device must never block the launch animation.
            Logger.withTag("BoatflixIntroAudio").w { "Intro sound unavailable: ${error::class.simpleName}" }
        } finally {
            audioReady.complete(Unit)
        }
    }
    PlatformBackHandler(enabled = true) { finishOnce() }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        if ((coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f) {
            progress.snapTo(1f)
            delay(180)
        } else {
            // play() returns after playback starts. Count the reveal from that point so
            // resource loading or audio-device preparation cannot truncate the sound.
            // A stalled device must still allow the application to open.
            if (withTimeoutOrNull(1500) { audioReady.await() } == null) sound.close()
            progress.animateTo(1f, tween(BoatflixIntroDurationMillis, easing = LinearEasing))
            opacity.animateTo(0f, tween(180, delayMillis = 80))
        }
        finishOnce()
    }
    BoxWithConstraints(
        modifier.fillMaxSize().testTag("boatflix_intro")
            .graphicsLayer { alpha = opacity.value }
            .background(Color(0xFF060607))
            .focusRequester(focus)
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.key in listOf(Key.Enter, Key.DirectionCenter, Key.Escape, Key.Spacebar)) {
                    finishOnce(); true
                } else false
            }
            .focusable()
            .clickable(onClickLabel = stringResource(Res.string.boatflix_intro_skip)) { finishOnce() }
            .semantics { contentDescription = "BOATFLIX" },
        contentAlignment = Alignment.Center,
    ) {
        val logoSize = minOf(maxWidth * .55f, maxHeight * .58f, 320.dp)
        Box(Modifier.size(logoSize).testTag("boatflix_intro_emblem").drawWithCache {
            val target = IntSize(size.width.roundToInt(), size.height.roundToInt())
            val bounds = Rect(Offset.Zero, size)
            val layerPaint = Paint()
            val feather = size.width * .14f
            onDrawBehind {
                drawImage(logo, dstOffset = IntOffset.Zero, dstSize = target, alpha = .16f)
                // Layering confines the alpha mask to the emblem, not the screen background.
                drawIntoCanvas { it.saveLayer(bounds, layerPaint) }
                drawImage(logo, dstOffset = IntOffset.Zero, dstSize = target)
                val edge = progress.value * (size.width + feather * 2) - feather
                drawRect(Brush.horizontalGradient(listOf(Color.White, Color.Transparent), edge - feather, edge),
                    blendMode = BlendMode.DstIn)
                drawIntoCanvas { it.restore() }
            }
        })
        Text(stringResource(Res.string.boatflix_intro_skip), color = Color.White.copy(alpha = .5f),
            fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp))
    }
}
