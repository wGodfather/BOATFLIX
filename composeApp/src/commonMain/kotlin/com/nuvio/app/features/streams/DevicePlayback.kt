package com.nuvio.app.features.streams

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

enum class StreamVideoCodec { H264, H265, AV1, VP9 }

/** The video format a source states. [tenBit] is false and [width] 0 when the label does not say. */
internal data class StreamVideoFormat(val codec: StreamVideoCodec, val tenBit: Boolean, val width: Int)

/** Null when the source states no codec, or several: without one there is nothing to ask the device about. */
internal fun StreamItem.videoFormat(): StreamVideoFormat? = facts.videoFormat

internal fun StreamItem.statedVideoFormat(): StreamVideoFormat? {
    val parsed = clientResolve?.stream?.raw?.parsed
    val text = (listOf(behaviorHints.filename, name, title, description, parsed?.codec, parsed?.bitDepth) + parsed?.hdr.orEmpty())
        .filterNotNull().joinToString(" ")
    val codec = labelVideoCodec(text) ?: return null
    return StreamVideoFormat(codec, labelStatesTenBit(text), displayResolution())
}

/** A video decoder as the device declares it. [maxWidth]: the largest standard picture width it accepts. */
data class DeclaredVideoDecoder(
    val codec: StreamVideoCodec,
    val hardware: Boolean,
    val tenBit: Boolean,
    val maxWidth: Int,
)

internal enum class DevicePlayback {
    /** A hardware decoder plays it, or nothing is known: never a reason to warn or to rank lower. */
    Fine,
    /** No hardware decoder for the format: the player decodes it in software. */
    Software,
    /** Software decoding at 2160p and above, or a picture larger than the hardware decoder declares. */
    MayStutter,
}

/** [decoders] null: the platform makes no statement about its decoders. */
internal fun StreamItem.devicePlayback(decoders: List<DeclaredVideoDecoder>?): DevicePlayback {
    if (decoders == null) return DevicePlayback.Fine
    val format = videoFormat() ?: return DevicePlayback.Fine
    val tier = resolutionTier(format.width)
    val hardware = decoders.filter { it.hardware && it.codec == format.codec && (it.tenBit || !format.tenBit) }
    return when {
        hardware.isEmpty() -> if (tier >= resolutionTier(3840)) DevicePlayback.MayStutter else DevicePlayback.Software
        // Tiers, not widths: a cinematic 4K picture may be 4096 wide.
        hardware.none { resolutionTier(it.maxWidth) >= tier } -> DevicePlayback.MayStutter
        else -> DevicePlayback.Fine
    }
}

/** The device's video decoders, or null for no statement. May take a while: never call it on the main thread. */
internal expect fun declaredVideoDecoders(): List<DeclaredVideoDecoder>?

/** The device's answer, asked for once per app start and in the background. */
internal object DeviceVideoDecoders {
    private val answer = MutableStateFlow<List<DeclaredVideoDecoder>?>(null)
    private val query = CoroutineScope(Dispatchers.Default).launch(start = CoroutineStart.LAZY) {
        answer.value = declaredVideoDecoders()
    }

    /** Null until the device has answered. The first read asks it. */
    val declared: StateFlow<List<DeclaredVideoDecoder>?>
        get() {
            query.start()
            return answer
        }
}
