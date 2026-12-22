package com.nuvio.app.features.downloads

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ReplacingRenameAtomicFile::class])
class AndroidTorrentDownloadCleanupTest {
    private val context = RuntimeEnvironment.getApplication()
    private val scheduler = AndroidDownloadScheduler(context).also { it.directory.mkdirs() }

    /** Two episodes of one torrent share the hash, never the engine directories. */
    private fun episode(number: Int) = downloadItem("magnet:?xt=urn:btih:${"a".repeat(40)}", "episode-$number").copy(
        fileName = "episode-$number.mkv", p2pInfoHash = "a".repeat(40), seasonNumber = 1, episodeNumber = number,
    )

    private fun engineDirectories(item: DownloadItem): List<File> =
        androidTorrentDownloadDirectories(context, item.fileName).toList()

    private fun begin(item: DownloadItem, status: DownloadStatus): AndroidDownloadTransfer {
        engineDirectories(item).forEach { File(it.apply { mkdirs() }, "piece").writeText("x") }
        val transfer = scheduler.store.begin(item)
        scheduler.store.update(item.fileName, transfer.generation) { it.copy(item = it.item.copy(status = status)) }
        return transfer
    }

    private fun video(item: DownloadItem) = File(scheduler.directory, item.fileName)
    private fun partial(item: DownloadItem) = File(scheduler.directory, "${item.fileName}.part")

    // The native engine does not load on the host; a video already renamed takes the same way to the end.
    @Test
    fun finishingATorrentDownloadDeletesItsEngineFilesOnly(): Unit = runBlocking {
        val paused = episode(2)
        begin(paused, DownloadStatus.Paused)
        partial(paused).writeText("half")
        val finishing = episode(1)
        val transfer = begin(finishing, DownloadStatus.Downloading)
        video(finishing).writeText("video")

        assertFalse(scheduler.execute(transfer) { })

        assertEquals(DownloadStatus.Completed, scheduler.store.get(finishing.fileName)?.item?.status)
        assertEquals("video", video(finishing).readText())
        assertTrue(engineDirectories(finishing).none { it.exists() })
        assertTrue(engineDirectories(paused).all { File(it, "piece").isFile })
        assertEquals("half", partial(paused).readText())
    }

    @Test
    fun startupSweepOnlyTouchesFinishedDownloads(): Unit = runBlocking {
        val kept = listOf(
            episode(1) to DownloadStatus.Paused,
            episode(2) to DownloadStatus.Failed,
            episode(3) to DownloadStatus.Downloading,
        )
        kept.forEach { (item, status) ->
            begin(item, status)
            partial(item).writeText("half")
        }
        val finished = episode(4)
        begin(finished, DownloadStatus.Completed)
        video(finished).writeText("video")
        val missingVideo = episode(5)
        begin(missingVideo, DownloadStatus.Completed)

        scheduler.removeFinishedTorrentDirectories()

        assertTrue(engineDirectories(finished).none { it.exists() })
        assertEquals("video", video(finished).readText())
        kept.forEach { (item, _) ->
            assertTrue(engineDirectories(item).all { File(it, "piece").isFile }, item.id)
            assertEquals("half", partial(item).readText())
        }
        assertTrue(engineDirectories(missingVideo).all { it.isDirectory }, "nothing proves this download is complete")
    }
}
