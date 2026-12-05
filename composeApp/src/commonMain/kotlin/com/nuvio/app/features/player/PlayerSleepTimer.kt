package com.nuvio.app.features.player

/** Sleep timer choices, in the order the sleep timer button cycles through them. */
internal enum class PlayerSleepTimerOption(val minutes: Int?) {
    Off(null),
    Minutes15(15),
    Minutes30(30),
    Minutes45(45),
    Minutes60(60),
    EndOfEpisode(null),
}

/** Sleep timer of one player session (not persisted). [deadlineEpochMs] is set for the minute options only. */
internal data class PlayerSleepTimer(
    val option: PlayerSleepTimerOption = PlayerSleepTimerOption.Off,
    val deadlineEpochMs: Long? = null,
) {
    val isActive: Boolean get() = option != PlayerSleepTimerOption.Off

    /** "End of this episode": the current item plays to its end, the next one must not start by itself. */
    val blocksAutomaticNextEpisode: Boolean get() = option == PlayerSleepTimerOption.EndOfEpisode

    /** Time left for a minute option, never negative; null when off or waiting for the end of the episode. */
    fun remainingMs(nowEpochMs: Long): Long? = deadlineEpochMs?.let { (it - nowEpochMs).coerceAtLeast(0L) }

    fun isExpired(nowEpochMs: Long, playbackEnded: Boolean): Boolean = when (option) {
        PlayerSleepTimerOption.Off -> false
        PlayerSleepTimerOption.EndOfEpisode -> playbackEnded
        else -> deadlineEpochMs != null && nowEpochMs >= deadlineEpochMs
    }
}

/** The timer after one press of the sleep timer button: the next option, counted from [nowEpochMs]. */
internal fun PlayerSleepTimer.next(nowEpochMs: Long): PlayerSleepTimer {
    val options = PlayerSleepTimerOption.entries
    val nextOption = options[(option.ordinal + 1) % options.size]
    return PlayerSleepTimer(
        option = nextOption,
        deadlineEpochMs = nextOption.minutes?.let { nowEpochMs + it * 60_000L },
    )
}

/** Whole minutes shown for [remainingMs], rounded up so the label reaches 0 only when the timer fires. */
internal fun sleepTimerRemainingMinutes(remainingMs: Long): Int = ((remainingMs + 59_999L) / 60_000L).toInt()
