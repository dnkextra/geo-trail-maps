package org.geotrailmaps.data

import org.geotrailmaps.geo.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PointIconsTest {

    @Test
    fun recentIcons() {
        assertEquals(listOf("🐍"), PointIcons.used(emptyList(), "🐍"))
        // Used again: moves to the front, not repeated.
        assertEquals(listOf("🐻", "🐍", "🌸"), PointIcons.used(listOf("🐍", "🐻", "🌸"), "🐻"))
        assertEquals(listOf("💧", "🐍", "🐻"), PointIcons.used(listOf("🐍", "🐻", "🌸"), "💧", max = 3))
    }

    @Test
    fun firstCharacterAsSeen() {
        assertEquals("🐍", PointIcons.first("🐍🐻"))
        assertEquals("🐿️", PointIcons.first(" 🐿️ ")) // with its variation selector
        assertEquals("👍🏽", PointIcons.first("👍🏽!")) // skin tone
        assertEquals("🧑‍🌾", PointIcons.first("🧑‍🌾x")) // joined with ZWJ
        assertEquals("🇨🇦", PointIcons.first("🇨🇦🇺🇸")) // flag
        assertEquals("A", PointIcons.first("Abc"))
        assertNull(PointIcons.first("  "))
        assertNull(PointIcons.first("\u0001"))
    }

    @Test
    fun searchByNameOrKeyword() {
        val named = listOf("🐍" to "SNAKE", "💧" to "DROPLET", "🐉" to "DRAGON", "🦖" to "T-REX")
        assertEquals(PointIcons.suggestions, PointIcons.search(" ", named))
        // A keyword finds a suggestion, the start of a name finds any emoji, in any case.
        assertEquals(listOf("💧"), PointIcons.search("Drinking", named))
        assertEquals(listOf("💧", "🐉"), PointIcons.search("dr", named))
        assertEquals(listOf("🦖"), PointIcons.search("rex", named))
        // Every word has to match; the suggestions come first and nothing is listed twice.
        assertEquals(listOf("🐍"), PointIcons.search("snake reptile", named))
        assertEquals(emptyList<String>(), PointIcons.search("snake dragon", named))
    }

    @Test
    fun typedEmojiIsPickedButLettersSearch() {
        // The JDK has the same Unicode emoji properties the phone gets from ICU.
        fun typed(text: String) = PointIcons.typed(text, Character::isEmoji, Character::isEmojiPresentation)
        assertEquals("🐍", typed("🐍"))
        assertEquals("⛺", typed("⛺"))
        assertEquals("🐿️", typed("🐿️")) // drawn as text without its U+FE0F
        assertEquals("👍🏽", typed("👍🏽"))
        assertEquals("🇨🇦", typed("🇨🇦"))
        assertEquals("1️⃣", typed("1️⃣"))
        // Added after a search, or pasted with others.
        assertEquals("🌲", typed("tree🌲"))
        assertEquals("🐍", typed("🐍🐻"))
        // Letters, digits and other symbols search.
        for (text in listOf("s", "1", "!", "", "45°", "©", "™", "★", "☀")) assertNull(text, typed(text))
    }

    @Test
    fun iconSurvivesKml() {
        val f = Feature(type = FeatureType.POINT, name = "Snake 1", points = listOf(LatLon(49.0, -120.0)), color = 0, icon = "🐍")
        val plain = f.copy(name = "Cabin", icon = null, points = listOf(LatLon(49.1, -120.0)))
        val kml = FeatureExport.kml("Trip", listOf(f, plain))
        val back = FeatureImport.parse("trip.kml", kml.toByteArray(), 0).features
        assertEquals(listOf("🐍", null), back.map { it.icon })
    }

    @Test
    fun otherAppsIconDataIsIgnored() {
        val kml = """<kml xmlns="http://www.opengis.net/kml/2.2"><Document><Placemark><name>P</name>
            <ExtendedData><Data name="icon"><value>http://example.com/pin.png</value></Data></ExtendedData>
            <Point><coordinates>-120,49</coordinates></Point></Placemark></Document></kml>"""
        assertNull(FeatureImport.parse("other.kml", kml.toByteArray(), 0).features.single().icon)
    }

    @Test
    fun usageCountsShownFeaturesByIcon() {
        fun feature(id: String, icon: String?, visible: Boolean = true, type: FeatureType = FeatureType.POINT) =
            Feature(id = id, name = id, type = type, points = listOf(LatLon(0.0, 0.0)), color = 0, icon = icon, visible = visible)
        val usage = PointIcons.usage(
            listOf(
                feature("a", "🐍"), feature("b", "💧", visible = false), feature("c", "🐍", visible = false),
                feature("d", "💧", visible = false), feature("e", "💧", visible = false), feature("f", null),
                feature("g", "🚴", type = FeatureType.LINE),
            ),
        )
        // Most used first; lines with an icon count too, features without one don't.
        assertEquals(listOf("💧", "🐍", "🚴"), usage.map { it.icon })
        assertEquals(PointIcons.Usage("💧", 3, 0), usage[0])
        assertEquals(PointIcons.Usage("🐍", 2, 1), usage[1])
        assertEquals(false, usage[1].allShown)
        assertEquals(true, usage[2].allShown)
    }

    @Test
    fun togglesFitOrLeaveRoomForMore() {
        val widths = listOf(40f, 40f, 40f)
        // All fit: 3 × 40 + 2 gaps of 4.
        assertEquals(null, PointIcons.fitting(widths, gap = 4f, room = 128f, moreWidth = 30f))
        // Not all: as many as fit beside "+N".
        assertEquals(2, PointIcons.fitting(widths, gap = 4f, room = 127f, moreWidth = 30f))
        assertEquals(1, PointIcons.fitting(widths, gap = 4f, room = 100f, moreWidth = 30f))
        assertEquals(0, PointIcons.fitting(widths, gap = 4f, room = 50f, moreWidth = 30f))
    }

    @Test
    fun showingSomeKeepsEveryOtherFeature() {
        fun feature(id: String) = Feature(id = id, name = id, type = FeatureType.POINT, points = listOf(LatLon(0.0, 0.0)), color = 0)
        val all = MapFeatures(features = listOf(feature("a"), feature("b"), feature("c")))
        val after = all.withVisible(setOf("b"), visible = false)
        assertEquals(listOf("a", "b", "c"), after.features.map { it.id })
        assertEquals(listOf(true, false, true), after.features.map { it.visible })
    }
}
