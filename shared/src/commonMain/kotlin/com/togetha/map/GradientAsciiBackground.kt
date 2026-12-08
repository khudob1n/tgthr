package com.togetha.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private const val ASCII_INTRO_SECONDS = 2.4f
private const val ASCII_CLICK_LIFE = 1.2f
private const val ASCII_MAX_CLICKS = 4
private const val ASCII_CELL_RATIO = 0.6f

private data class WaveClick(
    val x: Float,
    val y: Float,
    var age: Float = 0f,
)

private data class LabColor(val l: Float, val a: Float, val b: Float)

private fun srgbToLinear(v: Float): Float =
    if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)

private fun linearToSrgb(v: Float): Float {
    val c = v.coerceIn(0f, 1f)
    return if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f
}

private fun colorToLab(color: Color): LabColor {
    val lr = srgbToLinear(color.red)
    val lg = srgbToLinear(color.green)
    val lb = srgbToLinear(color.blue)
    val l = cbrt((0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb)).toFloat()
    val m = cbrt((0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb)).toFloat()
    val s = cbrt((0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb)).toFloat()
    return LabColor(
        l = 0.2104542553f * l + 0.793617785f * m - 0.0040720468f * s,
        a = 1.9779984951f * l - 2.428592205f * m + 0.4505937099f * s,
        b = 0.0259040371f * l + 0.7827717662f * m - 0.808675766f * s,
    )
}

private fun labToSrgb(l: Float, a: Float, b: Float): Triple<Float, Float, Float> {
    var lm = l + 0.3963377774f * a + 0.2158037573f * b
    var mm = l - 0.1055613458f * a - 0.0638541728f * b
    var sm = l - 0.0894841775f * a - 1.2914855480f * b
    lm = lm * lm * lm
    mm = mm * mm * mm
    sm = sm * sm * sm
    val r = 4.0767416621f * lm - 3.3077115913f * mm + 0.2309699292f * sm
    val g = -1.2684380046f * lm + 2.6097574011f * mm - 0.3413193965f * sm
    val bl = -0.0041960863f * lm - 0.7034186147f * mm + 1.7076147010f * sm
    return Triple(linearToSrgb(r), linearToSrgb(g), linearToSrgb(bl))
}

private fun fract(v: Float): Float = v - floor(v)

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun hash12(px: Float, py: Float): Float {
    var qx = fract(px * 0.1031f)
    var qy = fract(py * 0.1031f)
    var qz = fract(px * 0.1031f)
    val d = qx * (qy + 33.33f) + qy * (qz + 33.33f) + qz * (qx + 33.33f)
    qx += d; qy += d; qz += d
    return fract((qx + qy) * qz)
}

private fun hash22(px: Float, py: Float): Pair<Float, Float> {
    var qx = fract(px * 0.1031f)
    var qy = fract(py * 0.1030f)
    var qz = fract(px * 0.0973f)
    val d = qx * (qy + 33.33f) + qy * (qz + 33.33f) + qz * (qx + 33.33f)
    qx += d; qy += d; qz += d
    val rx = fract((qx + qy) * qz) * 2f - 1f
    val ry = fract((qx + qz) * qy) * 2f - 1f
    return rx to ry
}

private fun gradNoise(px: Float, py: Float): Float {
    val ix = floor(px)
    val iy = floor(py)
    val fx = px - ix
    val fy = py - iy
    val ux = fx * fx * fx * (fx * (fx * 6f - 15f) + 10f)
    val uy = fy * fy * fy * (fy * (fy * 6f - 15f) + 10f)

    val (ax, ay) = hash22(ix, iy)
    val (bx, by) = hash22(ix + 1f, iy)
    val (cx, cy) = hash22(ix, iy + 1f)
    val (dx, dy) = hash22(ix + 1f, iy + 1f)

    val a = ax * fx + ay * fy
    val b = bx * (fx - 1f) + by * fy
    val c = cx * fx + cy * (fy - 1f)
    val d = dx * (fx - 1f) + dy * (fy - 1f)
    return 0.5f + 0.5f * mix(mix(a, b, ux), mix(c, d, ux), uy)
}

