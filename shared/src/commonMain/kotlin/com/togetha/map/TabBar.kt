package com.togetha.map

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import togetha_map.shared.generated.resources.Res
import togetha_map.shared.generated.resources.tab_chat_frosted
import togetha_map.shared.generated.resources.tab_map_frosted
import togetha_map.shared.generated.resources.tab_profile_frosted

internal enum class AppTab(val label: String, val icon: DrawableResource) {
    Map("карта", Res.drawable.tab_map_frosted),
    Chat("чат", Res.drawable.tab_chat_frosted),
    Profile("профиль", Res.drawable.tab_profile_frosted),
}

private const val TabSelectionMillis = 200
private val MainTabs = AppTab.entries.filter { it != AppTab.Profile }
internal val TabBarHeight = 56.dp
private val TabSize = 48.dp
private val TabSpacing = 4.dp

@Composable
internal fun TgthrTabBar(selectedTab: AppTab, onSelect: (AppTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val profileSelected = selectedTab == AppTab.Profile
    val housingShape = MaterialTheme.shapes.medium
    val indicatorShape = SquircleShape.Control
    val indicatorEdge = colors.onPrimary.copy(alpha = 0.14f)
    val housingEdge = BorderStroke(1.dp, colors.outline.copy(alpha = 0.32f))
    val activeHousing = Modifier.accentGlow(housingShape, alphaScale = 0.72f)

    Row(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.weight(1f, fill = false)
                .then(if (profileSelected) Modifier else activeHousing),
            shape = housingShape,
            border = housingEdge,
            color = colors.primaryContainer,
            shadowElevation = 6.dp,
        ) {
            Box(Modifier.horizontalScroll(rememberScrollState()).padding(TabSpacing)) {
                if (!profileSelected) {
                    val indicatorOffset by animateDpAsState(
                        targetValue = (TabSize + TabSpacing) * MainTabs.indexOf(selectedTab),
                        animationSpec = tween(TabSelectionMillis),
                        label = "tab indicator position",
                    )
                    Box(
                        Modifier
                            .offset(x = indicatorOffset)
                            .size(TabSize)
                            .background(colors.primary, indicatorShape)
                            .border(1.dp, indicatorEdge, indicatorShape),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(TabSpacing)) {
                    MainTabs.forEach { tab ->
                        TabBarItem(
                            tab = tab,
                            selected = tab == selectedTab,
                            onClick = { onSelect(tab) },
                            modifier = Modifier.size(TabSize).clip(indicatorShape),
                        )
                    }
                }
            }
        }

        Surface(
            modifier = if (profileSelected) activeHousing else Modifier,
            shape = housingShape,
            border = housingEdge,
            color = colors.primaryContainer,
            shadowElevation = 6.dp,
        ) {
            Box(Modifier.padding(TabSpacing)) {
                if (profileSelected) {
                    Box(
                        Modifier.matchParentSize()
                            .background(colors.primary, indicatorShape)
                            .border(1.dp, indicatorEdge, indicatorShape),
                    )
                }
                TabBarItem(
                    tab = AppTab.Profile,
                    selected = profileSelected,
                    onClick = { onSelect(AppTab.Profile) },
                    modifier = Modifier.size(TabSize).clip(indicatorShape),
                )
            }
        }
    }
}

@Composable
private fun TabBarItem(
    tab: AppTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val targetSelection = if (selected) 1f else 0f
    val selection = if (tab == AppTab.Profile) {
        targetSelection
    } else {
        animateFloatAsState(
            targetValue = targetSelection,
            animationSpec = tween(TabSelectionMillis),
            label = "tab icon",
        ).value
    }
    val colors = MaterialTheme.colorScheme
    val ink = if (selected) colors.onPrimary else colors.onPrimaryContainer
    val background = if (selected) colors.primary else colors.primaryContainer
    val lightInk = ink.luminance() > background.luminance()
    val tintedMidtone = lerp(ink, background, 0.16f)
    val shadow = if (lightInk) tintedMidtone else ink
    val highlight = if (lightInk) ink else tintedMidtone
    val redRange = highlight.red - shadow.red
    val greenRange = highlight.green - shadow.green
    val blueRange = highlight.blue - shadow.blue
    val iconFilter = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
        0.2126f * redRange, 0.7152f * redRange, 0.0722f * redRange, 0f, 255f * shadow.red,
        0.2126f * greenRange, 0.7152f * greenRange, 0.0722f * greenRange, 0f, 255f * shadow.green,
        0.2126f * blueRange, 0.7152f * blueRange, 0.0722f * blueRange, 0f, 255f * shadow.blue,
        0f, 0f, 0f, 1f, 0f,
    )))

    Box(
        modifier = modifier
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = tab.label },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(tab.icon),
            contentDescription = null,
            modifier = Modifier.size(28.dp).graphicsLayer {
                val scale = 0.94f + 0.06f * selection
                scaleX = scale
                scaleY = scale
            },
            colorFilter = iconFilter,
        )
    }
}
