package com.nuvio.app.features.streams

import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build

private val codecMimeTypes = mapOf(
    StreamVideoCodec.H264 to MediaFormat.MIMETYPE_VIDEO_AVC,
    StreamVideoCodec.H265 to MediaFormat.MIMETYPE_VIDEO_HEVC,
    StreamVideoCodec.AV1 to MediaFormat.MIMETYPE_VIDEO_AV1,
    StreamVideoCodec.VP9 to MediaFormat.MIMETYPE_VIDEO_VP9,
)

private val tenBitProfiles = mapOf(
    StreamVideoCodec.H264 to setOf(CodecProfileLevel.AVCProfileHigh10),
    StreamVideoCodec.H265 to setOf(
        CodecProfileLevel.HEVCProfileMain10,
        CodecProfileLevel.HEVCProfileMain10HDR10,
        CodecProfileLevel.HEVCProfileMain10HDR10Plus,
    ),
    StreamVideoCodec.AV1 to setOf(
        CodecProfileLevel.AV1ProfileMain10,
        CodecProfileLevel.AV1ProfileMain10HDR10,
        CodecProfileLevel.AV1ProfileMain10HDR10Plus,
    ),
    StreamVideoCodec.VP9 to setOf(
        CodecProfileLevel.VP9Profile2,
        CodecProfileLevel.VP9Profile2HDR,
        CodecProfileLevel.VP9Profile2HDR10Plus,
    ),
)

private val standardSizes = listOf(7680 to 4320, 3840 to 2160, 2560 to 1440, 1920 to 1080, 1280 to 720)

// An empty list, like a vendor list that throws, is a failed query and not a device without decoders.
internal actual fun declaredVideoDecoders(): List<DeclaredVideoDecoder>? = runCatching {
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filterNot { it.isEncoder }.flatMap { info ->
        codecMimeTypes.mapNotNull { (codec, mimeType) ->
            val type = info.supportedTypes.firstOrNull { it.equals(mimeType, ignoreCase = true) } ?: return@mapNotNull null
            val capabilities = info.getCapabilitiesForType(type)
            DeclaredVideoDecoder(
                codec = codec,
                hardware = info.isHardwareDecoder(),
                tenBit = capabilities.profileLevels.any { it.profile in tenBitProfiles.getValue(codec) },
                maxWidth = capabilities.videoCapabilities?.let { video ->
                    standardSizes.firstOrNull { (width, height) ->
                        // Sizes off the decoder's alignment (1080 on a 16-pixel one) are refused unless rounded up.
                        video.isSizeSupported(
                            width.roundUpTo(video.widthAlignment),
                            height.roundUpTo(video.heightAlignment),
                        )
                    }?.first
                } ?: 0,
            )
        }
    }
}.getOrNull()?.takeIf { it.isNotEmpty() }

private fun Int.roundUpTo(alignment: Int): Int = (this + alignment - 1) / alignment * alignment

private fun MediaCodecInfo.isHardwareDecoder(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) isHardwareAccelerated
    // Older versions do not say; these are the names of Android's own software decoders.
    else listOf("omx.google.", "c2.android.").none { name.startsWith(it, ignoreCase = true) }
