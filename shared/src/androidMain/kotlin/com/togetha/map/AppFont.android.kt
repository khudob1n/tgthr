package com.togetha.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.togetha.map.shared.R

@OptIn(ExperimentalTextApi::class)
@Composable
internal actual fun rememberAppFontFamily(): FontFamily = remember {
    FontFamily(
        Font(
            resId = R.font.manrope,
            weight = FontWeight.Normal,
            variationSettings = FontVariation.Settings(FontVariation.weight(400)),
        ),
        Font(
            resId = R.font.manrope,
            weight = FontWeight.Medium,
            variationSettings = FontVariation.Settings(FontVariation.weight(500)),
        ),
        Font(
            resId = R.font.manrope,
            weight = FontWeight.SemiBold,
            variationSettings = FontVariation.Settings(FontVariation.weight(600)),
        ),
        Font(
            resId = R.font.manrope,
            weight = FontWeight.Bold,
            variationSettings = FontVariation.Settings(FontVariation.weight(700)),
        ),
        Font(
            resId = R.font.manrope,
            weight = FontWeight.ExtraBold,
            variationSettings = FontVariation.Settings(FontVariation.weight(800)),
        ),
    )
}

@Composable
internal actual fun rememberMonoFontFamily(): FontFamily = remember {
    FontFamily(
        Font(resId = R.font.google_sans_mono_regular, weight = FontWeight.Normal),
        Font(resId = R.font.google_sans_mono_medium, weight = FontWeight.Medium),
        Font(resId = R.font.google_sans_mono_semibold, weight = FontWeight.SemiBold),
        Font(resId = R.font.google_sans_mono_bold, weight = FontWeight.Bold),
    )
}
