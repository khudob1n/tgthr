package com.togetha.map

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val NeutralLightColors = lightColorScheme(
    primary = Color(0xFF333333),
    onPrimary = Color(0xFFF8F8F8),
    primaryContainer = Color(0xFFE9E9E9),
    onPrimaryContainer = Color(0xFF4F4F4F),
    secondary = Color(0xFF4D4D4D),
    background = Color(0xFFF5F5F5),
    onBackground = Color(0xFF181818),
    surface = Color(0xFFFCFCFC),
    onSurface = Color(0xFF181818),
    surfaceVariant = Color(0xFFE9E9E9),
    onSurfaceVariant = Color(0xFF4F4F4F),
    outline = Color(0xFF777777),
    outlineVariant = Color(0xFFDEDEDE),
    error = Color(0xFFA61C1C),
    onError = Color(0xFFF8F8F8),
    errorContainer = Color(0xFFFCEAEA),
    onErrorContainer = Color(0xFF7A1414),
)

private val NeutralDarkColors = darkColorScheme(
    primary = Color(0xFFE4E4E4),
    onPrimary = Color(0xFF222222),
    primaryContainer = Color(0xFF252525),
    onPrimaryContainer = Color(0xFFBCBCBC),
    secondary = Color(0xFF626262),
    background = Color(0xFF141414),
    onBackground = Color(0xFFF2F2F2),
    surface = Color(0xFF202020),
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF2A2A2A),
    onSurfaceVariant = Color(0xFFBCBCBC),
    outline = Color(0xFF808080),
    outlineVariant = Color(0xFF383838),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF561010),
    errorContainer = Color(0xFF3A1919),
    onErrorContainer = Color(0xFFFFDAD6),
)

internal enum class AppAccent {
    Rose,
    Blue,
}

private val RoseLightColors = NeutralLightColors.copy(
    primary = Color(0xFFC21654),
    onPrimary = Color(0xFFFFF5F8),
    secondary = Color(0xFFC32D60),
    primaryContainer = Color(0xFFF6D6E1),
    onPrimaryContainer = Color(0xFF5B1630),
    background = Color(0xFFF9EFF2),
    surface = Color(0xFFFFF9FB),
    surfaceVariant = Color(0xFFF1E0E6),
    onSurfaceVariant = Color(0xFF624953),
    outline = Color(0xFF8A6572),
    outlineVariant = Color(0xFFE6C8D2),
)

private val RoseDarkColors = NeutralDarkColors.copy(
    primary = Color(0xFFFF94BC),
    onPrimary = Color(0xFF400B24),
    secondary = Color(0xFF9A2D53),
    primaryContainer = Color(0xFF58273B),
    onPrimaryContainer = Color(0xFFFFD8E5),
    background = Color(0xFF21161C),
    surface = Color(0xFF2C1C24),
    surfaceVariant = Color(0xFF39252E),
    onSurfaceVariant = Color(0xFFD8B8C5),
    outline = Color(0xFFAC8293),
    outlineVariant = Color(0xFF674453),
)

private val BlueLightColors = NeutralLightColors.copy(
    primary = Color(0xFF1264CC),
    onPrimary = Color(0xFFF3F9FF),
    secondary = Color(0xFF2475C7),
    primaryContainer = Color(0xFFCFE6FA),
    onPrimaryContainer = Color(0xFF113862),
    background = Color(0xFFEDF4FA),
    surface = Color(0xFFF7FBFF),
    surfaceVariant = Color(0xFFDFEAF4),
    onSurfaceVariant = Color(0xFF41566B),
    outline = Color(0xFF657D95),
    outlineVariant = Color(0xFFC5D9EA),
)

private val BlueDarkColors = NeutralDarkColors.copy(
    primary = Color(0xFF82C6FF),
    onPrimary = Color(0xFF0C2A49),
    secondary = Color(0xFF245A96),
    primaryContainer = Color(0xFF263F59),
    onPrimaryContainer = Color(0xFFD4EAFF),
    background = Color(0xFF151D27),
    surface = Color(0xFF1B2735),
    surfaceVariant = Color(0xFF223245),
    onSurfaceVariant = Color(0xFFB4C9DF),
    outline = Color(0xFF829CB8),
    outlineVariant = Color(0xFF3B5570),
)

