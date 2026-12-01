package com.example.irishhike.ui.map

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.example.irishhike.config.BreadcrumbColorMode
import com.example.irishhike.config.BreadcrumbConfig
import com.example.irishhike.config.HikeConfig
import com.example.irishhike.config.MapConfig
import com.example.irishhike.model.Breadcrumb
import com.example.irishhike.model.Leg
import com.example.irishhike.model.Route
import com.example.irishhike.model.Waypoint
import com.example.irishhike.util.CoordinateUtils
import com.example.irishhike.util.OsmTileManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

data class StationaryStop(
    val x: Double,
    val y: Double,
    val durationSec: Long,
    val startTimestampMs: Long,
    val endTimestampMs: Long
)

/**
 * Single source of truth for rendering map layers in both on-screen Compose UI
 * and headless off-screen exports (PDF route card map & track map PNGs).
 */
object MapLayerDrawers {

    fun computeSpeedAndStrideStats(
        breadcrumbs: List<Breadcrumb>,
        colorMode: BreadcrumbColorMode
    ): FloatArray {
        if (colorMode == BreadcrumbColorMode.GPS_PDR || breadcrumbs.isEmpty()) {
            return floatArrayOf(0.0f, 2.0f, 0.4f, 1.2f)
        }
        var minS = Double.MAX_VALUE
        var maxS = -Double.MAX_VALUE
        var minSt = Double.MAX_VALUE
        var maxSt = -Double.MAX_VALUE

        for (i in breadcrumbs.indices) {
            val bc = breadcrumbs[i]
            val s = bc.ekfState?.speedMps?.value ?: 0.0
            if (s in 0.1..4.2) {
                if (s < minS) minS = s
                if (s > maxS) maxS = s
            }
            val st = bc.ekfState?.strideLengthMeters?.value ?: 0.75
            if (st < minSt) minSt = st
            if (st > maxSt) maxSt = st
        }

        val effMinS = if (minS == Double.MAX_VALUE) 0.0 else minS.coerceAtLeast(0.0)
        val effMaxS = if (maxS <= effMinS) 2.2 else maxS.coerceIn(1.5, 2.8)
        val effMinSt = if (minSt == Double.MAX_VALUE) 0.45 else minSt.coerceIn(0.40, 0.70)
        val effMaxSt = if (maxSt <= effMinSt) 1.1 else maxSt.coerceIn(0.80, 1.25)

        return floatArrayOf(effMinS.toFloat(), effMaxS.toFloat(), effMinSt.toFloat(), effMaxSt.toFloat())
    }

    fun computeStationaryStops(
        breadcrumbs: List<Breadcrumb>,
        showStationaryStops: Boolean
    ): List<StationaryStop> {
        if (!showStationaryStops || breadcrumbs.size < 2) return emptyList()

        val rawStops = mutableListOf<StationaryStop>()
        var stopStartBc: Breadcrumb? = null
        var stopLastBc: Breadcrumb? = null
        var sumX = 0.0
        var sumY = 0.0
        var stopPointCount = 0

        for (bc in breadcrumbs) {
            val speed = bc.ekfState?.speedMps?.value ?: 0.0
            if (speed < 0.3) {
                if (stopStartBc == null) {
                    stopStartBc = bc
                    sumX = 0.0
                    sumY = 0.0
                    stopPointCount = 0
                }
                stopLastBc = bc
                sumX += bc.location.x
                sumY += bc.location.y
                stopPointCount++
            } else {
                if (stopStartBc != null && stopLastBc != null) {
                    val durationSec = (stopLastBc.timestampMs - stopStartBc.timestampMs) / 1000L
                    if (durationSec >= 30L && stopPointCount > 0) {
                        rawStops.add(
                            StationaryStop(
                                x = sumX / stopPointCount,
                                y = sumY / stopPointCount,
                                durationSec = durationSec,
                                startTimestampMs = stopStartBc.timestampMs,
                                endTimestampMs = stopLastBc.timestampMs
                            )
                        )
                    }
                }
                stopStartBc = null
                stopLastBc = null
            }
        }

        if (stopStartBc != null && stopLastBc != null) {
            val durationSec = (stopLastBc.timestampMs - stopStartBc.timestampMs) / 1000L
            if (durationSec >= 30L && stopPointCount > 0) {
                rawStops.add(
                    StationaryStop(
                        x = sumX / stopPointCount,
                        y = sumY / stopPointCount,
                        durationSec = durationSec,
                        startTimestampMs = stopStartBc.timestampMs,
                        endTimestampMs = stopLastBc.timestampMs
                    )
                )
            }
        }

        val merged = mutableListOf<StationaryStop>()
        for (stop in rawStops) {
            if (merged.isEmpty()) {
                merged.add(stop)
            } else {
                val prev = merged.last()
                val gapMs = stop.startTimestampMs - prev.endTimestampMs
                if (gapMs in 0..60000L) {
                    val totalSec = prev.durationSec + stop.durationSec
                    val w1 = prev.durationSec.toDouble() / totalSec
                    val w2 = stop.durationSec.toDouble() / totalSec
                    val combinedX = prev.x * w1 + stop.x * w2
                    val combinedY = prev.y * w1 + stop.y * w2

                    merged[merged.lastIndex] = StationaryStop(
                        x = combinedX,
                        y = combinedY,
                        durationSec = totalSec,
                        startTimestampMs = prev.startTimestampMs,
                        endTimestampMs = stop.endTimestampMs
                    )
                } else {
                    merged.add(stop)
                }
            }
        }
        return merged
    }

