package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class SubtitleRequestHeadersTest {
    private val source = "https://media.example.com/films/a.mkv"
    private val headers = mapOf(
        "Authorization" to "Basic fixture",
        "proxy-authorization" to "Basic fixture",
        "COOKIE" to "session=fixture",
        "Referer" to "https://media.example.com/",
        "User-Agent" to "Test",
    )
    private val harmless = mapOf("Referer" to "https://media.example.com/", "User-Agent" to "Test")

    private fun sentTo(subtitleUrl: String, sourceUrl: String = source) = headersForSubtitle(subtitleUrl, sourceUrl, headers)

    @Test
    fun theSourcesOwnServerGetsEverything() {
        assertEquals(headers, sentTo("https://media.example.com/subs/a.srt"))
        assertEquals(headers, sentTo("HTTPS://Media.Example.com:443/a.srt?lang=tr"))
    }

    @Test
    fun otherServersDoNotGetTheLogin() {
        assertEquals(harmless, sentTo("https://subs.example.org/a.srt"))
        assertEquals(harmless, sentTo("https://sub.media.example.com/a.srt"))
        assertEquals(harmless, sentTo("http://media.example.com/a.srt"))
        assertEquals(harmless, sentTo("https://media.example.com:8443/a.srt"))
    }

    @Test
    fun addressesThatOnlyLookLikeTheSourceDoNotGetTheLogin() {
        assertEquals(harmless, sentTo("https://media.example.com@subs.example.org/a.srt"))
        assertEquals(harmless, sentTo("https://subs.example.org/?https://media.example.com/"))
        assertEquals(harmless, sentTo("https://media.example.com\\@subs.example.org/a.srt"))
        assertEquals(harmless, sentTo("not an address"))
    }

    @Test
    fun aSourceWithoutAWebAddressSharesNoLogin() {
        assertEquals(harmless, sentTo("https://subs.example.org/a.srt", sourceUrl = "torrent://abc"))
        assertEquals(harmless, sentTo("torrent://abc", sourceUrl = "torrent://abc"))
    }

    @Test
    fun ipv6HostsAndPortsAreCompared() {
        assertEquals(headers, sentTo("http://[::1]:8080/a.srt", sourceUrl = "http://[::1]:8080/a.mkv"))
        assertEquals(harmless, sentTo("http://[::1]:8081/a.srt", sourceUrl = "http://[::1]:8080/a.mkv"))
    }
}
