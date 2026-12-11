package org.geotrailmaps.data

import org.junit.Assert.assertEquals
import org.junit.Test

class UniqueNameTest {
    @Test
    fun namesThatMakeTheSameFileAreTaken() {
        assertEquals("Lake loop", uniqueName("Lake loop", listOf("Ridge")))
        assertEquals("Lake loop 2", uniqueName("Lake loop", listOf("lake LOOP")))
        assertEquals("A/B 3", uniqueName("A/B", listOf("A_B", "a_b 2")))
        assertEquals("A_B", fileName("A/B"))
        assertEquals("Untitled", fileName(" .. "))
        assertEquals("Lake_loop", fileName(" Lake loop "))
    }
}
