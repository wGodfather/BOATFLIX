package com.nuvio.app.features.player

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Decodes downloaded subtitle bytes. A BOM decides first, then valid UTF-8 is taken as UTF-8.
 * Anything else is a legacy file: the charset the server declared, else windows-1254 for Turkish, windows-1252 otherwise.
 */
internal fun decodeSubtitleBytes(bytes: ByteArray, turkish: Boolean, declaredCharset: String? = null): String {
    if (bytes.size >= 3 &&
        bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
    ) {
        return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
    }
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
    }
    if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    }
    if (isValidUtf8(bytes)) return String(bytes, Charsets.UTF_8)
    // A charset the server states (other than the UTF-8 the bytes just failed) is trusted before guessing.
    // Servers send Latin-1 or ASCII as a default for text files, so for Turkish that label is not believed.
    declaredCharset?.trim()?.trim('"')?.lowercase()
        ?.takeIf { it.isNotEmpty() && it != "utf-8" }
        ?.takeUnless { turkish && it in setOf("iso-8859-1", "latin1", "us-ascii", "windows-1252", "cp1252") }
        ?.let { name -> runCatching { Charset.forName(name) }.getOrNull() }
        ?.let { return String(bytes, it) }
    val legacy = runCatching { Charset.forName(if (turkish) "windows-1254" else "windows-1252") }
        .getOrDefault(Charsets.ISO_8859_1)
    return String(bytes, legacy)
}

private fun isValidUtf8(bytes: ByteArray): Boolean = try {
    Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
    true
} catch (_: CharacterCodingException) {
    false
}
