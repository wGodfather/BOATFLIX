package com.nuvio.app.features.player

import com.nuvio.app.features.addons.buildAddonResourceUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubtitleExtraArgsTest {
    @Test
    fun unknownFileLeavesRequestUnchanged() {
        assertNull(subtitleExtraArgs(filename = null, videoSize = null))
        assertNull(subtitleExtraArgs(filename = "  ", videoSize = 0L))
        assertEquals(
            "https://addon.example/subtitles/movie/tt1.json",
            buildAddonResourceUrl("https://addon.example/manifest.json", "subtitles", "movie", "tt1", extraPathSegment = null),
        )
    }

    @Test
    fun sizeAndEncodedFilenameFollowStandardForm() {
        val args = subtitleExtraArgs(filename = "My Movie (2020).mkv", videoSize = 123456L)
        assertEquals("videoSize=123456&filename=My%20Movie%20%282020%29.mkv", args)
        assertEquals(
            "https://addon.example/subtitles/movie/tt1/videoSize=123456&filename=My%20Movie%20%282020%29.mkv.json",
            buildAddonResourceUrl("https://addon.example/manifest.json", "subtitles", "movie", "tt1", extraPathSegment = args),
        )
    }

    @Test
    fun filenameAloneIsEnough() {
        assertEquals("filename=a.mkv", subtitleExtraArgs(filename = "a.mkv", videoSize = null))
    }
}
