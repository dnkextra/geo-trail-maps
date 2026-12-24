package org.geotrailmaps.render

import org.geotrailmaps.geo.PagePoint
import org.junit.Assert.assertEquals
import org.junit.Test

class MapLabelsTest {
    @Test
    fun triesShortAndLongForms() {
        assertEquals(listOf("gura"), MapLabels.queries(" gura "))
        assertEquals(listOf("Gura Road", "Gura rd"), MapLabels.queries("Gura  Road"))
        assertEquals(listOf("Gura Rd.", "Gura road"), MapLabels.queries("Gura Rd."))
        assertEquals(emptyList<String>(), MapLabels.queries("g"))
    }

    @Test
    fun namesTheWholeLabel() {
        val text = "Higham Rd\r\nGura Rd\r\nSendero\u00A0Andarivel\r\n" + "word ".repeat(40) + "Gura"
        assertEquals("Gura Rd", MapLabels.lineAt(text, text.indexOf("Gura"), "gura"))
        assertEquals("Higham Rd", MapLabels.lineAt(text, 0, "high"))
        assertEquals("Sendero Andarivel", MapLabels.lineAt(text, text.indexOf("Send"), "sendero anda"))
        // A paragraph, a position past the end, or one that doesn't fit the text: just what was searched for.
        assertEquals("gura", MapLabels.lineAt(text, text.lastIndexOf("Gura"), "gura"))
        assertEquals("gura", MapLabels.lineAt(text, 9999, "gura"))
        assertEquals("gura", MapLabels.lineAt(text, 0, "gura"))
        assertEquals("gura", MapLabels.lineAt(text, text.indexOf('\n'), "gura"))
    }

    @Test
    fun groupsPlacesAndDropsOutlines() {
        val at = { x: Int -> PagePoint(x.toDouble(), 5.0) }
        assertEquals(
            listOf(MapLabel("Gura Rd", listOf(at(10), at(90))), MapLabel("Gura Hut", listOf(at(50)))),
            MapLabels.group(listOf("Gura Rd" to at(10), "Gura Rd" to at(11), "Gura Hut" to at(50), "Gura Rd" to at(90))),
        )
    }
}
