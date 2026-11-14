package com.nuvio.app.features.updater

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.EdECPublicKey
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdateSignatureTest {
    // A throwaway key made for this test only; the release key never leaves CI.
    private val releaseKey: KeyPair = ed25519KeyPair()
    private val checksums = (
        "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef  BOATFLIX-Windows-x64-1.44.msi\n" +
            "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210  BOATFLIX-Android-universal-1.44.apk\n"
        ).encodeToByteArray()

    @Test
    fun aSignatureOverTheExactChecksumBytesIsAccepted() {
        val result = verifyChecksumsSignature(checksums, sign(checksums, releaseKey.private), releaseKey.public)

        assertEquals(UpdateIntegrityResult.VERIFIED, result)
        assertTrue(result.allowsInstall)
    }

    @Test
    fun aReleaseWithoutASignatureIsNeverInstalled() {
        listOf(null, ByteArray(0)).forEach { signature ->
            val result = verifyChecksumsSignature(checksums, signature, releaseKey.public)

            assertEquals(UpdateIntegrityResult.SIGNATURE_MISSING, result)
            assertFalse(result.allowsInstall)
        }
    }

    @Test
    fun editedChecksumsNoLongerMatchTheirSignature() {
        val signature = sign(checksums, releaseKey.private)
        val swappedDigest = checksums.copyOf().also { it[0] = '1'.code.toByte() }
        val windowsLineEndings = checksums.decodeToString().replace("\n", "\r\n").encodeToByteArray()

        listOf(swappedDigest, windowsLineEndings, checksums + '\n'.code.toByte()).forEach { edited ->
            val result = verifyChecksumsSignature(edited, signature, releaseKey.public)

            assertEquals(UpdateIntegrityResult.SIGNATURE_INVALID, result)
            assertFalse(result.allowsInstall)
        }
    }

    @Test
    fun aSignatureFromAnyOtherKeyIsRejected() {
        val otherKey = ed25519KeyPair()

        assertEquals(
            UpdateIntegrityResult.SIGNATURE_INVALID,
            verifyChecksumsSignature(checksums, sign(checksums, otherKey.private), releaseKey.public),
        )
    }

    @Test
    fun aMalformedSignatureIsRejectedRatherThanThrown() {
        val valid = sign(checksums, releaseKey.private)

        listOf(valid.copyOf(63), valid + 0.toByte(),ByteArray(64) { 0xFF.toByte() }, "not a signature".encodeToByteArray())
            .forEach { signature ->
                assertEquals(
                    UpdateIntegrityResult.SIGNATURE_INVALID,
                    verifyChecksumsSignature(checksums, signature, releaseKey.public),
                )
            }
    }

    @Test
    fun aPemPublicKeyVerifiesWhatItsPrivateKeySigned() {
        val pem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".encodeToByteArray()).encodeToString(releaseKey.public.encoded) +
            "\n-----END PUBLIC KEY-----\n"

        assertEquals(
            UpdateIntegrityResult.VERIFIED,
            verifyChecksumsSignature(checksums, sign(checksums, releaseKey.private), ed25519PublicKeyFromPem(pem)),
        )
    }

    // Made with OpenSSL 3.5 by the release workflow's own command,
    // `openssl pkeyutl -sign -inkey key.pem -rawin -in SHA256SUMS.txt -out SHA256SUMS.txt.sig`,
    // using a throwaway key whose private half no longer exists. Kept as base64 so
    // git cannot change the line endings of the signed bytes.
    @Test
    fun aSignatureMadeByTheReleaseWorkflowsOpensslCommandIsAccepted() {
        val publicKey = ed25519PublicKeyFromPem(
            "-----BEGIN PUBLIC KEY-----\n" +
                "MCowBQYDK2VwAyEALzcBLgqn0altAhvAzQNUulJTIQm6i1kbvyU/O7Q1e9g=\n" +
                "-----END PUBLIC KEY-----\n",
        )
        val signedChecksums = Base64.getDecoder().decode(
            "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWYwMTIzNDU2Nzg5YWJjZGVmMDEyMzQ1Njc4OWFiY2RlZiAgQk9BVEZMSVgtV2luZG93cy14NjQtOS45OS5tc2kK",
        )
        val opensslSignature = Base64.getDecoder().decode(
            "dRK51cML65Sq2bFKKYSkol2ugWL6m4qGSBWJewrCY59FQeuVRrms4cY30XZxpzAwBwAA4BNP/bH1oshydWVzAQ==",
        )

        assertEquals(
            UpdateIntegrityResult.VERIFIED,
            verifyChecksumsSignature(signedChecksums, opensslSignature, publicKey),
        )
        val edited = signedChecksums.copyOf().also { it[0] = '1'.code.toByte() }
        assertEquals(
            UpdateIntegrityResult.SIGNATURE_INVALID,
            verifyChecksumsSignature(edited, opensslSignature, publicKey),
        )
    }

    @Test
    fun theBuiltInReleaseKeyLoadsAndRejectsSignaturesFromOtherKeys() {
        val builtIn = updateSigningPublicKey

        assertEquals("Ed25519", (builtIn as EdECPublicKey).params.name)
        assertEquals(
            UpdateIntegrityResult.SIGNATURE_INVALID,
            verifyChecksumsSignature(checksums, sign(checksums, releaseKey.private), builtIn),
        )
    }

    private fun ed25519KeyPair(): KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    private fun sign(data: ByteArray, key: PrivateKey): ByteArray =
        Signature.getInstance("Ed25519").run {
            initSign(key)
            update(data)
            sign()
        }
}
