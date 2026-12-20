package com.nuvio.app.features.player

import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals

class SubtitleTextDecodingTest {
    private val sample = "Şu ğüzel ışık İstanbul'da öğrenci çocuk"

    @Test
    fun legacyTurkishBytesDecodeAsWindows1254() {
        val bytes = sample.toByteArray(Charset.forName("windows-1254"))
        assertEquals(sample, decodeSubtitleBytes(bytes, turkish = true))
    }

    @Test
    fun validUtf8StaysUtf8EvenForTurkish() {
        assertEquals(sample, decodeSubtitleBytes(sample.toByteArray(Charsets.UTF_8), turkish = true))
    }

    @Test
    fun utf8BomIsStripped() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + sample.toByteArray(Charsets.UTF_8)
        assertEquals(sample, decodeSubtitleBytes(bytes, turkish = false))
    }

    @Test
    fun utf16LeBomIsHonoured() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charsets.UTF_16LE)
        assertEquals(sample, decodeSubtitleBytes(bytes, turkish = false))
    }

    @Test
    fun nonTurkishLegacyUsesWindows1252() {
        val text = "café señor"
        val bytes = text.toByteArray(Charset.forName("windows-1252"))
        assertEquals(text, decodeSubtitleBytes(bytes, turkish = false))
    }

    @Test
    fun declaredCharsetDecidesForOtherLanguages() {
        val text = "Γειά σου"
        val bytes = text.toByteArray(Charset.forName("windows-1253"))
        assertEquals(text, decodeSubtitleBytes(bytes, turkish = false, declaredCharset = "windows-1253"))
    }

    @Test
    fun defaultLatin1LabelIsNotBelievedForTurkish() {
        val bytes = sample.toByteArray(Charset.forName("windows-1254"))
        assertEquals(sample, decodeSubtitleBytes(bytes, turkish = true, declaredCharset = "ISO-8859-1"))
    }
}