private val TogethaShapes = Shapes(
    extraSmall = SquircleShape(10.dp),
    small = SquircleShape(16.dp),
    medium = SquircleShape(24.dp),
    large = SquircleShape(30.dp),
    extraLarge = SquircleShape(36.dp),
)

@Composable
internal expect fun rememberAppFontFamily(): FontFamily

@Composable
internal expect fun rememberMonoFontFamily(): FontFamily

@Composable
internal fun TogethaTheme(
    dark: Boolean,
    accent: AppAccent?,
    content: @Composable () -> Unit,
) {
    val fontFamily = rememberAppFontFamily()
    val typography = remember(fontFamily) {
        Typography(
            headlineLarge = TextStyle(
                fontFamily = fontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 34.sp,
                lineHeight = 40.sp,
                letterSpacing = (-0.6).sp,
            ),
            headlineMedium = TextStyle(
                fontFamily = fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
                lineHeight = 32.sp,
                letterSpacing = (-0.3).sp,
            ),
            titleLarge = TextStyle(
                fontFamily = fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                lineHeight = 28.sp,
            ),
            titleMedium = TextStyle(
                fontFamily = fontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                lineHeight = 24.sp,
            ),
            bodyLarge = TextStyle(
                fontFamily = fontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 18.sp,
                lineHeight = 25.sp,
            ),
            bodyMedium = TextStyle(
                fontFamily = fontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 15.sp,
                lineHeight = 22.sp,
            ),
            labelLarge = TextStyle(
                fontFamily = fontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                lineHeight = 22.sp,
            ),
            labelMedium = TextStyle(
                fontFamily = fontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            ),
        )
    }

    MaterialTheme(
        colorScheme = when (accent) {
            null -> if (dark) NeutralDarkColors else NeutralLightColors
            AppAccent.Rose -> if (dark) RoseDarkColors else RoseLightColors
            AppAccent.Blue -> if (dark) BlueDarkColors else BlueLightColors
        },
        typography = typography,
        shapes = TogethaShapes,
        content = content,
    )
}

@Composable
internal fun Modifier.accentGlow(shape: Shape, alphaScale: Float = 1f): Modifier {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val tint = if (dark) colors.primary else colors.secondary
    return dropShadow(
        shape,
        Shadow(
            radius = 9.dp,
            color = tint.copy(alpha = (if (dark) 0.30f else 0.20f) * alphaScale),
        ),
    )
}

@Composable
internal fun TgthrActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.medium,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    content: @Composable RowScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val lightPosition by animateFloatAsState(
        targetValue = if (pressed) 0.79f else 0.23f,
        animationSpec = tween(220),
        label = "button edge highlight",
    )
    val surface = if (enabled) {
        modifier.accentGlow(shape).specularEdge(shape) { lightPosition }
    } else modifier
    Button(
        onClick = onClick,
        modifier = surface,
        enabled = enabled,
        shape = shape,
        colors = colors,
        interactionSource = interactions,
        content = content,
    )
}

private fun Modifier.specularEdge(shape: Shape, position: () -> Float): Modifier = drawWithCache {
    val width = 1.25.dp.toPx()
    val inset = width / 2
    val outline = shape.createOutline(
        Size((size.width - width).coerceAtLeast(0f), (size.height - width).coerceAtLeast(0f)),
        layoutDirection,
        this,
    )
    val light = Color(0xFFFFF8F3)
    val gleam = Brush.radialGradient(
        0f to light.copy(alpha = 0.94f),
        0.36f to light.copy(alpha = 0.62f),
        1f to light.copy(alpha = 0f),
        center = Offset(size.width * position(), 0f),
        radius = (size.width * 0.29f).coerceIn(28.dp.toPx(), 94.dp.toPx()),
    )
    val reflection = Brush.radialGradient(
        colors = listOf(light.copy(alpha = 0.38f), light.copy(alpha = 0f)),
        center = Offset(size.width * (1f - position()), size.height),
        radius = 36.dp.toPx(),
    )
    val edge = Stroke(width)
    onDrawWithContent {
        drawContent()
        translate(inset, inset) {
            drawOutline(outline, light.copy(alpha = 0.24f), style = edge)
            drawOutline(outline, reflection, style = edge)
            drawOutline(outline, gleam, style = edge)
        }
    }
}
