package com.nuvio.app.features.streams

import com.nuvio.app.core.diagnostics.DesktopDiagnosticsLog
import com.nuvio.app.core.i18n.localizedSizeUnknown
import com.nuvio.app.core.i18n.localizedVerifiedMarker
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.p2p.VerifiedTorrentFile
import com.nuvio.app.features.p2p.TorrentSelectionFile
import com.nuvio.app.features.p2p.selectTorrentFile
import com.nuvio.app.features.tmdb.TmdbAlternativeTitles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest

internal actual object StreamSourceVerifier {
    actual val enabled = System.getProperty("os.name").contains("windows", ignoreCase = true)
    private val directPermits = Semaphore(4)
    private val torrentPermits = Semaphore(2)
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build()
    private val contexts = java.util.concurrent.ConcurrentHashMap<String, StreamVerificationContext>()
    /** When the title lookup last failed. A failure is asked again later instead of being kept for the session. */
    private val failedLookups = java.util.concurrent.ConcurrentHashMap<String, Long>()
    internal var metadataBaseUrl = "https://v3-cinemeta.strem.io"
    internal var failedLookupPauseMs = 60_000L
    private data class CacheEntry(val stream: StreamItem, val checkedAt: Long)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, CacheEntry>()
    /** Per show: how many episodes each season lists, for the running episode number anime releases use. */
    private val seasonEpisodeCounts = java.util.concurrent.ConcurrentHashMap<String, Map<Int, Int>>()

    private suspend fun rejected(
        stream: StreamItem, context: StreamVerificationContext, reason: String,
        failure: StreamVerificationFailure = StreamVerificationFailure.Other,
    ): StreamItem? {
        // The first reason stands: the deadline message that follows an inner rejection must not replace it.
        currentCoroutineContext()[StreamVerificationFailureNote]?.let { note -> if (note.failure == null) note.failure = failure }
        // Keep authentication headers and signed media URLs out of diagnostics.
        fun clean(value: String) = value.replace('\r', ' ').replace('\n', ' ').take(200)
        DesktopDiagnosticsLog.append(
            "source-verification.log",
            "| ${clean(context.videoId)} | ${clean(stream.addonName)} | ${if (stream.isTorrentStream) "torrent" else "direct"} | ${clean(reason)}",
        )
        return null
    }
    private val probeExecutable: String by lazy {
        System.getProperty("nuvio.ffprobe.path")?.takeIf { File(it).isFile }
            ?: installBundledProbe() ?: "ffprobe"
    }

    private fun installBundledProbe(): String? {
        val resource = "/verification/windows/ffprobe.exe"
        val expectedHash = StreamSourceVerifier::class.java.getResourceAsStream("$resource.sha256")?.bufferedReader()?.use { it.readText().trim() } ?: return null
        require(Regex("[a-f0-9]{64}").matches(expectedHash))
        val directory = DesktopStorage.cacheDir.resolve("stream-verification").resolve(expectedHash.take(24))
        Files.createDirectories(directory)
        val target = directory.resolve("ffprobe.exe")
        fun hashOf(path: java.nio.file.Path): String {
            val digest = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(path).use { DigestInputStream(it, digest).use { input -> input.transferTo(java.io.OutputStream.nullOutputStream()) } }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        if (Files.isRegularFile(target) && hashOf(target) == expectedHash) return target.toString()
        val input = StreamSourceVerifier::class.java.getResourceAsStream(resource) ?: return null
        val pending = Files.createTempFile(directory, "ffprobe-", ".part")
        try {
            input.use { Files.copy(it, pending, StandardCopyOption.REPLACE_EXISTING) }
            require(hashOf(pending) == expectedHash) { "Video denetleyicisi doğrulanamadı" }
            runCatching { Files.move(pending, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
                .getOrElse { Files.move(pending, target, StandardCopyOption.REPLACE_EXISTING) }
            return target.toString()
        } finally { Files.deleteIfExists(pending) }
    }

    actual suspend fun prepareContext(context: StreamVerificationContext): StreamVerificationContext {
        TmdbAlternativeTitles.request(context.type, context.videoId) // Runs in the background; listing reads it when ready.
        val imdb = Regex("tt[0-9]+").find(context.videoId)?.value ?: return context
        val key = "${context.type}:$imdb"
        val existing = contexts[key]
        if (existing != null) return context.copy(titles = (context.titles + existing.titles).distinct(), year = context.year ?: existing.year,
            runtimeMinutes = context.runtimeMinutes ?: existing.runtimeMinutes,
            absoluteEpisode = context.absoluteEpisode ?: absoluteEpisode(seasonEpisodeCounts[key], context.season, context.episode))
        // Every source waits for this lookup, so a server that just failed is not waited for again right away.
        failedLookups[key]?.let { if (System.currentTimeMillis() - it in 0 until failedLookupPauseMs) return context }
        var found = false
        val enriched = try {
            val type = if (context.type == "movie") "movie" else "series"
            val request = HttpRequest.newBuilder(URI.create("$metadataBaseUrl/meta/$type/$imdb.json"))
                .timeout(Duration.ofSeconds(10)).GET().build()
            val response = runInterruptible(Dispatchers.IO) { client.send(request, HttpResponse.BodyHandlers.ofString()) }
            val meta = if (response.statusCode() == 200) (Json.parseToJsonElement(response.body()).jsonObject["meta"] as? JsonObject) else null
            val counts = (meta?.get("videos") as? JsonArray)
                ?.mapNotNull { (it as? JsonObject)?.text("season")?.toIntOrNull() }?.groupingBy { it }?.eachCount()
            if (!counts.isNullOrEmpty()) seasonEpisodeCounts[key] = counts
            found = meta != null
            context.copy(
                titles = (context.titles + listOfNotNull(meta?.text("name"), meta?.text("originalName"), meta?.text("originalTitle"))).distinct(),
                year = context.year ?: meta?.text("year")?.take(4)?.toIntOrNull(),
                runtimeMinutes = context.runtimeMinutes ?: Regex("[0-9]+").find(meta?.text("runtime").orEmpty())?.value?.toIntOrNull(),
                absoluteEpisode = context.absoluteEpisode ?: absoluteEpisode(counts, context.season, context.episode),
            )
        } catch (error: CancellationException) { throw error } catch (_: Exception) { context }
        if (found) { contexts[key] = enriched; failedLookups.remove(key) } else failedLookups[key] = System.currentTimeMillis()
        return enriched
    }

    actual suspend fun verify(stream: StreamItem, context: StreamVerificationContext): StreamItem? {
        val key = "${context.videoId}:${context.season}:${context.episode}:${stream.p2pInfoHash ?: stream.url}:${stream.p2pFileIdx}:${stream.behaviorHints.proxyHeaders?.request}"
        fun cachedStream(): StreamItem? = cache[key]?.takeIf { System.currentTimeMillis() - it.checkedAt < 120_000L }?.stream?.let { checked ->
            // Reuse measured facts, while keeping this provider's identity and current seed count.
            stream.copy(
                verifiedMedia = checked.verifiedMedia, fileIdx = checked.fileIdx, description = checked.description,
                torrentSourceDetails = checked.torrentSourceDetails,
                seeders = StreamListingPolicy.seedCount(stream),
                behaviorHints = stream.behaviorHints.copy(filename = checked.behaviorHints.filename, videoSize = checked.behaviorHints.videoSize),
            )
        }
        cachedStream()?.let { return it }
        return (if (stream.isTorrentStream) torrentPermits else directPermits).withPermit {
        cachedStream()?.let { return@withPermit it }
        try {
            val verified = withTimeoutOrNull(65_000L) {
                if (stream.isTorrentStream) verifyTorrent(stream, context) else verifyDirect(stream, context)
            }
            if (verified != null) {
                if (cache.size > 500) cache.clear()
                cache[key] = CacheEntry(verified, System.currentTimeMillis())
            } else {
                rejected(stream, context, "Verification did not produce usable media before its deadline", StreamVerificationFailure.TimeLimit)
            }
            verified
        } catch (error: CancellationException) { throw error } catch (error: Exception) {
            rejected(stream, context, "Verification failed: ${error.javaClass.simpleName}")
        }
        }
    }

    private suspend fun verifyTorrent(stream: StreamItem, context: StreamVerificationContext): StreamItem? {
        var hash: String? = null
        var verified = false
        P2pStreamingEngine.incrementActiveDownloads()
        try {
            P2pStreamingEngine.ensureTorrServerRunning()
            val magnet = stream.torrentMagnetUri ?: stream.p2pInfoHash?.let { P2pStreamingEngine.buildP2pMagnet(it, stream.p2pTrackers) }
                ?: return rejected(stream, context, "Torrent identifier is missing")
            hash = P2pStreamingEngine.addTorrent(magnet)
                ?: return rejected(stream, context, "TorrServer could not add the torrent")
            var files = P2pStreamingEngine.torrentFiles(hash)
            val deadline = System.currentTimeMillis() + 25_000L
            while (files.isEmpty() && System.currentTimeMillis() < deadline) {
                delay(500)
                files = P2pStreamingEngine.torrentFiles(hash)
            }
            val file = selectVerifiedTorrentFile(files, stream, context)
                ?: return if (files.isEmpty()) rejected(stream, context, "Torrent file metadata was not available within 25 seconds", StreamVerificationFailure.TimeLimit)
                // A film file that did not match is usually another film (a remake, a sequel in a pack), and playing
                // would pick the largest file; an episode that did not match is still refused when it is played.
                else rejected(stream, context, "No video file matched the requested title and episode",
                    if (context.type == "movie") StreamVerificationFailure.Other else StreamVerificationFailure.FileNameMismatch)
            // A torrent probe fails when the first pieces do not arrive in time; a stalled swarm says nothing about the file.
            val media = probe(P2pStreamingEngine.getTorrentStreamUrl(hash, file.id), emptyMap())
                ?: return rejected(stream, context, "Torrent video probe failed", StreamVerificationFailure.TimeLimit)
            if (!verifiedDurationMatches(media.durationSeconds, context.runtimeMinutes, isTorrentFile = true,
                    isEpisode = context.type != "movie" && context.episode != null, episodesCovered = combinedEpisodeCount(file.path)))
                return rejected(stream, context, "Torrent video duration did not match the requested content")
            val detailFiles = files.map { com.nuvio.app.features.p2p.TorrentSelectionFile(it.id - 1, it.path, it.length) }
            val probedLanguages = media.audioLanguages.isNotEmpty() || media.subtitleLanguages.isNotEmpty()
            val selection = torrentSourceDetails(detailFiles,
                detailFiles.single { it.index == file.id - 1 }, context.season, context.episode).copy(
                audioLanguages = media.audioLanguages, subtitleLanguages = media.subtitleLanguages,
                languageSource = LanguageSource.Probed.takeIf { probedLanguages })
            return verifiedPresentation(stream.copy(fileIdx = file.id - 1, torrentSourceDetails = selection,
                behaviorHints = stream.behaviorHints.copy(filename = file.path.substringAfterLast('/'), videoSize = file.length)), media.copy(sizeBytes = file.length))
                .also { verified = true }
        } finally {
            // A verified torrent stays added for a short time, so playing it does not fetch its metadata again.
            withContext(NonCancellable) { hash?.let { P2pStreamingEngine.releaseVerifiedTorrent(it, keep = verified) }; P2pStreamingEngine.decrementActiveDownloads() }
        }
    }

    private suspend fun verifyDirect(stream: StreamItem, context: StreamVerificationContext): StreamItem? {
        val url = stream.playableDirectUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: return rejected(stream, context, "Direct media URL is missing")
        val requestHeaders = stream.behaviorHints.proxyHeaders?.request.orEmpty()
        // Credentials never go onto the ffprobe command line (visible to every local process). A source that
        // needs them cannot be probed safely, so it is listed unverified instead of being rejected.
        if (requiresCredentialHeaders(requestHeaders)) return stream
        val media = probe(url, probeSafeHeaders(requestHeaders))
            ?: return rejected(stream, context, "Direct video probe failed")
        if (!verifiedDurationMatches(media.durationSeconds, context.runtimeMinutes, isTorrentFile = false))
            return rejected(stream, context, "Direct video duration did not match the requested content")
        if (!media.contentTitle.isNullOrBlank() && !matchesVerifiedContent(media.contentTitle, context.copy(year = null)))
            return rejected(stream, context, "Direct video title did not match the requested content")
        // A direct source was requested with the content ID; when the container carries
        // a title, also require it to agree. Never treat a generic provider name as a title.
        return verifiedPresentation(stream, media)
    }

    private fun verifiedPresentation(stream: StreamItem, media: VerifiedStreamMedia): StreamItem {
        val size = media.sizeBytes?.let { "%.2f GiB".format(java.util.Locale.ROOT, it / 1_073_741_824.0) }
        val details = listOfNotNull("${media.width}×${media.height}", size ?: localizedSizeUnknown(), media.codec.uppercase(), localizedVerifiedMarker()).joinToString(" • ")
        return stream.copy(verifiedMedia = media, description = details, behaviorHints = stream.behaviorHints.copy(videoSize = media.sizeBytes))
    }

    internal suspend fun probe(url: String, headers: Map<String, String>): VerifiedStreamMedia? = withContext(Dispatchers.IO) {
        val args = mutableListOf(probeExecutable, "-v", "quiet", "-rw_timeout", "15000000", "-analyzeduration", "3000000", "-probesize", "4000000")
        val lines = probeSafeHeaders(headers).entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
        if (lines.isNotBlank()) args.addAll(listOf("-headers", lines))
        // All streams are listed so the audio and subtitle language tags come with the video dimensions.
        args.addAll(listOf("-show_entries", "stream=index,codec_type,codec_name,width,height:stream_tags=language,title:format=size,duration:format_tags=title", "-of", "json", "-i", url))
        val process = ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val output = StringBuilder()
        val reader = Thread { runCatching { process.inputStream.bufferedReader().useLines { lines -> lines.forEach { if (output.length < 256_000) output.append(it) } } } }.apply { isDaemon = true; start() }
        try {
            val deadline = System.currentTimeMillis() + 30_000L
            while (process.isAlive && System.currentTimeMillis() < deadline) { currentCoroutineContext().ensureActive(); delay(100) }
            if (process.isAlive || process.exitValue() != 0) return@withContext null
            reader.join(1000)
            parseProbeOutput(output.toString())
        } finally {
            if (process.isAlive) process.destroyForcibly()
            process.inputStream.close()
        }
    }
}

/**
 * Reads ffprobe's JSON: the largest video stream gives the dimensions and codec, every audio and
 * subtitle stream contributes its language tag (normalised, deduplicated, in stream order).
 * `und` is kept only when no stream of that kind names a language.
 */
internal fun parseProbeOutput(json: String): VerifiedStreamMedia? {
    val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
    val streams = (root["streams"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
    // Older probe output carried only video streams without codec_type; accept either shape.
    val video = streams.filter { it.text("codec_type")?.let { type -> type == "video" } ?: true }
        .maxByOrNull { it.text("width")?.toIntOrNull() ?: 0 } ?: return null
    val width = video.text("width")?.toIntOrNull() ?: return null
    val height = video.text("height")?.toIntOrNull() ?: return null
    val codec = video.text("codec_name")?.takeIf { it.isNotBlank() } ?: return null
    if (width <= 0 || height <= 0) return null
    fun languagesOf(type: String): List<String> {
        val tags = streams.filter { it.text("codec_type") == type }
            .map { normalizeLanguageCode((it["tags"] as? JsonObject)?.text("language").orEmpty()) }
        val named = tags.filter { it != "und" }.distinct()
        return if (named.isNotEmpty()) named else tags.distinct()
    }
    val format = root["format"] as? JsonObject
    return VerifiedStreamMedia(width, height, codec, format?.text("size")?.toLongOrNull()?.takeIf { it > 0 },
        format?.text("duration")?.toDoubleOrNull(), (format?.get("tags") as? JsonObject)?.text("title"),
        audioLanguages = languagesOf("audio"), subtitleLanguages = languagesOf("subtitle"))
}

/** Request headers that carry credentials and must never be handed to ffprobe as a process argument. */
private val credentialHeaderNames = setOf("authorization", "proxy-authorization", "cookie", "set-cookie")

/** True when the source cannot be fetched without a credential header, so probing it would leak secrets. */
internal fun requiresCredentialHeaders(headers: Map<String, String>): Boolean =
    headers.any { (key, value) -> key.trim().lowercase() in credentialHeaderNames && value.isNotBlank() }

/**
 * Headers that are safe to pass to ffprobe on the command line: credential headers are dropped
 * (case-insensitive), as are blank keys and any key or value carrying a line break.
 */
internal fun probeSafeHeaders(headers: Map<String, String>): Map<String, String> =
    headers.filter { (key, value) ->
        key.isNotBlank() && key.trim().lowercase() !in credentialHeaderNames &&
            '\r' !in key && '\n' !in key && '\r' !in value && '\n' !in value
    }

/**
 * The running episode number of [season]/[episode] from the episode count of every earlier regular season
 * (specials, season 0, are not counted). Null when a count is missing: a guessed number would match the wrong file.
 */
internal fun absoluteEpisode(seasonEpisodeCounts: Map<Int, Int>?, season: Int?, episode: Int?): Int? {
    if (seasonEpisodeCounts == null || season == null || episode == null || season < 1 || episode < 1) return null
    return (1 until season).sumOf { seasonEpisodeCounts[it] ?: return null } + episode
}

/** Keep source verification, playback and download on the same episode selection policy. */
internal fun selectVerifiedTorrentFile(
    files: List<VerifiedTorrentFile>, stream: StreamItem, context: StreamVerificationContext,
): VerifiedTorrentFile? {
    val candidates = files.filter { it.length > 0 && matchesVerifiedContent(it.path, context) }
    val selected = try {
        selectTorrentFile(candidates.map { TorrentSelectionFile(it.id - 1, it.path, it.length) },
            requestedIndex = stream.p2pFileIdx, filename = stream.behaviorHints.filename,
            season = context.season, episode = context.episode)
    } catch (_: IllegalStateException) {
        return null
    }
    return candidates.firstOrNull { it.id == selected.index + 1 }
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
