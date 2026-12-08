package com.togetha.map

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun MapControls(
    threeDimensional: Boolean,
    error: String?,
    locateEnabled: Boolean,
    onToggleThreeDimensional: () -> Unit,
    onLocate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.widthIn(max = 440.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (error != null) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = colors.errorContainer,
                contentColor = colors.onErrorContainer,
            ) {
                Text(error, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MapControl("моя геопозиция", onLocate, enabled = locateEnabled) {
                val color = colors.onSurface
                Canvas(Modifier.size(20.dp)) {
                    val arrow = Path().apply {
                        moveTo(size.width * 0.12f, size.height * 0.45f)
                        lineTo(size.width * 0.86f, size.height * 0.14f)
                        lineTo(size.width * 0.55f, size.height * 0.87f)
                        lineTo(size.width * 0.45f, size.height * 0.55f)
                        close()
                    }
                    drawPath(arrow, color, style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round))
                }
            }
            MapControl("трёхмерная карта", onToggleThreeDimensional, active = threeDimensional) {
                Text("3d", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
internal fun MapLocationPanel(
    position: PartnerPosition?,
    positionAgeSeconds: Long?,
    paired: Boolean,
    failed: Boolean,
    expanded: Boolean,
    onToggleDetails: () -> Unit,
    onShowPartner: () -> Unit,
    routePending: Boolean,
    routeError: String?,
    onRoute: () -> Unit,
    onRetry: () -> Unit,
    onOpenProfile: () -> Unit,
    isDemo: Boolean,
    onOpenTracking: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val title = when {
        position != null && (failed || (positionAgeSeconds ?: 0) >= 300) -> "последняя известная точка"
        position != null -> "геопозиция половинки"
        failed -> "не удалось обновить геопозицию"
        paired || isDemo -> "геопозиция пока недоступна"
        else -> "половинка не подключена"
    }

    Surface(
        modifier.widthIn(max = 440.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        shadowElevation = 3.dp,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = SquircleShape.Control,
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(
                        Modifier.size(48.dp).semantics { hideFromAccessibility() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(if (position != null) "♥︎" else "◎", style = MaterialTheme.typography.titleMedium)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    if (position != null && positionAgeSeconds != null) {
                        Text(
                            "обновлено ${locationAge(positionAgeSeconds)}",
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                MapControl(if (expanded) "свернуть детали" else "раскрыть детали", onToggleDetails) {
                    val color = colors.onSurface
                    Canvas(Modifier.size(16.dp)) {
                        val edge = size.height * if (expanded) 0.34f else 0.66f
                        val path = Path().apply {
                            moveTo(size.width * 0.2f, edge)
                            lineTo(size.width * 0.5f, size.height - edge)
                            lineTo(size.width * 0.8f, edge)
                        }
                        drawPath(path, color, style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round))
                    }
                }
            }
            if (expanded) {
                Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceVariant) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                        if (position != null && position.accuracy.isFinite() && position.accuracy > 0) {
                            Text(
                                "точность ±${position.accuracy.roundToInt()} м",
                                Modifier.padding(top = 8.dp),
                                color = colors.onSurfaceVariant,
                            )
                        }
                        if (isDemo) {
                            Text(
                                "тестовая геопозиция",
                                Modifier.padding(vertical = 8.dp),
                                color = colors.onSurfaceVariant,
                            )
                        } else {
                            TextButton(onClick = onOpenTracking) { Text("фоновая трансляция") }
                        }
                    }
                }
            }
            when {
                position != null -> {
                    MapPrimaryAction("показать на карте", onShowPartner)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MapSecondaryAction("написать в чат", Modifier.weight(1f), enabled = false) {}
                        val routeLabel = if (routePending) "строим маршрут…" else "построить маршрут"
                        MapSecondaryAction(routeLabel, Modifier.weight(1f), enabled = !routePending, onClick = onRoute)
                    }
                    if (routeError != null) {
                        Text(
                            routeError,
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = colors.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                failed -> MapPrimaryAction("повторить", onRetry)
                !paired && !isDemo -> MapPrimaryAction("подключить половинку", onOpenProfile)
            }
        }
    }
}

internal fun locationAge(seconds: Long): String = when {
    seconds < 5 -> "только что"
    seconds < 60 -> "$seconds сек. назад"
    seconds < 3600 -> "${seconds / 60} мин. назад"
    else -> "${seconds / 3600} ч. назад"
}

@Composable
internal fun MapPrimaryAction(label: String, onClick: () -> Unit) {
    TgthrActionButton(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun MapSecondaryAction(label: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MapControl(
    label: String,
    onClick: () -> Unit,
    active: Boolean? = null,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp).semantics {
            contentDescription = label
            role = Role.Button
            if (active != null) selected = active
        },
        shape = SquircleShape.Control,
        border = BorderStroke(1.dp, colors.outline),
        color = if (active == true) colors.primaryContainer else colors.surface,
        contentColor = if (active == true) colors.onPrimaryContainer else colors.onSurface,
        shadowElevation = 2.dp,
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}
