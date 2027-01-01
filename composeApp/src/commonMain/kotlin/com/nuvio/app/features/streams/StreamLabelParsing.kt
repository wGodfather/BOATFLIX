package com.nuvio.app.features.streams

/** Release quality of a cam-type release (CAM, TS, TC, SCR): strictly below an unknown release, which is 0. */
internal const val CAM_RELEASE_QUALITY_RANK = -1

// A label is read as tokens: runs of letters and digits. "DTS-HD.MA" is "DTS", "HD", "MA"; "HDRip" is one token.
private val labelToken = Regex("[\\p{L}\\p{N}]+")

/**
 * The width a release label states, 0 when it states none. A resolution written out with "p" (2160p, 1080p, 720p,
 * 480p) decides alone, the highest one when there are several: "1080p.UHD.BluRay" is 1080p. Only without one do the
 * words (8K, 4K, UHD, QHD, FHD, HD, SD) and bare numbers count.
 */
internal fun labelResolutionWidth(text: String): Int {
    val tokens = labelToken.findAll(text.lowercase()).map { it.value }.toList()
    val stated = tokens.maxOfOrNull { token ->
        when (token) {
            "4320p" -> 7680
            "2160p" -> 3840
            "1440p" -> 2560
            "1080p" -> 1920
            "720p" -> 1280
            "576p" -> 1024
            "480p" -> 854
            else -> 0
        }
    } ?: 0
    if (stated > 0) return stated
    return tokens.indices.maxOfOrNull { index ->
        when (tokens[index]) {
            "4320", "8k" -> 7680
            "2160", "4k", "uhd" -> 3840
            "1440", "qhd" -> 2560
            "1080", "fhd" -> 1920
            "720" -> 1280
            "hd" -> if (isResolutionHd(tokens, index)) 1280 else 0
            "576" -> 1024
            "480", "sd" -> 854
            else -> 0
        }
    } ?: 0
}

// "HD" next to these tokens names an audio format (DTS-HD, True-HD, HD MA) or a release type (HD-Rip, HD-TS).
private val tokensBeforeNonResolutionHd = setOf("dts", "true")
private val tokensAfterNonResolutionHd = setOf("ma", "hr", "hra", "audio", "master", "rip", "tv", "ts", "tc", "cam")

private fun isResolutionHd(tokens: List<String>, index: Int): Boolean =
    tokens.getOrNull(index - 1) !in tokensBeforeNonResolutionHd &&
        tokens.getOrNull(index + 1) !in tokensAfterNonResolutionHd

/**
 * 6: remux, 5: Blu-ray, 4: WEB-DL, 3: WEBRip, 2: HDTV or HDRip, 1: DVDRip, 0: unknown,
 * [CAM_RELEASE_QUALITY_RANK]: a cam-type release, a recording from a cinema or a preview copy.
 *
 * Words that mean nothing else (HDCAM, CAMRip, TELESYNC, HDTS, HDTC, DVDSCR...) always make a cam release. The short
 * forms CAM, TS, TC and SCR count only as a token of their own written in capitals, and like "Telecine" and
 * "Screener" only when the label names no real source (Blu-ray, WEB-DL, HDTV...): "Cats", "DTS", "It's", a title
 * called "Cam" and the ".ts" file extension are not cam releases.
 */
internal fun labelQualityRank(text: String): Int {
    val tokens = labelToken.findAll(text).toList()
    if (tokens.any { it.value.lowercase() in camReleaseWords }) return CAM_RELEASE_QUALITY_RANK
    val lower = text.lowercase()
    val source = when {
        "remux" in lower -> 6
        bluRayLabel.containsMatchIn(lower) -> 5
        webDlLabel.containsMatchIn(lower) -> 4
        webRipLabel.containsMatchIn(lower) -> 3
        "hdtv" in lower || "hdrip" in lower -> 2
        "dvdrip" in lower -> 1
        else -> 0
    }
    return if (source == 0 && hasCamReleaseAbbreviation(text, tokens)) CAM_RELEASE_QUALITY_RANK else source
}

private val bluRayLabel = Regex("blu[ ._-]?ray|bdrip|brrip")
private val webDlLabel = Regex("web[ ._-]?dl")
private val webRipLabel = Regex("web[ ._-]?rip")

private val camReleaseWords = setOf(
    "camrip", "hdcam", "hdcamrip", "hqcam", "telesync", "hdts", "tsrip", "hdtc", "dvdscr", "dvdscreener", "bdscr",
)
private val ambiguousCamReleaseWords = setOf("telecine", "screener")

private fun hasCamReleaseAbbreviation(text: String, tokens: List<MatchResult>): Boolean =
    tokens.withIndex().any { (index, token) ->
        when (token.value) {
            "CAM", "TC", "SCR" -> true
            // Not the transport stream container: "MPEG-TS", or ".ts" closing a file name.
            "TS" -> tokens.getOrNull(index - 1)?.value?.lowercase() !in transportStreamPrefixes &&
                !closesFileName(text, token.range)
            else -> token.value.lowercase() in ambiguousCamReleaseWords
        }
    }

private val transportStreamPrefixes = setOf("mpeg", "mpeg2")

private fun closesFileName(text: String, range: IntRange): Boolean =
    text.getOrNull(range.first - 1) == '.' && (text.getOrNull(range.last + 1)?.isWhitespace() ?: true)

/** The video codec a label states; null when it states none, or several that contradict each other. */
internal fun labelVideoCodec(text: String): StreamVideoCodec? {
    val tokens = labelToken.findAll(text.lowercase()).map { it.value }.toList()
    return tokens.mapIndexedNotNull { index, token ->
        when (token) {
            "x264", "h264", "avc" -> StreamVideoCodec.H264
            "x265", "h265", "hevc" -> StreamVideoCodec.H265
            "av1" -> StreamVideoCodec.AV1
            "vp9" -> StreamVideoCodec.VP9
            // "H.264" is two tokens; the number alone says nothing.
            "264" -> StreamVideoCodec.H264.takeIf { tokens.getOrNull(index - 1) in splitCodecPrefixes }
            "265" -> StreamVideoCodec.H265.takeIf { tokens.getOrNull(index - 1) in splitCodecPrefixes }
            else -> null
        }
    }.distinct().singleOrNull()
}

private val splitCodecPrefixes = setOf("h", "x")

/** True when a label states 10-bit video. HDR and Dolby Vision are always 10-bit; "DV" counts only in capitals. */
internal fun labelStatesTenBit(text: String): Boolean {
    val tokens = labelToken.findAll(text).map { it.value }.toList()
    val lower = tokens.map { it.lowercase() }
    return "DV" in tokens || lower.any { it in tenBitWords } ||
        lower.zipWithNext().any { it in tenBitWordPairs }
}

private val tenBitWords = setOf("10bit", "10bits", "hi10", "hi10p", "main10", "hdr", "hdr10", "hdr10p", "hdr10plus", "dovi")
private val tenBitWordPairs = setOf("10" to "bit", "10" to "bits", "main" to "10", "dolby" to "vision")
