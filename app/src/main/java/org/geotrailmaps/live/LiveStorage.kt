package org.geotrailmaps.live

import org.geotrailmaps.geo.LatLon
import org.json.JSONArray
import org.json.JSONObject

/*
 * Live Routes and recent events as JSON. The route never changes, so it's kept apart from its
 * progress, which is small and saved often.
 */

private fun <T> JSONArray.map(read: JSONArray.(Int) -> T): List<T> = List(length()) { read(it) }

private fun pointsToJson(points: List<LatLon>) = JSONArray().apply { points.forEach { put(JSONArray(listOf(it.lat, it.lon))) } }

private fun pointsFromJson(a: JSONArray) = a.map { i -> getJSONArray(i).let { LatLon(it.getDouble(0), it.getDouble(1)) } }

private fun partsToJson(parts: List<RoutePart>) = JSONArray().apply {
    parts.forEach { put(JSONObject().put("onTrail", it.onTrail).put("points", pointsToJson(it.points))) }
}

private fun partsFromJson(a: JSONArray) = a.map { i -> getJSONObject(i).let { RoutePart(pointsFromJson(it.getJSONArray("points")), it.getBoolean("onTrail")) } }

internal fun routeToJson(id: String, route: LiveRoute): String =
    JSONObject().put("id", id).put("parts", partsToJson(route.parts)).put("stops", JSONArray(route.stops)).toString()

internal fun routeFromJson(text: String): Pair<String, LiveRoute> = JSONObject(text).let { o ->
    o.getString("id") to LiveRoute(partsFromJson(o.getJSONArray("parts")), o.getJSONArray("stops").map { getDouble(it) })
}

/** What's needed to carry on after a restart: not what depends on Positions coming without a break. */
internal fun progressToJson(live: LiveNow): String = live.progress.let { p ->
    JSONObject()
        .put("id", live.id)
        .put("gpsLostMuted", live.gpsLostMuted)
        .put("paused", live.paused)
        .put("muted", live.muted)
        .put("where", p.where.name)
        .put("along", p.along)
        .put("direction", p.direction)
        .put("furthest", p.furthest)
        .put("stopsDone", JSONArray(p.stopsDone.toList()))
        .put("walked", JSONArray().apply { p.walked.forEach { put(JSONArray(listOf(it.from, it.to))) } })
        .put("arrived", p.arrived)
        .apply { p.joinedAt?.let { put("joinedAt", it) } }
        .apply { p.change?.let { put("change", JSONObject().put("from", it.from).put("at", it.at).put("jumped", it.jumped)) } }
        .apply { p.wayBack?.let { put("wayBack", JSONObject().put("parts", partsToJson(it.parts)).put("rejoinAt", it.rejoinAt).put("auto", it.auto)) } }
        .toString()
}

/** The progress saved for [route], or none if it's another route's. */
internal fun liveFromJson(id: String, route: LiveRoute, text: String): LiveNow {
    val o = JSONObject(text)
    if (o.getString("id") != id) return LiveNow(id, route)
    val progress = LiveProgress(
        where = Where.valueOf(o.getString("where")),
        along = o.getDouble("along"),
        direction = o.getInt("direction"),
        furthest = o.getDouble("furthest"),
        joinedAt = if (o.has("joinedAt")) o.getDouble("joinedAt") else null,
        change = o.optJSONObject("change")?.let { CourseChange(it.getDouble("from"), it.getDouble("at"), since = 0, jumped = it.getBoolean("jumped")) },
        stopsDone = o.getJSONArray("stopsDone").map { getInt(it) }.toSet(),
        walked = o.getJSONArray("walked").map { i -> getJSONArray(i).let { Walked(it.getDouble(0), it.getDouble(1)) } },
        arrived = o.getBoolean("arrived"),
        wayBack = o.optJSONObject("wayBack")?.let { WayBack(partsFromJson(it.getJSONArray("parts")), it.getDouble("rejoinAt"), it.optBoolean("auto")) },
    )
    return LiveNow(id, route, progress, o.getBoolean("gpsLostMuted"), o.optBoolean("paused"), o.optBoolean("muted"))
}

/** Alerts by Feature id, each with the side of its edge someone was last on. */
internal fun alertsToJson(alerts: Map<String, Alert>, sides: Map<String, Side>): String = JSONObject().apply {
    for ((id, a) in alerts) put(
        id,
        JSONObject().put("on", a.on).put("kind", a.kind.name).put("repeat", a.repeat.name).put("distance", a.distance)
            .apply { a.until?.let { put("until", it) } }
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
