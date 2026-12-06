package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class DownloadQueueTest {
    private fun item(
        id: String,
        status: DownloadStatus = DownloadStatus.Queued,
        position: Long? = null,
        createdAt: Long = 1,
    ) = DownloadItem(
        id = id, contentType = "movie", parentMetaId = "tt$id", parentMetaType = "movie", videoId = "tt$id",
        title = "Film $id", streamTitle = "Film.2160p", providerName = "BOAT", sourceUrl = "https://example.invalid/$id.mkv",
        fileName = "Film_$id.mkv", status = status, createdAtEpochMs = createdAt, updatedAtEpochMs = createdAt,
        queuePosition = position,
    )

    private fun ids(items: List<DownloadItem>) = items.map { it.id }

    @Test fun twoDownloadsRunAtOnceByDefaultAndOneToFourCanBeChosen() {
        assertEquals(2, DefaultMaxConcurrentDownloads)
        assertEquals(1..4, MaxConcurrentDownloadsRange)
    }

    @Test fun waitingDownloadsStartInQueueOrderUpToTheFreeSlots() {
        // The list is newest first; the queue position, not the list order, decides.
        val items = listOf(item("c", position = 3), item("b", position = 2), item("a", position = 1))
        assertEquals(listOf("a", "b"), ids(nextDownloadsToStart(items, limit = 2)))
        assertEquals(listOf("a"), ids(nextDownloadsToStart(items, limit = 1)))
        assertEquals(listOf("a", "b", "c"), ids(nextDownloadsToStart(items, limit = 4)))
    }

    @Test fun runningDownloadsHoldTheirSlots() {
        val items = listOf(
            item("d", position = 4),
            item("c", position = 3),
            item("b", DownloadStatus.Downloading, position = 2),
            item("a", DownloadStatus.Downloading, position = 1),
        )
        assertEquals(emptyList(), ids(nextDownloadsToStart(items, limit = 2)))
        assertEquals(listOf("c"), ids(nextDownloadsToStart(items, limit = 3)))
        // A limit lowered below what runs stops nothing and starts nothing.
        assertEquals(emptyList(), ids(nextDownloadsToStart(items, limit = 1)))
    }

    @Test fun aSlotFreesWhenADownloadCompletesFailsIsPausedOrIsRemoved() {
        val running = item("a", DownloadStatus.Downloading, position = 1)
        val other = item("b", DownloadStatus.Downloading, position = 2)
        val waiting = item("c", position = 3)
        for (ended in listOf(DownloadStatus.Completed, DownloadStatus.Failed, DownloadStatus.Paused)) {
            val items = listOf(waiting, other, running.copy(status = ended))
            assertEquals(listOf("c"), ids(nextDownloadsToStart(items, limit = 2)), "$ended")
        }
        assertEquals(listOf("c"), ids(nextDownloadsToStart(listOf(waiting, other), limit = 2)), "removed")
    }

    @Test fun onlyWaitingDownloadsAreEverStarted() {
        val items = listOf(
            item("p", DownloadStatus.Paused),
            item("f", DownloadStatus.Failed),
            item("d", DownloadStatus.Completed),
        )
        assertEquals(emptyList(), nextDownloadsToStart(items, limit = 4))
        assertEquals(emptyList(), nextDownloadsToStart(emptyList(), limit = 2))
    }

    @Test fun withoutALimitEveryWaitingDownloadStarts() {
        val items = listOf(item("b", position = 2), item("x", DownloadStatus.Downloading), item("a", position = 1))
        assertEquals(listOf("a", "b"), ids(nextDownloadsToStart(items, limit = null)))
    }

    @Test fun aResumedDownloadGoesToTheEndOfTheQueue() {
        val items = listOf(item("c", position = 7), item("b", position = 5), item("a", DownloadStatus.Paused))
        val position = nextQueuePosition(items)
        assertEquals(8L, position)
        val resumed = items.map { if (it.id == "a") it.copy(status = DownloadStatus.Queued, queuePosition = position) else it }
        assertEquals(listOf("b", "c", "a"), ids(nextDownloadsToStart(resumed, limit = 4)))
        assertEquals(1L, nextQueuePosition(emptyList()))
        assertEquals(1L, nextQueuePosition(listOf(item("old", DownloadStatus.Completed))))
    }

    @Test fun recordsWithoutAPositionComeFirstInCreationOrder() {
        val items = listOf(
            item("new", position = 1, createdAt = 50),
            item("old2", createdAt = 20),
            item("old1", createdAt = 10),
        )
        assertEquals(listOf("old1", "old2", "new"), ids(items.sortedWith(downloadQueueComparator)))
    }

    @Test fun afterARestartRunningDownloadsKeepTheirSlotsAndTheRestOfTheQueueWaits() {
        val items = listOf(
            item("d", position = 4),
            item("c", position = 3),
            item("b", DownloadStatus.Downloading, position = 2),
            item("a", DownloadStatus.Downloading, position = 1),
            item("done", DownloadStatus.Completed),
        )
        val restored = restoreDownloadQueue(items, limit = 2)
        assertSame(items, restored, "nothing to change")
        assertEquals(emptyList(), ids(nextDownloadsToStart(restored, limit = 2)))
    }

    @Test fun aListOfAVersionWithoutAQueueKeepsOnlyAsManyRunningAsTheLimitAllows() {
        // Five parallel downloads of the previous version, newest first, none with a position.
        val items = (5 downTo 1).map { item("d$it", DownloadStatus.Downloading, createdAt = it.toLong()) } +
            item("paused", DownloadStatus.Paused)
        val restored = restoreDownloadQueue(items, limit = 2)
        assertEquals(ids(items), ids(restored), "the list order never changes")
        assertEquals(listOf("d1", "d2"), ids(restored.filter { it.status == DownloadStatus.Downloading }).sorted())
        assertEquals(DownloadStatus.Paused, restored.last().status)
        // The others wait in the order they were started, and start as slots free.
        assertEquals(emptyList(), ids(nextDownloadsToStart(restored, limit = 2)))
        val oneDone = restored.map { if (it.id == "d1") it.copy(status = DownloadStatus.Completed) else it }
        assertEquals(listOf("d3"), ids(nextDownloadsToStart(oneDone, limit = 2)))
        assertEquals(listOf("d3", "d4", "d5"), ids(nextDownloadsToStart(oneDone, limit = 4)))
    }

    @Test fun downloadsThatLostTheirSlotAtARestartWaitAheadOfTheOnesAlreadyWaiting() {
        val items = listOf(
            item("w", position = 4),
            item("c", DownloadStatus.Downloading, position = 3),
            item("b", DownloadStatus.Downloading, position = 2),
            item("a", DownloadStatus.Downloading, position = 1),
        )
        val restored = restoreDownloadQueue(items, limit = 1)
        assertEquals(listOf("a"), ids(restored.filter { it.status == DownloadStatus.Downloading }))
        val done = restored.map { if (it.id == "a") it.copy(status = DownloadStatus.Completed) else it }
        assertEquals(listOf("b"), ids(nextDownloadsToStart(done, limit = 1)))
        assertEquals(listOf("b", "c", "w"), ids(nextDownloadsToStart(done, limit = 4)))
    }

    @Test fun withoutALimitARestartChangesNothing() {
        val items = (1..5).map { item("d$it", DownloadStatus.Downloading) }
        assertSame(items, restoreDownloadQueue(items, limit = null))
    }

    @Test fun waitingDownloadsAreShownLastInTheOrderTheyWillStart() {
        val state = DownloadsUiState(listOf(
            item("q2", position = 6),
            item("run", DownloadStatus.Downloading, position = 4),
            item("q1", position = 5),
            item("done", DownloadStatus.Completed),
            item("paused", DownloadStatus.Paused),
        ))
        assertEquals(listOf("run", "paused", "q1", "q2"), ids(state.activeItems))
        assertEquals(listOf("done"), ids(state.completedItems))
    }

    @Test fun aListStoredByThePreviousVersionLoadsUnchanged() {
        // Written by the version before the queue: no queuePosition, no downloadDirectory.
        val stored = """{"items":[
            {"id":"mh2x0k1a_1","contentType":"series","parentMetaId":"tt1","parentMetaType":"series","videoId":"tt1:1:2",
             "title":"Show","seasonNumber":1,"episodeNumber":2,"episodeTitle":"Two","streamTitle":"Show.S01","providerName":"BOAT",
             "sourceUrl":"magnet:?xt=urn:btih:aaaa","localFileUri":null,"fileName":"Show S01E02 Two_mh2x0k1a_1.mkv",
             "status":"Downloading","downloadedBytes":400,"totalBytes":1000,"errorMessage":null,
             "createdAtEpochMs":10,"updatedAtEpochMs":20,"p2pInfoHash":"aaaa","p2pFileIdx":3,"isHlsDownload":false,
             "selectedTorrentFilename":"Show/S01E02.mkv","selectedTorrentFileIndex":3,"torrentPackBytes":9000},
            {"id":"mh2x0k1b_2","contentType":"movie","parentMetaId":"tt2","parentMetaType":"movie","videoId":"tt2",
             "title":"Film","streamTitle":"Film.2160p","providerName":"BOAT","sourceUrl":"https://example.invalid/f.mkv",
             "localFileUri":"file:/C:/downloads/Film_mh2x0k1b_2.mkv","fileName":"Film_mh2x0k1b_2.mkv",
             "status":"Completed","downloadedBytes":1000,"totalBytes":1000,"createdAtEpochMs":5,"updatedAtEpochMs":6},
            {"id":"mh2x0k1c_3","contentType":"movie","parentMetaId":"tt3","parentMetaType":"movie","videoId":"tt3",
             "title":"Other","streamTitle":"Other.1080p","providerName":"BOAT","sourceUrl":"https://example.invalid/o.mkv",
             "fileName":"Other_mh2x0k1c_3.mkv","status":"Paused","createdAtEpochMs":7,"updatedAtEpochMs":8},
            {"id":"mh2x0k1d_4","contentType":"movie","parentMetaId":"tt4","parentMetaType":"movie","videoId":"tt4",
             "title":"Broken","streamTitle":"Broken.1080p","providerName":"BOAT","sourceUrl":"https://example.invalid/b.mkv",
             "fileName":"Broken_mh2x0k1d_4.mkv","status":"Failed","errorMessage":"HTTP 503","createdAtEpochMs":9,"updatedAtEpochMs":9}
        ]}"""
        val items = assertNotNull(decodeStoredDownloadItemsOrNull(stored))
        assertEquals(
            listOf(DownloadStatus.Downloading, DownloadStatus.Completed, DownloadStatus.Paused, DownloadStatus.Failed),
            items.map { it.status },
        )
        items.forEach { item ->
            assertNull(item.queuePosition, item.id)
            assertNull(item.downloadDirectory, item.id)
        }
        val episode = items.first()
        assertEquals(400L, episode.downloadedBytes)
        assertEquals(3, episode.selectedTorrentFileIndex)
        assertEquals("file:/C:/downloads/Film_mh2x0k1b_2.mkv", items[1].localFileUri)
        assertEquals("HTTP 503", items[3].errorMessage)
        // Within the limit nothing about the list changes after the restart.
        assertSame(items, restoreDownloadQueue(items, limit = DefaultMaxConcurrentDownloads))
    }

    @Test fun aWaitingDownloadAndItsFolderSurviveTheStoredList() {
        val stored = """{"items":[
            {"id":"mh2x0k1e_5","contentType":"movie","parentMetaId":"tt5","parentMetaType":"movie","videoId":"tt5",
             "title":"Later","streamTitle":"Later.1080p","providerName":"BOAT","sourceUrl":"https://example.invalid/l.mkv",
             "fileName":"Later_mh2x0k1e_5.mkv","status":"Queued","createdAtEpochMs":11,"updatedAtEpochMs":11,
             "queuePosition":7,"downloadDirectory":"D:\\Filmler"}
        ]}"""
        val item = assertNotNull(decodeStoredDownloadItemsOrNull(stored)).single()
        assertEquals(DownloadStatus.Queued, item.status)
        assertEquals(7L, item.queuePosition)
        assertEquals("D:\\Filmler", item.downloadDirectory)
    }

    @Test fun downloadSettingsFallBackToTheDefaultsAndStayInRange() {
        assertEquals(DownloadsSettings(maxConcurrentDownloads = 2, downloadFolder = null), decodeDownloadsSettings(null))
        assertEquals(DownloadsSettings(), decodeDownloadsSettings("  "))
        assertEquals(DownloadsSettings(), decodeDownloadsSettings("not json"))
        assertEquals(4, decodeDownloadsSettings("""{"maxConcurrentDownloads":99}""").maxConcurrentDownloads)
        assertEquals(1, decodeDownloadsSettings("""{"maxConcurrentDownloads":0}""").maxConcurrentDownloads)
        assertNull(decodeDownloadsSettings("""{"downloadFolder":"  "}""").downloadFolder)
        assertEquals(DownloadsSettings(), decodeDownloadsSettings("""{"somethingNewer":true}"""))

        val chosen = DownloadsSettings(maxConcurrentDownloads = 3, downloadFolder = "D:\\Filmler")
        assertEquals(chosen, decodeDownloadsSettings(encodeDownloadsSettings(chosen)))
    }
}
