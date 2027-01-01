package com.nuvio.app.features.p2p

import android.content.Context
import android.system.Os
import java.io.File

/**
 * Where the torrent engine writes the films it plays. Not the cache folder: when storage gets low Android empties the
 * caches that are over their quota, and the first one it would take is the film that is playing.
 */
internal fun torrentPayloadDirectory(context: Context): File = File(context.noBackupFilesDir, "nuvio-engine/payload")

/** Deletes what versions up to 1.50 left in the cache folder; nothing reads it any more. */
internal fun deleteFormerTorrentPayload(context: Context) {
    val former = File(context.cacheDir, "nuvio-engine")
    if (former.exists()) former.deleteRecursively()
}

/** The engine's file for [path], the path inside the torrent, or null when that leads out of the torrent's folder. */
internal fun torrentPayloadFile(payloadDirectory: File, torrentId: String, path: String): File? {
    val folder = File(torrentFolders(payloadDirectory), torrentId)
    return File(folder, path).takeIf { it.normalize().startsWith(folder.normalize()) }
}

/** What [file] takes up on storage. The engine writes each piece at its place, so the length says nothing. */
internal fun allocatedBytes(file: File): Long =
    runCatching { Os.stat(file.path).st_blocks * 512L }.getOrDefault(0L)

/**
 * Deletes the torrents used longest ago until the rest fits [limitBytes], and returns what is left in bytes.
 *
 * The engine does this only while it runs, and Android never tidies this folder up: an app that is closed or killed
 * during a film would leave the whole film behind. Only while no engine runs.
 */
internal fun trimTorrentPayload(
    payloadDirectory: File,
    limitBytes: Long,
    sizeOf: (File) -> Long = ::allocatedBytes,
): Long {
    class Torrent(val folder: File) {
        val files = folder.walkTopDown().filter(File::isFile).toList()
        val bytes = files.sumOf(sizeOf)
        val lastUsed = maxOf(folder.lastModified(), files.maxOfOrNull(File::lastModified) ?: 0L)
    }
    val torrents = torrentFolders(payloadDirectory).listFiles(File::isDirectory).orEmpty().map(::Torrent)
    var used = torrents.sumOf(Torrent::bytes)
    for (torrent in torrents.sortedBy(Torrent::lastUsed)) {
        if (used <= limitBytes) break
        if (torrent.folder.deleteRecursively()) used -= torrent.bytes
    }
    return used
}

/** The engine keeps one folder per torrent, named after its hash, below its own "payload" folder. */
private fun torrentFolders(payloadDirectory: File): File = File(payloadDirectory, "payload")
