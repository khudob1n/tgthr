package com.togetha.map

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Image as SkiaImage
import platform.Foundation.NSBundle
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation
import platform.posix.memcpy

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun TogethaLogo(
    modifier: Modifier,
    tint: Color?,
) {
    val bitmap = remember {
        val path = NSBundle.mainBundle.pathForResource("togetha_logo", ofType = "png") ?: return@remember null
        val uiImage = UIImage.imageWithContentsOfFile(path) ?: return@remember null
        val data = UIImagePNGRepresentation(uiImage) ?: return@remember null
        val length = data.length.toInt()
        if (length <= 0) return@remember null
        val bytes = ByteArray(length)
        bytes.usePinned { pinned ->
            memcpy(pinned.addressOf(0), data.bytes, data.length)
        }
        runCatching { SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            colorFilter = tint?.let { ColorFilter.tint(color = it, blendMode = BlendMode.Modulate) },
            modifier = modifier,
        )
    }
}
