package com.togetha.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitViewController
import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIViewController

private val LocalMapFactory = staticCompositionLocalOf<(MapSettings) -> UIViewController> {
    error("Map controller factory is missing")
}

fun mapController(
    services: AppServices,
    createMap: (MapSettings) -> UIViewController,
    updateMap: (UIViewController, MapSettings) -> Unit,
): UIViewController = ComposeUIViewController {
    CompositionLocalProvider(LocalMapFactory provides createMap, LocalMapUpdate provides updateMap) {
        TogethaMap(services)
    }
}

private val LocalMapUpdate = staticCompositionLocalOf<(UIViewController, MapSettings) -> Unit> {
    error("Map controller update is missing")
}

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun PlatformMap(settings: MapSettings, modifier: Modifier) {
    val createMap = LocalMapFactory.current
    val updateMap = LocalMapUpdate.current
    UIKitViewController(
        factory = { createMap(settings) },
        modifier = modifier,
        update = { updateMap(it, settings) },
        properties = UIKitInteropProperties(
            interactionMode = if (settings.isVisible) UIKitInteropInteractionMode.NonCooperative else null,
            isNativeAccessibilityEnabled = settings.isVisible,
        ),
    )
}
