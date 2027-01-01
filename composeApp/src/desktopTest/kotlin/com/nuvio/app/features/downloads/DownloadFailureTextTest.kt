package com.nuvio.app.features.downloads

import java.io.IOException
import java.net.ConnectException
import java.net.http.HttpTimeoutException
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.download_failed
import nuvio.composeapp.generated.resources.error_server
import nuvio.composeapp.generated.resources.error_timeout
import nuvio.composeapp.generated.resources.v151_dwn_source_refused
import nuvio.composeapp.generated.resources.v151_dwn_source_unreachable
import org.jetbrains.compose.resources.getString
import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadFailureTextTest {
    @Test fun technicalErrorsBecomeSentencesForTheViewer() = runBlocking {
        for ((error, text) in listOf(
            IllegalStateException("Download failed with HTTP 403") to Res.string.v151_dwn_source_refused,
            IllegalStateException("Download failed with HTTP 404") to Res.string.v151_dwn_source_refused,
            IllegalStateException("Download failed with HTTP 503") to Res.string.error_server,
            ConnectException() to Res.string.v151_dwn_source_unreachable,
            HttpTimeoutException("request timed out") to Res.string.error_timeout,
            IOException("unexpected end of stream") to Res.string.download_failed,
            NullPointerException() to Res.string.download_failed,
        )) {
            assertEquals(getString(text), downloadFailureMessage(error), "$error")
        }
    }

    @Test fun aTextWrittenForTheViewerIsKept() = runBlocking {
        val text = notEnoughSpaceMessage(5L * 1024 * 1024 * 1024)
        assertEquals(text, downloadFailureMessage(IllegalStateException(text)))
    }
}
