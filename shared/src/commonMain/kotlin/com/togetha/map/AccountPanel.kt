package com.togetha.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay

@Composable
internal fun AccountPanel(
    services: AppServices,
    token: String,
    paired: Boolean,
    onClose: () -> Unit,
    onSignOut: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    var tracking by remember { mutableStateOf(services.trackingEnabled()) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(busy) {
        while (!busy) {
            tracking = services.trackingEnabled()
            delay(1_000)
        }
    }

    Dialog(onDismissRequest = { if (!busy) onClose() }) {
        Surface(
            modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            shadowElevation = 6.dp,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "моя геопозиция",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    TextButton(enabled = !busy, onClick = onClose) { Text("закрыть") }
                }
                Text("когда трансляция включена, точная геопозиция обновляется на сервере автоматически, даже если приложение свёрнуто.")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("фоновая трансляция", modifier = Modifier.weight(1f))
                    TrackingSwitch(
                        checked = tracking,
                        enabled = !busy,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                busy = true
                                failed = false
                                status = ""
                                services.startTracking(token) { error ->
                                    tracking = services.trackingEnabled()
                                    busy = false
                                    failed = error != null
                                    status = error.orEmpty().lowercase()
                                }
                            } else {
                                services.stopTracking()
                                tracking = false
                                status = ""
                            }
                        },
                    )
                }
                TextButton(enabled = !busy, onClick = onOpenProfile) {
                    Text(if (paired) "половинка подключена" else "подключить половинку")
                }
                TextButton(enabled = !busy, onClick = onSignOut) { Text("выйти из аккаунта") }
                if (status.isNotEmpty()) {
                    Text(
                        status,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}


@Composable
private fun TrackingSwitch(checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val track = MaterialTheme.shapes.small
    val thumb = SquircleShape.Control
    val alpha = if (enabled) 1f else 0.55f
    Box(
        Modifier.size(width = 52.dp, height = 48.dp)
            .semantics { contentDescription = "фоновая трансляция" }
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(width = 52.dp, height = 32.dp)
                .background((if (checked) colors.primary else colors.surfaceVariant).copy(alpha = alpha), track)
                .border(1.dp, (if (checked) colors.primary else colors.outline).copy(alpha = alpha), track)
                .padding(4.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                Modifier.size(24.dp)
                    .background((if (checked) colors.onPrimary else colors.onSurfaceVariant).copy(alpha = alpha), thumb),
            )
        }
    }
}