@Composable
internal fun GradientAsciiBackground(
    modifier: Modifier = Modifier,
    colors: List<Color> = listOf(
        Color(0xFF9E1B24),
        Color(0xFFF6F8FF),
        Color(0xFFF2A8AB),
        Color(0xFFEA3C43),
    ),
    characters: String = " .:-=+*#%@",
    cellSize: Dp = 17.dp,
    density: Float = 0.8f,
    glyphOpacity: Float = 0.85f,
    gradientOpacity: Float = 0.9f,
    glow: Float = 0.25f,
    flicker: Float = 0f,
    softness: Float = 0.5f,
    flow: Float = 0.7f,
    speed: Float = 1f,
    lightMode: Boolean = false,
    backgroundColor: Color = Color(0xFF121211),
    fontFamily: FontFamily = FontFamily.Monospace,
) {
    val labRamp = remember(colors) {
        val list = if (colors.size >= 2) colors else listOf(Color(0xFF9E1B24), Color(0xFFEA3C43))
        list.map { colorToLab(it) }
    }
    val glyphChars = remember(characters) {
        characters.filter { it != '\n' && it != '\r' }.ifEmpty { " .:-=+*#%@" }
    }
    val densityPx = LocalDensity.current
    val cellHeightPx = with(densityPx) { cellSize.toPx().coerceAtLeast(10f) }
    val cellWidthPx = cellHeightPx * ASCII_CELL_RATIO

    val textMeasurer = rememberTextMeasurer()
    val glyphFontSizeSp = with(densityPx) { (cellHeightPx * 0.78f).toSp() }
    val measuredGlyphs = remember(glyphChars, glyphFontSizeSp, fontFamily) {
        val style = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = glyphFontSizeSp,
        )
        glyphChars.map { ch ->
            textMeasurer.measure(text = ch.toString(), style = style)
        }
    }

    var simTime by remember { mutableFloatStateOf(0f) }
    var glyphTime by remember { mutableFloatStateOf(0f) }
    var introClock by remember { mutableFloatStateOf(0f) }
    val clicks = remember { mutableStateListOf<WaveClick>() }

    LaunchedEffect(speed) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = now
                simTime += dt * speed * 0.5f
                glyphTime += dt * max(speed, 0.15f)
                if (introClock < 1f) {
                    introClock = min(1f, introClock + dt / ASCII_INTRO_SECONDS)
                }
                var i = clicks.lastIndex
                while (i >= 0) {
                    val c = clicks[i]
                    c.age += dt
                    if (c.age > ASCII_CLICK_LIFE) clicks.removeAt(i)
                    i--
                }
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val aspect = w / h
                    val ux = offset.x / w
                    val uy = 1f - offset.y / h
                    val px = (ux - 0.5f) * aspect
                    val py = uy - 0.5f
                    clicks.add(0, WaveClick(px, py, 0f))
                    while (clicks.size > ASCII_MAX_CLICKS) clicks.removeAt(clicks.lastIndex)
                }
            },
    ) {
        val width = size.width
        val height = size.height
        if (width <= 1f || height <= 1f) return@Canvas

        val aspect = width / height
        val span = 0.5f * max(aspect, 1f)
        val soft = mix(0.05f, 0.22f, softness)
        val rampLast = (labRamp.size - 1).coerceAtLeast(1)
        val glyphCount = measuredGlyphs.size

        fun sampleTone(t: Float): FloatArray {
            val x = smoothstep(0.3f, 1f, t) * rampLast
            val idx = floor(x).toInt().coerceIn(0, rampLast)
            val next = min(idx + 1, rampLast)
            val f = x - idx
            val c0 = labRamp[idx]
            val c1 = labRamp[next]
            val alpha = smoothstep(0f, 0.38f, t)
            return floatArrayOf(
                mix(c0.l, c1.l, f),
                mix(c0.a, c1.a, f),
                mix(c0.b, c1.b, f),
                alpha,
            )
        }

        // 1. Smooth horizon light field (soft radial lobes along the animated horizon curve)
        val introReveal = smoothstep(0f, 1f, introClock)
        val horizonBaseAlpha = gradientOpacity * introReveal * (if (lightMode) 0.42f else 0.72f)
        if (horizonBaseAlpha > 0.01f) {
            val driftX = 0.08f * sin(simTime * 0.31f) * width
            val driftY = 0.02f * sin(simTime * 0.6f) * height
            val sunCenter = Offset(width * 0.5f + driftX, height * 0.16f + driftY)
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to colors[1].copy(alpha = horizonBaseAlpha * (if (lightMode) 0.55f else 0.75f)),
                        0.28f to colors[2].copy(alpha = horizonBaseAlpha * 0.72f),
                        0.58f to colors[3].copy(alpha = horizonBaseAlpha * 0.58f),
                        0.85f to colors[0].copy(alpha = horizonBaseAlpha * 0.35f),
                        1.0f to Color.Transparent,
                    ),
                    center = sunCenter,
                    radius = max(width, height) * 0.78f,
                ),
            )
            // Secondary crimson horizon rim glow right above the dark curve
            val rimCenter = Offset(width * 0.5f - driftX * 0.6f, height * 0.44f - driftY)
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to colors[3].copy(alpha = horizonBaseAlpha * 0.48f),
                        0.45f to colors[0].copy(alpha = horizonBaseAlpha * 0.34f),
                        1.0f to Color.Transparent,
                    ),
                    center = rimCenter,
                    radius = width * 0.85f,
                ),
            )
        }

        // 2. ASCII character grid with exact horizon field + OKLab color ramp + wave scramble
        val cols = ceil(width / cellWidthPx).toInt()
        val rows = ceil(height / cellHeightPx).toInt()
        val offsetX = (width - cols * cellWidthPx) * 0.5f
        val offsetY = (height - rows * cellHeightPx) * 0.5f
        val scrambleFrame = floor(glyphTime * 20f)
        val hasClicks = clicks.isNotEmpty()

        for (row in 0 until rows) {
            val centerY = offsetY + (row + 0.5f) * cellHeightPx
            val uvY = 1f - centerY / height
            // Keep lower form area calm by fading glyphs below the horizon curve
            if (uvY < 0.22f) continue
            val py = uvY - 0.5f

            for (col in 0 until cols) {
                val centerX = offsetX + (col + 0.5f) * cellWidthPx
                val uvX = centerX / width
                val px = (uvX - 0.5f) * aspect

                // Flow warp
                val wx = gradNoise(px * 1.6f, py * 1.6f + simTime * 0.3f) - 0.5f
                val wy = gradNoise(px * 1.6f + 4.3f, py * 1.6f - simTime * 0.24f) - 0.5f
                val qx = px + wx * flow * 0.18f
                val qy = py + wy * flow * 0.18f

                // Horizon shape
                val hx = qx / span
                val arch = -0.17f - 0.2f * hx * hx + 0.02f * sin(simTime * 0.6f)
                val edge = qy - arch
                if (edge < -soft) continue

                val rim = 0.38f * smoothstep(-soft, 0.42f, edge)
                val sunX = 0.08f * sin(simTime * 0.31f) * span
                val sunY = 0.58f
                val spread = hypot((qx - sunX) / (0.95f * span), (qy - sunY) / 0.75f)
                val sky = mix(0.55f, 1f, smoothstep(0.2f, 0.95f, spread))
                val blendZ = smoothstep(0.18f, 0.62f, edge)
                val order = (edge * 1.3f).coerceIn(0f, 1f)

                var reveal = ((introClock * 1.45f - order) / 0.45f).coerceIn(0f, 1f)
                reveal = reveal * reveal * (3f - 2f * reveal)
                if (reveal <= 0.01f) continue

                val revealScale = mix(0.7f, 1f, reveal)
                val t0 = sampleTone((rim * revealScale).coerceIn(0f, 1f))
                val t1 = sampleTone((sky * revealScale).coerceIn(0f, 1f))
                val labL = mix(t0[0], t1[0], blendZ)
                val labA = mix(t0[1], t1[1], blendZ)
                val labB = mix(t0[2], t1[2], blendZ)
                val fieldAlpha = mix(t0[3], t1[3], blendZ) * reveal
                if (fieldAlpha < 0.03f) continue

                val (sr, sg, sb) = labToSrgb(labL, labA, labB)
                val fr = sr * fieldAlpha
                val fg = sg * fieldAlpha
                val fb = sb * fieldAlpha

                val visR = if (lightMode) fr + (1f - fieldAlpha) else fr
                val visG = if (lightMode) fg + (1f - fieldAlpha) else fg
                val visB = if (lightMode) fb + (1f - fieldAlpha) else fb
                val luma = 0.2126f * visR + 0.7152f * visG + 0.0722f * visB
                val value = if (lightMode) ((1f - luma) * 1.5f).coerceIn(0f, 1f) else luma
                val cutoff = smoothstep(0.03f, 0.1f, value)
                if (cutoff <= 0.01f) continue

                val cellX = col.toFloat()
                val cellY = row.toFloat()
                val pick = hash12(cellX, cellY)
                val level = hash12(cellX * 1.73f + 4.1f, cellY * 1.73f + 4.1f)
                val wobble = if (flicker > 0.001f) {
                    val tick = floor(glyphTime * 9f + level * 9f)
                    (hash12(cellX * 2.31f + tick * 17.7f, cellY * 2.31f + tick * 17.7f) - 0.5f) * flicker * 0.4f +
                        (level - 0.5f) * 0.1f
                } else {
                    (level - 0.5f) * 0.1f
                }
                val tone = (value.pow(0.75f) + wobble).coerceIn(0f, 1f)
                val threshold = density * mix(1f, 0.3f + tone * 1.1f, 0.55f)
                if (pick > threshold) continue

                var scramble = 0f
                if (hasClicks) {
                    for (idx in clicks.indices) {
                        val c = clicks[idx]
                        val k = c.age / ASCII_CLICK_LIFE
                        val env = min(1f, c.age / 0.08f) * (1f - k) * (1f - k)
                        val d = hypot(px - c.x, py - c.y)
                        val ring = (d - c.age * 0.75f) / 0.06f
                        scramble = max(scramble, exp(-(ring * ring)) * env)
                    }
                }

                var glyphIndex = floor(tone * (glyphCount - 1) + 0.5f).toInt().coerceIn(0, glyphCount - 1)
                val decode = max(scramble, 1f - reveal)
                if (decode > 0.02f) {
                    if (hash12(cellX * 3.7f + scrambleFrame * 5.3f, cellY * 3.7f + scrambleFrame * 5.3f) < decode * 1.25f) {
                        val rnd = hash12(cellX + scrambleFrame * 1.37f, cellY + scrambleFrame * 1.37f)
                        glyphIndex = (1 + floor(rnd * (glyphCount - 1)).toInt()).coerceIn(0, glyphCount - 1)
                    }
                }
                if (glyphChars[glyphIndex] == ' ') continue

                val bottomFade = smoothstep(0.22f, 0.42f, uvY)
                val alpha = (glyphOpacity * cutoff * mix(1f, 0.35f + 0.65f * level, 0.55f) * bottomFade)
                    .coerceIn(0f, 1f)
                if (alpha < 0.02f) continue

                val glyphColor = if (!lightMode) {
                    Color(
                        red = (sr * 0.82f + 0.14f).coerceIn(0f, 1f),
                        green = (sg * 0.82f + 0.14f).coerceIn(0f, 1f),
                        blue = (sb * 0.82f + 0.14f).coerceIn(0f, 1f),
                        alpha = alpha,
                    )
                } else {
                    Color(
                        red = (visR * 0.72f).coerceIn(0f, 1f),
                        green = (visG * 0.72f).coerceIn(0f, 1f),
                        blue = (visB * 0.72f).coerceIn(0f, 1f),
                        alpha = alpha * 0.85f,
                    )
                }

                if (glow > 0.01f && !lightMode && tone > 0.45f) {
                    drawCircle(
                        color = Color(sr, sg, sb, (alpha * glow * 0.32f).coerceIn(0f, 0.35f)),
                        radius = cellHeightPx * 0.75f,
                        center = Offset(centerX, centerY),
                    )
                }

                val layout = measuredGlyphs[glyphIndex]
                drawText(
                    textLayoutResult = layout,
                    color = glyphColor,
                    topLeft = Offset(
                        x = centerX - layout.size.width * 0.5f,
                        y = centerY - layout.size.height * 0.5f,
                    ),
                )
            }
        }

        // 3. Soft vertical scrim: top dark vignette for logo/status bar + bottom fade for form legibility
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = if (!lightMode) {
                    arrayOf(
                        0.0f to backgroundColor.copy(alpha = 0.82f),
                        0.15f to backgroundColor.copy(alpha = 0.56f),
                        0.28f to Color.Transparent,
                        0.46f to Color.Transparent,
                        0.68f to backgroundColor.copy(alpha = 0.86f),
                        0.82f to backgroundColor,
                        1.0f to backgroundColor,
                    )
                } else {
                    arrayOf(
                        0.0f to Color.Transparent,
                        0.42f to Color.Transparent,
                        0.66f to backgroundColor.copy(alpha = 0.86f),
                        0.82f to backgroundColor,
                        1.0f to backgroundColor,
                    )
                },
            ),
        )
    }
}
