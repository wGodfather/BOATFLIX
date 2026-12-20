package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamItem
import kotlin.test.*

class PlayerAutoPlayFallbackTest {
    private fun source(name: String) =
        StreamItem(name = name, url = "https://example.invalid/$name.mkv", addonName = "Example", addonId = "addon:example")

    private val first = source("first")
    private val second = source("second")
    private val third = source("third")
    private val fourth = source("fourth")
    private val urlOf: (StreamItem) -> String? = { it.url }

    @Test fun `the next ranked source is tried and at most two further attempts are made`() {
        assertEquals(2, AUTO_PLAY_FALLBACK_MAX_ATTEMPTS)
        val plan = AutoPlayFallbackPlan(first.url!!, listOf(second, third, fourth))

        val afterFirst = assertNotNull(plan.nextStep(first.url!!, urlOf))
        assertEquals(second, afterFirst.stream)
        assertEquals(AutoPlayFallbackPlan(second.url!!, listOf(third, fourth), attemptsLeft = 1), afterFirst.plan)

        val afterSecond = assertNotNull(afterFirst.plan.nextStep(second.url!!, urlOf))
        assertEquals(third, afterSecond.stream)
        // The third source failed as well: its error stays on screen although a fourth source exists.
        assertNull(afterSecond.plan.nextStep(third.url!!, urlOf))
    }

    @Test fun `a source the plan is not armed for never switches`() {
        val plan = AutoPlayFallbackPlan(first.url!!, listOf(second, third))
        // A source picked in the player is another URL than the one auto-play started.
        assertNull(plan.nextStep(third.url!!, urlOf))
        assertNull(plan.nextStep("https://example.invalid/picked.mkv", urlOf))
    }

    @Test fun `sources that cannot be started directly are skipped`() {
        val plan = AutoPlayFallbackPlan(first.url!!, listOf(second, first, third, fourth))
        // The second source would need a step of its own first; the failed source is never tried again.
        val step = assertNotNull(plan.nextStep(first.url!!) { if (it == second) null else it.url })
        assertEquals(third, step.stream)
        assertEquals(AutoPlayFallbackPlan(third.url!!, listOf(fourth), attemptsLeft = 1), step.plan)

        assertNull(AutoPlayFallbackPlan(first.url!!, emptyList()).nextStep(first.url!!, urlOf))
        assertNull(plan.nextStep(first.url!!) { null })
    }

    @Test fun `the store hands the plan to the next player start only`() {
        PlayerAutoPlayFallbackStore.arm("a", listOf(second))
        assertEquals(AutoPlayFallbackPlan("a", listOf(second)), PlayerAutoPlayFallbackStore.take("a"))
        assertNull(PlayerAutoPlayFallbackStore.take("a"))

        // A player that starts with another source takes the plan away without getting it.
        PlayerAutoPlayFallbackStore.arm("a", listOf(second))
        assertNull(PlayerAutoPlayFallbackStore.take("b"))
        assertNull(PlayerAutoPlayFallbackStore.take("a"))

        // A manual pick arms nothing.
        PlayerAutoPlayFallbackStore.arm("a", listOf(second))
        PlayerAutoPlayFallbackStore.arm("a", emptyList())
        assertNull(PlayerAutoPlayFallbackStore.take("a"))
    }
}
