package com.nuvio.app.features.player.desktop

import com.nuvio.app.core.network.DesktopIPv4FirstDns
import com.nuvio.app.core.storage.DesktopStorage
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Fetches an addon's subtitle before mpv gets it. mpv would load a web address itself, but the whole player waits
 * until it has: one slow subtitle server froze the window for up to a minute.
 */
internal object DesktopSubtitleFiles {
    private const val MAX_BYTES = 5L * 1024 * 1024
    // Meant for the video request; the HTTP client sets its own.
    private val transportHeaders = setOf("accept-encoding", "connection", "host", "range")
    private val keepMs = TimeUnit.DAYS.toMillis(3)
    private val cleaned = AtomicBoolean(false)
    private val client by lazy {
        OkHttpClient.Builder()
            .dns(DesktopIPv4FirstDns())
            .connectTimeout(10, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /** Blocks; call it off the UI thread. Throws when the subtitle cannot be fetched. */
    fun download(url: String, headers: Map<String, String>): File {
        val root = DesktopStorage.cacheDir.resolve("subtitles").toFile()
        if (cleaned.compareAndSet(false, true)) {
            val oldest = System.currentTimeMillis() - keepMs
            root.listFiles().orEmpty().filter { it.lastModified() < oldest }.forEach { it.deleteRecursively() }
        }
        val request = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0")
            .apply {
                headers.filterKeys { it.trim().lowercase() !in transportHeaders }
                    .forEach { (name, value) -> header(name, value) }
            }
            .build()
        val bytes = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Subtitle server answered ${response.code}")
            val source = response.body?.source() ?: throw IOException("Subtitle is empty")
            if (source.request(MAX_BYTES + 1)) throw IOException("Subtitle is larger than $MAX_BYTES bytes")
            source.readByteArray()
        }
        if (bytes.isEmpty()) throw IOException("Subtitle is empty")
        // mpv names the track after the file, so the file keeps its name in a folder of its own.
        val directory = File(root, sha256(url).take(16)).apply { mkdirs() }
        return File(directory, subtitleFileName(url)).apply { writeBytes(bytes) }
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { byte -> "%02x".format(byte) }
}

private val subtitleExtensions = setOf("srt", "vtt", "ass", "ssa", "sub", "ttml", "smi")

/** A safe file name for the subtitle at [url]. An unknown extension becomes `.srt`; mpv looks at the content anyway. */
internal fun subtitleFileName(url: String): String {
    val last = runCatching { URI(url).rawPath }.getOrNull().orEmpty().substringAfterLast('/')
    val name = runCatching { URLDecoder.decode(last, "UTF-8") }.getOrDefault(last)
        .replace(Regex("[^\\p{L}\\p{N}._ -]"), "_")
        .trim(' ', '.')
    val extension = name.substringAfterLast('.', "").lowercase().takeIf { it in subtitleExtensions }
    val stem = (if (extension != null) name.substringBeforeLast('.') else name).take(80).trim(' ', '.')
    return "${stem.ifEmpty { "subtitle" }}.${extension ?: "srt"}"
}
