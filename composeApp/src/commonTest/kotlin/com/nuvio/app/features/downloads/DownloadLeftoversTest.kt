package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadLeftoversTest {
    private val now = 1_000_000_000_000L
    private val old = now - DownloadLeftoverMinAgeMs - 1

    private fun record(fileName: String, status: DownloadStatus, localFileUri: String? = null) = DownloadItem(
        id = fileName, contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie", videoId = "tt1",
        title = "Film", streamTitle = "Film.2160p", providerName = "BOAT", sourceUrl = "https://example.invalid/f.mkv",
        fileName = fileName, status = status, createdAtEpochMs = 1, updatedAtEpochMs = 1, localFileUri = localFileUri,
    )

    private fun file(name: String, modified: Long = old) = DownloadDirectoryFile(name, 1_000, modified)

    private val orphan = "Old Film 2160p_mh2x0k1a_1.mkv"
    private val paused = "Paused Film_mh2x0k1b_2.mkv"
    private val failed = "Failed Show S01E02 Pilot_mh2x0k1c_3.mp4"
    private val completed = "Done Film_mh2x0k1d_4.mkv"

    private val listing = listOf(
        file("$orphan.part"),
        file("$orphan.part.torrent_identity"),
        file("$paused.part"),
        file("$paused.part.torrent_identity"),
        file("$failed.part"),
        file("$failed.hls_state"),
        file(completed),
        file("$completed.part"),
    )
    private val records = listOf(
        record(paused, DownloadStatus.Paused),
        record(failed, DownloadStatus.Failed),
        record(completed, DownloadStatus.Completed, localFileUri = "file:/C:/Users/x/AppData/Roaming/BOATFLIX/downloads/$completed"),
    )

    private fun names(files: List<DownloadDirectoryFile>) = files.map { it.name }

    @Test fun deletesOnlyUnreferencedPartialsOfTheAppsOwnNaming() {
        assertEquals(
            listOf("$orphan.part", "$orphan.part.torrent_identity"),
            names(selectLeftoverPartialFiles(listing, records, DownloadRecordsLoad.Loaded, now)),
        )
    }

    @Test fun aListThatFailedToLoadDeletesNothing() {
        assertEquals(emptyList(), selectLeftoverPartialFiles(listing, emptyList(), DownloadRecordsLoad.Failed, now))
        assertEquals(emptyList(), selectLeftoverPartialFiles(listing, records, DownloadRecordsLoad.Failed, now))
    }

    @Test fun aKeptUnreadableListDeletesNothingEvenWithMarkers() {
        val withMarker = listing + file("$orphan$DownloadRemovalMarkerSuffix")
        assertEquals(emptyList(), selectLeftoverPartialFiles(withMarker, records, DownloadRecordsLoad.UnreadableBackup, now))
    }

    @Test fun aMissingListDeletesNothingEvenWithMarkers() {
        val withMarker = listing + file("$orphan$DownloadRemovalMarkerSuffix")
        assertEquals(emptyList(), selectLeftoverPartialFiles(withMarker, emptyList(), DownloadRecordsLoad.Missing, now))
    }

    @Test fun anExplicitlyEmptyListSweepsEveryOldPartial() {
        val selected = names(selectLeftoverPartialFiles(listing, emptyList(), DownloadRecordsLoad.Loaded, now))
        assertTrue("$paused.part" in selected && "$failed.hls_state" in selected && "$orphan.part" in selected)
        assertTrue(completed !in selected, "a completed file is never a partial")
    }

    @Test fun recordsOfEveryStatusProtectTheirPartials() {
        for (status in DownloadStatus.entries) {
            val selected = selectLeftoverPartialFiles(listOf(file("$paused.part")), listOf(record(paused, status)),
                DownloadRecordsLoad.Loaded, now)
            assertEquals(emptyList(), selected, "status $status")
        }
    }

    @Test fun referencesIgnoreFileNameCase() {
        val renamed = listOf(file("${paused.lowercase()}.part"))
        assertEquals(emptyList(), selectLeftoverPartialFiles(renamed, records, DownloadRecordsLoad.Loaded, now))
    }

    @Test fun recentFilesWaitUnlessTheAppMarkedThemForRemoval() {
        val recent = listOf(file("$orphan.part", modified = now - 1_000))
        assertEquals(emptyList(), selectLeftoverPartialFiles(recent, records, DownloadRecordsLoad.Loaded, now))
        val marked = recent + file("$orphan$DownloadRemovalMarkerSuffix", modified = now - 1_000)
        assertEquals(listOf("$orphan.part", "$orphan$DownloadRemovalMarkerSuffix"),
            names(selectLeftoverPartialFiles(marked, records, DownloadRecordsLoad.Loaded, now)))
    }

    @Test fun aMarkerNeverOverridesAReference() {
        val marked = listOf(file("$paused.part"), file("$paused$DownloadRemovalMarkerSuffix"))
        assertEquals(emptyList(), selectLeftoverPartialFiles(marked, records, DownloadRecordsLoad.Loaded, now))
    }

    @Test fun markersComeLastSoTheySurviveAFailedDelete() {
        val marked = listOf(file("$orphan$DownloadRemovalMarkerSuffix"), file("$orphan.part"))
        assertEquals(listOf("$orphan.part", "$orphan$DownloadRemovalMarkerSuffix"),
            names(selectLeftoverPartialFiles(marked, records, DownloadRecordsLoad.Loaded, now)))
    }

    @Test fun foreignFilesAreNeverCandidates() {
        val foreign = listOf(
            "notes.part", "movie.mkv.part", "Film_abc.mkv.part", "Film_MH2X_1.mkv.part", "Film_mh2x_1.MKV.part",
            "Film_mh2x_1.mkv.part.bak", "Film_mh2x_1.mkv.partial", "../Film_mh2x_1.mkv.part", "sub/Film_mh2x_1.mkv.part",
            "Film_mh2x_1.verylongext.part", "desktop.ini", "Film_mh2x_1.mkv.subtitles",
        ).map { file(it) }
        assertEquals(emptyList(), selectLeftoverPartialFiles(foreign, emptyList(), DownloadRecordsLoad.Loaded, now))
    }

    @Test fun partialBaseNameFollowsTheDownloadFileNaming() {
        assertEquals(orphan, downloadPartialBaseName("$orphan.part"))
        assertEquals(orphan, downloadPartialBaseName("$orphan.part.torrent_identity"))
        assertEquals(orphan, downloadPartialBaseName("$orphan.hls_state"))
        assertEquals(orphan, downloadPartialBaseName("$orphan$DownloadRemovalMarkerSuffix"))
        assertNull(downloadPartialBaseName(orphan))
        assertNull(downloadPartialBaseName("${"x".repeat(93)}_mh2x_1.mkv.part"))
        assertEquals("download_mh2x_1.mp4", downloadPartialBaseName("download_mh2x_1.mp4.part"))
    }
}
