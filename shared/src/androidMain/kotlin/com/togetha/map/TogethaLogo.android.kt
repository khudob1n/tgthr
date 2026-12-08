package com.togetha.map

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.togetha.map.shared.R

@Composable
internal actual fun TogethaLogo(
    modifier: Modifier,
    tint: Color?,
) {
    val context = LocalContext.current
    val bitmap = remember(context) {
        BitmapFactory.decodeResource(context.resources, R.drawable.togetha_logo)?.asImageBitmap()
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
