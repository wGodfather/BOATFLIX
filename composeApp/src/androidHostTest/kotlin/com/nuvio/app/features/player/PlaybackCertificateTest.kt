package com.nuvio.app.features.player

import android.app.Application
import android.net.Uri
import androidx.media3.datasource.DataSpec
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.security.KeyStore
import java.security.cert.CertificateException
import java.util.Base64
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlaybackCertificateTest {
    @Test
    fun aServerWithAnUntrustedCertificateGetsNoRequest() {
        var requests = 0
        val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.httpsConfigurator = HttpsConfigurator(selfSignedContext())
        server.createContext("/") { exchange ->
            requests++
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
        try {
            val url = "https://127.0.0.1:${server.address.port}/key/video.mkv"

            val playerError = assertFailsWith<IOException> { openInPlayer(url) }
            assertTrue(isCertificateError(playerError), playerError.stackTraceToString())

            val connectionError = assertFailsWith<IOException> {
                PlayerPlaybackNetworking.openConnection(url, emptyMap(), "GET", 5_000, 5_000).responseCode
            }
            assertTrue(isCertificateError(connectionError), connectionError.stackTraceToString())

            assertEquals(0, requests)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun aPlainLocalStreamStillOpens() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.sendResponseHeaders(200, 4)
            exchange.responseBody.use { it.write(byteArrayOf(1, 2, 3, 4)) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/stream"
            assertEquals(4, openInPlayer(url))
            assertEquals(200, PlayerPlaybackNetworking.openConnection(url, emptyMap(), "GET", 5_000, 5_000).responseCode)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun onlyARefusedCertificateCountsAsACertificateError() {
        val refused = SSLHandshakeException("x").apply { initCause(CertificateException("Trust anchor not found")) }
        assertTrue(isCertificateError(IOException(refused)))
        assertTrue(isCertificateError(IOException(SSLPeerUnverifiedException("Hostname example.com not verified"))))

        assertFalse(isCertificateError(SSLHandshakeException("Connection closed by peer")))
        assertFalse(isCertificateError(IOException(ConnectException("Connection refused"))))
        assertEquals(null, certificateErrorMessageOrNull(IOException("unexpected end of stream")))
    }

    private fun openInPlayer(url: String): Long {
        val source = PlayerPlaybackNetworking.createHttpDataSourceFactory().createDataSource()
        return try {
            source.open(DataSpec(Uri.parse(url)))
        } finally {
            source.close()
        }
    }

    private fun selfSignedContext(): SSLContext {
        val password = "changeit".toCharArray()
        val store = KeyStore.getInstance("PKCS12")
        store.load(Base64.getMimeDecoder().decode(TEST_KEY_STORE).inputStream(), password)
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keys.init(store, password)
        return SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
    }

    private companion object {
        /** A throwaway self-signed certificate for 127.0.0.1, made only for this test and trusted by nobody. */
        const val TEST_KEY_STORE = """
            MIIEBgIBAzCCA7AGCSqGSIb3DQEHAaCCA6EEggOdMIIDmTCCASAGCSqGSIb3DQEHAaCCAREEggENMIIBCTCCAQUGCyqGSIb3DQEM
            CgECoIG9MIG6MGYGCSqGSIb3DQEFDTBZMDgGCSqGSIb3DQEFDDArBBR//tPTSqhbl+eqeLFnc0HR6mCVWgICJxACASAwDAYIKoZI
            hvcNAgkFADAdBglghkgBZQMEASoEEHKy4toT12HpQGXva0ChE+oEUMWm2EuAaKzbu0MTfcrF4ZUktaNlXF85BGX1nlv4XTgf0n3A
            U8SXmu0ek2LOsE1Q9VJbwAKJmJ+1IgWJJEAWzyR1p7eMX7GlCBLZgrQH/ZXIMTYwEQYJKoZIhvcNAQkUMQQeAgB0MCEGCSqGSIb3
            DQEJFTEUBBJUaW1lIDE3OTg3NjEwMTk5MjEwggJxBgkqhkiG9w0BBwagggJiMIICXgIBADCCAlcGCSqGSIb3DQEHATBmBgkqhkiG
            9w0BBQ0wWTA4BgkqhkiG9w0BBQwwKwQU2JaWLExpUv9H3srH2CZcM46mTCsCAicQAgEgMAwGCCqGSIb3DQIJBQAwHQYJYIZIAWUD
            BAEqBBCmG+uz+KMmaCx5Fj8CCmVdgIIB4Obu18B9J/VGZbM0ugiUZuaFVATZQEsnX10+Jy8+7+22l9azUnRzDNB0ch9L3htUdHRx
            edjTf6nIVHzJXCc+oFgEISeqgVVQBW61gnTwlz86W0MfHhiVB+Uxr8SqosyqeX3FSWeNtRQY5h4qyCN0r48YNTZOlsfsAy51IjzA
            SL7FmTbI1C4aqRQWNU+OepjeStbcVjxfnrDyBze33P8jzOX/DQJVMlOaZyxGjJShf1z4F0qgG0OpnckzkvWDDR9FOVVGCjGIfwV5
            YVkxgUQDmbnfkXzXkqip1LPceDY+a2Vu2DNry3TZJI8YvFLVc07oVxwC9b1dlANtGRLcDj/ZZ8Tc5LyV37gNvNTKUOYbQsCRB9Dy
            P+/jM6BVR0lRlt9CQByWICi4evvDesWfkPjwAe99pQzR6jakc9miQ/dhJnjaZpcK51wx98+zBCGhyOQziWlcjOd6hL7XStyw2Rnc
            Bmhr5mumtXTbi1BJtxNQoVUV1nKb6i/y0lhkpdofwNc4ma0Hm1vCDpmBDJTmVPB/r898jq7ctbISPGruJpAB/ZoNkB9lVM2RcPX7
            HvtAVuuP74brpPmFXu8qwPNhVAu1PoXnMzqMSrRFyhdtn8bc4vDZDRs7CY3NmLe5901ze4w/hDBNMDEwDQYJYIZIAWUDBAIBBQAE
            IDd48wWvSQNRvdfmn/aFZaZi8Pbs8OOS29LUDiS4+3byBBSkQydqJZgvpEXYkTlk4C1qdQpPvAICJxA=
        """
    }
}
