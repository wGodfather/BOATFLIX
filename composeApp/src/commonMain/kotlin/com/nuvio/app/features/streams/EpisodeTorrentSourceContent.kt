package com.nuvio.app.features.streams

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.downloadSourceKey
import com.nuvio.app.features.downloads.formatDownloadBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val sourceDetailsSaver = listSaver<TorrentSourceDetails?, Any>(
    save = { value -> value?.let { listOf(it.filename, it.fileIndex, it.fileBytes ?: -1L,
        it.packBytes ?: -1L, it.videoFileCount ?: -1, it.season ?: -1, it.episode ?: -1,
        it.audioLanguages.joinToString(","), it.subtitleLanguages.joinToString(","), it.languageSource?.ordinal ?: -1) }.orEmpty() },
    restore = { values -> if (values.isEmpty()) null else TorrentSourceDetails(values[0] as String,
        (values[1] as Number).toInt(), (values[2] as Number).toLong().takeIf { it > 0 },
        (values[3] as Number).toLong().takeIf { it > 0 }, (values[4] as Number).toInt().takeIf { it >= 0 },
        (values[5] as Number).toInt().takeIf { it >= 0 }, (values[6] as Number).toInt().takeIf { it >= 0 },
        (values.getOrNull(7) as? String).orEmpty().split(',').filter { it.isNotBlank() },
        (values.getOrNull(8) as? String).orEmpty().split(',').filter { it.isNotBlank() },
        (values.getOrNull(9) as? Number)?.toInt()?.let { LanguageSource.values().getOrNull(it) }) },
)

/** Turkish-first display names for the common codes; anything else shows its code in capitals. */
@Composable
internal fun languageDisplayName(code: String): String = when (normalizeLanguageCode(code)) {
    "tur" -> stringResource(Res.string.streams_language_name_tur)
    "eng" -> stringResource(Res.string.streams_language_name_eng)
    "fra" -> stringResource(Res.string.streams_language_name_fra)
    "deu" -> stringResource(Res.string.streams_language_name_deu)
    "spa" -> stringResource(Res.string.streams_language_name_spa)
    "ita" -> stringResource(Res.string.streams_language_name_ita)
    "rus" -> stringResource(Res.string.streams_language_name_rus)
    "jpn" -> stringResource(Res.string.streams_language_name_jpn)
    "kor" -> stringResource(Res.string.streams_language_name_kor)
    "hin" -> stringResource(Res.string.streams_language_name_hin)
    "por" -> stringResource(Res.string.streams_language_name_por)
    "ara" -> stringResource(Res.string.streams_language_name_ara)
    "zho" -> stringResource(Res.string.streams_language_name_zho)
    "nld" -> stringResource(Res.string.streams_language_name_nld)
    "pol" -> stringResource(Res.string.streams_language_name_pol)
    "mul" -> stringResource(Res.string.streams_language_name_mul)
    "und" -> stringResource(Res.string.streams_language_name_und)
    else -> code.trim().uppercase()
}

/** `Ses: İngilizce, Türkçe · Altyazı: Türkçe`, with a muted `(başlıktan)` when only the release name was read. */
@Composable
private fun SourceLanguagesLine(languages: SourceLanguages?) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val audio = languages?.audio?.takeIf { it.isNotEmpty() }?.let { codes ->
        stringResource(Res.string.streams_languages_audio, codes.map { languageDisplayName(it) }.distinct().joinToString(", "))
    }
    val subtitles = languages?.subtitles?.takeIf { it.isNotEmpty() }?.let { codes ->
        stringResource(Res.string.streams_languages_subtitles, codes.map { languageDisplayName(it) }.distinct().joinToString(", "))
    }
    val parts = listOfNotNull(audio, subtitles)
    val hint = stringResource(Res.string.streams_languages_inferred_hint)
    val unknown = stringResource(Res.string.streams_languages_unknown)
    val text = buildAnnotatedString {
        if (parts.isEmpty()) append(unknown) else append(parts.joinToString(" · "))
        if (parts.isNotEmpty() && languages?.source == LanguageSource.InferredFromTitle) {
            append(' ')
            withStyle(SpanStyle(color = muted.copy(alpha = .65f), fontStyle = FontStyle.Italic)) { append(hint) }
        }
    }
    Text(text, style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.testTag("source-languages"))
}

