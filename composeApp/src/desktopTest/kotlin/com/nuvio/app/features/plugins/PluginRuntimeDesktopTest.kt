package com.nuvio.app.features.plugins

import com.nuvio.app.features.plugins.runtime.PluginRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PluginRuntimeDesktopTest {
    /** Another test may have cleared the source list, which pauses the search until the next title is opened. */
    @BeforeTest
    fun searchIsActive() = PluginRuntime.setSearchPaused(false)

    @Test
    fun `desktop runtime executes scraper code`() = runBlocking {
        val results = PluginRuntime.executePlugin(
            code = """
                module.exports.getStreams = async function(tmdbId, mediaType) {
                    return [{
                        title: "Desktop stream " + tmdbId + " " + mediaType,
                        url: "https://example.test/movie.mp4",
                        quality: "1080p",
                        provider: "Desktop Test"
                    }];
                };
            """.trimIndent(),
            tmdbId = "603",
            mediaType = "movie",
            season = null,
            episode = null,
            scraperId = "desktop-runtime-test",
        )

        assertEquals(1, results.size)
        assertEquals("Desktop stream 603 movie", results.single().title)
        assertEquals("https://example.test/movie.mp4", results.single().url)
        assertEquals("1080p", results.single().quality)
        assertEquals("Desktop Test", results.single().provider)
    }

    @Test
    fun `partial torrents reach the host before final completion and preserve file identity`() = runBlocking {
        val partial = mutableListOf<List<PluginRuntimeResult>>()
        val results = PluginRuntime.executePlugin(
            code = """
                module.exports.getStreams = async function() {
                    __emit_streams(JSON.stringify([{title:"Episode", url:"magnet:?xt=urn:btih:0123456789012345678901234567890123456789", infoHash:"0123456789012345678901234567890123456789", fileIdx:9, behaviorHints:{filename:"Suits.S02E09.mkv",videoSize:2000000000}}]));
                    await Promise.resolve();
                    return [];
                };
            """.trimIndent(),
            tmdbId = "tt1632701", mediaType = "series", season = 2, episode = 9,
            scraperId = "partial-runtime-test", onPartialResults = { partial += it },
        )
        assertEquals(1, partial.size)
        assertEquals(9, partial.single().single().fileIdx)
        assertEquals("Suits.S02E09.mkv", partial.single().single().filename)
        assertEquals(2000000000L, partial.single().single().videoSize)
        assertEquals(emptyList(), results)
    }

    @Test
    fun `desktop runtime handles concurrent scraper executions`() = runBlocking {
        val results = coroutineScope {
            (0 until 32).map { index ->
                async(Dispatchers.Default) {
                    PluginRuntime.executePlugin(
                        code = """
                            module.exports.getStreams = async function(tmdbId, mediaType) {
                                await Promise.resolve();
                                return [{
                                    title: "Concurrent stream " + tmdbId + " " + mediaType,
                                    url: "https://example.test/" + tmdbId + ".mp4",
                                    provider: "Desktop Stress Test"
                                }];
                            };
                        """.trimIndent(),
                        tmdbId = index.toString(),
                        mediaType = "movie",
                        season = null,
                        episode = null,
                        scraperId = "desktop-runtime-stress-$index",
                    )
                }
            }.awaitAll()
        }

        assertEquals(32, results.size)
        results.forEachIndexed { index, streams ->
            assertEquals(1, streams.size)
            assertEquals("https://example.test/$index.mp4", streams.single().url)
        }
    }
}
