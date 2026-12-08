package com.togetha.map

import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal const val DEMO_PHONE = "+71717171717"
internal const val DEMO_SESSION = "tgthr-local-demo"
internal const val DEMO_READ_ONLY = "в деморежиме доступна только тестовая половинка"

@OptIn(ExperimentalTime::class)
internal fun AppServices.withDemoAccess(): AppServices = AppServices(
    request = { method, path, token, body, done ->
        when {
            token == DEMO_SESSION -> {
                val response = when (method to path) {
                    "GET" to "/me" -> HttpResult(
                        200,
                        """{"phone":"$DEMO_PHONE","name":"демо","sex":"female","registration_required":false}""",
                    )
                    "GET" to "/partner" -> {
                        val updatedAt = Clock.System.now().epochSeconds - 180
                        HttpResult(
                            200,
                            """{"paired":true,"location":{"latitude":45.035470,"longitude":38.975313,"accuracy":25,"updated_at":$updatedAt}}""",
                        )
                    }
                    "GET" to "/partner/profile" -> HttpResult(200, """{"name":"тестовая половинка"}""")
                    "GET" to "/me/photo", "POST" to "/auth/logout" -> HttpResult(200, "{}")
                    else -> HttpResult(403, """{"error":"demo_read_only"}""")
                }
                done(response)
            }
            method == "POST" && path == "/auth/start" && body != null &&
                Json.parseToJsonElement(body).jsonObject["phone"]?.jsonPrimitive?.contentOrNull == DEMO_PHONE -> {
                done(HttpResult(200, """{"token":"$DEMO_SESSION"}"""))
            }
            else -> request(method, path, token, body, done)
        }
    },
    requestMapLocationPermission = requestMapLocationPermission,
    startTracking = { token, done ->
        if (token == DEMO_SESSION) done("фоновая трансляция в деморежиме недоступна")
        else startTracking(token, done)
    },
    stopTracking = stopTracking,
    trackingEnabled = trackingEnabled,
    isForeground = isForeground,
    updatePlatform = updatePlatform,
    installedBuild = installedBuild,
    installUpdate = installUpdate,
    loadToken = loadToken,
    saveToken = { token -> if (token != DEMO_SESSION) saveToken(token) },
    pickProfilePhoto = pickProfilePhoto,
    makeQrImage = makeQrImage,
    scanQr = scanQr,
    requestDirections = requestDirections,
)
