package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubtitleSdhFilterTest {
    @Test
    fun `sound descriptions go in any language`() {
        assertNull(SubtitleSdhFilter.filter("(door slams)"))
        assertNull(SubtitleSdhFilter.filter("(kapı çarpılır)"))
        assertNull(SubtitleSdhFilter.filter("[müzik]"))
        assertEquals("Gel buraya.", SubtitleSdhFilter.filter("(fısıldayarak) Gel buraya."))
    }

    @Test
    fun `speaker labels go and sentences stay`() {
        assertEquals("Come here.", SubtitleSdhFilter.filter("JOHN: Come here."))
        assertEquals("Gel buraya.", SubtitleSdhFilter.filter("ÇAĞRI: Gel buraya."))
        assertEquals("Öğretmen şöyle dedi: gel.", SubtitleSdhFilter.filter("Öğretmen şöyle dedi: gel."))
    }

    @Test
    fun `numbers in parentheses stay`() {
        assertEquals("Yıl (1999)", SubtitleSdhFilter.filter("Yıl (1999)"))
    }
}
