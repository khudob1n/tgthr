package com.togetha.map

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.pow

internal class SquircleShape(
    topStart: CornerSize,
    topEnd: CornerSize,
    bottomEnd: CornerSize,
    bottomStart: CornerSize,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {
    private constructor(corner: CornerSize) : this(corner, corner, corner, corner)

    constructor(radius: Dp) : this(CornerSize(radius))

    companion object {
        val Control = SquircleShape(CornerSize(50))
    }

    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection,
    ): Outline {
        val maxRadius = size.minDimension * 0.5f
        val ltr = layoutDirection == LayoutDirection.Ltr
        val topLeft = (if (ltr) topStart else topEnd).coerceAtMost(maxRadius)
        val topRight = (if (ltr) topEnd else topStart).coerceAtMost(maxRadius)
        val bottomRight = (if (ltr) bottomEnd else bottomStart).coerceAtMost(maxRadius)
        val bottomLeft = (if (ltr) bottomStart else bottomEnd).coerceAtMost(maxRadius)

        return Outline.Generic(Path().apply {
            moveTo(topLeft, 0f)
            lineTo(size.width - topRight, 0f)
            superellipseCorner(size.width, 0f, topRight, 1f, 0f)
            lineTo(size.width, size.height - bottomRight)
            superellipseCorner(size.width, size.height, bottomRight, 0f, 1f)
            lineTo(bottomLeft, size.height)
            superellipseCorner(0f, size.height, bottomLeft, -1f, 0f)
            lineTo(0f, topLeft)
            superellipseCorner(0f, 0f, topLeft, 0f, -1f)
            close()
        })
    }

    override fun copy(
        topStart: CornerSize,
        topEnd: CornerSize,
        bottomEnd: CornerSize,
        bottomStart: CornerSize,
    ) = SquircleShape(topStart, topEnd, bottomEnd, bottomStart)
}

// x⁴ + y⁴ = 1. Sample one half and mirror it to keep steps small near
// both tangents. Coordinates are relative to the center of the quarter curve.
private val superellipseQuarter: List<Offset> = run {
    val steps = 20
    val diagonal = 0.5.pow(0.25)
    val firstHalf = List(steps + 1) { index ->
        val x = diagonal * index / steps
        Offset(x.toFloat(), -(1.0 - x.pow(4)).pow(0.25).toFloat())
    }
    firstHalf.drop(1) + firstHalf.asReversed().drop(1).map { Offset(-it.y, -it.x) }
}

private fun Path.superellipseCorner(x: Float, y: Float, radius: Float, dx: Float, dy: Float) {
    for (point in superellipseQuarter) {
        val alongEdge = point.x - 1f
        val acrossEdge = point.y + 1f
        lineTo(
            x + radius * (alongEdge * dx - acrossEdge * dy),
            y + radius * (alongEdge * dy + acrossEdge * dx),
        )
    }
}
