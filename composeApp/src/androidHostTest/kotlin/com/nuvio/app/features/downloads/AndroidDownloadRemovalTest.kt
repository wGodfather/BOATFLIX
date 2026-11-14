package com.nuvio.app.features.downloads

import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidDownloadRemovalTest {
    @Test
    fun removingADownloadDeletesItsPartialAndItsOwnTorrentEngineDirectories(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = AndroidDownloadScheduler(context)
        val fileName = "removed-episode.mkv"
        val partial = File(scheduler.directory.apply { mkdirs() }, "$fileName.part").apply { writeText("partial") }
        val (state, cache) = androidTorrentDownloadDirectories(context, fileName)
        listOf(state, cache).forEach { File(it.apply { mkdirs() }, "piece").writeText("x") }
        val otherCache = androidTorrentDownloadDirectories(context, "kept-episode.mkv").second.apply { mkdirs() }

        scheduler.remove(fileName)

        withTimeout(5_000) {
            while (partial.exists() || state.exists() || cache.exists()) delay(10)
        }
        assertTrue(otherCache.isDirectory, "another download keeps its engine cache")
    }
}
