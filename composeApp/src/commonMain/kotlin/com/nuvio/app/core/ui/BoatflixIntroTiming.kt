package com.nuvio.app.core.ui

/**
 * Frame-time policy of the launch intro, free of Compose so it can be tested with plain numbers.
 * The intro clock only moves with rendered frames, and one stalled frame (first composition of the
 * home screen, a GC pause, a slow device) advances it by at most [MaxFrameStepNanos], so a stall
 * shows as a short pause instead of a jump in the reveal.
 */
internal object BoatflixIntroTiming {
    const val RevealMillis = 2550L
    const val HoldMillis = 80L
    const val FadeMillis = 180L

    /** Matches the 2.81 s sound. */
    const val TotalMillis = RevealMillis + HoldMillis + FadeMillis

    /** Shown instead of the animation when animations are turned off. */
    const val ReducedMotionMillis = 180L

    const val MaxFrameStepNanos = 100_000_000L

    /** A sound that is ready later than this into the intro is skipped instead of joining late. */
    const val SoundStartBudgetMillis = 500L

    fun advance(elapsedNanos: Long, frameDeltaNanos: Long): Long =
        (elapsedNanos + frameDeltaNanos.coerceIn(0L, MaxFrameStepNanos)).coerceAtMost(TotalMillis * 1_000_000L)

    fun isFinished(elapsedNanos: Long): Boolean = elapsedNanos >= TotalMillis * 1_000_000L

    fun revealProgress(elapsedNanos: Long): Float =
        (elapsedNanos / 1_000_000.0 / RevealMillis).coerceIn(0.0, 1.0).toFloat()

    fun opacity(elapsedNanos: Long): Float =
        (1.0 - ((elapsedNanos / 1_000_000.0 - RevealMillis - HoldMillis) / FadeMillis).coerceIn(0.0, 1.0)).toFloat()

    fun soundMayStart(elapsedMillis: Long): Boolean = elapsedMillis <= SoundStartBudgetMillis
}
