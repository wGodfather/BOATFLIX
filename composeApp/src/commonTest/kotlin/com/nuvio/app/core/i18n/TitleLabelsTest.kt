package com.nuvio.app.core.i18n

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TitleLabelsTest {
    @Test
    fun everyStatusTmdbGivesHasATranslation() {
        val movies = listOf("Rumored", "Planned", "In Production", "Post Production", "Released", "Canceled")
        val series = listOf("Returning Series", "Planned", "In Production", "Ended", "Canceled")
        (movies + series).forEach { assertNotNull(titleStatusResource(it), it) }
    }

    @Test
    fun anUnknownStatusIsLeftAsItCame() {
        assertNull(titleStatusResource("Pilot"))
    }
}