    fun DrawScope.drawOsmTilesLayer(
        camera: MapCamera,
        context: Context,
        sharedTilePaint: android.graphics.Paint,
        sharedPolyMatrix: android.graphics.Matrix,
        sharedSrcPoly: FloatArray,
        sharedDstPoly: FloatArray,
        hideTileSeams: Boolean = false,
        allowNetwork: Boolean = true // <-- Forwarded here
    ) {
        if (camera.currentScale <= 0.0) return

        try {
            val autoZoom = round(kotlin.math.log2(93113.0 * camera.currentScale)).toInt().coerceIn(8, 17)
            val baseZoom = autoZoom.coerceAtMost(14)
            val bounds = camera.getVisibleMetricBounds()

            val drawSingleTile: (com.example.irishhike.util.MetricTileCorners, Boolean) -> Unit = { tile, fromCacheOnly ->
                val corners = OsmTileManager.getTileCorners(tile.zoom, tile.tileX, tile.tileY)

                val pNW = camera.toScreenOffset(corners.nwMetric.x, corners.nwMetric.y)
                val pNE = camera.toScreenOffset(corners.neMetric.x, corners.neMetric.y)
                val pSE = camera.toScreenOffset(corners.seMetric.x, corners.seMetric.y)
                val pSW = camera.toScreenOffset(corners.swMetric.x, corners.swMetric.y)

                if (pNW.x.isFinite() && pNW.y.isFinite() &&
                    pNE.x.isFinite() && pNE.y.isFinite() &&
                    pSE.x.isFinite() && pSE.y.isFinite() &&
                    pSW.x.isFinite() && pSW.y.isFinite()
                ) {
                    var nwX = pNW.x; var nwY = pNW.y
                    var neX = pNE.x; var neY = pNE.y
                    var seX = pSE.x; var seY = pSE.y
                    var swX = pSW.x; var swY = pSW.y

                    if (hideTileSeams) {
                        val cx = (nwX + neX + seX + swX) / 4f
                        val cy = (nwY + neY + seY + swY) / 4f
                        val expandPx = 1.0f

                        val dNWx = nwX - cx; val dNWy = nwY - cy
                        val lenNW = hypot(dNWx, dNWy)
                        if (lenNW > 0f) { nwX += (dNWx / lenNW) * expandPx; nwY += (dNWy / lenNW) * expandPx }

                        val dNEx = neX - cx; val dNEy = neY - cy
                        val lenNE = hypot(dNEx, dNEy)
                        if (lenNE > 0f) { neX += (dNEx / lenNE) * expandPx; neY += (dNEy / lenNE) * expandPx }

                        val dSEx = seX - cx; val dSEy = seY - cy
                        val lenSE = hypot(dSEx, dSEy)
                        if (lenSE > 0f) { seX += (dSEx / lenSE) * expandPx; seY += (dSEy / lenSE) * expandPx }

                        val dSWx = swX - cx; val dSWy = swY - cy
                        val lenSW = hypot(dSWx, dSWy)
                        if (lenSW > 0f) { swX += (dSWx / lenSW) * expandPx; swY += (dSWy / lenSW) * expandPx }
                    }

                    sharedDstPoly[0] = nwX; sharedDstPoly[1] = nwY
                    sharedDstPoly[2] = neX; sharedDstPoly[3] = neY
                    sharedDstPoly[4] = seX; sharedDstPoly[5] = seY
                    sharedDstPoly[6] = swX; sharedDstPoly[7] = swY

                    sharedPolyMatrix.reset()
                    if (sharedPolyMatrix.setPolyToPoly(sharedSrcPoly, 0, sharedDstPoly, 0, 4)) {
                        val tileImageBitmap = if (fromCacheOnly) {
                            OsmTileManager.getTileBitmapFromCacheOnly(context, tile.zoom, tile.tileX, tile.tileY, allowNetwork)
                        } else {
                            OsmTileManager.getTileBitmap(context, tile.zoom, tile.tileX, tile.tileY, allowNetwork)
                        }

                        if (tileImageBitmap != null) {
                            val androidBitmap = tileImageBitmap.asAndroidBitmap()
                            if (!androidBitmap.isRecycled) {
                                drawContext.canvas.nativeCanvas.save()
                                drawContext.canvas.nativeCanvas.concat(sharedPolyMatrix)
                                drawContext.canvas.nativeCanvas.drawBitmap(androidBitmap, 0f, 0f, sharedTilePaint)
                                drawContext.canvas.nativeCanvas.restore()
                            }
                        }
                    }
                }
            }

            val baseTiles = OsmTileManager.getTilesForArea(
                minX = bounds.minX - 500.0, maxX = bounds.maxX + 500.0,
                minY = bounds.minY - 500.0, maxY = bounds.maxY + 500.0,
                zoom = baseZoom
            )
            for (tile in baseTiles) {
                drawSingleTile(tile, false)
            }

            if (autoZoom > 14) {
                val highResTiles = OsmTileManager.getTilesForArea(
                    minX = bounds.minX - 200.0, maxX = bounds.maxX + 200.0,
                    minY = bounds.minY - 200.0, maxY = bounds.maxY + 200.0,
                    zoom = autoZoom
                )
                for (tile in highResTiles) {
                    drawSingleTile(tile, true)
                }
            }
        } catch (_: Exception) {}
    }

