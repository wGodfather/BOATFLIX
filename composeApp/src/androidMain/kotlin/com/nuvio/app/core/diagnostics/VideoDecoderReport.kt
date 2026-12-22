package com.nuvio.app.core.diagnostics

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil

/**
 * Logs every decoder the device offers for [format]: `profile` tells whether the codec profile and level fit,
 * `full` also counts size and frame rate. On its own thread, as listing the codecs asks the media service.
 */
@OptIn(UnstableApi::class)
internal fun logVideoDecoders(tag: String, format: Format) {
    val report = Runnable {
        try {
            val decoders = MediaCodecUtil.getDecoderInfosSoftMatch(MediaCodecSelector.DEFAULT, format, false, false)
            DiagLog.i(
                tag,
                "decoders mime=${format.sampleMimeType} codecs=${format.codecs} count=${decoders.size}" +
                    decoders.joinToString("") { decoder ->
                        " [${decoder.name} type=${if (decoder.softwareOnly) "software" else if (decoder.hardwareAccelerated) "hardware" else "unknown"} " +
                            "mime=${decoder.codecMimeType} " +
                            "profile=${runCatching { decoder.isFormatFunctionallySupported(format) }.getOrNull()} " +
                            "full=${runCatching { decoder.isFormatSupported(format) }.getOrNull()}]"
                    },
            )
        } catch (error: Throwable) {
            DiagLog.w(tag, "decoders mime=${format.sampleMimeType} could not be listed", error)
        }
    }
    runCatching { Thread(report, "boatflix-decoder-report").apply { isDaemon = true }.start() }
}