@Composable
internal fun EpisodeTorrentSourceContent(stream: StreamItem, episode: StreamEpisodeContext, download: DownloadItem?) {
    val key = stream.downloadSourceKey()
    var resolved by rememberSaveable(key, episode.season, episode.episode, stateSaver = sourceDetailsSaver) {
        mutableStateOf<TorrentSourceDetails?>(null)
    }
    var loading by remember(key, episode) { mutableStateOf(false) }
    var failed by remember(key, episode) { mutableStateOf(false) }
    var expanded by rememberSaveable(key, episode.season, episode.episode) { mutableStateOf(false) }
    var job by remember(key, episode) { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val resolver = LocalTorrentDetailsResolver.current ?: rememberPlatformTorrentDetailsResolver()
    DisposableEffect(key, episode) { onDispose { job?.cancel() } }
    val known = knownTorrentSourceDetails(stream, episode, download)
    val details = known?.copy(packBytes = known.packBytes ?: resolved?.packBytes,
        videoFileCount = known.videoFileCount ?: resolved?.videoFileCount) ?: resolved
    val unknown = stringResource(Res.string.streams_file_not_resolved)
    val kind = when (torrentPackageKind(stream, details)) {
        TorrentPackageKind.SingleEpisode -> Res.string.streams_package_single
        TorrentPackageKind.Season -> Res.string.streams_package_season
        TorrentPackageKind.MultipleSeasons -> Res.string.streams_package_multi_season
        TorrentPackageKind.Package -> Res.string.streams_package_other
        TorrentPackageKind.Unknown -> null
    }
    val quality = stream.verifiedMedia?.let { "${it.width}×${it.height} | ${it.codec.uppercase()}" }
        ?: when (stream.displayResolution()) {
            7680 -> "8K"; 3840 -> "4K"; 2560 -> "1440p"; 1920 -> "1080p"; 1280 -> "720p"; else -> null
        }
    val summary = listOfNotNull(kind?.let { stringResource(it) }, quality).joinToString(" | ")
    val needsLookup = (details?.fileBytes == null || details.packBytes == null) && resolver != null
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(episode.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("source-selected-episode"))
        Text(stream.streamLabel, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("source-torrent-name"))
        if (summary.isNotEmpty()) Text(summary, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("source-summary"))
        SourceDetailsButton(expanded, loading, label = stringResource(when {
            loading -> Res.string.streams_file_lookup_cancel
            failed && expanded -> Res.string.action_retry
            expanded -> Res.string.streams_file_details_hide
            needsLookup -> Res.string.streams_file_lookup
            else -> Res.string.streams_file_details_show
        }), onClick = {
            if (loading) job?.cancel()
            else if (expanded && !failed) expanded = false
            else {
                expanded = true
                if (needsLookup) {
                        loading = true
                        failed = false
                        job = scope.launch {
                            try {
                                val result = checkNotNull(resolver).resolve(stream, episode)
                                check(result.season == episode.season && result.episode == episode.episode)
                                resolved = result
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { failed = true }
                            finally { loading = false }
                        }
                }
            }
        })
        AnimatedVisibility(expanded,
            enter = expandVertically(tween(220)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(120))) {
            Column(Modifier.fillMaxWidth().padding(top = 2.dp).testTag("source-file-details"),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (details != null) {
                    Text(details.filename, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("source-selected-file"))
                    val episodeSize = details.fileBytes?.takeIf { it > 0 }?.let(::formatDownloadBytes) ?: unknown
                    val packageSize = details.packBytes?.takeIf { it > 0 }?.let(::formatDownloadBytes) ?: unknown
                    Text(stringResource(Res.string.streams_file_sizes_compact, episodeSize, packageSize),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("source-size-summary"))
                } else if (!loading && !failed) {
                    Text(unknown, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // Languages come from the probe when available, else from the release name; shown with the
                // file facts, or alone whenever the title already names a language.
                val languages = remember(stream, details) { sourceLanguages(stream, details) }
                if (details != null || languages != null) SourceLanguagesLine(languages)
                if (loading) Text(stringResource(Res.string.streams_file_lookup_loading),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (failed) Text(stringResource(Res.string.streams_file_lookup_failed),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("source-file-lookup-error"))
                if (details == null) stream.displaySizeBytes().takeIf { it > 0 }?.let { bytes ->
                    Text(stringResource(Res.string.streams_provider_size_compact, formatDownloadBytes(bytes)),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("source-provider-size"))
                }
            }
        }
    }
}

@Composable
private fun SourceDetailsButton(expanded: Boolean, loading: Boolean, label: String, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(9.dp)
    val sheen = remember { Animatable(0f) }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(220))
    LaunchedEffect(Unit) {
        if ((coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f) sheen.snapTo(1f)
        else sheen.animateTo(1f, tween(1100))
    }
    OutlinedButton(onClick = onClick, shape = shape,
        border = BorderStroke(1.dp, primary.copy(alpha = .28f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = primary, containerColor = primary.copy(alpha = .08f)),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        modifier = Modifier.testTag("source-file-lookup").clip(shape).drawWithContent {
            drawContent()
            // One brief highlight; read animation state only while drawing, never recompose the card per frame.
            if (sheen.value < 1f) {
                val edge = (size.width + size.height * 2) * sheen.value - size.height
                drawRect(Brush.linearGradient(listOf(Color.Transparent, primary.copy(alpha = .16f), Color.Transparent),
                    start = Offset(edge - size.height, 0f), end = Offset(edge, size.height)))
            }
        }) {
        if (loading) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = primary)
        else Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Rounded.ExpandMore, contentDescription = null,
            modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = rotation })
    }
}
