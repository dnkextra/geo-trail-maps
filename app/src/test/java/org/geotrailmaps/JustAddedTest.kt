package org.geotrailmaps

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JustAddedTest {
    @Test
    fun `new for 30 seconds`() {
        assertTrue(justAdded(time = 1_000, now = 1_000))
        assertTrue(justAdded(time = 1_000, now = 31_000))
        assertFalse(justAdded(time = 1_000, now = 31_001))
    }

    @Test
    fun `a time in the future, from another clock, isn't new`() = assertFalse(justAdded(time = 2_000, now = 1_000))
}
