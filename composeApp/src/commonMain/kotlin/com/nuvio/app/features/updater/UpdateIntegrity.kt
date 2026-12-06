package com.nuvio.app.features.updater

import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.updates_checksum_mismatch
import nuvio.composeapp.generated.resources.updates_checksum_missing
import nuvio.composeapp.generated.resources.updates_signature_invalid
import nuvio.composeapp.generated.resources.updates_signature_missing
import org.jetbrains.compose.resources.getString

// Every release publishes the digests of its packages in this asset, one
// sha256sum line per file (see .github/scripts/prepare-mobile-windows-release.py).
internal const val updateChecksumsAssetName = "SHA256SUMS.txt"

// The raw Ed25519 signature of the exact SHA256SUMS.txt bytes, made by the
// release workflow (.github/workflows/boatflix-release.yml).
internal const val updateChecksumsSignatureAssetName = "SHA256SUMS.txt.sig"

// Linux packages are attached later by .github/workflows/boatflix-linux.yml, which
// publishes and signs its own pair; a Linux install verifies against that pair only.
internal const val linuxUpdateChecksumsAssetName = "SHA256SUMS-Linux.txt"
internal const val linuxUpdateChecksumsSignatureAssetName = "SHA256SUMS-Linux.txt.sig"

private val sha256SumLine = Regex("([0-9a-fA-F]{64}) [ *](.+)")

internal enum class UpdateIntegrityResult {
    VERIFIED,
    CHECKSUM_MISSING,
    CHECKSUM_MISMATCH,
    SIZE_MISMATCH,
    SIGNATURE_MISSING,
    SIGNATURE_INVALID,
}

// Accepts both sha256sum forms, "<hash>  <name>" and "<hash> *<name>", and
// only a line for exactly this asset name, so a ".sha256" sidecar or a file
// whose name merely contains the asset name can never vouch for it.
internal fun findSha256ForAsset(checksums: String, assetName: String): String? =
    checksums.lineSequence()
        .map { it.removePrefix("﻿").trim() }
        .mapNotNull(sha256SumLine::matchEntire)
        .firstOrNull { it.groupValues[2] == assetName }
        ?.groupValues
        ?.get(1)
        ?.lowercase()

internal fun ByteArray.toLowerHex(): String =
    joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

internal fun sha256Matches(expected: String?, actual: String): Boolean =
    expected != null && expected.length == 64 && expected.equals(actual, ignoreCase = true)

internal fun checkDownloadedUpdate(
    expectedSha256: String?,
    actualSha256: String,
    expectedSizeBytes: Long?,
    actualSizeBytes: Long,
): UpdateIntegrityResult = when {
    expectedSha256.isNullOrBlank() -> UpdateIntegrityResult.CHECKSUM_MISSING
    expectedSizeBytes != null && expectedSizeBytes > 0L && expectedSizeBytes != actualSizeBytes ->
        UpdateIntegrityResult.SIZE_MISMATCH
    !sha256Matches(expectedSha256, actualSha256) -> UpdateIntegrityResult.CHECKSUM_MISMATCH
    else -> UpdateIntegrityResult.VERIFIED
}

internal val UpdateIntegrityResult.allowsInstall: Boolean
    get() = this == UpdateIntegrityResult.VERIFIED

internal suspend fun updateIntegrityErrorMessage(result: UpdateIntegrityResult): String = getString(
    when (result) {
        UpdateIntegrityResult.CHECKSUM_MISSING -> Res.string.updates_checksum_missing
        UpdateIntegrityResult.SIGNATURE_MISSING -> Res.string.updates_signature_missing
        UpdateIntegrityResult.SIGNATURE_INVALID -> Res.string.updates_signature_invalid
        else -> Res.string.updates_checksum_mismatch
    },
)
