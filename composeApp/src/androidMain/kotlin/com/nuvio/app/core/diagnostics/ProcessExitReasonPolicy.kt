package com.nuvio.app.core.diagnostics

/**
 * Pure decision logic for [ProcessExitReporter]. Takes plain ints/longs so it can be host-tested
 * without Android types. Reason values mirror android.app.ApplicationExitInfo.REASON_*.
 */
internal data class ProcessExitDecision(
    val reasonName: String,
    /** The exit is newer than the last one handled; it should be logged and the timestamp persisted. */
    val isNew: Boolean,
    /** New, abnormal, and diagnostics are enabled. */
    val sendToSentry: Boolean,
)

internal object ProcessExitReasonPolicy {
    private const val REASON_UNKNOWN = 0
    private const val REASON_EXIT_SELF = 1
    private const val REASON_SIGNALED = 2
    private const val REASON_LOW_MEMORY = 3
    private const val REASON_CRASH = 4
    private const val REASON_CRASH_NATIVE = 5
    private const val REASON_ANR = 6
    private const val REASON_INITIALIZATION_FAILURE = 7
    private const val REASON_PERMISSION_CHANGE = 8
    private const val REASON_EXCESSIVE_RESOURCE_USAGE = 9
    private const val REASON_USER_REQUESTED = 10
    private const val REASON_USER_STOPPED = 11
    private const val REASON_DEPENDENCY_DIED = 12
    private const val REASON_OTHER = 13
    private const val REASON_FREEZER = 14
    private const val REASON_PACKAGE_STATE_CHANGE = 15
    private const val REASON_PACKAGE_UPDATED = 16

    /** ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE; foreground is 100, a foreground service 125. */
    private const val IMPORTANCE_VISIBLE = 200

    private val abnormalReasons = setOf(
        REASON_LOW_MEMORY,
        REASON_ANR,
        REASON_CRASH,
        REASON_CRASH_NATIVE,
        REASON_EXCESSIVE_RESOURCE_USAGE,
        REASON_SIGNALED,
        REASON_INITIALIZATION_FAILURE,
    )

    fun reasonName(reason: Int): String = when (reason) {
        REASON_UNKNOWN -> "UNKNOWN"
        REASON_EXIT_SELF -> "EXIT_SELF"
        REASON_SIGNALED -> "SIGNALED"
        REASON_LOW_MEMORY -> "LOW_MEMORY"
        REASON_CRASH -> "CRASH"
        REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        REASON_ANR -> "ANR"
        REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
        REASON_USER_REQUESTED -> "USER_REQUESTED"
        REASON_USER_STOPPED -> "USER_STOPPED"
        REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        REASON_OTHER -> "OTHER"
        REASON_FREEZER -> "FREEZER"
        REASON_PACKAGE_STATE_CHANGE -> "PACKAGE_STATE_CHANGE"
        REASON_PACKAGE_UPDATED -> "PACKAGE_UPDATED"
        else -> "REASON_$reason"
    }

    fun isAbnormal(reason: Int): Boolean = reason in abnormalReasons

    /**
     * Android routinely kills apps that sit in the background to free memory. That is only worth
     * reporting when the app was on screen or playing (importance up to "visible").
     */
    fun isWorthReporting(reason: Int, importance: Int): Boolean = when (reason) {
        REASON_LOW_MEMORY, REASON_SIGNALED -> importance <= IMPORTANCE_VISIBLE
        else -> isAbnormal(reason)
    }

    fun decide(
        reason: Int,
        importance: Int,
        timestampMs: Long,
        lastReportedTimestampMs: Long,
        diagnosticsEnabled: Boolean,
    ): ProcessExitDecision {
        val isNew = timestampMs > lastReportedTimestampMs
        return ProcessExitDecision(
            reasonName = reasonName(reason),
            isNew = isNew,
            sendToSentry = isNew && diagnosticsEnabled && isWorthReporting(reason, importance),
        )
    }
}
