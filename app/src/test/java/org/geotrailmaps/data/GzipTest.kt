package org.geotrailmaps.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GzipTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun readsGzippedAndPlainAlike() {
        val gz = File(tmp.root, "a.json").apply { writeBytesAtomically(gzip("{\"a\":1}".toByteArray())) }
        val plain = File(tmp.root, "b.json").apply { writeText("{\"a\":1}") }
        assertTrue(gz.isGzipped())
        assertFalse(plain.isGzipped())
        assertEquals("{\"a\":1}", String(gz.readUnzipped()))
        assertEquals("{\"a\":1}", String(plain.readUnzipped()))
        assertEquals(listOf(7L, 7L), listOf(gz, plain).map { it.unzippedSize() })
    }
}