    fun DrawScope.drawRouteLegsLayer(
        camera: MapCamera,
        legs: List<Leg>,
        activeLeg: Leg? = null,
        defaultColor: Color = Color(0xFF38BDF8),
        activeColor: Color = Color(0xFFFFD700),
        baseStrokeWidth: Float = 3.5f
    ) {
        val strokeScale = camera.zoomScale.coerceIn(0.5f, 3.0f)
        for (leg in legs) {
            val startOffset = camera.toScreenOffset(leg.start.x, leg.start.y)
            val targetOffset = camera.toScreenOffset(leg.target.x, leg.target.y)

            if (!camera.isScreenVisible(startOffset, 80f) && !camera.isScreenVisible(targetOffset, 80f)) {
                continue
            }

            val isActive = (leg == activeLeg)
            val color = if (isActive) activeColor else defaultColor
            val width = if (isActive) baseStrokeWidth * 1.6f else baseStrokeWidth

            drawLine(
                color = color,
                start = startOffset,
                end = targetOffset,
                strokeWidth = width * strokeScale
            )
        }
    }

    fun DrawScope.drawGridlinesLayer(
        camera: MapCamera,
        textMeasurer: TextMeasurer,
        show1kmGrid: Boolean,
        show100mGrid: Boolean
    ) {
        if (!show1kmGrid && !show100mGrid) return

        val bounds = camera.getVisibleMetricBounds()
        val spanX = (bounds.maxX - bounds.minX).coerceAtLeast(1.0)
        val spanY = (bounds.maxY - bounds.minY).coerceAtLeast(1.0)

        // Rule: At least 2 major lines in one direction and at least 1 in the other
        // D_max is the largest step that satisfies: (span1 >= 2*D) AND (span2 >= 1*D)
        val maxAllowableStep = maxOf(
            minOf(spanX / 2.0, spanY),
            minOf(spanY / 2.0, spanX)
        )

        // Available standard Irish Grid step sizes (powers of 10)
        val availableSteps = listOf(10, 100, 1000, 10000, 100000)

        // Pick the largest step size that guarantees >= 2 lines in one axis and >= 1 in the other
        val majorStep = availableSteps.filter { it <= maxAllowableStep }.maxOrNull()
            ?: availableSteps.first()

        val minorStep = (majorStep / 10).coerceAtLeast(1)

        // Determine label format power (0 for 1m, 1 for 10m, 2 for 100m, 3 for 1km, 4 for 10km, etc.)
        val powerK = round(log10(majorStep.toDouble())).toInt().coerceIn(0, 5)

        // 1. Draw Minor Subdivision Gridlines (No labels)
        if (show100mGrid) {
            val minorSpacingPx = minorStep * camera.currentScale
            if (minorSpacingPx >= 4.0) {
                val startMinorX = (floor(bounds.minX / minorStep) * minorStep).toInt()
                val endMinorX = (ceil(bounds.maxX / minorStep) * minorStep).toInt()

                for (xM in startMinorX..endMinorX step minorStep) {
                    if (xM % majorStep == 0) continue
                    val p1 = camera.toScreenOffset(xM.toDouble(), bounds.minY)
                    val p2 = camera.toScreenOffset(xM.toDouble(), bounds.maxY)
                    drawLine(
                        color = Color(0xFF38BDF8).copy(alpha = 0.22f),
                        start = p1,
                        end = p2,
                        strokeWidth = 1.0f
                    )
                }

                val startMinorY = (floor(bounds.minY / minorStep) * minorStep).toInt()
                val endMinorY = (ceil(bounds.maxY / minorStep) * minorStep).toInt()

                for (yM in startMinorY..endMinorY step minorStep) {
                    if (yM % majorStep == 0) continue
                    val p1 = camera.toScreenOffset(bounds.minX, yM.toDouble())
                    val p2 = camera.toScreenOffset(bounds.maxX, yM.toDouble())
                    drawLine(
                        color = Color(0xFF38BDF8).copy(alpha = 0.22f),
                        start = p1,
                        end = p2,
                        strokeWidth = 1.0f
                    )
                }
            }
        }

        // 2. Draw Major Gridlines (Guaranteed >= 2 in one axis, >= 1 in other, ALL labelled)
        if (show1kmGrid) {
            val startMajorX = (floor(bounds.minX / majorStep) * majorStep).toInt()
            val endMajorX = (ceil(bounds.maxX / majorStep) * majorStep).toInt()

            for (xM in startMajorX..endMajorX step majorStep) {
                val p1 = camera.toScreenOffset(xM.toDouble(), bounds.minY)
                val p2 = camera.toScreenOffset(xM.toDouble(), bounds.maxY)

                // Only draw if line actually crosses visible screen
                if (p1.x in -2f..(camera.widthPx + 2f)) {
                    drawLine(
                        color = Color(0xFF00E5FF).copy(alpha = 0.75f),
                        start = p1,
                        end = p2,
                        strokeWidth = 2.0f
                    )

                    val labelStr = formatGridLabel(xM, powerK)
                    val textResult = textMeasurer.measure(
                        text = labelStr,
                        style = TextStyle(color = Color(0xFF00E5FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    )
                    val textWidth = textResult.size.width.toFloat()
                    val textHeight = textResult.size.height.toFloat()

                    // Always clamp label so it is never dropped near the screen boundary
                    val labelX = (p1.x - textWidth / 2f).coerceIn(4f, camera.widthPx - textWidth - 4f)
                    val labelY = camera.heightPx - textHeight - 12f

                    drawRect(
                        color = Color.Black.copy(alpha = 0.65f),
                        topLeft = Offset(labelX - 3f, labelY - 2f),
                        size = Size(textWidth + 6f, textHeight + 4f)
                    )
                    drawText(textResult, topLeft = Offset(labelX, labelY))
                }
            }

            val startMajorY = (floor(bounds.minY / majorStep) * majorStep).toInt()
            val endMajorY = (ceil(bounds.maxY / majorStep) * majorStep).toInt()

            for (yM in startMajorY..endMajorY step majorStep) {
                val p1 = camera.toScreenOffset(bounds.minX, yM.toDouble())
                val p2 = camera.toScreenOffset(bounds.maxX, yM.toDouble())

                if (p1.y in -2f..(camera.heightPx + 2f)) {
                    drawLine(
                        color = Color(0xFF00E5FF).copy(alpha = 0.75f),
                        start = p1,
                        end = p2,
                        strokeWidth = 2.0f
                    )

                    val labelStr = formatGridLabel(yM, powerK)
                    val textResult = textMeasurer.measure(
                        text = labelStr,
                        style = TextStyle(color = Color(0xFF00E5FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    )
                    val textWidth = textResult.size.width.toFloat()
                    val textHeight = textResult.size.height.toFloat()

                    val labelX = 6f
                    val labelY = (p1.y - textHeight / 2f).coerceIn(4f, camera.heightPx - textHeight - 24f)

                    drawRect(
                        color = Color.Black.copy(alpha = 0.65f),
                        topLeft = Offset(labelX - 3f, labelY - 2f),
                        size = Size(textWidth + 6f, textHeight + 4f)
                    )
                    drawText(textResult, topLeft = Offset(labelX, labelY))
                }
            }
        }
    }

    fun DrawScope.drawWaypointsLayer(
        camera: MapCamera,
        waypoints: List<Waypoint>,
        mapConfig: MapConfig,
        textMeasurer: TextMeasurer,
        currentTargetWaypoint: Waypoint? = null,
        waypointArrivalTimes: Map<String, Long> = emptyMap(),
        cumulativeTimesMin: DoubleArray? = null,
        timeFormatter: SimpleDateFormat = SimpleDateFormat("HH:mm", Locale.US),
        isPrintMode: Boolean = false
    ) {
        if (!mapConfig.showWaypoints || waypoints.isEmpty()) return

        val textPaint = android.graphics.Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 22f
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
            isAntiAlias = true
        }

        waypoints.forEachIndexed { idx, wp ->
            val center = camera.toScreenOffset(wp.x, wp.y)
            if (!camera.isScreenVisible(center, 60f)) return@forEachIndexed

            val isTarget = (wp == currentTargetWaypoint)
            val wpDotColor = if (isTarget) Color(0xFFFF3333) else Color(0xFF0284C7)
            val radiusPx = (if (isTarget) 18f else 15f) * camera.zoomScale.coerceIn(0.7f, 2.0f)

            // Outer white ring + colored dot
            drawCircle(color = Color.White, radius = radiusPx + 3f, center = center)
            drawCircle(color = wpDotColor, radius = radiusPx, center = center)

            // Waypoint index number
            textPaint.textSize = radiusPx * 1.25f
            drawContext.canvas.nativeCanvas.drawText(
                "${idx + 1}",
                center.x,
                center.y + (textPaint.textSize * 0.36f),
                textPaint
            )

            // Compose label parts
            val labelParts = mutableListOf<String>()
            if (mapConfig.showWaypointNames) labelParts.add(wp.name)
            if (mapConfig.showWaypointHeights) labelParts.add("%.0fm".format(wp.altitude))

            if (mapConfig.showWaypointTimes) {
                val wpKey = "${wp.x.toInt()}_${wp.y.toInt()}"
                val arrivalMs = waypointArrivalTimes[wpKey] ?: waypointArrivalTimes[wp.name]
                if (arrivalMs != null && arrivalMs > 0L) {
                    labelParts.add("⏱ ${timeFormatter.format(Date(arrivalMs))}")
                } else if (cumulativeTimesMin != null && idx in cumulativeTimesMin.indices) {
                    val totalMin = cumulativeTimesMin[idx]
                    val h = (totalMin / 60).toInt()
                    val m = (totalMin % 60).toInt()
                    labelParts.add("⏱ %02d:%02d".format(h, m))
                }
            }

            val fullText = labelParts.joinToString(" • ")
            if (fullText.isNotEmpty()) {
                val textResult = textMeasurer.measure(
                    text = fullText,
                    style = TextStyle(
                        color = if (isPrintMode) Color.Black else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                )

                val labelX = center.x + radiusPx + 8f
                val labelY = center.y - (textResult.size.height / 2f)

                // Background pill
                drawRoundRect(
                    color = if (isPrintMode) Color.White.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.65f),
                    topLeft = Offset(labelX - 4f, labelY - 2f),
                    size = Size(textResult.size.width + 8f, textResult.size.height + 4f),
                    cornerRadius = CornerRadius(4f, 4f)
                )

                drawText(textResult, topLeft = Offset(labelX, labelY))
            }
        }
    }

    fun DrawScope.drawBreadcrumbsLayer(
        camera: MapCamera,
        breadcrumbs: List<Breadcrumb>,
        breadcrumbConfig: BreadcrumbConfig,
        minSpeed: Double,
        maxSpeed: Double,
        minStride: Double,
        maxStride: Double
    ) {
        if (!breadcrumbConfig.showBreadcrumbs || breadcrumbs.isEmpty()) return

        val renderBreadcrumbs = mutableListOf<Breadcrumb>()
        val offsetsList = mutableListOf<Offset>()
        var lastPx = -9999f
        var lastPy = -9999f

        for (bc in breadcrumbs) {
            val offset = camera.toScreenOffset(bc.location.x, bc.location.y)
            if (!camera.isScreenVisible(offset)) continue

            val dx = offset.x - lastPx
            val dy = offset.y - lastPy
            if (dx * dx + dy * dy >= 4.0f) {
                renderBreadcrumbs.add(bc)
                offsetsList.add(offset)
                lastPx = offset.x
                lastPy = offset.y
            }
        }

        if (renderBreadcrumbs.isEmpty()) return

        val totalCount = renderBreadcrumbs.size.toFloat()
        val speedRange = (maxSpeed - minSpeed).toFloat().coerceAtLeast(0.001f)
        val strideRange = (maxStride - minStride).toFloat().coerceAtLeast(0.001f)
        val speedColor1 = Color(breadcrumbConfig.speedStartColor)
        val speedColor2 = Color(breadcrumbConfig.speedEndColor)
        val strideColor1 = Color(breadcrumbConfig.strideStartColor)
        val strideColor2 = Color(breadcrumbConfig.strideEndColor)

        val lineStroke = 1.0f * camera.zoomScale.coerceIn(0.5f, 2f)
        val baseDotRadius = breadcrumbConfig.dotDiameterPx * camera.zoomScale.coerceIn(0.5f, 2.0f)
        val minAlpha = breadcrumbConfig.oldestBreadcrumbAlpha.coerceIn(0.05f, 0.9f)

        for (i in 1 until renderBreadcrumbs.size) {
            val p1 = offsetsList[i - 1]
            val p2 = offsetsList[i]
            val bc = renderBreadcrumbs[i]

            val color = when (breadcrumbConfig.colorMode) {
                BreadcrumbColorMode.GPS_PDR -> if (bc.isGpsFix) Color(0xFFFF3333) else Color(0xFF2196F3)
                BreadcrumbColorMode.SPEED -> {
                    val spd = (bc.ekfState?.speedMps?.value ?: 0.0).coerceIn(0.0, 4.2)
                    val t = ((spd - minSpeed) / speedRange).toFloat().coerceIn(0.0f, 1.0f)
                    lerp(speedColor1, speedColor2, t)
                }
                BreadcrumbColorMode.STRIDE -> {
                    val stride = bc.ekfState?.strideLengthMeters?.value ?: 0.75
                    val t = ((stride - minStride) / strideRange).toFloat().coerceIn(0.0f, 1.0f)
                    lerp(strideColor1, strideColor2, t)
                }
            }

            val alpha = if (breadcrumbConfig.fadeWithAge) {
                (minAlpha + (1.0f - minAlpha) * (i / totalCount)).coerceIn(0f, 1f)
            } else 1.0f

            drawLine(
                color = color.copy(alpha = color.alpha * alpha),
                start = p1,
                end = p2,
                strokeWidth = lineStroke
            )
        }

        renderBreadcrumbs.forEachIndexed { i, bc ->
            val center = offsetsList[i]
            val color = when (breadcrumbConfig.colorMode) {
                BreadcrumbColorMode.GPS_PDR -> if (bc.isGpsFix) Color(0xFFFF3333) else Color(0xFF2196F3)
                BreadcrumbColorMode.SPEED -> {
                    val spd = (bc.ekfState?.speedMps?.value ?: 0.0).coerceIn(0.0, 4.2)
                    val t = ((spd - minSpeed) / speedRange).toFloat().coerceIn(0.0f, 1.0f)
                    lerp(speedColor1, speedColor2, t)
                }
                BreadcrumbColorMode.STRIDE -> {
                    val stride = bc.ekfState?.strideLengthMeters?.value ?: 0.75
                    val t = ((stride - minStride) / strideRange).toFloat().coerceIn(0.0f, 1.0f)
                    lerp(strideColor1, strideColor2, t)
                }
            }
            val alphaMultiplier = if (breadcrumbConfig.fadeWithAge) {
                (minAlpha + (1.0f - minAlpha) * (i / totalCount)).coerceIn(0f, 1f)
            } else 1.0f
            val finalColor = color.copy(alpha = color.alpha * alphaMultiplier)

            if (breadcrumbConfig.showAccuracyCircles && bc.ekfState != null) {
                val accRadiusPx = (sqrt(bc.ekfState.position.variance) * camera.currentScale).toFloat().coerceIn(4f, 80f)
                drawCircle(
                    color = finalColor.copy(alpha = 0.35f * alphaMultiplier),
                    radius = accRadiusPx,
                    center = center,
                    style = Stroke(width = 1.0f)
                )
            }

            drawCircle(
                color = finalColor,
                radius = baseDotRadius,
                center = center
            )
        }
    }

    fun DrawScope.drawStationaryStopsLayer(
        camera: MapCamera,
        stops: List<StationaryStop>,
        textMeasurer: TextMeasurer
    ) {
        if (stops.isEmpty()) return

        for (stop in stops) {
            val stopCenter = camera.toScreenOffset(stop.x, stop.y)
            if (!camera.isScreenVisible(stopCenter)) continue

            val durationMin = stop.durationSec / 60
            val durationSecRem = stop.durationSec % 60
            val stopRadiusPx = (16f + (stop.durationSec / 60f).coerceAtMost(20f) * 1.0f) * camera.zoomScale.coerceIn(0.8f, 2.5f)

            drawCircle(
                color = Color(0xFFFFB300).copy(alpha = 0.22f),
                radius = stopRadiusPx,
                center = stopCenter
            )
            drawCircle(
                color = Color(0xFFFFB300),
                radius = stopRadiusPx,
                center = stopCenter,
                style = Stroke(width = 2.0f * camera.zoomScale.coerceIn(0.8f, 2.0f))
            )

            val timeText = if (durationMin > 0) "${durationMin}m ${durationSecRem}s" else "${durationSecRem}s"
            val textResult = textMeasurer.measure(
                text = timeText,
                style = TextStyle(color = Color(0xFFFFD700), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            )

            val labelX = stopCenter.x - textResult.size.width / 2f
            val labelY = stopCenter.y + stopRadiusPx + 4f

            drawRect(
                color = Color.Black.copy(alpha = 0.65f),
                topLeft = Offset(labelX - 4f, labelY - 2f),
                size = Size(textResult.size.width + 8f, textResult.size.height + 4f)
            )
            drawText(textResult, topLeft = Offset(labelX, labelY))
        }
    }

    /**
     * Headless off-screen renderer for exporting high-res bitmaps (PDF Route Card & Track PNG).
     * Runs the identical Compose drawing pipeline on a background thread.
     */
    fun renderMapBitmap(
        context: Context,
        imgWidth: Int,
        imgHeight: Int,
        bounds: MetricBounds,
        route: Route?,
        breadcrumbs: List<Breadcrumb> = emptyList(),
        mapConfig: MapConfig = MapConfig(),
        breadcrumbConfig: BreadcrumbConfig = BreadcrumbConfig(),
        hikeConfig: HikeConfig = HikeConfig(),
        waypointArrivalTimes: Map<String, Long> = emptyMap(),
        isDarkBackground: Boolean = false
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(imgWidth, imgHeight, Bitmap.Config.ARGB_8888)
        val androidCanvas = android.graphics.Canvas(bitmap)
        androidCanvas.drawColor(if (isDarkBackground) 0xFF0F172A.toInt() else android.graphics.Color.WHITE)

        val camera = MapCamera(
            widthPx = imgWidth.toFloat(),
            heightPx = imgHeight.toFloat(),
            zoomScale = 1f,
            panOffset = Offset.Zero,
            isLegView = false,
            baseBounds = bounds
        )

        val composeCanvas = androidx.compose.ui.graphics.Canvas(androidCanvas)
        val drawScope = androidx.compose.ui.graphics.drawscope.CanvasDrawScope()
        val density = Density(context.resources.displayMetrics.density)
        val layoutDirection = LayoutDirection.Ltr

        val textMeasurer = TextMeasurer(
            defaultFontFamilyResolver = androidx.compose.ui.text.font.createFontFamilyResolver(context),
            defaultDensity = density,
            defaultLayoutDirection = layoutDirection
        )

        val sharedTilePaint = android.graphics.Paint().apply {
            isAntiAlias = true
            isFilterBitmap = true
        }
        val sharedSrcPoly = floatArrayOf(0f, 0f, 256f, 0f, 256f, 256f, 0f, 256f)
        val sharedDstPoly = FloatArray(8)
        val sharedPolyMatrix = android.graphics.Matrix()

        val speedAndStrideStats = computeSpeedAndStrideStats(breadcrumbs, breadcrumbConfig.colorMode)
        val stationaryStops = computeStationaryStops(breadcrumbs, breadcrumbConfig.showStationaryStops)

        // Planned Naismith cumulative arrival times
        val cumulativeTimesMin = if (route != null && mapConfig.showWaypointTimes) {
            val arr = DoubleArray(route.waypoints.size)
            arr[0] = 0.0
            for (i in 0 until route.waypoints.size - 1) {
                val w1 = route.waypoints[i]
                val w2 = route.waypoints[i + 1]
                val dM = w1.distanceTo(w2)
                val cM = (w2.altitude - w1.altitude).coerceAtLeast(0.0)
                val legM = (dM / 1000.0 * hikeConfig.paceMinPerKm) + (cM / 10.0 * hikeConfig.ascentMinPer10m)
                arr[i + 1] = arr[i] + legM
            }
            arr
        } else null

        drawScope.draw(
            density = density,
            layoutDirection = layoutDirection,
            canvas = composeCanvas,
            size = Size(imgWidth.toFloat(), imgHeight.toFloat())
        ) {
            // 1. OSM Tiles
            if (mapConfig.showOsmBackground) {
                drawOsmTilesLayer(
                    camera = camera,
                    context = context,
                    sharedTilePaint = sharedTilePaint,
                    sharedPolyMatrix = sharedPolyMatrix,
                    sharedSrcPoly = sharedSrcPoly,
                    sharedDstPoly = sharedDstPoly,
                    hideTileSeams = mapConfig.hideOsmTileSeams
                )
            }

            // 2. Gridlines
            drawGridlinesLayer(
                camera = camera,
                textMeasurer = textMeasurer,
                show1kmGrid = mapConfig.show1kmGrid,
                show100mGrid = mapConfig.show100mGrid
            )

            // 3. Route Segments
            if (route != null) {
                drawRouteLegsLayer(
                    camera = camera,
                    legs = route.legs,
                    defaultColor = Color(mapConfig.routeLegColor),
                    baseStrokeWidth = mapConfig.routeLegWidthDp
                )
            }

            // 4. Breadcrumbs
            if (breadcrumbs.isNotEmpty() && breadcrumbConfig.showBreadcrumbs) {
                drawBreadcrumbsLayer(
                    camera = camera,
                    breadcrumbs = breadcrumbs,
                    breadcrumbConfig = breadcrumbConfig,
                    minSpeed = speedAndStrideStats[0].toDouble(),
                    maxSpeed = speedAndStrideStats[1].toDouble(),
                    minStride = speedAndStrideStats[2].toDouble(),
                    maxStride = speedAndStrideStats[3].toDouble()
                )
            }

            // 5. Stationary Rest Stops
            if (stationaryStops.isNotEmpty()) {
                drawStationaryStopsLayer(
                    camera = camera,
                    stops = stationaryStops,
                    textMeasurer = textMeasurer
                )
            }

            // 6. Waypoints
            if (route != null && mapConfig.showWaypoints) {
                drawWaypointsLayer(
                    camera = camera,
                    waypoints = route.waypoints,
                    mapConfig = mapConfig,
                    textMeasurer = textMeasurer,
                    waypointArrivalTimes = waypointArrivalTimes,
                    cumulativeTimesMin = cumulativeTimesMin,
                    isPrintMode = !isDarkBackground
                )
            }
        }

        return bitmap
    }

    private fun formatGridLabel(coordMeters: Int, power: Int): String {
        val localMeters = (coordMeters % 100000).let { if (it < 0) it + 100000 else it }
        return when (power) {
            0 -> String.format(Locale.US, "%05d", localMeters)
            1 -> String.format(Locale.US, "%04d", localMeters / 10)
            2 -> String.format(Locale.US, "%03d", localMeters / 100)
            3 -> String.format(Locale.US, "%02d", (localMeters / 1000) % 100)
            4 -> String.format(Locale.US, "%d0", (localMeters / 10000) % 10)
            else -> String.format(Locale.US, "%d", coordMeters / 1000)
        }
    }
}