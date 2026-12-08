package com.togetha.map

import androidx.compose.runtime.snapshotFlow
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

data class MapCoordinate(val latitude: Double, val longitude: Double)

class MapRouteTrafficSegment(val points: List<MapCoordinate>, val colorRgb: Int)

class MapRoute(
    val points: List<MapCoordinate>,
    val durationSeconds: Double,
    val distanceMeters: Double,
    val hasTrafficData: Boolean,
    val trafficSegments: List<MapRouteTrafficSegment>,
)

// A fictional start near the demo partner in Krasnodar.
internal val demoRouteOrigin = MapCoordinate(latitude = 45.039055, longitude = 38.976785)

internal suspend fun AppServices.buildDrivingRoutes(
    origin: () -> MapCoordinate?,
    destination: PartnerPosition,
    demo: Boolean,
): List<MapRoute> {
    val start = if (demo) {
        demoRouteOrigin
    } else {
        val permissionError = suspendCancellableCoroutine { continuation ->
            requestMapLocationPermission { error -> continuation.resume(error) }
        }
        if (permissionError != null) throw AppFailure(permissionError)
        withTimeoutOrNull(12_000) { snapshotFlow(origin).filterNotNull().first() }
            ?: throw AppFailure("не удалось определить вашу геопозицию")
    }

    val end = MapCoordinate(destination.latitude, destination.longitude)
    if (!start.valid() || !end.valid()) throw AppFailure("геопозиция для маршрута недоступна")
    val path = "/directions/v5/mapbox/driving-traffic/${start.longitude},${start.latitude};${end.longitude},${end.latitude}"
    val response = suspendCancellableCoroutine { continuation ->
        requestDirections(path) { result -> continuation.resume(result) }
    }
    return parseDrivingRoutes(response)
}

private fun MapCoordinate.valid() = latitude in -90.0..90.0 && longitude in -180.0..180.0

private fun parseDrivingRoutes(response: HttpResult): List<MapRoute> {
    val payload = try {
        Json.parseToJsonElement(response.body) as? JsonObject
    } catch (_: SerializationException) {
        null
    }
    val code = (payload?.get("code") as? JsonPrimitive)?.contentOrNull
    if (code == "NoRoute" || code == "NoSegment") {
        throw AppFailure("автомобильный маршрут не найден")
    }
    if (response.status !in 200..299 || code != "Ok") {
        throw AppFailure("не удалось построить маршрут. попробуйте ещё раз")
    }
    val routes = (payload?.get("routes") as? JsonArray).orEmpty().mapNotNull { element ->
        (element as? JsonObject)?.toMapRoute()
    }
    if (routes.isEmpty()) throw AppFailure("не удалось прочитать маршрут")
    return routes
}

private fun JsonObject.toMapRoute(): MapRoute? {
    val duration = (get("duration") as? JsonPrimitive)?.doubleOrNull ?: return null
    val distance = (get("distance") as? JsonPrimitive)?.doubleOrNull ?: return null
    if (!duration.isFinite() || !distance.isFinite() || duration < 0 || distance < 0) return null
    val geometry = get("geometry") as? JsonObject
    val coordinates = geometry?.get("coordinates") as? JsonArray
    val points = coordinates?.mapNotNull { element ->
        val pair = element as? JsonArray ?: return@mapNotNull null
        val longitude = (pair.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        val latitude = (pair.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        MapCoordinate(latitude, longitude).takeIf { it.valid() }
    }
    if (points == null || points.size < 2 || points.size != coordinates?.size) return null
    val congestion = (get("legs") as? JsonArray).orEmpty().flatMap { element ->
        val leg = element as? JsonObject
        val annotation = leg?.get("annotation") as? JsonObject
        (annotation?.get("congestion") as? JsonArray).orEmpty().map {
            (it as? JsonPrimitive)?.contentOrNull
        }
    }
    // Congestion values describe the links between consecutive geometry points.
    if (congestion.size != points.lastIndex) {
        return MapRoute(points, duration, distance, false, emptyList())
    }
    val segments = buildList {
        var start = 0
        while (start < congestion.size) {
            val level = congestion[start]
            var end = start + 1
            while (end < congestion.size && congestion[end] == level) end++
            val color = when (level) {
                "moderate" -> 0xB87500
                "heavy" -> 0xD54B14
                "severe" -> 0xC71939
                else -> null
            }
            if (color != null) add(MapRouteTrafficSegment(points.subList(start, end + 1), color))
            start = end
        }
    }
    val hasTraffic = congestion.any { it == "low" || it == "moderate" || it == "heavy" || it == "severe" }
    return MapRoute(points, duration, distance, hasTraffic, segments)
}
