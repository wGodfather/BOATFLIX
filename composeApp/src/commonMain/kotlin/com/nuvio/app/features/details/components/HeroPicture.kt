package com.nuvio.app.features.details.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImagePainter
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.NuvioDesktopImageScaling
import com.nuvio.app.core.ui.rememberPictureInMemory
import kotlinx.coroutines.delay

/** A little longer than the image loader's own fade-in, so the old picture leaves when it is fully covered. */
private const val HERO_PICTURE_FADE_MS = 260L
private const val HERO_TITLE_FADE_MS = 200

internal data class HeroPicture(
    val url: String?,
    val painter: Painter,
    /** How it was drawn. The first picture can be an upright poster: it has to fill the frame. */
    val contentScale: ContentScale = ContentScale.Crop,
)

/**
 * The picture that has to stay under [url]: the one shown before it while [url] is still loading or fading in,
 * nothing once [url] itself is [settled].
 */
internal fun heroPictureUnderlay(url: String?, loaded: HeroPicture?, settled: HeroPicture?): HeroPicture? =
    loaded?.takeIf { it.url != url } ?: settled?.takeIf { it.url != url }

/**
 * The hero picture of a details page. While [url] loads, the picture shown before it stays in place, so the hero is
 * never empty: not in the frame after the click ([firstPicture]) and not when better artwork replaces the first one.
 */
@Composable
internal fun HeroPictureImage(
    url: String?,
    contentDescription: String?,
    firstPicture: Painter?,
    modifier: Modifier,
    alignment: Alignment,
    contentScale: ContentScale,
    onSuccess: (AsyncImagePainter.State.Success) -> Unit = {},
) {
    var loaded by remember { mutableStateOf<HeroPicture?>(null) }
    var settled by remember { mutableStateOf(firstPicture?.let { HeroPicture(url = null, painter = it) }) }
    LaunchedEffect(loaded) {
        val picture = loaded ?: return@LaunchedEffect
        delay(HERO_PICTURE_FADE_MS)
        settled = picture
    }

    Box(modifier) {
        heroPictureUnderlay(url = url, loaded = loaded, settled = settled)?.let { underlay ->
            Image(
                painter = underlay.painter,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                alignment = alignment,
                contentScale = underlay.contentScale,
            )
        }
        NuvioAsyncImage(
            model = url,
            contentDescription = contentDescription,
            modifier = Modifier.fillMaxSize(),
            alignment = alignment,
            contentScale = contentScale,
            desktopImageScaling = NuvioDesktopImageScaling.Disabled,
            onSuccess = { state ->
                loaded = HeroPicture(url = url, painter = state.painter, contentScale = contentScale)
                onSuccess(state)
            },
        )
    }
}

/**
 * The title of a hero: [text] until the logo is really there, then the logo. A logo that is still on its way must not
 * leave the page without a title. Both stand on the same bottom edge, so nothing else moves when they change places.
 */
@Composable
internal fun HeroTitle(
    logoUrl: String?,
    logoContentDescription: String,
    logoModifier: Modifier,
    logoAlignment: Alignment,
    alignment: Alignment,
    text: @Composable () -> Unit,
) {
    val logoInMemory = rememberPictureInMemory(listOf(logoUrl)) != null
    var logoShown by remember(logoUrl) { mutableStateOf(logoInMemory) }
    var logoFailed by remember(logoUrl) { mutableStateOf(false) }
    val textAlpha = animateFloatAsState(
        targetValue = if (logoShown) 0f else 1f,
        animationSpec = tween(HERO_TITLE_FADE_MS),
        label = "hero_title_text_alpha",
    )

    Box(contentAlignment = alignment) {
        if (!logoShown || textAlpha.value > 0f) {
            Box(Modifier.graphicsLayer { alpha = textAlpha.value }) { text() }
        }
        if (!logoUrl.isNullOrBlank() && !logoFailed) {
            NuvioAsyncImage(
                model = logoUrl,
                contentDescription = logoContentDescription,
                modifier = logoModifier,
                alignment = logoAlignment,
                contentScale = ContentScale.Fit,
                onSuccess = { logoShown = true },
                onError = {
                    logoShown = false
                    logoFailed = true
                },
            )
        }
    }
}
