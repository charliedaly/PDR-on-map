package com.example.irishhike.ui.map

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.irishhike.model.Leg
import com.example.irishhike.util.OsmTileManager
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round

/**
 * Shared stateless DrawScope renderers for map layers.
 */
object MapLayerDrawers {

    fun DrawScope.drawOsmTilesLayer(
        camera: MapCamera,
        context: Context,
        sharedTilePaint: android.graphics.Paint,
        sharedPolyMatrix: android.graphics.Matrix,
        sharedSrcPoly: FloatArray,
        sharedDstPoly: FloatArray,
        hideTileSeams: Boolean = false // <-- Added parameter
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
                        // Expand the quad corners outward from the center by 1.0 screen pixel
                        val cx = (nwX + neX + seX + swX) / 4f
                        val cy = (nwY + neY + seY + swY) / 4f
                        val expandPx = 1.0f

                        val dNWx = nwX - cx; val dNWy = nwY - cy
                        val lenNW = kotlin.math.hypot(dNWx, dNWy)
                        if (lenNW > 0f) { nwX += (dNWx / lenNW) * expandPx; nwY += (dNWy / lenNW) * expandPx }

                        val dNEx = neX - cx; val dNEy = neY - cy
                        val lenNE = kotlin.math.hypot(dNEx, dNEy)
                        if (lenNE > 0f) { neX += (dNEx / lenNE) * expandPx; neY += (dNEy / lenNE) * expandPx }

                        val dSEx = seX - cx; val dSEy = seY - cy
                        val lenSE = kotlin.math.hypot(dSEx, dSEy)
                        if (lenSE > 0f) { seX += (dSEx / lenSE) * expandPx; seY += (dSEy / lenSE) * expandPx }

                        val dSWx = swX - cx; val dSWy = swY - cy
                        val lenSW = kotlin.math.hypot(dSWx, dSWy)
                        if (lenSW > 0f) { swX += (dSWx / lenSW) * expandPx; swY += (dSWy / lenSW) * expandPx }
                    }

                    sharedDstPoly[0] = nwX; sharedDstPoly[1] = nwY
                    sharedDstPoly[2] = neX; sharedDstPoly[3] = neY
                    sharedDstPoly[4] = seX; sharedDstPoly[5] = seY
                    sharedDstPoly[6] = swX; sharedDstPoly[7] = swY

                    sharedPolyMatrix.reset()
                    if (sharedPolyMatrix.setPolyToPoly(sharedSrcPoly, 0, sharedDstPoly, 0, 4)) {
                        val tileImageBitmap = if (fromCacheOnly) {
                            OsmTileManager.getTileBitmapFromCacheOnly(context, tile.zoom, tile.tileX, tile.tileY)
                        } else {
                            OsmTileManager.getTileBitmap(context, tile.zoom, tile.tileX, tile.tileY)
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
        baseStrokeWidth: Float = 3.0f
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
        val curSpanX = (bounds.maxX - bounds.minX).coerceAtLeast(1.0)
        val curSpanY = (bounds.maxY - bounds.minY).coerceAtLeast(1.0)
        val maxSpan = maxOf(curSpanX, curSpanY)
        val minSpan = minOf(curSpanX, curSpanY)

        val minMajorStepRequired = maxSpan / 5.0
        val maxMajorStepAllowed = (minSpan / 2.0) * 10.0

        var powerK = ceil(log10(minMajorStepRequired.coerceAtLeast(1.0))).toInt()
        if (10.0.pow(powerK.toDouble()) > maxMajorStepAllowed && powerK > 0) {
            powerK--
        }

        val clampedPowerK = powerK.coerceIn(0, 5)
        val majorStep = 10.0.pow(clampedPowerK.toDouble()).toInt().coerceAtLeast(1)
        val minorStep = (majorStep / 10).coerceAtLeast(1)

        if (show100mGrid) {
            val minorSpacingPx = minorStep * camera.currentScale
            if (minorSpacingPx >= 3.0) {
                val startMinorX = (floor(bounds.minX / minorStep) * minorStep).toInt()
                val endMinorX = (ceil(bounds.maxX / minorStep) * minorStep).toInt()

                for (xM in startMinorX..endMinorX step minorStep) {
                    if (xM % majorStep == 0) continue
                    drawLine(
                        color = Color(0xFF38BDF8).copy(alpha = 0.28f),
                        start = camera.toScreenOffset(xM.toDouble(), bounds.minY),
                        end = camera.toScreenOffset(xM.toDouble(), bounds.maxY),
                        strokeWidth = 1.0f
                    )
                }

                val startMinorY = (floor(bounds.minY / minorStep) * minorStep).toInt()
                val endMinorY = (ceil(bounds.maxY / minorStep) * minorStep).toInt()

                for (yM in startMinorY..endMinorY step minorStep) {
                    if (yM % majorStep == 0) continue
                    drawLine(
                        color = Color(0xFF38BDF8).copy(alpha = 0.28f),
                        start = camera.toScreenOffset(bounds.minX, yM.toDouble()),
                        end = camera.toScreenOffset(bounds.maxX, yM.toDouble()),
                        strokeWidth = 1.0f
                    )
                }
            }
        }

        if (show1kmGrid) {
            val startMajorX = (floor(bounds.minX / majorStep) * majorStep).toInt()
            val endMajorX = (ceil(bounds.maxX / majorStep) * majorStep).toInt()

            for (xM in startMajorX..endMajorX step majorStep) {
                val p1 = camera.toScreenOffset(xM.toDouble(), bounds.minY)
                val p2 = camera.toScreenOffset(xM.toDouble(), bounds.maxY)
                drawLine(
                    color = Color(0xFF00E5FF).copy(alpha = 0.70f),
                    start = p1,
                    end = p2,
                    strokeWidth = 2.0f
                )

                val labelStr = formatGridLabel(xM, clampedPowerK)
                val textResult = textMeasurer.measure(
                    text = labelStr,
                    style = TextStyle(color = Color(0xFF00E5FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                )
                val textWidth = textResult.size.width.toFloat()
                val textHeight = textResult.size.height.toFloat()

                if (p1.x in (textWidth + 8f)..(camera.widthPx - 8f)) {
                    val labelX = p1.x - textWidth - 4f
                    val labelY = camera.heightPx - textHeight - 12f

                    drawRect(
                        color = Color.Black.copy(alpha = 0.60f),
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
                drawLine(
                    color = Color(0xFF00E5FF).copy(alpha = 0.70f),
                    start = p1,
                    end = p2,
                    strokeWidth = 2.0f
                )

                val labelStr = formatGridLabel(yM, clampedPowerK)
                val textResult = textMeasurer.measure(
                    text = labelStr,
                    style = TextStyle(color = Color(0xFF00E5FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                )
                val textWidth = textResult.size.width.toFloat()
                val textHeight = textResult.size.height.toFloat()

                if (p1.y in (textHeight + 8f)..(camera.heightPx - textHeight - 24f)) {
                    val labelX = 12f
                    val labelY = p1.y - textHeight - 2f

                    drawRect(
                        color = Color.Black.copy(alpha = 0.60f),
                        topLeft = Offset(labelX - 3f, labelY - 2f),
                        size = Size(textWidth + 6f, textHeight + 4f)
                    )
                    drawText(textResult, topLeft = Offset(labelX, labelY))
                }
            }
        }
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