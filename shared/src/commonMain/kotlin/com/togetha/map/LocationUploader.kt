package com.togetha.map

import kotlin.time.TimeSource
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class LocationUploader {
    private var lastAttempt: TimeSource.Monotonic.ValueTimeMark? = null
    private var sending = false
    private var generation = 0

    fun reset() {
        generation++
        lastAttempt = null
        sending = false
    }

    fun submit(location: ExactLocation, send: (String, (HttpResult) -> Unit) -> Unit, unauthorized: () -> Unit) {
        if (sending || lastAttempt?.elapsedNow()?.inWholeMilliseconds?.let { it < 5_000 } == true) return
        val current = generation
        lastAttempt = TimeSource.Monotonic.markNow()
        sending = true
        val body = buildJsonObject {
            put("latitude", location.latitude)
            put("longitude", location.longitude)
            put("accuracy", location.accuracy)
        }
        send(body.toString()) { response ->
            if (generation == current) {
                sending = false
                if (response.status == 401) unauthorized()
            }
        }
    }
}
