package com.togetha.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val CRT_INTRO_SECONDS = 1.6f
private const val CRT_FLIP_SECONDS = 0.8f
private const val CRT_TAU = (PI * 2.0).toFloat()

private fun crtSmooth(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

private fun crtEaseInOut(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return if (c < 0.5f) 4f * c * c * c else 1f - (-2f * c + 2f).pow(3f) / 2f
}

private fun crtHash(px: Float, py: Float): Float {
    var x = px * 123.34f
    x -= floor(x)
    var y = py * 456.21f
    y -= floor(y)
    val d = x * (x + 45.32f) + y * (y + 45.32f)
    val p = (x + d) * (y + d)
    return p - floor(p)
}

private fun seedForChannel(channel: Int): FloatArray {
    if (channel == 0) return floatArrayOf(0f, 0f, 0f, 0f)
    val ch = channel.toFloat()
    fun f(v: Double): Float = ((v - floor(v)) * CRT_TAU).toFloat()
    return floatArrayOf(
        f(sin(ch * 12.9898 + 1.7) * 43758.5453),
        f(sin(ch * 78.233 + 4.1) * 24634.6345),
        f(sin(ch * 37.719 + 2.9) * 17431.7731),
        f(sin(ch * 91.113 + 0.3) * 31337.1337),
    )
}

private fun plasmaField(
    u: Float,
    v: Float,
    t: Float,
    frequency: Float,
    s0: Float,
    s1: Float,
    s2: Float,
    s3: Float,
): Float {
    val ux = (u - 0.5f) * frequency + 0.5f
    val uy = (v - 0.5f) * frequency + 0.5f
    var f = 0f
    f += 0.7f * sin(0.5f * ux + t / 5f + s0)
    f += 3.0f * sin(1.6f * uy + t / 5f + s1)
    f += sin(10f * (uy * sin(t / 2f + s2) + ux * cos(t / 5f)) + t / 2f)
    val cx = ux + 0.5f * sin(t / 2f + s3)
    val cy = uy + 0.5f * cos(t / 4f + s0 * 0.7f)
    f += 0.4f * sin(sqrt(100f * cx * cx + 100f * cy * cy + 1f) + t)
    f += 0.9f * sin(sqrt(75f * cx * cx + 25f * cy * cy + 1f) + t)
    f -= 1.4f * sin(sqrt(256f * cx * cx + 25f * cy * cy + 1f) + t)
    f += 0.3f * sin(0.5f * uy + ux + sin(t))
    return f
}

private fun curveCoord(u: Float, v: Float, curveParam: Float): Pair<Float, Float> {
    if (curveParam <= 0f) return u to v
    val px = (u - 0.5f) * 2f
    val py = (v - 0.5f) * 2f
    val corner = curveParam / sqrt(max(curveParam * curveParam - 2f, 0.001f))
    val denom = sqrt(max(curveParam * curveParam - (px * px + py * py), 0.001f))
    val nx = (curveParam * px / denom) / corner
    val ny = (curveParam * py / denom) / corner
    return (nx * 0.5f + 0.5f) to (ny * 0.5f + 0.5f)
}

@Composable
internal fun CrtWarpBackground(
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF9E1B24),
    backgroundColor: Color = Color(0xFF120F17),
    lightMode: Boolean = false,
    speed: Float = 0.5f,
    variation: Int = 0,
    waveAmplitude: Float = 0.3f,
    waveFrequency: Float = 2.5f,
    levels: Int = 3,
    persistence: Float = 0.4f,
    curvature: Float = 0.25f,
    scanlineStrength: Float = 0.6f,
    maskStrength: Float = 0.3f,
    vignette: Float = 0.3f,
    interference: Float = 0.2f,
    changeOnClick: Boolean = true,
) {
    // Low-res phosphor grid (matches CRTWarp's chunky low-res CRT plasma blocks)
    val cols = 44
    val rows = 56
    val persistenceBuffer = remember { FloatArray(cols * rows) }

    var plasmaTime by remember { mutableFloatStateOf(0f) }
    var clockTime by remember { mutableFloatStateOf(0f) }
    var channel by remember { mutableIntStateOf(0) }
    var flipStart by remember { mutableFloatStateOf(-1f) }
    var flipSwitched by remember { mutableIntStateOf(1) }

    val amplitude = max(0f, waveAmplitude) / 0.28f
    val frequency = max(0.01f, waveFrequency) / 2.2f
    val levelCount = levels.coerceIn(2, 12).toFloat()
    val curveParam = if (curvature > 0.001f) 1.1f + 0.42f / curvature else 0f

    LaunchedEffect(speed, persistence, variation) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 1f / 60f
                else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = now
                clockTime += dt
                plasmaTime += dt * speed

                if (flipStart >= 0f) {
                    val elapsed = clockTime - flipStart
                    if (flipSwitched == 0 && elapsed >= 0.22f) {
                        flipSwitched = 1
                        channel += 1
                    }
                    if (elapsed >= CRT_FLIP_SECONDS) {
                        flipStart = -1f
                    }
                }

                val reveal = crtSmooth(clockTime / CRT_INTRO_SECONDS)
                val rise = if (reveal < 1f) dt / 0.22f else 1f
                val decay = persistence.coerceIn(0f, 0.98f).pow(dt * 60f)
                val seed = seedForChannel(variation + channel)
                val s0 = seed[0]; val s1 = seed[1]; val s2 = seed[2]; val s3 = seed[3]

                var idx = 0
                for (r in 0 until rows) {
                    val v = (r + 0.5f) / rows
                    for (c in 0 until cols) {
                        val u = (c + 0.5f) / cols
                        val fVal = plasmaField(u, v, plasmaTime, frequency, s0, s1, s2, s3)
                        val s = (0.5f + 0.499f * sin(fVal * amplitude)) * (1f / levelCount + (1f - 1f / levelCount) * reveal)
                        val quantized = floor(s * levelCount) / max(levelCount - 1f, 1f)
                        val prev = persistenceBuffer[idx]
                        val lifted = min(quantized, prev + rise)
                        persistenceBuffer[idx] = max(lifted, prev * decay - 0.004f).coerceIn(0f, 1f)
                        idx++
                    }
                }
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(changeOnClick) {
                if (!changeOnClick) return@pointerInput
                detectTapGestures {
                    if (flipStart < 0f) {
                        flipStart = clockTime
                        flipSwitched = 0
                    }
                }
            },
    ) {
        val width = size.width
        val height = size.height
        if (width <= 1f || height <= 1f) return@Canvas

        // Background tube / paper base
        drawRect(color = backgroundColor)

        val warm = crtSmooth(clockTime / 0.6f)
        var roll = 0f
        var staticMix = 0f
        var flipGain = 1f
        if (flipStart >= 0f) {
            val t = (clockTime - flipStart).coerceAtLeast(0f)
            val p = (t / CRT_FLIP_SECONDS).coerceIn(0f, 1f)
            roll = crtEaseInOut(p)
            staticMix = sin(PI.toFloat() * (t / 0.55f).coerceIn(0f, 1f)) * 0.72f
            flipGain = 1f - 0.3f * sin(PI.toFloat() * p)
        }

        val cellW = width / cols
        val cellH = height / rows
        val peak = max(max(color.red, color.green), max(color.blue, 0.001f))
        val wR = 1f - color.red / peak
        val wG = 1f - color.green / peak
        val wB = 1f - color.blue / peak
        val staticTick = floor(clockTime * 24f)

        // 1. Curved CRT phosphor plasma grid + subtle phosphor bloom
        for (r in 0 until rows) {
            val fragY = (r + 0.5f) / rows
            // Keep lower form area calm while letting plasma breathe across upper 68%
            val bottomFade = 1f - crtSmooth((fragY - 0.52f) / 0.30f)
            if (bottomFade <= 0.01f) continue

            val hum = 1f - interference * 0.22f * crtSmooth(
                (0.5f + 0.5f * sin((fragY - clockTime * 0.09f) * CRT_TAU) - 0.2f) / 0.8f
            )

            for (c in 0 until cols) {
                val fragX = (c + 0.5f) / cols
                val (cu, cvRaw) = curveCoord(fragX, fragY, curveParam)
                val cv = if (roll > 0.0001f) {
                    val rolled = cvRaw + roll
                    rolled - floor(rolled)
                } else {
                    cvRaw
                }
                if (cu < 0f || cu > 1f || cv < 0f || cv > 1f) continue

                val sc = (cu * cols).toInt().coerceIn(0, cols - 1)
                val sr = (cv * rows).toInt().coerceIn(0, rows - 1)
                var level = persistenceBuffer[sr * cols + sc]
                if (staticMix > 0.01f) {
                    val snow = crtHash(c.toFloat() + staticTick * 1.7f, r.toFloat() + staticTick * 3.1f)
                    level = level * (1f - staticMix) + (snow * snow * 1.15f) * staticMix
                }

                val dx = fragX - 0.5f
                val dy = fragY - 0.5f
                val vig = 1f - vignette * (1f - crtSmooth((1f - (dx * dx + dy * dy) * 2f).coerceIn(0f, 1f)))
                val lit = (level.pow(1.15f) * warm * hum * vig * flipGain * bottomFade).coerceIn(0f, 1.3f)
                if (lit < 0.025f) continue

                val x0 = c * cellW
                val y0 = r * cellH

                val cellColor = if (!lightMode) {
                    val cov = lit.coerceIn(0f, 1f)
                    val pr = (color.red * cov * max(cov, 0.001f).pow(0.7f * wR)).coerceIn(0f, 1f)
                    val pg = (color.green * cov * max(cov, 0.001f).pow(0.7f * wG)).coerceIn(0f, 1f)
                    val pb = (color.blue * cov * max(cov, 0.001f).pow(0.7f * wB)).coerceIn(0f, 1f)
                    val excess = max(lit - 0.85f, 0f)
                    val lift = 1f - exp(-excess * 0.75f)
                    Color(
                        red = (pr + (1f - pr) * lift * 0.55f).coerceIn(0f, 1f),
                        green = (pg + (1f - pg) * lift * 0.55f).coerceIn(0f, 1f),
                        blue = (pb + (1f - pb) * lift * 0.55f).coerceIn(0f, 1f),
                        alpha = (cov * 0.92f).coerceIn(0f, 1f),
                    )
                } else {
                    val cov = (lit * 0.58f).coerceIn(0f, 0.65f)
                    Color(
                        red = color.red,
                        green = color.green,
                        blue = color.blue,
                        alpha = cov,
                    )
                }

                drawRect(
                    color = cellColor,
                    topLeft = Offset(x0, y0),
                    size = Size(cellW + 0.8f, cellH + 0.8f),
                )

                // Soft phosphor bloom on brightest quantized bands
                if (!lightMode && lit > 0.65f) {
                    drawCircle(
                        color = color.copy(alpha = ((lit - 0.55f) * 0.24f).coerceIn(0f, 0.22f)),
                        radius = max(cellW, cellH) * 1.9f,
                        center = Offset(x0 + cellW * 0.5f, y0 + cellH * 0.5f),
                    )
                }
            }
        }

        // 2. CRT scanlines (horizontal dark gaps across the active CRT region)
        val scanStep = max(4f, height / 150f)
        val scanAlpha = scanlineStrength * (if (lightMode) 0.07f else 0.34f)
        val scanColor = if (lightMode) Color(0xFF121211).copy(alpha = scanAlpha)
        else Color(0xFF000000).copy(alpha = scanAlpha)
        var y = 0f
        val scanLimit = height * 0.82f
        while (y < scanLimit) {
            drawLine(
                color = scanColor,
                start = Offset(0f, y),
                end = Offset(width, y),
                strokeWidth = scanStep * 0.38f,
            )
            y += scanStep
        }

        // 3. Aperture grille vertical phosphor stripes
        if (maskStrength > 0.01f) {
            val stripeStep = max(5f, width / 96f)
            val maskAlpha = maskStrength * (if (lightMode) 0.05f else 0.16f)
            val stripeColor = if (lightMode) Color(0xFF121211).copy(alpha = maskAlpha)
            else Color(0xFF000000).copy(alpha = maskAlpha)
            var x = 0f
            while (x < width) {
                drawLine(
                    color = stripeColor,
                    start = Offset(x, 0f),
                    end = Offset(x, scanLimit),
                    strokeWidth = stripeStep * 0.28f,
                )
                x += stripeStep
            }
        }

        // 4. Soft top vignette + bottom legibility scrim into backgroundColor
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to backgroundColor.copy(alpha = if (lightMode) 0.65f else 0.78f),
                    0.13f to backgroundColor.copy(alpha = if (lightMode) 0.25f else 0.38f),
                    0.24f to Color.Transparent,
                    0.46f to Color.Transparent,
                    0.68f to backgroundColor.copy(alpha = 0.88f),
                    0.82f to backgroundColor,
                    1.0f to backgroundColor,
                ),
            ),
        )
    }
}
