package com.nuvio.app.features.player

import android.app.Application
import androidx.media3.common.text.Cue
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AddonSubtitleLoadingTest {
    private val folder = kotlin.io.path.createTempDirectory("subtitles").toFile().apply { deleteOnExit() }

    @Test
    fun aSubtitleThatCannotBeLoadedIsReported(): Unit = runBlocking {
        reportsFailure(File(folder, "missing.srt"))
    }

    @Test
    fun aSubtitleWithoutAnyLineIsReported(): Unit = runBlocking {
        reportsFailure(File(folder, "empty.srt").apply { writeText("not a subtitle") })
    }

    private suspend fun reportsFailure(file: File) {
        val failed = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = SidecarSubtitleController(
            scope = scope,
            getPlayer = { null },
            onFailed = { failed.complete(Unit) },
        )
        try {
            assertEquals(true, controller.startSidecarAddonSubtitle(file.toURI().toString()))
            withTimeout(10_000L) { failed.await() }
            assertNull(controller.activeSidecarSubtitleKey)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aDownloadedSubtitleIsReadFromItsFile(): Unit = runBlocking {
        val text = "1\n00:00:01,000 --> 00:00:02,000\nŞu ğüzel ışık\n"
        val file = File(folder, "film.srt").apply { writeText(text) }
        assertEquals(text, loadSubtitleText(file.toURI().toString(), emptyMap()))
    }

    @Test
    fun soundDescriptionsLeaveAddonSubtitles() {
        assertNull(cue("(kapı çalar)").withoutSdhOrNull())
        assertEquals("Gel.", cue("ÇAĞRI: Gel.").withoutSdhOrNull()?.text?.toString())
        val spoken = cue("Öğretmen dedi ki: gel.")
        assertSame(spoken, spoken.withoutSdhOrNull())
    }

    @Test
    fun libmpvGetsTextItCanTake() {
        assertEquals("Şu ♪ ışık", "Şu ♪\u0000 ışık\uD83D\uDE00".forLibmpv())
    }

    private fun cue(text: String): Cue = Cue.Builder().setText(text).build()
}
