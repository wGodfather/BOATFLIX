package com.nuvio.app.features.downloads

/** How the stored download records were read for the leftover sweep. */
internal enum class DownloadRecordsLoad {
    /** Every stored list was read and parsed. */
    Loaded,
    /** No stored list exists (file or keys missing, or a blank value): nothing proves a partial file is unused. */
    Missing,
    /** A stored list could not be read or parsed. */
    Failed,
    /** A copy of an unparsable list is kept (any profile): the lists are not trustworthy until it is gone. */
    UnreadableBackup,
}

/** One plain file directly inside the app's downloads directory. */
internal data class DownloadDirectoryFile(val name: String, val sizeBytes: Long, val lastModifiedEpochMs: Long)

/** Left next to a partial file the app could not delete yet (still locked); the next start removes both. */
internal const val DownloadRemovalMarkerSuffix = ".part.delete"

/** Unmarked leftovers this recent may still be written by another running instance; they wait. */
internal const val DownloadLeftoverMinAgeMs = 10L * 60L * 1_000L

// Partial and sidecar files the downloader writes next to "<fileName>": the transfer itself, the
// torrent identity, the HLS checkpoint and the removal marker.
private val downloadPartialSuffixes = listOf(".part", ".part.torrent_identity", ".hls_state", DownloadRemovalMarkerSuffix)

// buildFileName in DownloadsRepository: "<sanitized title, max 92>_<base36 time>_<base36 ordinal>.<ext>".
// The title is sanitizeDownloadFileName's output (older versions kept only [A-Za-z0-9._ -], a subset).
private val downloadFileNamePattern = Regex("[^\\\\/:*?\"<>|\\x00-\\x1F\\x7F]{1,92}_[0-9a-z]+_[0-9a-z]+\\.[a-z0-9]{2,5}")

/** The download file a partial or sidecar belongs to, or null when [name] is not one of the app's own. */
internal fun downloadPartialBaseName(name: String): String? {
    val suffix = downloadPartialSuffixes.firstOrNull { name.endsWith(it) } ?: return null
    return name.removeSuffix(suffix).takeIf { downloadFileNamePattern.matches(it) }
}

/**
 * Which files of the downloads directory listing the startup sweep deletes. Nothing unless every
 * stored list was read ([load] is Loaded; an explicitly stored empty list counts, a blank or
 * missing one does not). Only the app's own partial naming, never a file a record of any status
 * references, never a completed file. Unmarked files modified within [DownloadLeftoverMinAgeMs]
 * wait for a later start. Removal markers come last, so a marker survives when deleting its
 * partial file fails.
 */
internal fun selectLeftoverPartialFiles(
    files: List<DownloadDirectoryFile>,
    records: List<DownloadItem>,
    load: DownloadRecordsLoad,
    nowEpochMs: Long,
): List<DownloadDirectoryFile> {
    if (load != DownloadRecordsLoad.Loaded) return emptyList()
    // Compared without case: Windows and macOS file names are case-insensitive.
    val referenced = records.flatMap { record ->
        listOfNotNull(record.fileName, record.localFileUri?.substringAfterLast('/')?.substringAfterLast('\\'))
    }.map { it.lowercase() }.toSet()
    val marked = files.mapNotNull { file ->
        file.name.takeIf { it.endsWith(DownloadRemovalMarkerSuffix) }?.removeSuffix(DownloadRemovalMarkerSuffix)
    }.toSet()
    return files.filter { file ->
        val base = downloadPartialBaseName(file.name) ?: return@filter false
        when {
            base.lowercase() in referenced -> false
            base in marked -> true
            else -> nowEpochMs - file.lastModifiedEpochMs >= DownloadLeftoverMinAgeMs
        }
    }.sortedBy { it.name.endsWith(DownloadRemovalMarkerSuffix) }
}
