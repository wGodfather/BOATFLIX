package com.nuvio.app.features.profiles

import kotlin.random.Random
import kotlinx.serialization.Serializable

@Serializable
internal data class CachedProfilePinPayload(
    val salt: String,
    val digest: String,
    val profileUpdatedAt: String = "",
    /** 1 for PINs stored before the hash was repeated. */
    val iterations: Int = 1,
    val failedAttempts: Int = 0,
    val lockedUntilEpochMs: Long = 0L,
)

/** A PIN has only 10,000 values. Repeating the hash slows down trying all of them on a copied file. */
internal const val PROFILE_PIN_HASH_ITERATIONS = 10_000

private const val FREE_PIN_ATTEMPTS = 5
private const val FIRST_PIN_LOCK_MS = 30_000L
private const val MAX_PIN_LOCK_MS = 15 * 60_000L

/** How long the PIN pad stays closed after [failedAttempts] wrong PINs in a row: 30 s from the fifth on, then doubling. */
internal fun profilePinLockMs(failedAttempts: Int): Long {
    if (failedAttempts < FREE_PIN_ATTEMPTS) return 0L
    val doublings = (failedAttempts - FREE_PIN_ATTEMPTS).coerceAtMost(10)
    return (FIRST_PIN_LOCK_MS shl doublings).coerceAtMost(MAX_PIN_LOCK_MS)
}

/** What is left of a lock. A lock longer than the longest one means the clock was set back; it must not last for ever. */
internal fun CachedProfilePinPayload.remainingLockMs(nowEpochMs: Long): Long {
    val remaining = lockedUntilEpochMs - nowEpochMs
    return if (remaining in 1..MAX_PIN_LOCK_MS) remaining else 0L
}

internal fun createProfilePinPayload(profileIndex: Int, pin: String, profileUpdatedAt: String): CachedProfilePinPayload {
    val salt = generateProfilePinSalt()
    return CachedProfilePinPayload(
        salt = salt,
        digest = hashProfilePin(profileIndex, salt, pin, PROFILE_PIN_HASH_ITERATIONS),
        profileUpdatedAt = profileUpdatedAt,
        iterations = PROFILE_PIN_HASH_ITERATIONS,
    )
}

internal fun CachedProfilePinPayload.matchesPin(profileIndex: Int, pin: String): Boolean =
    hashProfilePin(profileIndex, salt, pin, iterations) == digest

/** The stored PIN after one more wrong attempt. */
internal fun CachedProfilePinPayload.afterWrongPin(nowEpochMs: Long): CachedProfilePinPayload {
    val failed = failedAttempts + 1
    val lockMs = profilePinLockMs(failed)
    return copy(failedAttempts = failed, lockedUntilEpochMs = if (lockMs > 0L) nowEpochMs + lockMs else 0L)
}

internal fun generateProfilePinSalt(): String {
    val first = Random.nextLong().toULong().toString(16)
    val second = Random.nextLong().toULong().toString(16)
    return "$first$second"
}

internal fun hashProfilePin(profileIndex: Int, salt: String, pin: String, iterations: Int = 1): String {
    var digest = ProfilePinCrypto.sha256Hex("profile:$profileIndex:$salt:$pin")
    repeat(iterations.coerceAtLeast(1) - 1) { digest = ProfilePinCrypto.sha256Hex("$digest:$salt") }
    return digest
}