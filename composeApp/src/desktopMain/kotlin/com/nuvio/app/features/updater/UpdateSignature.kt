package com.nuvio.app.features.updater

import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

// Public half of the Ed25519 key the release workflow signs SHA256SUMS.txt with
// (secret UPDATE_SIGNING_KEY, .github/workflows/boatflix-release.yml).
private const val updateSigningPublicKeyPem = """
-----BEGIN PUBLIC KEY-----
MCowBQYDK2VwAyEAsz/biA26jsu1DPHkchA4xtz37P/uGMVuOFmVkU/0j0I=
-----END PUBLIC KEY-----
"""

private const val ed25519SignatureSize = 64

internal val updateSigningPublicKey: PublicKey by lazy { ed25519PublicKeyFromPem(updateSigningPublicKeyPem) }

internal fun ed25519PublicKeyFromPem(pem: String): PublicKey {
    val base64 = pem.lineSequence()
        .map(String::trim)
        .filter { it.isNotEmpty() && !it.startsWith("-----") }
        .joinToString("")
    return KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(base64)))
}

// Whoever can replace a release package can replace SHA256SUMS.txt too, so the
// checksums are only trusted when their signature verifies against the key built
// into the app. A release without a signature is refused like a forged one, or an
// attacker would simply leave the signature out.
internal fun verifyChecksumsSignature(
    checksums: ByteArray,
    signature: ByteArray?,
    publicKey: PublicKey,
): UpdateIntegrityResult {
    if (signature == null || signature.isEmpty()) return UpdateIntegrityResult.SIGNATURE_MISSING
    // The JDK accepts a valid signature with bytes appended; only the exact raw form counts.
    if (signature.size != ed25519SignatureSize) return UpdateIntegrityResult.SIGNATURE_INVALID
    val verifier = Signature.getInstance("Ed25519")
    verifier.initVerify(publicKey)
    verifier.update(checksums)
    // A malformed signature (out-of-range value, bad encoding) throws instead of returning false.
    val valid = runCatching { verifier.verify(signature) }.getOrDefault(false)
    return if (valid) UpdateIntegrityResult.VERIFIED else UpdateIntegrityResult.SIGNATURE_INVALID
}
