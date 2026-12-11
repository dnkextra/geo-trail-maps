package org.geotrailmaps.data

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BackupPlanTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(name: String, kb: Int) = File(tmp.root, name).apply { writeBytes(ByteArray(kb * 1024)) }

    @Test fun coreAlwaysEvenOverTheLimit() {
        val core = listOf(file("a", 100), file("b", 100))
        assertEquals(core, fitting(core, listOf(file("c", 1)), limit = 50 * 1024L))
    }

    @Test fun extraInOrderUntilOneDoesNotFit() {
        val core = listOf(file("core", 10))
        val (new, mid, old) = listOf(file("new", 10), file("mid", 30), file("old", 10))
        // Room for core + new, not mid: old is left out too, though it would fit.
        assertEquals(core + new, fitting(core, listOf(new, mid, old), limit = 35 * 1024L))
    }
}
