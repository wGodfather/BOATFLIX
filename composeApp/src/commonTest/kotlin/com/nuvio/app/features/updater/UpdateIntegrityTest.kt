package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateIntegrityTest {
    private val msiName = "BOATFLIX-Windows-x64-1.44.msi"
    private val msiHash = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    private val otherHash = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210"

    @Test
    fun findsTheLineForTheExactAssetNameInTheReleaseFormat() {
        val sums = """
            $otherHash  BOATFLIX-Android-universal-1.44.apk
            $msiHash  $msiName
            $otherHash  QA_REPORT.md
        """.trimIndent() + "\n"

        assertEquals(msiHash, findSha256ForAsset(sums, msiName))
    }

    @Test
    fun ignoresNamesThatOnlyContainOrExtendTheAssetName() {
        val sums = listOf(
            "$otherHash  $msiName.sha256",
            "$otherHash  old-$msiName",
            "$otherHash  ${msiName.uppercase()}",
        ).joinToString("\n")

        assertNull(findSha256ForAsset(sums, msiName))
    }

    @Test
    fun acceptsUppercaseHexAndReturnsItLowercase() {
        val sums = "${msiHash.uppercase()}  $msiName\n"

        assertEquals(msiHash, findSha256ForAsset(sums, msiName))
    }

    @Test
    fun acceptsTheBinaryModeForm() {
        assertEquals(msiHash, findSha256ForAsset("$msiHash *$msiName\n", msiName))
    }

    @Test
    fun toleratesWindowsLineEndingsAndAByteOrderMark() {
        val sums = "﻿$otherHash  other.apk\r\n$msiHash  $msiName\r\n"

        assertEquals(msiHash, findSha256ForAsset(sums, msiName))
    }

    @Test
    fun missingOrMalformedEntryYieldsNoDigest() {
        assertNull(findSha256ForAsset("", msiName))
        assertNull(findSha256ForAsset("$otherHash  other.apk\n", msiName))
        assertNull(findSha256ForAsset("${msiHash.dropLast(1)}  $msiName\n", msiName))
        assertNull(findSha256ForAsset("${msiHash.dropLast(1)}g  $msiName\n", msiName))
        assertNull(findSha256ForAsset("$msiHash $msiName\n", msiName))
    }

    @Test
    fun digestComparisonIgnoresCaseButNothingElse() {
        assertTrue(sha256Matches(msiHash, msiHash.uppercase()))
        assertFalse(sha256Matches(msiHash, otherHash))
        assertFalse(sha256Matches(null, msiHash))
        assertFalse(sha256Matches("", ""))
        assertFalse(sha256Matches("abc", "abc"))
    }

    @Test
    fun hexEncodingIsLowercaseAndZeroPadded() {
        assertEquals("00010fff7f80", byteArrayOf(0, 1, 15, -1, 127, -128).toLowerHex())
    }

    @Test
    fun onlyAVerifiedDownloadMayBeInstalled() {
        assertEquals(
            UpdateIntegrityResult.VERIFIED,
            checkDownloadedUpdate(msiHash, msiHash.uppercase(), expectedSizeBytes = 10L, actualSizeBytes = 10L),
        )
        assertTrue(checkDownloadedUpdate(msiHash, msiHash, null, 10L).allowsInstall)
    }

    @Test
    fun aDigestMismatchIsNeverInstalled() {
        val result = checkDownloadedUpdate(msiHash, otherHash, expectedSizeBytes = 10L, actualSizeBytes = 10L)

        assertEquals(UpdateIntegrityResult.CHECKSUM_MISMATCH, result)
        assertFalse(result.allowsInstall)
    }

    @Test
    fun aMissingDigestIsNeverInstalled() {
        listOf(null, "").forEach { expected ->
            val result = checkDownloadedUpdate(expected, msiHash, expectedSizeBytes = null, actualSizeBytes = 10L)

            assertEquals(UpdateIntegrityResult.CHECKSUM_MISSING, result)
            assertFalse(result.allowsInstall)
        }
    }

    @Test
    fun aSizeMismatchIsNeverInstalledEvenWithAMatchingDigest() {
        val result = checkDownloadedUpdate(msiHash, msiHash, expectedSizeBytes = 11L, actualSizeBytes = 10L)

        assertEquals(UpdateIntegrityResult.SIZE_MISMATCH, result)
        assertFalse(result.allowsInstall)
    }

    @Test
    fun anUnknownOrZeroReportedSizeIsNotCompared() {
        assertTrue(checkDownloadedUpdate(msiHash, msiHash, expectedSizeBytes = null, actualSizeBytes = 10L).allowsInstall)
        assertTrue(checkDownloadedUpdate(msiHash, msiHash, expectedSizeBytes = 0L, actualSizeBytes = 10L).allowsInstall)
    }
}
