package com.togetha.map

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.roundToInt

@Composable
internal fun RoutePanel(
    routes: List<MapRoute>,
    selectedIndex: Int,
    active: Boolean,
    onSelect: (Int) -> Unit,
    onStart: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = routes[selectedIndex]
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Surface(
        modifier.widthIn(max = 440.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        shadowElevation = 3.dp,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (active) "поездка началась" else "маршрут на машине",
                    Modifier.semantics { heading() },
                    style = typography.titleMedium,
                )
                Text(
                    "${routeDuration(selected.durationSeconds)} · ${routeDistance(selected.distanceMeters)}",
                    style = typography.headlineMedium,
                )
            }
            if (!selected.hasTrafficData) {
                Text("нет данных о пробках", style = typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (!active && routes.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("варианты маршрута", style = typography.labelMedium, color = colors.onSurfaceVariant)
                    Row(
                        Modifier.fillMaxWidth().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        routes.forEachIndexed { index, route ->
                            val chosen = index == selectedIndex
                            Surface(
                                selected = chosen,
                                onClick = { onSelect(index) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                shape = MaterialTheme.shapes.medium,
                                color = if (chosen) colors.primaryContainer else colors.surfaceVariant,
                                contentColor = if (chosen) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                border = if (chosen) BorderStroke(1.dp, colors.outline) else null,
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        if (index == 0) "основной" else "вариант ${index + 1}",
                                        style = typography.labelMedium,
                                    )
                                    Text(
                                        "${routeDuration(route.durationSeconds)} · ${routeDistance(route.distanceMeters)}",
                                        style = typography.bodyMedium,
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (!active) {
                Text("других вариантов нет", style = typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (active) {
                MapSecondaryAction("завершить маршрут", Modifier.fillMaxWidth(), enabled = true, onClick = onBack)
            } else {
                MapPrimaryAction("поехали", onStart)
                MapSecondaryAction("назад", Modifier.fillMaxWidth(), enabled = true, onClick = onBack)
            }
        }
    }
}

private fun routeDuration(seconds: Double): String {
    val minutes = ceil(seconds / 60).toInt().coerceAtLeast(1)
    if (minutes < 60) return "$minutes мин"
    val remaining = minutes % 60
    return if (remaining == 0) "${minutes / 60} ч" else "${minutes / 60} ч $remaining мин"
}

private fun routeDistance(meters: Double): String {
    if (meters < 950) return "${(meters / 10).roundToInt() * 10} м"
    val tenths = (meters / 100).roundToInt()
    return if (tenths % 10 == 0) "${tenths / 10} км" else "${tenths / 10},${tenths % 10} км"
}
