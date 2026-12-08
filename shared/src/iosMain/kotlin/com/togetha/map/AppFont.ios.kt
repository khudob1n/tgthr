package com.togetha.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun rememberAppFontFamily(): FontFamily = remember {
    val fonts = listOfNotNull(
        loadBundleFont("Manrope-Regular", FontWeight.Normal),
        loadBundleFont("Manrope-Medium", FontWeight.Medium),
        loadBundleFont("Manrope-SemiBold", FontWeight.SemiBold),
        loadBundleFont("Manrope-Bold", FontWeight.Bold),
        loadBundleFont("Manrope-ExtraBold", FontWeight.ExtraBold),
    )
    if (fonts.isEmpty()) FontFamily.SansSerif else FontFamily(fonts)
}

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun rememberMonoFontFamily(): FontFamily = remember {
    val fonts = listOfNotNull(
        loadBundleFont("Google-Sans-Mono-Regular", FontWeight.Normal),
        loadBundleFont("Google-Sans-Mono-Medium", FontWeight.Medium),
        loadBundleFont("Google-Sans-Mono-SemiBold", FontWeight.SemiBold),
        loadBundleFont("Google-Sans-Mono-Bold", FontWeight.Bold),
    )
    if (fonts.isEmpty()) FontFamily.Monospace else FontFamily(fonts)
}

@OptIn(ExperimentalForeignApi::class)
private fun loadBundleFont(name: String, weight: FontWeight): androidx.compose.ui.text.font.Font? {
    val path = NSBundle.mainBundle.pathForResource(name, ofType = "ttf") ?: return null
    val data = NSData.dataWithContentsOfFile(path) ?: return null
    val length = data.length.toInt()
    if (length <= 0) return null
    val bytes = ByteArray(length)
    bytes.usePinned { pinned ->
        memcpy(pinned.addressOf(0), data.bytes, data.length)
    }
    return Font(identity = "$name-${weight.weight}", data = bytes, weight = weight)
}
