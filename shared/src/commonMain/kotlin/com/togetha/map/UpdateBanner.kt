package com.togetha.map

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

class UpdateOffer(val build: Int, val version: String, val destination: String, val sha256: String)

private val ApkHash = Regex("[a-f0-9]{64}")
private val ReleaseVersion = Regex("[0-9]+(?:[._-][a-zA-Z0-9]+)*")

internal fun JsonObject.updateOffer(platform: String, installedBuild: Int): UpdateOffer? {
    fun field(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    val build = (this["build"] as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
        ?: throw AppFailure("не удалось прочитать данные об обновлении")
    if (build <= installedBuild) return null

    val version = field("version").orEmpty()
    val destination = field("destination").orEmpty()
    val hash = field("sha256").orEmpty()
    val supported = when (platform) {
        "android" -> destination == "/updates/android-$build.apk" && ApkHash.matches(hash)
        "ios" -> destination == "/updates/sidestore.json"
        else -> false
    }
    if (!supported || version.length > 32 || !ReleaseVersion.matches(version)) {
        throw AppFailure("не удалось прочитать данные об обновлении")
    }
    return UpdateOffer(build, version.lowercase(), destination, hash)
}

internal class AppUpdates(private val services: AppServices) {
    var offer by mutableStateOf<UpdateOffer?>(null)
        private set
    var selected by mutableStateOf<UpdateOffer?>(null)
    var checking by mutableStateOf(false)
        private set
    var manualStatus by mutableStateOf<String?>(null)
        private set
    var checkFailed by mutableStateOf(false)
        private set

    suspend fun check(manual: Boolean = false) {
        if (checking) return
        checking = true
        if (manual) {
            manualStatus = null
            checkFailed = false
        }
        try {
            val release = services.call("GET", "/updates/${services.updatePlatform}.json")
            val available = release.updateOffer(services.updatePlatform, services.installedBuild)
            offer = available
            if (manual) {
                selected = available
                manualStatus = if (available == null) "обновлений пока нет" else null
            } else if (available != null && !checkFailed) {
                manualStatus = null
            }
        } catch (_: AppFailure) {
            if (manual) {
                checkFailed = true
                manualStatus = "не удалось проверить обновления. попробуйте ещё раз"
            }
        } finally {
            checking = false
        }
    }
}

@Composable
internal fun rememberAppUpdates(services: AppServices): AppUpdates {
    val updates = remember(services) { AppUpdates(services) }
    LaunchedEffect(updates) {
        var wasForeground = false
        var checkInSeconds = 0
        while (true) {
            val foreground = services.isForeground()
            if (foreground && (!wasForeground || checkInSeconds <= 0)) {
                updates.check()
                checkInSeconds = 60
            }
            wasForeground = foreground
            delay(2_000)
            checkInSeconds -= 2
        }
    }
    return updates
}

@Composable
internal fun UpdateDialog(services: AppServices, updates: AppUpdates) {
    var working by remember { mutableStateOf(false) }
    var error by remember(updates.selected) { mutableStateOf<String?>(null) }

    val update = updates.selected ?: return
    val ios = services.updatePlatform == "ios"
    AlertDialog(
        onDismissRequest = { if (!working) updates.selected = null },
        title = { Text("доступна версия ${update.version}") },
        text = {
            Text(
                error ?: if (ios) "откройте источник tgthr в sidestore. если источник уже добавлен, обновите приложение во вкладке my apps"
                else "приложение загрузит обновление. подтвердите установку в android",
            )
        },
        confirmButton = {
            TextButton(
                enabled = !working,
                onClick = {
                    working = true
                    error = null
                    services.installUpdate(update) { failure ->
                        working = false
                        error = failure?.lowercase()
                        if (failure == null) updates.selected = null
                    }
                },
            ) {
                Text(if (working) "подготовка…" else if (ios) "открыть sidestore" else "установить")
            }
        },
        dismissButton = {
            TextButton(enabled = !working, onClick = { updates.selected = null }) { Text("позже") }
        },
    )
}
