package org.geotrailmaps.live

import org.geotrailmaps.geo.LatLon
import org.json.JSONArray
import org.json.JSONObject

/*
 * Live Routes and recent events as JSON. The route only changes with a new way, so it's kept
 * apart from its progress, which is small and saved often.
 */

private fun <T> JSONArray.map(read: JSONArray.(Int) -> T): List<T> = List(length()) { read(it) }

private fun pointsToJson(points: List<LatLon>) = JSONArray().apply { points.forEach { put(JSONArray(listOf(it.lat, it.lon))) } }

private fun pointsFromJson(a: JSONArray) = a.map { i -> getJSONArray(i).let { LatLon(it.getDouble(0), it.getDouble(1)) } }

private fun partsToJson(parts: List<RoutePart>) = JSONArray().apply {
    parts.forEach { put(JSONObject().put("onTrail", it.onTrail).put("points", pointsToJson(it.points))) }
}

private fun partsFromJson(a: JSONArray) = a.map { i -> getJSONObject(i).let { RoutePart(pointsFromJson(it.getJSONArray("points")), it.getBoolean("onTrail")) } }

private fun stopsToJson(stops: List<RouteStop>) = JSONArray().apply {
    stops.forEach { put(JSONObject().put("at", JSONArray(listOf(it.at.lat, it.at.lon))).put("letter", it.letter).putOpt("name", it.name)) }
}

/** Before Stops had letters they were saved as just where they were: they get theirs in order. */
private fun stopsFromJson(a: JSONArray) = a.map { i ->
    optJSONObject(i)?.let { o ->
        val at = o.getJSONArray("at")
        RouteStop(LatLon(at.getDouble(0), at.getDouble(1)), o.getString("letter"), if (o.has("name")) o.getString("name") else null)
    } ?: getJSONArray(i).let { RouteStop(LatLon(it.getDouble(0), it.getDouble(1)), stopLetter(i)) }
}

private fun shapesToJson(shapes: Map<LegKey, Shape>) = JSONArray().apply {
    for ((k, s) in shapes) put(JSONObject().put("from", k.from).put("to", k.to).put("segments", JSONArray().apply { s.forEach { put(pointsToJson(it)) } }))
}

private fun shapesFromJson(a: JSONArray?): Map<LegKey, Shape> = a?.map { i ->
    getJSONObject(i).let { o -> LegKey(o.getString("from"), o.getString("to")) to o.getJSONArray("segments").map { j -> pointsFromJson(getJSONArray(j)) } }
}?.toMap().orEmpty()

internal fun routeToJson(id: String, route: LiveRoute): String =
    JSONObject().put("id", id).put("parts", partsToJson(route.parts)).put("stops", stopsToJson(route.stops))
        .put("stopsAlong", JSONArray().apply { route.stopsAlong.forEach { put(it ?: JSONObject.NULL) } })
        .put("follow", route.follow.name).put("shapes", shapesToJson(route.shapes)).put("letters", route.letters).toString()

internal fun routeFromJson(text: String): Pair<String, LiveRoute> = JSONObject(text).let { o ->
    val parts = partsFromJson(o.getJSONArray("parts"))
    val stops = stopsFromJson(o.getJSONArray("stops"))
    val follow = o.getString("follow")
    // Saved before each leg had its own way: a Line or Track kept its shape between its two ends.
    val shapes = if (follow == "SHAPE" && stops.size == 2) mapOf(LegKey(stops[0].letter, stops[1].letter) to parts.map { it.points })
    else shapesFromJson(o.optJSONArray("shapes"))
    o.getString("id") to LiveRoute(
        parts,
        stops,
        o.getJSONArray("stopsAlong").map { if (isNull(it)) null else getDouble(it) },
        if (follow == "LINES") Follow.LINES else Follow.TRAILS,
        shapes,
        o.optInt("letters", stops.size),
    )
}

/** What's needed to carry on after a restart: not what depends on Positions coming without a break. */
internal fun progressToJson(live: LiveNow): String = live.progress.let { p ->
    JSONObject()
        .put("id", live.id)
        .put("paused", live.paused)
        .put("muted", live.muted)
        .put("along", p.along)
        .put("next", p.next)
        .put("off", p.off)
        .put("left", p.left)
        .toString()
}

/** The progress saved for [route], or none if it's another route's. */
internal fun liveFromJson(id: String, route: LiveRoute, text: String): LiveNow {
    val o = JSONObject(text)
    if (o.getString("id") != id) return LiveNow(id, route)
    val progress = LiveProgress(along = o.getDouble("along"), next = o.getInt("next"), off = o.getBoolean("off"), left = o.optBoolean("left"))
    return LiveNow(id, route, progress, o.optBoolean("paused"), o.optBoolean("muted"))
}

/** Alerts by Feature id, each with the side of its edge someone was last on. */
internal fun alertsToJson(alerts: Map<String, Alert>, sides: Map<String, Side>): String = JSONObject().apply {
    for ((id, a) in alerts) put(
        id,
        JSONObject().put("on", a.on).put("kind", a.kind.name).put("repeat", a.repeat.name).put("distance", a.distance)
            .apply { a.until?.let { put("until", it) } }
            .apply { a.map?.let { put("map", it) } }
            .apply { sides[id]?.let { put("side", it.name) } },
    )
}.toString()

internal fun alertsFromJson(text: String): Map<String, Pair<Alert, Side?>> = JSONObject(text).let { o ->
    o.keys().asSequence().associateWith { id ->
        val a = o.getJSONObject(id)
        val alert = Alert(
            on = a.getBoolean("on"),
            kind = AlertKind.valueOf(a.getString("kind")),
            repeat = AlertRepeat.valueOf(a.getString("repeat")),
            until = if (a.has("until")) a.getLong("until") else null,
            distance = a.getInt("distance"),
            map = if (a.has("map")) a.getString("map") else null,
        )
        alert to if (a.has("side")) Side.valueOf(a.getString("side")) else null
    }
}

internal fun recentToJson(recent: List<RecentEvent>): String = JSONArray().apply {
    recent.forEach { e ->
        put(JSONObject().put("time", e.time).put("text", e.text).putOpt("route", e.route).apply { e.at?.let { put("at", JSONArray(listOf(it.lat, it.lon))) } })
    }
}.toString()

internal fun recentFromJson(text: String): List<RecentEvent> = JSONArray(text).map { i ->
    getJSONObject(i).let { o ->
        RecentEvent(o.getLong("time"), o.getString("text"), o.optJSONArray("at")?.let { LatLon(it.getDouble(0), it.getDouble(1)) }, if (o.has("route")) o.getString("route") else null)
    }
}
