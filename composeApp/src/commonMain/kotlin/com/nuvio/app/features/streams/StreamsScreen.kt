package com.nuvio.app.features.streams

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.SearchOff
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.nuvio.app.core.ui.TvMode
import com.nuvio.app.core.ui.LocalTvFocusMemory
import com.nuvio.app.core.ui.tvFocusMemory
import com.nuvio.app.core.ui.tvInitialFocus
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.core.ui.desktopPageHorizontalPaddingForWidth
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioDesktopVerticalScrollbar
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.downloadSourceKey
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import com.nuvio.app.core.ui.NuvioAsyncImage as AsyncImage
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.debrid.toastMessage
import com.nuvio.app.features.details.MetaScreenBackgroundMode
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.isDesktop
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.core.ui.tvFocusIndicationOrNull

// ---------------------------------------------------------------------------
// Streams Screen
// ---------------------------------------------------------------------------

@Composable
fun StreamsScreen(
    type: String,
    videoId: String,
    parentMetaId: String,
    parentMetaType: String,
    title: String,
    logo: String? = null,
    poster: String? = null,
    background: String? = null,
    seasonNumber: Int? = null,
    episodeNumber: Int? = null,
    episodeTitle: String? = null,
    episodeThumbnail: String? = null,
    resumePositionMs: Long? = null,
    resumeProgressFraction: Float? = null,
    manualSelection: Boolean = false,
    startFromBeginning: Boolean = false,
    showLoadingScreen: Boolean = false,
    onStreamSelected: (stream: StreamItem, resumePositionMs: Long?, resumeProgressFraction: Float?) -> Unit = { _, _, _ -> },
    onStreamActionOpen: (
        stream: StreamItem,
        openExternally: Boolean,
        resumePositionMs: Long?,
        resumeProgressFraction: Float?,
    ) -> Unit = { _, _, _, _ -> },
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by StreamsRepository.uiState.collectAsStateWithLifecycle()
    val streamDisplaySettings by remember {
        StreamBadgeSettingsRepository.ensureLoaded()
        StreamBadgeSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val playerSettings by remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val debridSettings by remember {
        DebridSettingsRepository.ensureLoaded()
        DebridSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchProgressUiState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val metaScreenSettings by remember {
        MetaScreenSettingsRepository.ensureLoaded()
        MetaScreenSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val dominantColorEnabled = isDesktop &&
        metaScreenSettings.backgroundMode == MetaScreenBackgroundMode.DominantColor
    remember {
        if (AppFeaturePolicy.downloadsEnabled) {
            DownloadsRepository.ensureLoaded()
        }
    }
    val isEpisode = seasonNumber != null && episodeNumber != null
    val clipboardManager = LocalClipboardManager.current
    val streamLinkCopiedText = stringResource(Res.string.streams_link_copied)
    val noDirectStreamLinkText = stringResource(Res.string.streams_no_direct_link)
    var streamActionsTarget by remember(videoId) { mutableStateOf<StreamActionsTarget?>(null) }
    val downloadScope = rememberCoroutineScope()
    var preferredFilterApplied by remember(videoId) { mutableStateOf(false) }
    // The provider chip chosen from saved progress, not by the user; dropped again if it ends up empty.
    var autoSelectedFilter by remember(videoId) { mutableStateOf<String?>(null) }
    val episodeProgress = watchProgressUiState.progressForVideo(
        videoId = videoId,
        parentMetaId = parentMetaId,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
    )
    val storedProgress = if (startFromBeginning) {
        null
    } else {
        episodeProgress
    }
    val resumeState = resolveStreamResumeState(
        progress = episodeProgress,
        initialPositionMs = resumePositionMs,
        initialProgressFraction = resumeProgressFraction,
        startFromBeginning = startFromBeginning,
    )
    val effectiveResumePositionMs = resumeState.positionMs
    val effectiveResumeProgressFraction = resumeState.progressFraction

    LaunchedEffect(type, videoId, seasonNumber, episodeNumber, manualSelection) {
        StreamsRepository.load(
            type = type,
            videoId = videoId,
            parentMetaId = parentMetaId,
            season = seasonNumber,
            episode = episodeNumber,
            manualSelection = manualSelection,
            title = title,
            parentMetaType = parentMetaType,
        )
    }

    LaunchedEffect(uiState.groups, storedProgress?.providerAddonId, preferredFilterApplied) {
        if (preferredFilterApplied) return@LaunchedEffect
        val preferredAddonId = storedProgress?.providerAddonId ?: return@LaunchedEffect
        if (uiState.groups.any { it.addonId == preferredAddonId }) {
            StreamsRepository.selectFilter(preferredAddonId)
            autoSelectedFilter = preferredAddonId
            preferredFilterApplied = true
        }
    }

    LaunchedEffect(uiState.groups, uiState.selectedFilter, uiState.isAnyLoading, autoSelectedFilter) {
        if (
            shouldFallBackToAllProviders(
                groups = uiState.groups,
                selectedFilter = uiState.selectedFilter,
                preselectedFilter = autoSelectedFilter,
                isAnyLoading = uiState.isAnyLoading,
                thresholds = uiState.listingThresholds,
            )
        ) {
            StreamsRepository.selectFilter(null)
            autoSelectedFilter = null
        }
    }

    val heroArtwork = if (isEpisode) {
        episodeThumbnail ?: background ?: poster
    } else {
        background ?: poster
    }
    val isEpisodeWatched = episodeProgress?.isEffectivelyCompleted == true || watchedItemKeys(
        type = parentMetaType,
        id = parentMetaId,
        season = seasonNumber,
        episode = episodeNumber,
    ).any(watchedUiState.watchedKeys::contains)
    val blurEpisodeThumbnail = metaScreenSettings.blurUnwatchedEpisodes &&
        isEpisode &&
        !isEpisodeWatched &&
        !episodeThumbnail.isNullOrBlank()
    val reloadStreams: () -> Unit = {
        StreamsRepository.reload(
            type = type,
            videoId = videoId,
            parentMetaId = parentMetaId,
            season = seasonNumber,
            episode = episodeNumber,
            manualSelection = manualSelection,
            title = title,
            parentMetaType = parentMetaType,
        )
    }

    val downloadsState by DownloadsRepository.uiState.collectAsStateWithLifecycle()
    var preparingDownload by remember(videoId) { mutableStateOf<String?>(null) }
    var preparationJob by remember(videoId) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var preparationGeneration by remember(videoId) { mutableStateOf(0L) }
    val existingDownload = downloadsState.items.firstOrNull {
        it.parentMetaId == parentMetaId && it.seasonNumber == seasonNumber && it.episodeNumber == episodeNumber
    }
    val inLibraryText = stringResource(Res.string.streams_download_in_library)
    val unsupportedDownloadText = stringResource(Res.string.downloads_enqueue_unsupported_format)
    val requestDownload: (StreamItem) -> Unit = { stream ->
        val existing = DownloadsRepository.uiState.value.items.any {
            it.parentMetaId == parentMetaId && it.seasonNumber == seasonNumber && it.episodeNumber == episodeNumber
        }
        when {
            existing -> NuvioToastController.show(inLibraryText)
            preparingDownload != null -> Unit
            !stream.supportsDownloadButton() -> NuvioToastController.show(unsupportedDownloadText)
            else -> {
                preparingDownload = stream.downloadSourceKey()
                val generation = ++preparationGeneration
                preparationJob = downloadScope.launch {
                    try {
                        val resolvedStream = if (DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream)) {
                            when (val result = DirectDebridPlaybackResolver.resolveToPlayableStream(stream, seasonNumber, episodeNumber)) {
                                is DirectDebridPlayableResult.Success -> result.stream
                                else -> {
                                    result.toastMessage()?.let(NuvioToastController::show)
                                    return@launch
                                }
                            }
                        } else stream
                        if (!resolvedStream.supportsDownloadButton()) {
                            NuvioToastController.show(unsupportedDownloadText)
                            return@launch
                        }
                        // Never replace a completed file or restart an active transfer from a source-row tap.
                        if (DownloadsRepository.uiState.value.items.any {
                            it.parentMetaId == parentMetaId && it.seasonNumber == seasonNumber && it.episodeNumber == episodeNumber
                        }) {
                            NuvioToastController.show(inLibraryText)
                            return@launch
                        }
                        val result = DownloadsRepository.enqueueFromStream(
                            contentType = type, videoId = videoId, parentMetaId = parentMetaId,
                            parentMetaType = parentMetaType, title = title, logo = logo, poster = poster,
                            background = background, seasonNumber = seasonNumber, episodeNumber = episodeNumber,
                            episodeTitle = episodeTitle, episodeThumbnail = episodeThumbnail, stream = resolvedStream,
                            originalSource = stream,
                        )
                        NuvioToastController.show(result.toastMessage())
                    } catch (error: kotlinx.coroutines.CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        NuvioToastController.show(unsupportedDownloadText)
                    } finally {
                        if (preparationGeneration == generation) preparingDownload = null
                    }
                }
            }
        }
    }

    if (showLoadingScreen) return

    CompositionLocalProvider(
        LocalStreamEpisodeContext provides if (seasonNumber != null && episodeNumber != null)
            StreamEpisodeContext(title, seasonNumber, episodeNumber) else null,
        LocalStreamDownloadAction provides if (AppFeaturePolicy.downloadsEnabled) {
        StreamDownloadAction(requestDownload, preparingDownload, existingDownload,
            onCancelPreparation = { preparationGeneration++; preparationJob?.cancel(); preparingDownload = null })
    } else null) {

        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            val isTabletLayout = maxWidth >= 768.dp

            if (isTabletLayout) {
                TabletStreamsLayout(
                    isEpisode = isEpisode,
                    title = title,
                    logo = logo,
                    poster = poster,
                    background = background,
                    episodeThumbnail = episodeThumbnail,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    episodeTitle = episodeTitle,
                    uiState = uiState,
                    debridEnabled = debridSettings.canResolvePlayableLinks,
                    appendInstantServiceToDefaultName = debridSettings.canResolvePlayableLinks && !debridSettings.hasCustomStreamFormatting,
                    resumePositionMs = effectiveResumePositionMs,
                    resumeProgressFraction = effectiveResumeProgressFraction,
                    dominantColorEnabled = dominantColorEnabled,
                    onStreamSelected = { stream, positionMs, progressFraction ->
                        onStreamSelected(stream, positionMs, progressFraction)
                    },
                    onStreamLongPress = { stream ->
                        streamActionsTarget = StreamActionsTarget(stream = stream)
                    },
                    onStreamSecondaryClick = { stream, position ->
                        streamActionsTarget = StreamActionsTarget(stream = stream, anchorInRoot = position)
                    },
                    onRefresh = reloadStreams,
                )
            } else {
                MobileStreamsLayout(
                    isEpisode = isEpisode,
                    backgroundMode = streamDisplaySettings.backgroundMode,
                    title = title,
                    logo = logo,
                    heroArtwork = heroArtwork,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    episodeTitle = episodeTitle,
                    blurEpisodeThumbnail = blurEpisodeThumbnail,
                    uiState = uiState,
                    debridEnabled = debridSettings.canResolvePlayableLinks,
                    appendInstantServiceToDefaultName = debridSettings.canResolvePlayableLinks && !debridSettings.hasCustomStreamFormatting,
                    resumePositionMs = effectiveResumePositionMs,
                    resumeProgressFraction = effectiveResumeProgressFraction,
                    onStreamSelected = { stream, positionMs, progressFraction ->
                        onStreamSelected(stream, positionMs, progressFraction)
                    },
                    onStreamLongPress = { stream ->
                        streamActionsTarget = StreamActionsTarget(stream = stream)
                    },
                    onStreamSecondaryClick = { stream, position ->
                        streamActionsTarget = StreamActionsTarget(stream = stream, anchorInRoot = position)
                    },
                    onRefresh = reloadStreams,
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .padding(
                        start = if (isDesktop) desktopPageHorizontalPaddingForWidth(maxWidth.value) else 12.dp,
                        top = if (isDesktop) 32.dp else 8.dp,
                    ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NuvioBackButton(
                    onClick = onBack,
                    modifier = if (isDesktop) Modifier else Modifier.size(40.dp),
                    containerColor = if (isDesktop) {
                        Color.Black.copy(alpha = 0.34f)
                    } else {
                        MaterialTheme.colorScheme.background.copy(alpha = 0.45f)
                    },
                    showContainerOnDesktop = true,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    buttonSize = if (isDesktop) 48.dp else 40.dp,
                    iconSize = if (isDesktop) 24.dp else 20.dp,
                )

            }


            StreamActionsHost(
                target = streamActionsTarget,
                useDesktopContextMenu = isDesktop,
                externalPlayerSupported = AppFeaturePolicy.externalPlayerSupported,
                externalPlayerEnabled = AppFeaturePolicy.externalPlayerSupported && playerSettings.externalPlayerEnabled,
                showDownloadAction = AppFeaturePolicy.downloadsEnabled,
                onDismiss = { streamActionsTarget = null },
                onCopyLink = { stream ->
                    val directUrl = stream.playableDirectUrl
                        ?: stream.torrentMagnetUri
                        ?: stream.p2pInfoHash?.let { "magnet:?xt=urn:btih:$it" }
                        ?: stream.externalOpenUrl
                    if (!directUrl.isNullOrBlank()) {
                        clipboardManager.setText(AnnotatedString(directUrl))
                        NuvioToastController.show(streamLinkCopiedText)
                    } else if (DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream)) {
                        downloadScope.launch {
                            val resolved = DirectDebridPlaybackResolver.resolveToPlayableStream(
                                stream = stream,
                                season = seasonNumber,
                                episode = episodeNumber,
                            )
                            when (resolved) {
                                is DirectDebridPlayableResult.Success -> {
                                    val resolvedUrl = resolved.stream.playableDirectUrl
                                    if (!resolvedUrl.isNullOrBlank()) {
                                        clipboardManager.setText(AnnotatedString(resolvedUrl))
                                        NuvioToastController.show(streamLinkCopiedText)
                                    } else {
                                        NuvioToastController.show(noDirectStreamLinkText)
                                    }
                                }
                                else -> {
                                    val message = resolved.toastMessage()
                                    if (message != null) {
                                        NuvioToastController.show(message)
                                    }
                                }
                            }
                        }
                    } else {
                        NuvioToastController.show(noDirectStreamLinkText)
                    }
                },
                onDownload = requestDownload,
                onOpen = { stream, openExternally ->
                    onStreamActionOpen(
                        stream,
                        openExternally,
                        effectiveResumePositionMs,
                        effectiveResumeProgressFraction,
                    )
                },
            )
        }
    }
}

@Composable
private fun MobileStreamsLayout(
    isEpisode: Boolean,
    backgroundMode: StreamBackgroundMode,
    title: String,
    logo: String?,
    heroArtwork: String?,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
    blurEpisodeThumbnail: Boolean,
    uiState: StreamsUiState,
    debridEnabled: Boolean,
    appendInstantServiceToDefaultName: Boolean,
    resumePositionMs: Long?,
    resumeProgressFraction: Float?,
    onStreamSelected: (stream: StreamItem, resumePositionMs: Long?, resumeProgressFraction: Float?) -> Unit,
    onStreamLongPress: (StreamItem) -> Unit,
    onStreamSecondaryClick: (StreamItem, Offset) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        if (backgroundMode == StreamBackgroundMode.Cinematic && heroArtwork != null) {
            AsyncImage(
                model = heroArtwork,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(22.dp),
                contentScale = ContentScale.Crop,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (isEpisode) 0.9f else 0.82f)),
            )
        }

        val streamBlendColor = MaterialTheme.colorScheme.background

        Column(modifier = Modifier.fillMaxSize()) {
            if (isEpisode && seasonNumber != null && episodeNumber != null) {
                EpisodeHeroBlock(
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    episodeTitle = episodeTitle ?: title,
                    thumbnail = heroArtwork,
                    blurred = blurEpisodeThumbnail,
                    showTitle = title,
                )
            } else {
                MovieHeroBlock(
                    title = title,
                    logo = logo,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                if (isEpisode && backgroundMode == StreamBackgroundMode.Cinematic) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(132.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        streamBlendColor.copy(alpha = 0.98f),
                                        streamBlendColor.copy(alpha = 0.84f),
                                        streamBlendColor.copy(alpha = 0.52f),
                                        Color.Transparent,
                                    ),
                                ),
                            ),
                    )
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    if ((resumePositionMs != null && resumePositionMs > 0L) || (resumeProgressFraction != null && resumeProgressFraction > 0f)) {
                        ResumeBanner(
                            positionMs = resumePositionMs,
                            progressFraction = resumeProgressFraction,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                    ProviderFilterRow(
                        groups = uiState.groups,
                        selectedFilter = uiState.selectedFilter,
                        onFilterSelected = { addonId -> StreamsRepository.selectFilter(addonId) },
                        onRefresh = onRefresh,
                    )

                    StreamList(
                        uiState = uiState,
                        debridEnabled = debridEnabled,
                        appendInstantServiceToDefaultName = appendInstantServiceToDefaultName,
                        onStreamSelected = onStreamSelected,
                        onStreamLongPress = onStreamLongPress,
                        onStreamSecondaryClick = onStreamSecondaryClick,
                        resumePositionMs = resumePositionMs,
                        resumeProgressFraction = resumeProgressFraction,
                        onRetry = onRefresh,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

internal data class StreamResumeState(
    val positionMs: Long? = null,
    val progressFraction: Float? = null,
)

internal fun resolveStreamResumeState(
    progress: WatchProgressEntry?,
    initialPositionMs: Long?,
    initialProgressFraction: Float?,
    startFromBeginning: Boolean,
): StreamResumeState {
    if (startFromBeginning || progress?.isResumable == false) return StreamResumeState()
    val fraction = (if (progress != null) progress.progressPercent?.div(100f) else initialProgressFraction)
        ?.takeIf { it > 0f }?.coerceIn(0f, 1f)
    val position = if (fraction != null) null
        else (progress?.lastPositionMs ?: initialPositionMs)?.takeIf { it > 0L }
    return StreamResumeState(positionMs = position, progressFraction = fraction)
}

/**
 * Start for launches that skip the stream picker (stream autoplay, a reused link, a downloaded file):
 * the picker's rule applied to the saved progress of the item, so a row with only a percent (progress
 * made on another device via Trakt) is not dropped and a start-over request is still honoured.
 */
internal fun resolveLaunchResumeState(
    videoId: String,
    parentMetaId: String?,
    seasonNumber: Int?,
    episodeNumber: Int?,
    requestedPositionMs: Long?,
    requestedProgressFraction: Float?,
    startFromBeginning: Boolean,
    savedProgress: (videoId: String, parentMetaId: String?, seasonNumber: Int?, episodeNumber: Int?) -> WatchProgressEntry? =
        WatchProgressRepository::progressForVideo,
): StreamResumeState = resolveStreamResumeState(
    progress = if (startFromBeginning) null else savedProgress(videoId, parentMetaId, seasonNumber, episodeNumber),
    initialPositionMs = requestedPositionMs,
    initialProgressFraction = requestedProgressFraction,
    startFromBeginning = startFromBeginning,
)

@Composable
internal fun ResumeBanner(
    positionMs: Long?,
    progressFraction: Float? = null,
    modifier: Modifier = Modifier,
) {
    val resumeText = when {
        progressFraction != null && progressFraction > 0f -> stringResource(
            Res.string.streams_resume_from_percent,
            (progressFraction * 100f).roundToInt(),
        )
        positionMs != null && positionMs > 0L -> stringResource(
            Res.string.streams_resume_from_time,
            positionMs.toPlaybackClock(),
        )
        else -> null
    } ?: return

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = resumeText,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

// ---------------------------------------------------------------------------
// Movie Hero
// ---------------------------------------------------------------------------

@Composable
private fun MovieHeroBlock(
    title: String,
    logo: String?,
    modifier: Modifier = Modifier,
) {
    var logoLoadError by remember(logo) { mutableStateOf(false) }
    val logoUrl = logo?.takeIf { it.isNotBlank() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(140.dp)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
        contentAlignment = Alignment.Center,
    ) {
        if (logoUrl != null && !logoLoadError) {
            AsyncImage(
                model = logoUrl,
                contentDescription = title,
                modifier = Modifier
                    .height(80.dp)
                    .fillMaxWidth(0.85f),
                contentScale = ContentScale.Fit,
                onError = { logoLoadError = true },
            )
        } else {
            Text(
                text = title,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.5).sp,
                ),
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Episode Hero
// ---------------------------------------------------------------------------

@Composable
private fun EpisodeHeroBlock(
    seasonNumber: Int,
    episodeNumber: Int,
    episodeTitle: String,
    thumbnail: String?,
    blurred: Boolean,
    showTitle: String,
    modifier: Modifier = Modifier,
) {
    val heroBlendColor = MaterialTheme.colorScheme.background

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(220.dp),
    ) {
        // Thumbnail image
        if (thumbnail != null) {
            AsyncImage(
                model = thumbnail,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (blurred) Modifier.blur(18.dp) else Modifier),
                contentScale = ContentScale.Crop,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.1f)),
        )

        // Gradient overlay bottom-up
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.58f to Color.Transparent,
                            0.8f to Color.Black.copy(alpha = 0.42f),
                            0.93f to heroBlendColor.copy(alpha = 0.84f),
                            1.0f to heroBlendColor,
                        ),
                        startY = 0f,
                        endY = Float.POSITIVE_INFINITY,
                    ),
                ),
        )

        // Safe-area push-down for status bar, then content pinned to bottom
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.Bottom,
        ) {
            // Episode label
            Text(
                text = stringResource(Res.string.streams_episode_badge, seasonNumber, episodeNumber),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(2.dp))
            // Episode title
            Text(
                text = episodeTitle,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            // Show title
            Text(
                text = showTitle,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Stream List
// ---------------------------------------------------------------------------

private const val STREAM_CONTENT_TYPE_LOADING = "streams_loading"
private const val STREAM_CONTENT_TYPE_EMPTY = "streams_empty"
private const val STREAM_CONTENT_TYPE_SECTION_HEADER = "streams_section_header"
private const val STREAM_CONTENT_TYPE_SOURCE_HEADER = "streams_source_header"
private const val STREAM_CONTENT_TYPE_STREAM = "streams_stream"
private const val STREAM_CONTENT_TYPE_FOOTER_LOADING = "streams_footer_loading"
private const val STREAM_CONTENT_TYPE_BOTTOM_SPACER = "streams_bottom_spacer"
private const val STREAM_CONTENT_TYPE_QUALITY_FILTERED = "streams_quality_filtered"
private const val STREAM_CONTENT_TYPE_FAILED_ADDONS = "streams_failed_addons"
private const val QUALITY_FILTERED_SECTION_ID = "quality-filtered-sources"

private data class StreamSectionRenderModel(
    val sectionKey: String,
    val group: AddonStreamGroup,
    val sources: List<StreamSourceRenderModel>,
    val showSourceHeaders: Boolean,
)

private data class StreamSourceRenderModel(
    val sourceKey: String,
    val sourceName: String,
    val streams: List<StreamCardRenderModel>,
)

private data class StreamCardRenderModel(
    val lazyKey: String,
    val stream: StreamItem,
)

@Composable
internal fun StreamList(
    uiState: StreamsUiState,
    debridEnabled: Boolean,
    appendInstantServiceToDefaultName: Boolean,
    onStreamSelected: (stream: StreamItem, resumePositionMs: Long?, resumeProgressFraction: Float?) -> Unit,
    onStreamLongPress: (StreamItem) -> Unit,
    onStreamSecondaryClick: (StreamItem, Offset) -> Unit,
    resumePositionMs: Long?,
    resumeProgressFraction: Float?,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    val filteredGroups = uiState.filteredGroups
    val failedAddonNames = remember(uiState.groups) { uiState.groups.failedAddonNames() }
    val revealedStreams = uiState.selectedRevealedStreams
    val hasGroups = filteredGroups.isNotEmpty()
    val hasAnyStreams = filteredGroups.any { it.streams.isNotEmpty() } || revealedStreams.isNotEmpty()
    val anyLoading = filteredGroups.any { it.isLoading }
    val torrentSourcesText = stringResource(Res.string.streams_torrent_sources)
    val directSourcesText = stringResource(Res.string.streams_direct_sources)
    // "Below the quality filters" is not true for a source the debrid service does not have ready.
    val hidesUncached = uiState.filteredStreams.any { it.reason == StreamFilterReason.NotCached }
    val qualityFilteredSectionText = stringResource(
        if (hidesUncached) Res.string.v151_sources_hidden_section else Res.string.streams_quality_filtered_section,
    )
    val listingThresholds = uiState.listingThresholds
    val ranking = uiState.ranking
    // Part of the order, and may be answered after the first sources are listed.
    val deviceDecoders = ranking.deviceDecoders?.collectAsStateWithLifecycle()?.value
    val listedStreams = remember(filteredGroups, revealedStreams, listingThresholds) {
        filteredGroups.flatMap { it.streams }
            .filter { StreamListingPolicy.rejectionAfterVerification(it, listingThresholds) == null } + revealedStreams
    }
    val quickFilters = remember(listedStreams, ranking.preferredLanguage) { quickFiltersFor(listedStreams, ranking.preferredLanguage) }
    var chosenQuickFilter by remember(uiState.requestToken) { mutableStateOf<StreamQuickFilter?>(null) }
    val quickFilter = chosenQuickFilter?.takeIf { it in quickFilters }
    LaunchedEffect(uiState.qualityFilterReveal) {
        // "Show" asks for the hidden sources; a quick filter would hide them again at once.
        if (uiState.qualityFilterReveal == QualityFilterReveal.Revealed) chosenQuickFilter = null
    }
    // The mark tells sources apart, so it is left out when all of them, or none, are of that release.
    val lastReleaseGroup = remember(listedStreams, ranking.lastReleaseGroup) {
        ranking.lastReleaseGroup.takeIf { group -> listedStreams.count { it.isSameReleaseAs(group) } in 1 until listedStreams.size }
    }
    val streamSections = remember(
        filteredGroups, torrentSourcesText, directSourcesText, listingThresholds, ranking, revealedStreams, qualityFilteredSectionText,
        deviceDecoders, quickFilter,
    ) {
        fun List<StreamItem>.narrowed() = if (quickFilter == null) this else filter { it.matches(quickFilter, ranking.preferredLanguage) }
        buildStreamSectionRenderModels(
            filteredGroups.map { it.copy(streams = it.streams.narrowed()) }, torrentSourcesText, directSourcesText, listingThresholds,
            ranking, revealedStreams.narrowed(), qualityFilteredSectionText,
        )
    }
    val qualityFilteredCount = uiState.filteredStreams.qualityThresholdCount()
    // TV: nothing on this screen asks for focus, so move it to the first stream card once it is laid out.
    val tvFirstStreamFocus = remember { FocusRequester() }
    val tvFirstStreamKey = if (TvMode.isTv) streamSections.firstOrNull()?.sources?.firstOrNull()?.streams?.firstOrNull()?.lazyKey else null
    var tvInitialFocusDone by remember { mutableStateOf(false) }
    val tvFocusMemory = LocalTvFocusMemory.current
    // Back from the player, the source that was opened takes the focus itself; true when it did.
    suspend fun openedSourceTookFocus(): Boolean {
        while (tvFocusMemory?.restorePending == true) withFrameNanos { }
        return tvFocusMemory?.restored == true
    }
    LaunchedEffect(tvFirstStreamKey) {
        if (tvFirstStreamKey != null && !tvInitialFocusDone) {
            withFrameNanos { } // wait until the item is laid out and attached
            tvInitialFocusDone = openedSourceTookFocus() || runCatching { tvFirstStreamFocus.requestFocus() }.isSuccess
        }
    }
    // TV: the focused "Show" control disappears once the sources are revealed; hand focus to the first of them.
    val tvRevealedFocus = remember { FocusRequester() }
    val tvFirstRevealedKey = if (TvMode.isTv) {
        streamSections.firstOrNull { it.group.addonId == QUALITY_FILTERED_SECTION_ID }
            ?.sources?.firstOrNull()?.streams?.firstOrNull()?.lazyKey
    } else null
    var tvRevealedFocusDone by remember { mutableStateOf(false) }
    val tvRevealedBefore = remember { tvFirstRevealedKey != null }
    LaunchedEffect(tvFirstRevealedKey) {
        if (tvFirstRevealedKey != null && !tvRevealedFocusDone) {
            withFrameNanos { }
            tvRevealedFocusDone = (tvRevealedBefore && openedSourceTookFocus()) || runCatching { tvRevealedFocus.requestFocus() }.isSuccess
        }
    }
    val torrentNotSupportedText = stringResource(Res.string.streams_torrent_not_supported)
    val listState = rememberLazyListState()
    val listScope = rememberCoroutineScope()
    val fetchingText = stringResource(Res.string.streams_fetching)
    val findingStreamsText = stringResource(Res.string.streams_finding_streams)
    val checkingMoreAddonsText = stringResource(Res.string.streams_checking_more_addons)
    val formatStreamSize = rememberStreamSizeLabelFormat()
    val streamBadgeSettings by remember {
        StreamBadgeSettingsRepository.ensureLoaded()
        StreamBadgeSettingsRepository.uiState
    }.collectAsStateWithLifecycle()

    CompositionLocalProvider(LocalStreamSizeLabelFormat provides formatStreamSize) {
    Column(modifier = modifier.fillMaxWidth()) {
    if (quickFilters.isNotEmpty()) {
        StreamQuickFilterRow(
            filters = quickFilters,
            selected = quickFilter,
            language = ranking.preferredLanguage,
            onSelected = { filter ->
                chosenQuickFilter = filter
                listScope.launch { listState.scrollToItem(0) }
            },
        )
    }
    Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = 12.dp,
                vertical = 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            if (failedAddonNames.isNotEmpty() && !uiState.isAnyLoading) {
                item(
                    key = "streams_failed_addons",
                    contentType = STREAM_CONTENT_TYPE_FAILED_ADDONS,
                ) {
                    FailedAddonsNotice(names = failedAddonNames, onRetry = onRetry)
                }
            }
            when {
                hasGroups && anyLoading && !hasAnyStreams -> {
                    item(
                        key = "streams_loading",
                        contentType = STREAM_CONTENT_TYPE_LOADING,
                    ) {
                        LoadingStateBlock(findingStreamsText = findingStreamsText)
                    }
                }

                !hasAnyStreams && !uiState.isAnyLoading -> {
                    item(
                        key = "streams_empty",
                        contentType = STREAM_CONTENT_TYPE_EMPTY,
                    ) {
                        EmptyStateBlock(
                            reason = uiState.emptyStateReason,
                            filteredStreams = uiState.filteredStreams,
                            qualityFilterReveal = uiState.qualityFilterReveal,
                            thresholds = listingThresholds,
                            onShowNonTorrent = onRetry?.let { reload ->
                                {
                                    PlayerSettingsRepository.setStreamShowNonTorrentSources(true)
                                    reload()
                                }
                            },
                        )
                    }
                }

                else -> {
                    streamSections.forEach { section ->
                        streamSection(
                            section = section,
                            showHeader = true,
                            debridEnabled = debridEnabled,
                            appendInstantServiceToDefaultName = appendInstantServiceToDefaultName,
                            showFileSizeBadges = streamBadgeSettings.showFileSizeBadges,
                            showAddonLogo = streamBadgeSettings.showAddonLogo,
                            badgePlacement = streamBadgeSettings.badgePlacement,
                            torrentNotSupportedText = torrentNotSupportedText,
                            fetchingText = fetchingText,
                            onStreamSelected = onStreamSelected,
                            onStreamLongPress = onStreamLongPress,
                            onStreamSecondaryClick = onStreamSecondaryClick,
                            resumePositionMs = resumePositionMs,
                            resumeProgressFraction = resumeProgressFraction,
                            tvFocusKey = if (section.group.addonId == QUALITY_FILTERED_SECTION_ID) tvFirstRevealedKey else tvFirstStreamKey,
                            tvFocusRequester = if (section.group.addonId == QUALITY_FILTERED_SECTION_ID) tvRevealedFocus else tvFirstStreamFocus,
                            lastReleaseGroup = lastReleaseGroup,
                        )
                    }
                    if (!uiState.isAnyLoading && qualityFilteredCount > 0) {
                        when (uiState.qualityFilterReveal) {
                            QualityFilterReveal.Hidden -> item(
                                key = "streams_quality_filtered",
                                contentType = STREAM_CONTENT_TYPE_QUALITY_FILTERED,
                            ) {
                                QualityFilteredFooter(count = qualityFilteredCount, hidesUncached = hidesUncached)
                            }
                            QualityFilterReveal.Revealing -> item(
                                key = "streams_quality_filtered_loading",
                                contentType = STREAM_CONTENT_TYPE_FOOTER_LOADING,
                            ) {
                                FooterLoadingBlock(checkingMoreAddonsText = findingStreamsText)
                            }
                            QualityFilterReveal.Revealed -> Unit
                        }
                    }
                    if (anyLoading) {
                        item(
                            key = "streams_footer_loading",
                            contentType = STREAM_CONTENT_TYPE_FOOTER_LOADING,
                        ) {
                            FooterLoadingBlock(checkingMoreAddonsText = checkingMoreAddonsText)
                        }
                    }
                    item(
                        key = "streams_bottom_spacer",
                        contentType = STREAM_CONTENT_TYPE_BOTTOM_SPACER,
                    ) {
                        Spacer(modifier = Modifier.height(nuvioSafeBottomPadding(80.dp)))
                    }
                }
            }
        }
        NuvioDesktopVerticalScrollbar(
            state = listState,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(vertical = 8.dp, horizontal = 4.dp),
        )
    }
    }
    }
}

private fun buildStreamSectionRenderModels(
    groups: List<AddonStreamGroup>,
    torrentLabel: String,
    directLabel: String,
    thresholds: StreamListingThresholds,
    ranking: StreamRanking,
    revealedStreams: List<StreamItem> = emptyList(),
    revealedLabel: String = "",
): List<StreamSectionRenderModel> =
    // Non-torrent sources reach the groups only when the user asked for them; they are listed after the torrents.
    (listOf(true to torrentLabel, false to directLabel).map { (torrent, label) ->
        AddonStreamGroup(
            addonName = label,
            addonId = if (torrent) "torrent-sources" else "direct-sources",
            streams = groups.flatMap { it.streams }
                .filter { it.isTorrentStream == torrent && StreamListingPolicy.rejectionAfterVerification(it, thresholds) == null }
                .sortedForSourceListing(ranking),
            isLoading = groups.any { it.isLoading },
        )
    } + AddonStreamGroup(
        // "Show anyway": below the listing thresholds on purpose, so listed after the normal sources.
        addonName = revealedLabel,
        addonId = QUALITY_FILTERED_SECTION_ID,
        streams = revealedStreams.sortedForSourceListing(ranking),
    )).filter { it.streams.isNotEmpty() }
        .withDuplicateSafeLazyKeys { group -> streamSectionRenderKey(group) }
        .map { keyedGroup ->
            val group = keyedGroup.value
            val sectionKey = keyedGroup.lazyKey.toString()
            val streamsBySource = mapOf(group.addonName to group.streams)
            val sortedSources = streamsBySource.keys.sortedBy { it.lowercase() }

            StreamSectionRenderModel(
                sectionKey = sectionKey,
                group = group,
                sources = sortedSources.map { sourceName ->
                    StreamSourceRenderModel(
                        sourceKey = streamSourceRenderKey(sectionKey = sectionKey, sourceName = sourceName),
                        sourceName = sourceName,
                        streams = streamsBySource[sourceName]
                            .orEmpty()
                            .withDuplicateSafeLazyKeys { stream ->
                                streamCardRenderKey(
                                    sectionKey = sectionKey,
                                    sourceName = sourceName,
                                    stream = stream,
                                )
                            }
                            .map { keyedStream ->
                                StreamCardRenderModel(
                                    lazyKey = keyedStream.lazyKey.toString(),
                                    stream = keyedStream.value,
                                )
                            },
                    )
                },
                showSourceHeaders = sortedSources.size > 1,
            )
        }

private fun LazyListScope.streamSection(
    section: StreamSectionRenderModel,
    showHeader: Boolean,
    debridEnabled: Boolean,
    appendInstantServiceToDefaultName: Boolean,
    showFileSizeBadges: Boolean,
    showAddonLogo: Boolean,
    badgePlacement: StreamBadgePlacement,
    torrentNotSupportedText: String,
    fetchingText: String,
    onStreamSelected: (stream: StreamItem, resumePositionMs: Long?, resumeProgressFraction: Float?) -> Unit,
    onStreamLongPress: (StreamItem) -> Unit,
    onStreamSecondaryClick: (StreamItem, Offset) -> Unit,
    resumePositionMs: Long?,
    resumeProgressFraction: Float?,
    tvFocusKey: String? = null,
    tvFocusRequester: FocusRequester? = null,
    lastReleaseGroup: String? = null,
) {
    val group = section.group
    if (group.streams.isEmpty() && !group.isLoading) return

    if (showHeader) {
        item(
            key = "stream_section_header_${section.sectionKey}",
            contentType = STREAM_CONTENT_TYPE_SECTION_HEADER,
        ) {
            StreamSectionHeader(
                addonName = group.addonName,
                isLoading = group.isLoading,
                fetchingText = fetchingText,
            )
        }
    }

    section.sources.forEach { source ->
        if (section.showSourceHeaders) {
            item(
                key = source.sourceKey,
                contentType = STREAM_CONTENT_TYPE_SOURCE_HEADER,
            ) {
                StreamSourceHeader(sourceName = source.sourceName)
            }
        }

        items(
            items = source.streams,
            key = { renderItem -> renderItem.lazyKey },
            contentType = { STREAM_CONTENT_TYPE_STREAM },
        ) { renderItem ->
            val stream = renderItem.stream
            val isSelectable = stream.isSelectableForPlayback(debridEnabled)
            val isUnsupportedTorrentStream =
                stream.needsLocalDebridResolve &&
                    !AppFeaturePolicy.p2pEnabled &&
                    !(debridEnabled && stream.isAddonDebridCandidate)
            StreamCard(
                stream = stream,
                enabled = isSelectable || isUnsupportedTorrentStream,
                appendInstantServiceToDefaultName = appendInstantServiceToDefaultName,
                showFileSizeBadges = showFileSizeBadges,
                showAddonLogo = showAddonLogo,
                badgePlacement = badgePlacement,
                onClick = {
                    if (isSelectable) {
                        onStreamSelected(stream, resumePositionMs, resumeProgressFraction)
                    } else if (isUnsupportedTorrentStream) {
                        NuvioToastController.show(torrentNotSupportedText)
                    }
                },
                onLongClick = {
                    if (stream.playableDirectUrl != null || stream.shouldOpenExternally || stream.isAddonDebridCandidate || stream.isTorrentStream || stream.p2pInfoHash != null) {
                        onStreamLongPress(stream)
                    }
                },
                onSecondaryClick = { position ->
                    if (stream.playableDirectUrl != null || stream.shouldOpenExternally || stream.isAddonDebridCandidate || stream.isTorrentStream || stream.p2pInfoHash != null) {
                        onStreamSecondaryClick(stream, position)
                    }
                },
                modifier = (if (tvFocusRequester != null && renderItem.lazyKey == tvFocusKey) {
                    Modifier.focusRequester(tvFocusRequester)
                } else {
                    Modifier
                }).tvFocusMemory(),
                isSameRelease = stream.isSameReleaseAs(lastReleaseGroup),
            )
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

internal fun streamSectionRenderKey(group: AddonStreamGroup): String = buildString {
    append("stream_section")
    appendLazyKeyPart(group.addonId.takeIf { it.isNotBlank() } ?: group.addonName)
}

private fun streamSourceName(stream: StreamItem): String =
    stream.sourceName?.takeIf { it.isNotBlank() } ?: stream.addonName

private fun streamSourceRenderKey(
    sectionKey: String,
    sourceName: String,
): String = buildString {
    append("stream_source")
    appendLazyKeyPart(sectionKey)
    appendLazyKeyPart(sourceName)
}

internal fun streamCardRenderKey(
    sectionKey: String,
    sourceName: String,
    stream: StreamItem,
): String = buildString {
    append("stream_card")
    appendLazyKeyPart(sectionKey)
    appendLazyKeyPart(sourceName)
    appendLazyKeyPart(stream.url ?: stream.infoHash ?: stream.clientResolve?.infoHash ?: stream.streamLabel)
    appendLazyKeyPart(stream.fileIdx)
    appendLazyKeyPart(stream.externalUrl)
}

private fun StringBuilder.appendLazyKeyPart(value: Any?) {
    val text = value?.toString()?.trim().orEmpty()
    append(':')
    append(text.length)
    append(':')
    append(text)
}

// ---------------------------------------------------------------------------
// Stream Section Header
// ---------------------------------------------------------------------------

@Composable
private fun StreamSectionHeader(
    addonName: String,
    isLoading: Boolean,
    fetchingText: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = addonName,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.9f),
        )
        AnimatedVisibility(visible = isLoading, enter = fadeIn(), exit = fadeOut()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NuvioLoadingIndicator(
                    modifier = Modifier.size(12.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = fetchingText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun StreamSourceHeader(
    sourceName: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = sourceName,
        modifier = modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelLarge.copy(
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.2.sp,
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private data class StreamActionsTarget(
    val stream: StreamItem,
    val anchorInRoot: Offset? = null,
)

@Composable
private fun StreamActionsHost(
    target: StreamActionsTarget?,
    useDesktopContextMenu: Boolean,
    externalPlayerSupported: Boolean,
    externalPlayerEnabled: Boolean,
    showDownloadAction: Boolean,
    onDismiss: () -> Unit,
    onCopyLink: (StreamItem) -> Unit,
    onDownload: (StreamItem) -> Unit,
    onOpen: (StreamItem, openExternally: Boolean) -> Unit,
) {
    if (target == null) return

    if (useDesktopContextMenu) {
        val anchor = target.anchorInRoot ?: return
        DesktopStreamActionsMenu(
            stream = target.stream,
            anchorInRoot = anchor,
            externalPlayerSupported = externalPlayerSupported,
            externalPlayerEnabled = externalPlayerEnabled,
            showDownloadAction = showDownloadAction,
            onDismiss = onDismiss,
            onCopyLink = onCopyLink,
            onDownload = onDownload,
            onOpen = onOpen,
        )
    } else {
        StreamActionsSheet(
            stream = target.stream,
            externalPlayerSupported = externalPlayerSupported,
            externalPlayerEnabled = externalPlayerEnabled,
            showDownloadAction = showDownloadAction,
            onDismiss = onDismiss,
            onCopyLink = onCopyLink,
            onDownload = onDownload,
            onOpen = onOpen,
        )
    }
}

private data class DesktopStreamAction(
    val icon: ImageVector,
    val title: String,
    val onClick: () -> Unit,
)

@Composable
private fun DesktopStreamActionsMenu(
    stream: StreamItem,
    anchorInRoot: Offset,
    externalPlayerSupported: Boolean,
    externalPlayerEnabled: Boolean,
    showDownloadAction: Boolean,
    onDismiss: () -> Unit,
    onCopyLink: (StreamItem) -> Unit,
    onDownload: (StreamItem) -> Unit,
    onOpen: (StreamItem, openExternally: Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val edgeMarginPx = with(density) { 8.dp.roundToPx() }
    val menuShape = RoundedCornerShape(8.dp)
    val actions = buildList {
        add(
            DesktopStreamAction(
                icon = Icons.Rounded.ContentCopy,
                title = stringResource(Res.string.streams_copy_link),
                onClick = { onCopyLink(stream) },
            ),
        )
        if (externalPlayerSupported) {
            add(
                DesktopStreamAction(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    title = stringResource(
                        if (externalPlayerEnabled) {
                            Res.string.streams_open_internal_player
                        } else {
                            Res.string.streams_open_external_player
                        },
                    ),
                    onClick = { onOpen(stream, !externalPlayerEnabled) },
                ),
            )
        }
        if (showDownloadAction) {
            add(
                DesktopStreamAction(
                    icon = Icons.Rounded.Download,
                    title = stringResource(Res.string.streams_download_file),
                    onClick = { onDownload(stream) },
                ),
            )
        }
    }

    Popup(
        popupPositionProvider = remember(anchorInRoot, edgeMarginPx) {
            StreamActionsPopupPositionProvider(
                pointerPosition = IntOffset(
                    x = anchorInRoot.x.roundToInt(),
                    y = anchorInRoot.y.roundToInt(),
                ),
                edgeMarginPx = edgeMarginPx,
            )
        },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier = Modifier
                .width(244.dp)
                .shadow(elevation = 14.dp, shape = menuShape)
                .clip(menuShape)
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    shape = menuShape,
                )
                .padding(4.dp),
        ) {
            actions.forEach { action ->
                DesktopStreamActionRow(
                    action = action,
                    onSelected = {
                        onDismiss()
                        action.onClick()
                    },
                )
            }
        }
    }
}

@Composable
private fun DesktopStreamActionRow(
    action: DesktopStreamAction,
    onSelected: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val rowShape = RoundedCornerShape(5.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(rowShape)
            .background(
                if (isHovered) {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
                } else {
                    Color.Transparent
                },
            )
            .hoverable(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = tvFocusIndicationOrNull(),
                onClick = onSelected,
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = action.icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(17.dp),
        )
        Text(
            text = action.title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal class StreamActionsPopupPositionProvider(
    private val pointerPosition: IntOffset,
    private val edgeMarginPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = IntOffset(
        x = positionContextMenuAxis(
            pointer = pointerPosition.x,
            popupExtent = popupContentSize.width,
            windowExtent = windowSize.width,
            edgeMargin = edgeMarginPx,
        ),
        y = positionContextMenuAxis(
            pointer = pointerPosition.y,
            popupExtent = popupContentSize.height,
            windowExtent = windowSize.height,
            edgeMargin = edgeMarginPx,
        ),
    )
}

internal fun positionContextMenuAxis(
    pointer: Int,
    popupExtent: Int,
    windowExtent: Int,
    edgeMargin: Int,
): Int {
    val minimum = edgeMargin
    val maximum = (windowExtent - popupExtent - edgeMargin).coerceAtLeast(minimum)
    val preferred = if (pointer + popupExtent <= windowExtent - edgeMargin) {
        pointer
    } else {
        pointer - popupExtent
    }
    return preferred.coerceIn(minimum, maximum)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamActionsSheet(
    stream: StreamItem?,
    externalPlayerSupported: Boolean,
    externalPlayerEnabled: Boolean,
    showDownloadAction: Boolean,
    onDismiss: () -> Unit,
    onCopyLink: (StreamItem) -> Unit,
    onDownload: (StreamItem) -> Unit,
    onOpen: (StreamItem, openExternally: Boolean) -> Unit,
) {
    if (stream == null) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    NuvioModalBottomSheet(
        onDismissRequest = {
            coroutineScope.launch {
                dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
            }
        },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = nuvioSafeBottomPadding(16.dp)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stream.streamLabel,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                stream.streamSubtitle
                    ?.takeIf { it.isNotBlank() }
                    ?.let { subtitle ->
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
            }

            NuvioBottomSheetDivider()
            NuvioBottomSheetActionRow(
                icon = Icons.Rounded.ContentCopy,
                title = stringResource(Res.string.streams_copy_link),
                modifier = Modifier.tvInitialFocus(),
                onClick = {
                    onCopyLink(stream)
                    coroutineScope.launch {
                        dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                    }
                },
            )
            if (externalPlayerSupported) {
                NuvioBottomSheetDivider()
                NuvioBottomSheetActionRow(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    title = stringResource(
                        if (externalPlayerEnabled) {
                            Res.string.streams_open_internal_player
                        } else {
                            Res.string.streams_open_external_player
                        },
                    ),
                    onClick = {
                        onOpen(stream, !externalPlayerEnabled)
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    },
                )
            }
            if (showDownloadAction) {
                NuvioBottomSheetDivider()
                NuvioBottomSheetActionRow(
                    icon = Icons.Rounded.Download,
                    title = stringResource(Res.string.streams_download_file),
                    onClick = {
                        onDownload(stream)
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    },
                )
            }
        }
    }
}

private fun Long.toPlaybackClock(): String {
    val totalSeconds = (this / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        buildString {
            append(hours)
            append(':')
            append(minutes.toString().padStart(2, '0'))
            append(':')
            append(seconds.toString().padStart(2, '0'))
        }
    } else {
        buildString {
            append(minutes)
            append(':')
            append(seconds.toString().padStart(2, '0'))
        }
    }
}

// ---------------------------------------------------------------------------
// State blocks
// ---------------------------------------------------------------------------

@Composable
private fun LoadingStateBlock(
    findingStreamsText: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        NuvioLoadingIndicator(
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp),
        )
        Text(
            text = findingStreamsText,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun EmptyStateBlock(
    reason: StreamsEmptyStateReason?,
    filteredStreams: List<FilteredStream> = emptyList(),
    qualityFilterReveal: QualityFilterReveal = QualityFilterReveal.Hidden,
    thresholds: StreamListingThresholds = StreamListingThresholds(),
    onShowNonTorrent: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val title: String
    val message: String

    when (reason) {
        StreamsEmptyStateReason.AllStreamsFiltered -> {
            title = pluralStringResource(Res.plurals.streams_all_filtered_title, filteredStreams.size, filteredStreams.size)
            message = filteredStreams.countsByReason().entries
                .sortedBy { it.key.ordinal }
                .map { (filterReason, count) -> filterReason.label(count, thresholds) }
                .joinToString("\n")
        }

        StreamsEmptyStateReason.NoAddonsInstalled,
        StreamsEmptyStateReason.NoCompatibleAddons -> {
            title = stringResource(Res.string.playback_unavailable)
            message = stringResource(Res.string.playback_unavailable_message)
        }

        StreamsEmptyStateReason.StreamFetchFailed -> {
            title = stringResource(Res.string.streams_empty_load_failed_title)
            message = stringResource(Res.string.streams_empty_load_failed_message)
        }

        StreamsEmptyStateReason.NoStreamsFound, null -> {
            title = stringResource(Res.string.compose_player_no_streams_found)
            message = stringResource(Res.string.streams_empty_no_streams_message)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.SearchOff,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
        )
        if (reason == StreamsEmptyStateReason.AllStreamsFiltered && filteredStreams.qualityThresholdCount() > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            when (qualityFilterReveal) {
                // TV: nothing else on this screen is focused, so the only action takes the remote focus.
                QualityFilterReveal.Hidden -> ShowQualityFilteredButton(
                    text = stringResource(Res.string.streams_filtered_show_anyway),
                    modifier = Modifier.tvInitialFocus(),
                )
                QualityFilterReveal.Revealing -> NuvioLoadingIndicator(
                    modifier = Modifier.size(24.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
                QualityFilterReveal.Revealed -> Unit
            }
        }
        if (reason == StreamsEmptyStateReason.AllStreamsFiltered && onShowNonTorrent != null && !thresholds.showNonTorrent &&
            filteredStreams.any { it.reason == StreamFilterReason.NotTorrent }
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            ShowQualityFilteredButton(
                text = stringResource(Res.string.settings_streams_show_non_torrent_title),
                modifier = if (filteredStreams.qualityThresholdCount() > 0) Modifier else Modifier.tvInitialFocus(),
                onClick = onShowNonTorrent,
            )
            Text(
                text = stringResource(Res.string.v151_sources_non_torrent_hint),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** The line names the threshold this request was filtered with, so it stays true when the settings change. */
@Composable
private fun StreamFilterReason.label(count: Int, thresholds: StreamListingThresholds): String = when (this) {
    StreamFilterReason.TooFewSeeders ->
        stringResource(Res.string.streams_filtered_reason_min_seeders, thresholds.minimumSeeders, count)
    StreamFilterReason.BelowFullHd ->
        stringResource(Res.string.streams_filtered_reason_min_resolution, streamResolutionLabel(thresholds.minimumWidth), count)
    StreamFilterReason.TooSmall ->
        stringResource(Res.string.streams_filtered_reason_min_size, streamSizeLabel((thresholds.minimumBytes / 1_048_576L).toInt()), count)
    StreamFilterReason.NotTorrent -> stringResource(Res.string.streams_filtered_reason_not_torrent, count)
    StreamFilterReason.FailedVerification -> stringResource(Res.string.streams_filtered_reason_verification, count)
    StreamFilterReason.NotCached -> stringResource(Res.string.v151_sources_filtered_not_cached, count)
}

/** Addons that errored or timed out; the rest of the list is still valid, so this is one compact line with a retry. */
@Composable
private fun FailedAddonsNotice(
    names: List<String>,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.streams_addons_failed_notice, names.joinToString(", ")),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (onRetry != null) {
            Text(
                text = stringResource(Res.string.streams_addons_failed_retry),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/** One unobtrusive line after a non-empty list: sources the quality thresholds hid, with a "Show" action. */
@Composable
private fun QualityFilteredFooter(
    count: Int,
    hidesUncached: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = pluralStringResource(
                if (hidesUncached) Res.plurals.v151_sources_hidden else Res.plurals.streams_quality_filtered_hidden, count, count,
            ),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
        ShowQualityFilteredButton(text = stringResource(Res.string.layout_ratings_show))
    }
}

/** "Show anyway" / "Show": reveals this request's quality-filtered sources. Focusable and visibly focused on TV. */
@Composable
private fun ShowQualityFilteredButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = { StreamsRepository.showQualityFilteredStreams() },
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .clickable(
                interactionSource = interactionSource,
                indication = tvFocusIndicationOrNull(),
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun FooterLoadingBlock(
    checkingMoreAddonsText: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NuvioLoadingIndicator(
            modifier = Modifier.size(14.dp),
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = checkingMoreAddonsText,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
