package com.nuvio.app.features.addons

import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import okio.GzipSink
import okio.buffer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AddonHttpLimitsTest {
    @Test
    fun aTimeLimitEndsARequestThatGetsNoAnswer(): Unit = runBlocking {
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)) }
            val url = server.url("/manifest.json").toString()
            val elapsed = measureTime {
                assertNull(withTimeoutOrNull(300) { httpGetText(url) })
                assertNull(withTimeoutOrNull(300) { httpRequestRaw("GET", url, emptyMap(), "") })
            }
            assertTrue(elapsed < 10.seconds, "took $elapsed")
        }
    }

    @Test
    fun aSmallAnswerThatUnpacksToAHugeOneIsRefused(): Unit = runBlocking {
        val packed = Buffer()
        GzipSink(packed).buffer().use { gzip ->
            val block = ByteArray(1024 * 1024) { 'a'.code.toByte() }
            repeat(33) { gzip.write(block) }
        }
        MockWebServer().use { server ->
            server.enqueue(MockResponse().addHeader("Content-Encoding", "gzip").setBody(packed))
            assertFailsWith<IOException> { httpGetText(server.url("/manifest.json").toString()) }
        }
    }
}
