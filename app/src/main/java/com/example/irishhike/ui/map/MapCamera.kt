package com.example.irishhike.ui.map

import androidx.compose.ui.geometry.Offset
import com.example.irishhike.model.Leg
import com.example.irishhike.model.Location
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

data class MetricBounds(
    val minX: Double,
    val maxX: Double,
    val minY: Double,
    val maxY: Double
)

/**
 * Camera model encapsulating coordinate projections (Irish Grid meters ↔ screen canvas pixels)
 * in both North-Up and rotated Leg View modes.
 */
class MapCamera(
    val widthPx: Float,
    val heightPx: Float,
    val zoomScale: Float = 1f,
    val panOffset: Offset = Offset.Zero,
    val isLegView: Boolean = false,
    val activeLeg: Leg? = null,
    val previousLeg: Leg? = null,
    val transitionProgress: Float = 1.0f,
    val baseBounds: MetricBounds = MetricBounds(0.0, 100.0, 0.0, 100.0)
) {
    val originCx: Float = widthPx / 2f
    val originCy: Float = heightPx / 2f
    val centerX: Double = (baseBounds.minX + baseBounds.maxX) / 2.0
    val centerY: Double = (baseBounds.minY + baseBounds.maxY) / 2.0

    private val legStart = activeLeg?.start
    private val legTarget = activeLeg?.target
    private val prevStart = previousLeg?.start
    private val prevTarget = previousLeg?.target

    val interpStartX: Double = if (transitionProgress < 1.0f && prevStart != null && legStart != null) {
        prevStart.x + transitionProgress * (legStart.x - prevStart.x)
    } else legStart?.x ?: 0.0

    val interpStartY: Double = if (transitionProgress < 1.0f && prevStart != null && legStart != null) {
        prevStart.y + transitionProgress * (legStart.y - prevStart.y)
    } else legStart?.y ?: 0.0

    val interpTargetX: Double = if (transitionProgress < 1.0f && prevTarget != null && legTarget != null) {
        prevTarget.x + transitionProgress * (legTarget.x - prevTarget.x)
    } else legTarget?.x ?: 1.0

    val interpTargetY: Double = if (transitionProgress < 1.0f && prevTarget != null && legTarget != null) {
        prevTarget.y + transitionProgress * (legTarget.y - prevTarget.y)
    } else legTarget?.y ?: 1.0

    val legDx: Double = interpTargetX - interpStartX
    val legDy: Double = interpTargetY - interpStartY
    val legLen: Double = hypot(legDx, legDy).coerceAtLeast(1.0)
    val ux: Double = legDx / legLen
    val uy: Double = legDy / legLen
    val vx: Double = uy
    val vy: Double = -ux

    private val spanX = (baseBounds.maxX - baseBounds.minX).coerceAtLeast(1.0)
    private val spanY = (baseBounds.maxY - baseBounds.minY).coerceAtLeast(1.0)
    private val baseScale = min((widthPx * 0.90f) / spanX.toFloat(), (heightPx * 0.90f) / spanY.toFloat())

    val currentScale: Double = if (isLegView && legStart != null) {
        ((min(widthPx, heightPx) / (legLen * 1.35)) * zoomScale).toDouble()
    } else {
        (baseScale * zoomScale).toDouble()
    }

    private val spanYLeg = legLen * 1.35
    private val spanXLeg = spanYLeg * (widthPx / heightPx).coerceIn(0.5f, 2.0f)
    private val scaleLeg = min(widthPx / spanXLeg, heightPx / spanYLeg) * zoomScale

    /**
     * Converts Irish National Grid metric coordinates (x, y) to screen canvas pixels.
     */
    fun toScreenOffset(xMeters: Double, yMeters: Double): Offset {
        return if (isLegView && legStart != null) {
            val apx = xMeters - interpStartX
            val apy = yMeters - interpStartY
            val progress = apx * ux + apy * uy
            val offset = apx * vx + apy * vy

            val cx = originCx + (offset * scaleLeg).toFloat() + panOffset.x
            val shiftY = legLen * 0.10
            val cy = (originCy + ((spanYLeg / 2.0) - progress - shiftY) * scaleLeg + panOffset.y).toFloat()
            Offset(cx, cy)
        } else {
            val cx = originCx + ((xMeters - centerX) * currentScale).toFloat() + panOffset.x
            val cy = originCy - ((yMeters - centerY) * currentScale).toFloat() + panOffset.y
            Offset(cx, cy)
        }
    }

    /**
     * Inverse projection: converts screen touch pixels (e.g. from dragging a waypoint pin)
     * back into Irish Grid metric coordinates (x, y).
     */
    fun toMetricLocation(screenOffset: Offset): Location {
        return if (isLegView && legStart != null) {
            val offset = (screenOffset.x - originCx - panOffset.x) / scaleLeg
            val shiftY = legLen * 0.10
            val progress = (spanYLeg / 2.0) - shiftY - ((screenOffset.y - originCy - panOffset.y) / scaleLeg)

            val apx = progress * ux + offset * vx
            val apy = progress * uy + offset * vy
            Location(interpStartX + apx, interpStartY + apy)
        } else {
            val xMeters = centerX + (screenOffset.x - originCx - panOffset.x) / currentScale
            val yMeters = centerY - (screenOffset.y - originCy - panOffset.y) / currentScale
            Location(xMeters, yMeters)
        }
    }

    /**
     * Computes the visible metric bounding box for tile and gridline fetching.
     */
    fun getVisibleMetricBounds(): MetricBounds {
        return if (isLegView && legStart != null) {
            val legMidX = (interpStartX + interpTargetX) / 2.0
            val legMidY = (interpStartY + interpTargetY) / 2.0
            val diagMeters = (hypot(widthPx.toDouble(), heightPx.toDouble()) / currentScale) / 2.0 + 400.0
            MetricBounds(
                minX = legMidX - diagMeters,
                maxX = legMidX + diagMeters,
                minY = legMidY - diagMeters,
                maxY = legMidY + diagMeters
            )
        } else {
            val leftMeters = centerX + (0f - originCx - panOffset.x) / currentScale
            val rightMeters = centerX + (widthPx - originCx - panOffset.x) / currentScale
            val topMeters = centerY - (0f - originCy - panOffset.y) / currentScale
            val bottomMeters = centerY - (heightPx - originCy - panOffset.y) / currentScale
            val margin = 50.0 / currentScale
            MetricBounds(
                minX = minOf(leftMeters, rightMeters) - margin,
                maxX = maxOf(leftMeters, rightMeters) + margin,
                minY = minOf(topMeters, bottomMeters) - margin,
                maxY = maxOf(topMeters, bottomMeters) + margin
            )
        }
    }

    /**
     * Checks if a screen pixel offset is currently visible within the canvas viewport.
     */
    fun isScreenVisible(offset: Offset, marginPx: Float = 60f): Boolean {
        return offset.x in -marginPx..(widthPx + marginPx) &&
                offset.y in -marginPx..(heightPx + marginPx)
    }
}