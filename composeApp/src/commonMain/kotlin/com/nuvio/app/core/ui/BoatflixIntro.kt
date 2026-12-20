package com.nuvio.app.core.ui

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.getDrawableResourceBytes
import org.jetbrains.compose.resources.rememberResourceEnvironment
import org.jetbrains.compose.resources.stringResource
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.app_icon_original_transparent
import nuvio.composeapp.generated.resources.boatflix_intro_skip
import kotlin.math.roundToInt

/** The shipped BOATFLIX emblem; a small image layer reveals light from left to right. */
@Composable
fun BoatflixIntro(onFinished: () -> Unit, modifier: Modifier = Modifier) {
    // The 1024 px emblem is decoded off the UI thread so it cannot delay the first frame; until it
    // is ready (well before the reveal edge reaches it) only the dark background shows.
    val logo = remember { mutableStateOf<ImageBitmap?>(null) }
    val resources = rememberResourceEnvironment()
    // Read only while drawing, so the running intro invalidates draw, never composition.
    val elapsedNanos = remember { mutableLongStateOf(0L) }
    val finish = rememberUpdatedState(onFinished)
    val focus = remember { FocusRequester() }
    val sound = LocalIntroSoundPlayer.current ?: rememberPlatformIntroSoundPlayer()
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
    LaunchedEffect(resources) {
        logo.value = withContext(Dispatchers.Default) {
            try {
                getDrawableResourceBytes(resources, Res.drawable.app_icon_original_transparent).decodeToImageBitmap()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Logger.withTag("BoatflixIntro").w { "Intro emblem unavailable: ${error::class.simpleName}" }
                null
            }
        }
    }
    LaunchedEffect(sound) {
        if ((coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f) {
            sound.close()
            return@LaunchedEffect
        }
        try {
            val wav = withContext(Dispatchers.Default) { Res.readBytes(IntroSoundResource) }
            sound.prepare(wav)
            // The animation never waits for the device. A sound that is ready soon joins in step
            // with the animation; one that is ready late is skipped rather than cut off at the end.
            val atMillis = elapsedNanos.longValue / 1_000_000L
            if (!finished && BoatflixIntroTiming.soundMayStart(atMillis)) {
                sound.start(atMillis)
            } else {
                Logger.withTag("BoatflixIntroAudio").i { "Intro sound skipped: device ready after $atMillis ms" }
                sound.close()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // An unavailable sound device must never block the launch animation.
            Logger.withTag("BoatflixIntroAudio").w { "Intro sound unavailable: ${error::class.simpleName}" }
            sound.close()
        }
    }
    PlatformBackHandler(enabled = true) { finishOnce() }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        if ((coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f) {
            elapsedNanos.longValue = BoatflixIntroTiming.RevealMillis * 1_000_000L
            delay(BoatflixIntroTiming.ReducedMotionMillis)
        } else {
            // Driven by rendered frames from the first one, so a late first frame starts the
            // reveal late instead of skipping into it, and a stalled frame pauses it briefly.
            var lastFrame = withFrameNanos { it }
            while (!BoatflixIntroTiming.isFinished(elapsedNanos.longValue)) {
                val frame = withFrameNanos { it }
                elapsedNanos.longValue = BoatflixIntroTiming.advance(elapsedNanos.longValue, frame - lastFrame)
                lastFrame = frame
            }
        }
        finishOnce()
    }
    BoxWithConstraints(
        modifier.fillMaxSize().testTag("boatflix_intro")
            .graphicsLayer { alpha = BoatflixIntroTiming.opacity(elapsedNanos.longValue) }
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
                val image = logo.value
                if (image != null) {
                    drawImage(image, dstOffset = IntOffset.Zero, dstSize = target, alpha = .16f)
                    // Layering confines the alpha mask to the emblem, not the screen background.
                    drawIntoCanvas { it.saveLayer(bounds, layerPaint) }
                    drawImage(image, dstOffset = IntOffset.Zero, dstSize = target)
                    val progress = BoatflixIntroTiming.revealProgress(elapsedNanos.longValue)
                    val edge = progress * (size.width + feather * 2) - feather
                    drawRect(Brush.horizontalGradient(listOf(Color.White, Color.Transparent), edge - feather, edge),
                        blendMode = BlendMode.DstIn)
                    drawIntoCanvas { it.restore() }
                }
            }
        })
        Text(stringResource(Res.string.boatflix_intro_skip), color = Color.White.copy(alpha = .5f),
            fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp))
    }
}
