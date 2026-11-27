package com.example.irishhike.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.irishhike.config.BreadcrumbColorMode
import com.example.irishhike.config.BreadcrumbConfig
import com.example.irishhike.config.HikeConfig
import com.example.irishhike.config.MapConfig
import com.example.irishhike.config.NavigationPreset
import com.example.irishhike.config.PhoneMount
import com.example.irishhike.data.EkfState
import com.example.irishhike.model.Breadcrumb
import com.example.irishhike.model.Leg
import com.example.irishhike.model.Location
import com.example.irishhike.model.Route
import com.example.irishhike.model.Waypoint
import com.example.irishhike.ui.map.MapCamera
import com.example.irishhike.ui.map.MapLayerDrawers.drawGridlinesLayer
import com.example.irishhike.ui.map.MapLayerDrawers.drawOsmTilesLayer
import com.example.irishhike.ui.map.MapLayerDrawers.drawRouteLegsLayer
import com.example.irishhike.ui.map.MetricBounds
import com.example.irishhike.util.CoordinateUtils
import com.example.irishhike.util.OsmTileManager
import com.example.irishhike.util.SunPositionUtils
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class StationaryStop(
    val x: Double,
    val y: Double,
    val durationSec: Long,
    val startTimestampMs: Long,
    val endTimestampMs: Long
)

@Composable
fun MapScreen(
    route: Route?,
    breadcrumbs: List<Breadcrumb>,
    activeEkfState: EkfState,
    isTracking: Boolean = false,
    isPlaybackActive: Boolean = false,
    playbackTimestampMs: Long = 0L,
    onToggleTracking: () -> Unit = {},
    currentTargetWaypoint: Waypoint? = null,
    mapConfig: MapConfig = MapConfig(),
    breadcrumbConfig: BreadcrumbConfig = BreadcrumbConfig(),
    hikeConfig: HikeConfig = HikeConfig(),
    activeLeg: Leg? = null,
    relativeBearingCorrection: Double = 0.0,
    waypointArrivalTimes: Map<String, Long> = emptyMap(),
    onUpdateMapConfig: ((MapConfig) -> MapConfig) -> Unit = {},
    onUpdateBreadcrumbConfig: ((BreadcrumbConfig) -> BreadcrumbConfig) -> Unit = {},
    onUpdateHikeConfig: ((HikeConfig) -> HikeConfig) -> Unit = {},
    onResetDefaults: () -> Unit = {},
    onIntervalSelected: (Long) -> Unit = {},
    onLoadTelemetryTrack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isLegView = mapConfig.isLegView
    val show1kmGrid = mapConfig.show1kmGrid
    val show100mGrid = mapConfig.show100mGrid

    val viewportTracker = remember { ViewportTracker() }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(route?.name) {
        zoomScale = 1f
        panOffset = Offset.Zero
        viewportTracker.updateAll(route = route, breadcrumbs = breadcrumbs, activeEkfState = activeEkfState)
    }

    var transitionProgress by remember { mutableFloatStateOf(1.0f) }
    var previousLegState by remember { mutableStateOf<Leg?>(null) }

    LaunchedEffect(activeLeg, isLegView) {
        if (previousLegState != null && activeLeg != null && activeLeg != previousLegState && isLegView) {
            for (step in 0..20) {
                transitionProgress = step / 20.0f
                delay(100L)
            }
        }
        previousLegState = activeLeg
        transitionProgress = 1.0f
    }

    val textMeasurer = rememberTextMeasurer()

    val sharedTilePaint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            isFilterBitmap = true
        }
    }
    val sharedSrcPoly = remember {
        floatArrayOf(
            0f, 0f,
            256f, 0f,
            256f, 256f,
            0f, 256f
        )
    }
    val sharedDstPoly = remember { FloatArray(8) }
    val sharedPolyMatrix = remember { android.graphics.Matrix() }

    val validBreadcrumbs = remember(breadcrumbs, route) {
        breadcrumbs.filter { it.location.x != 0.0 || it.location.y != 0.0 || route == null }
    }

    if (!isLegView) {
        viewportTracker.updateAll(
            route = route,
            breadcrumbs = validBreadcrumbs,
            activeEkfState = activeEkfState
        )
    }

    val speedAndStrideStats = remember(validBreadcrumbs.size, breadcrumbConfig.colorMode) {
        if (breadcrumbConfig.colorMode == BreadcrumbColorMode.GPS_PDR || validBreadcrumbs.isEmpty()) {
            floatArrayOf(0.0f, 2.0f, 0.4f, 1.2f)
        } else {
            var minS = Double.MAX_VALUE
            var maxS = -Double.MAX_VALUE
            var minSt = Double.MAX_VALUE
            var maxSt = -Double.MAX_VALUE

            for (i in validBreadcrumbs.indices) {
                val s = getBreadcrumbSpeed(i, validBreadcrumbs)
                if (s in 0.1..4.2) {
                    if (s < minS) minS = s
                    if (s > maxS) maxS = s
                }

                val st = getBreadcrumbStride(i, validBreadcrumbs)
                if (st < minSt) minSt = st
                if (st > maxSt) maxSt = st
            }

            val effMinS = if (minS == Double.MAX_VALUE) 0.0 else minS.coerceAtLeast(0.0)
            val effMaxS = if (maxS <= effMinS) 2.2 else maxS.coerceIn(1.5, 2.8)
            val effMinSt = if (minSt == Double.MAX_VALUE) 0.45 else minSt.coerceIn(0.40, 0.70)
            val effMaxSt = if (maxSt <= effMinSt) 1.1 else maxSt.coerceIn(0.80, 1.25)

            floatArrayOf(effMinS.toFloat(), effMaxS.toFloat(), effMinSt.toFloat(), effMaxSt.toFloat())
        }
    }

    val minSpeed = speedAndStrideStats[0].toDouble()
    val maxSpeed = speedAndStrideStats[1].toDouble()
    val minStride = speedAndStrideStats[2].toDouble()
    val maxStride = speedAndStrideStats[3].toDouble()

    val mergedStationaryStops = remember(validBreadcrumbs.size, breadcrumbConfig.showStationaryStops) {
        if (!breadcrumbConfig.showStationaryStops || validBreadcrumbs.size < 2) {
            emptyList<StationaryStop>()
        } else {
            val rawStops = mutableListOf<StationaryStop>()
            var stopStartBc: Breadcrumb? = null
            var stopLastBc: Breadcrumb? = null
            var sumX = 0.0
            var sumY = 0.0
            var stopPointCount = 0

            for (bc in validBreadcrumbs) {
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
            merged
        }
    }

    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val wpLayoutCache = remember(
        route,
        mapConfig.showWaypoints,
        mapConfig.showWaypointNames,
        mapConfig.showWaypointHeights,
        mapConfig.showWaypointTimes,
        waypointArrivalTimes
    ) {
        if (route == null || !mapConfig.showWaypoints) emptyMap()
        else {
            val legMap = mutableMapOf<Waypoint, MutableList<Leg>>()
            route.legs.forEach { leg ->
                legMap.getOrPut(leg.start) { mutableListOf() }.add(leg)
                legMap.getOrPut(leg.target) { mutableListOf() }.add(leg)
            }

            route.waypoints.associateWith { wp ->
                val connectedLegs = legMap[wp] ?: emptyList()
                var normalX = 0f
                var normalY = -1f

                if (connectedLegs.isNotEmpty()) {
                    var sumDx = 0.0
                    var sumDy = 0.0
                    connectedLegs.forEach { leg ->
                        val other = if (leg.start == wp) leg.target else leg.start
                        val dx = other.x - wp.x
                        val dy = other.y - wp.y
                        val len = hypot(dx, dy)
                        if (len > 0.1) {
                            sumDx += dx / len
                            sumDy += dy / len
                        }
                    }
                    val sumLen = hypot(sumDx, sumDy)
                    if (sumLen > 0.01) {
                        normalX = (-sumDx / sumLen).toFloat()
                        normalY = (-sumDy / sumLen).toFloat()
                    } else {
                        val firstLeg = connectedLegs.first()
                        val other = if (firstLeg.start == wp) firstLeg.target else firstLeg.start
                        val dx = other.x - wp.x
                        val dy = other.y - wp.y
                        val len = hypot(dx, dy)
                        if (len > 0.1) {
                            normalX = -(dy / len).toFloat()
                            normalY = (dx / len).toFloat()
                        }
                    }
                }

                val wpKey = "${wp.x.toInt()}_${wp.y.toInt()}"
                val arrivalMs = waypointArrivalTimes[wpKey]
                val timeStr = if (mapConfig.showWaypointTimes && arrivalMs != null) {
                    timeFormatter.format(Date(arrivalMs))
                } else null

                val baseText = when {
                    mapConfig.showWaypointNames && mapConfig.showWaypointHeights -> "${wp.name} (%.0fm)".format(wp.altitude)
                    mapConfig.showWaypointNames -> wp.name
                    mapConfig.showWaypointHeights -> "%.0fm".format(wp.altitude)
                    else -> ""
                }

                val fullText = when {
                    baseText.isNotEmpty() && timeStr != null -> "$baseText  $timeStr"
                    baseText.isNotEmpty() -> baseText
                    timeStr != null -> timeStr
                    else -> ""
                }

                if (fullText.isEmpty()) {
                    null
                } else {
                    val textResult = textMeasurer.measure(
                        text = fullText,
                        style = TextStyle(color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    )
                    Pair(Pair(normalX, normalY), textResult)
                }
            }.filterValues { it != null }.mapValues { it.value!! }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF0A0F1A))
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val oldZoomScale = zoomScale
                    val newZoomScale = (zoomScale * zoom).coerceIn(0.001f, 1000.0f)
                    val effectiveZoom = newZoomScale / oldZoomScale

                    val center = Offset(size.width / 2f, size.height / 2f)
                    val f = centroid - center

                    panOffset = f + pan - (f - panOffset) * effectiveZoom
                    zoomScale = newZoomScale
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (OsmTileManager.tileCacheVersion.intValue < 0) return@Canvas

            val camera = MapCamera(
                widthPx = size.width,
                heightPx = size.height,
                zoomScale = zoomScale,
                panOffset = panOffset,
                isLegView = isLegView,
                activeLeg = activeLeg,
                previousLeg = previousLegState,
                transitionProgress = transitionProgress,
                baseBounds = MetricBounds(
                    minX = viewportTracker.minX,
                    maxX = viewportTracker.maxX,
                    minY = viewportTracker.minY,
                    maxY = viewportTracker.maxY
                )
            )

            // 1. Draw OSM Offline Background Tiles
            if (mapConfig.showOsmBackground) {
                drawOsmTilesLayer(
                    camera = camera,
                    context = context,
                    sharedTilePaint = sharedTilePaint,
                    sharedPolyMatrix = sharedPolyMatrix,
                    sharedSrcPoly = sharedSrcPoly,
                    sharedDstPoly = sharedDstPoly,
                    hideTileSeams = mapConfig.hideOsmTileSeams // <-- Passed here
                )
            }

            // 2. Draw Metric Gridlines
            drawGridlinesLayer(
                camera = camera,
                textMeasurer = textMeasurer,
                show1kmGrid = show1kmGrid,
                show100mGrid = show100mGrid
            )

            // 3. Draw Route Lines
            if (route != null) {
                drawRouteLegsLayer(
                    camera = camera,
                    legs = route.legs,
                    activeLeg = activeLeg
                )
            }

            // 4. Draw Waypoint Markers & Labels
            if (mapConfig.showWaypoints) {
                route?.waypoints?.forEach { wp ->
                    val center = camera.toScreenOffset(wp.x, wp.y)
                    if (!camera.isScreenVisible(center, 40f)) return@forEach

                    val isTarget = (wp == currentTargetWaypoint)
                    val wpColor = if (isTarget) Color(0xFFFF3333) else Color(0xFF38BDF8)
                    val radiusPx = if (isTarget) 10f else 6f

                    drawCircle(
                        color = wpColor,
                        radius = radiusPx * zoomScale.coerceIn(0.5f, 2.5f),
                        center = center
                    )

                    val cachedData = wpLayoutCache[wp]
                    if (cachedData != null) {
                        val normalX = cachedData.first.first
                        val normalY = cachedData.first.second
                        val textResult = cachedData.second

                        val radiusScaled = radiusPx * zoomScale.coerceIn(0.5f, 2.5f)
                        val clearance = radiusScaled + 8f

                        val labelX: Float
                        val labelY: Float

                        if (abs(normalX) >= abs(normalY)) {
                            if (normalX < 0f) {
                                labelX = center.x - clearance - textResult.size.width
                                labelY = center.y - (textResult.size.height / 2f)
                            } else {
                                labelX = center.x + clearance
                                labelY = center.y - (textResult.size.height / 2f)
                            }
                        } else {
                            if (normalY < 0f) {
                                labelY = center.y - clearance - textResult.size.height
                                labelX = center.x - (textResult.size.width / 2f)
                            } else {
                                labelY = center.y + clearance
                                labelX = center.x - (textResult.size.width / 2f)
                            }
                        }

                        val bgPadding = 3f
                        drawRect(
                            color = Color.Black.copy(alpha = 0.20f),
                            topLeft = Offset(labelX - bgPadding, labelY - bgPadding),
                            size = Size(
                                textResult.size.width + bgPadding * 2f,
                                textResult.size.height + bgPadding * 2f
                            )
                        )

                        drawText(
                            textLayoutResult = textResult,
                            topLeft = Offset(labelX, labelY)
                        )
                    }
                }
            }

            // 5. Draw Breadcrumbs Trail
            val renderBreadcrumbs = mutableListOf<Breadcrumb>()
            val offsetsList = mutableListOf<Offset>()
            var lastPx = -9999f
            var lastPy = -9999f

            for (bc in validBreadcrumbs) {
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

            if (breadcrumbConfig.showBreadcrumbs && renderBreadcrumbs.isNotEmpty()) {
                val totalCount = renderBreadcrumbs.size.toFloat()
                val speedRange = (maxSpeed - minSpeed).toFloat().coerceAtLeast(0.001f)
                val strideRange = (maxStride - minStride).toFloat().coerceAtLeast(0.001f)
                val speedColor1 = Color(breadcrumbConfig.speedStartColor)
                val speedColor2 = Color(breadcrumbConfig.speedEndColor)
                val strideColor1 = Color(breadcrumbConfig.strideStartColor)
                val strideColor2 = Color(breadcrumbConfig.strideEndColor)

                val lineStroke = 1.0f * zoomScale.coerceIn(0.5f, 2f)
                val baseDotRadius = breadcrumbConfig.dotDiameterPx * zoomScale.coerceIn(0.5f, 2.0f)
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

            // 6. Draw Stationary Rest Stops
            if (breadcrumbConfig.showStationaryStops && mergedStationaryStops.isNotEmpty()) {
                for (stop in mergedStationaryStops) {
                    val stopCenter = camera.toScreenOffset(stop.x, stop.y)
                    if (!camera.isScreenVisible(stopCenter)) continue

                    val durationMin = stop.durationSec / 60
                    val durationSecRem = stop.durationSec % 60
                    val stopRadiusPx = (16f + (stop.durationSec / 60f).coerceAtMost(20f) * 1.0f) * zoomScale.coerceIn(0.8f, 2.5f)

                    drawCircle(
                        color = Color(0xFFFFB300).copy(alpha = 0.22f),
                        radius = stopRadiusPx,
                        center = stopCenter
                    )
                    drawCircle(
                        color = Color(0xFFFFB300),
                        radius = stopRadiusPx,
                        center = stopCenter,
                        style = Stroke(width = 2.0f * zoomScale.coerceIn(0.8f, 2.0f))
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

            // 7. Draw Hiker Position, Uncertainty Halo & Heading Wedge
            if (activeEkfState.isInitializedWithGps) {
                val activePos = activeEkfState.position.value
                val currentCenter = camera.toScreenOffset(activePos.x, activePos.y)
                val currentRadiusPx = if (isLegView) 12f else (sqrt(activeEkfState.position.variance) * camera.currentScale).toFloat().coerceIn(6f, 60f)

                drawCircle(
                    color = Color(0xFFFFD700).copy(alpha = 0.25f),
                    radius = currentRadiusPx,
                    center = currentCenter
                )

                val bearing = activeEkfState.bearingRad.value
                val effectiveBearing = if (isLegView && activeLeg != null) {
                    val legBearingDeg = activeLeg.start.bearingTo(activeLeg.target)
                    bearing - Math.toRadians(legBearingDeg)
                } else {
                    bearing
                }
                val headingError = sqrt(activeEkfState.bearingRad.variance)
                val arrowLengthPx = 32f * zoomScale.coerceIn(0.5f, 2.5f)

                val wedgePath = Path().apply {
                    moveTo(currentCenter.x, currentCenter.y)
                    val leftAngle = effectiveBearing - headingError
                    val rightAngle = effectiveBearing + headingError

                    val leftX = currentCenter.x + (arrowLengthPx * 1.4f * sin(leftAngle)).toFloat()
                    val leftY = currentCenter.y - (arrowLengthPx * 1.4f * cos(leftAngle)).toFloat()
                    val rightX = currentCenter.x + (arrowLengthPx * 1.4f * sin(rightAngle)).toFloat()
                    val rightY = currentCenter.y - (arrowLengthPx * 1.4f * cos(rightAngle)).toFloat()

                    lineTo(leftX, leftY)
                    lineTo(rightX, rightY)
                    close()
                }
                drawPath(wedgePath, color = Color(0xFFFFD700).copy(alpha = 0.3f))

                val arrowTipX = currentCenter.x + (arrowLengthPx * sin(effectiveBearing)).toFloat()
                val arrowTipY = currentCenter.y - (arrowLengthPx * cos(effectiveBearing)).toFloat()

                drawLine(
                    color = Color(0xFFFFD700),
                    start = currentCenter,
                    end = Offset(arrowTipX, arrowTipY),
                    strokeWidth = 5f
                )
                drawCircle(color = Color(0xFFFFD700), radius = 6f, center = currentCenter)
            }

            // 8. Draw Line to Target Waypoint
            val activeTarget = currentTargetWaypoint ?: activeLeg?.target ?: route?.legs?.firstOrNull()?.target
            if (activeEkfState.isInitializedWithGps && activeTarget != null) {
                val activePos = activeEkfState.position.value
                val hikerOffset = camera.toScreenOffset(activePos.x, activePos.y)
                val targetOffset = camera.toScreenOffset(activeTarget.x, activeTarget.y)

                drawLine(
                    color = Color(0xFFFFB300),
                    start = hikerOffset,
                    end = targetOffset,
                    strokeWidth = 3.5f * zoomScale.coerceIn(0.5f, 2.5f),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                )
            }

            // 9. Zoom Gauge & Scale Bar
            if (camera.currentScale > 0.0) {
                val continuousZoom = (kotlin.math.log2(93113.0 * camera.currentScale)).toFloat()
                val gaugeHeightPx = 110f
                val gaugeBottomY = size.height - 58.dp.toPx()
                val gaugeTopY = gaugeBottomY - gaugeHeightPx
                val gaugeX = size.width - 10.dp.toPx()

                fun zoomToGaugeY(z: Float): Float {
                    val clamped = z.coerceIn(10f, 20f)
                    return gaugeBottomY - ((clamped - 10f) / 10f) * gaugeHeightPx
                }

                drawRoundRect(
                    color = Color(0xCC0F172A),
                    topLeft = Offset(gaugeX - 40f, gaugeTopY - 5f),
                    size = Size(60f, gaugeHeightPx + 20f),
                    cornerRadius = CornerRadius(6f, 6f)
                )

                drawLine(
                    color = Color(0xFF38BDF8),
                    start = Offset(gaugeX, zoomToGaugeY(10f)),
                    end = Offset(gaugeX, zoomToGaugeY(17f)),
                    strokeWidth = 2.5f
                )
                drawLine(
                    color = Color(0xFFFBBF24),
                    start = Offset(gaugeX, zoomToGaugeY(17f)),
                    end = Offset(gaugeX, zoomToGaugeY(20f)),
                    strokeWidth = 2.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 3f), 0f)
                )

                val arrowPath = Path().apply {
                    val yC = zoomToGaugeY(continuousZoom)
                    moveTo(gaugeX + 3f, yC)
                    lineTo(gaugeX + 9f, yC - 4.5f)
                    lineTo(gaugeX + 9f, yC + 4.5f)
                    close()
                }
                drawPath(arrowPath, color = Color(0xFFFBBF24))

                // Scale bar
                val screenWidthMeters = size.width / camera.currentScale
                val targetMeters = screenWidthMeters / 5.0
                val powerK = kotlin.math.ceil(kotlin.math.log10(screenWidthMeters / 5.0)).toInt()
                val minorGridMeters = 10.0.pow(powerK) / 10.0
                val chosenMeters = listOf(1.0 * minorGridMeters, 5.0 * minorGridMeters, 10.0 * minorGridMeters)
                    .minByOrNull { kotlin.math.abs(it - targetMeters) } ?: (5.0 * minorGridMeters)

                val barWidthPx = (chosenMeters * camera.currentScale).toFloat()
                val scaleText = if (chosenMeters >= 1000.0) {
                    val km = chosenMeters / 1000.0
                    if (km % 1.0 == 0.0) "${km.toInt()} km" else String.format(Locale.US, "%.1f km", km)
                } else {
                    "${chosenMeters.toInt()} m"
                }

                val scaleLeftX = 14.dp.toPx()
                val scaleRightX = scaleLeftX + barWidthPx
                val scaleBaselineY = size.height - 46.dp.toPx()

                val scaleTextResult = textMeasurer.measure(
                    text = scaleText,
                    style = TextStyle(color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                )

                val bgPadding = 6.dp.toPx()
                drawRoundRect(
                    color = Color(0xCC0F172A),
                    topLeft = Offset(scaleLeftX - bgPadding, scaleBaselineY - scaleTextResult.size.height - 6f),
                    size = Size(barWidthPx + bgPadding * 2f, scaleTextResult.size.height + 12.dp.toPx()),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
                drawText(scaleTextResult, topLeft = Offset(scaleLeftX + (barWidthPx - scaleTextResult.size.width) / 2f, scaleBaselineY - scaleTextResult.size.height - 2f))
                drawLine(
                    color = Color.White,
                    start = Offset(scaleLeftX, scaleBaselineY),
                    end = Offset(scaleRightX, scaleBaselineY),
                    strokeWidth = 2.0f
                )
                drawLine(
                    color = Color.White,
                    start = Offset(scaleLeftX, scaleBaselineY - 4.dp.toPx()),
                    end = Offset(scaleLeftX, scaleBaselineY + 4.dp.toPx()),
                    strokeWidth = 2.0f
                )
                drawLine(
                    color = Color.White,
                    start = Offset(scaleRightX, scaleBaselineY - 4.dp.toPx()),
                    end = Offset(scaleRightX, scaleBaselineY + 4.dp.toPx()),
                    strokeWidth = 2.0f
                )
            }
        }

        // --- UPPER LEFT CORNER: Compass Rose & Dynamic Sundial Widget ---
        val legBearing = if (activeLeg != null) activeLeg.start.bearingTo(activeLeg.target) else null
        val showSunDial = mapConfig.showSundial

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompassRoseButton(
                isLegView = isLegView,
                legBearingDeg = legBearing,
                onClick = {
                    if (activeLeg != null) {
                        zoomScale = 1f
                        panOffset = Offset.Zero
                        onUpdateMapConfig { it.copy(isLegView = !it.isLegView) }
                    } else {
                        Toast.makeText(context, "Load a route to enable Leg View", Toast.LENGTH_SHORT).show()
                    }
                }
            )

            if (showSunDial) {
                val (lat, lon) = if (activeEkfState.isInitializedWithGps) {
                    CoordinateUtils.metricToLatLon(activeEkfState.position.value)
                } else if (route?.waypoints?.isNotEmpty() == true) {
                    val firstWp = route.waypoints.first()
                    CoordinateUtils.metricToLatLon(firstWp.x, firstWp.y)
                } else {
                    Pair(53.3, -7.9) // Default central Ireland location
                }

                val targetTimestamp = if (isPlaybackActive && playbackTimestampMs > 0L) {
                    playbackTimestampMs
                } else if (activeEkfState.timestampMs > 0L) {
                    activeEkfState.timestampMs
                } else {
                    System.currentTimeMillis()
                }

                val sunPos = SunPositionUtils.calculateSunPosition(lat, lon, targetTimestamp)

                SundialWidget(
                    sunPosition = sunPos,
                    isLegView = isLegView,
                    legBearingDeg = legBearing
                )
            }
        }

        // Color Legend Overlay Card
        if (breadcrumbConfig.showBreadcrumbs && validBreadcrumbs.isNotEmpty() && (breadcrumbConfig.colorMode == BreadcrumbColorMode.SPEED || breadcrumbConfig.colorMode == BreadcrumbColorMode.STRIDE)) {
            val isSpeed = breadcrumbConfig.colorMode == BreadcrumbColorMode.SPEED
            val minVal = if (isSpeed) minSpeed * 3.6 else minStride
            val maxVal = if (isSpeed) maxSpeed * 3.6 else maxStride
            val unitStr = if (isSpeed) "km/h" else "m"
            val titleStr = if (isSpeed) "Speed Legend" else "Stride Legend"
            val isSameVal = abs(maxVal - minVal) < 0.001

            Card(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp),
                shape = RoundedCornerShape(6.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Black.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(titleStr, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White)
                    if (isSameVal) {
                        Text("Value: %.1f $unitStr".format(minVal), style = MaterialTheme.typography.labelSmall, color = Color.White)
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("%.1f $unitStr".format(minVal), style = MaterialTheme.typography.labelSmall, color = Color.White)
                            Box(
                                modifier = Modifier
                                    .width(60.dp)
                                    .height(10.dp)
                                    .background(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                Color(if (isSpeed) breadcrumbConfig.speedStartColor else breadcrumbConfig.strideStartColor),
                                                Color(if (isSpeed) breadcrumbConfig.speedEndColor else breadcrumbConfig.strideEndColor)
                                            )
                                        ),
                                        shape = RoundedCornerShape(2.dp)
                                    )
                            )
                            Text("%.1f $unitStr".format(maxVal), style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                    }
                }
            }
        }

        // --- LOWER RIGHT CORNER: Red Tracking Button & Rectangle Fit View ---
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = onToggleTracking,
                shape = CircleShape,
                color = if (isTracking) Color(0xFFDC2626) else Color(0xFFEF4444),
                border = BorderStroke(2.dp, if (isTracking) Color.White else Color(0xFF991B1B)),
                shadowElevation = 6.dp,
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isTracking) {
                        Canvas(modifier = Modifier.size(17.dp)) {
                            drawRect(color = Color.White)
                        }
                    } else {
                        Canvas(modifier = Modifier.size(19.dp)) {
                            drawCircle(color = Color.White)
                        }
                    }
                }
            }

            if (zoomScale != 1f || panOffset != Offset.Zero) {
                Surface(
                    onClick = {
                        zoomScale = 1f
                        panOffset = Offset.Zero
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Canvas(modifier = Modifier.size(17.dp, 12.dp)) {
                            drawRect(
                                color = Color.White,
                                style = Stroke(width = 2.dp.toPx())
                            )
                        }
                    }
                }
            }

            IconButton(
                onClick = { showSettingsDialog = true },
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f), CircleShape)
                    .size(38.dp)
            ) {
                Text("⚙", fontSize = 18.sp)
            }
        }

        // Settings Dialog
        if (showSettingsDialog) {
            var selectedTabIndex by remember { mutableIntStateOf(com.example.irishhike.repository.HikeRepository.loadSettingsTab()) }
            val tabs = listOf("Map", "Breadcrumbs", "Audio", "Navigation", "Advanced")

            AlertDialog(
                onDismissRequest = { showSettingsDialog = false },
                title = {
                    Column {
                        Text("Settings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(8.dp))
                        ScrollableTabRow(
                            selectedTabIndex = selectedTabIndex,
                            edgePadding = 0.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            tabs.forEachIndexed { index, title ->
                                Tab(
                                    selected = selectedTabIndex == index,
                                    onClick = {
                                        selectedTabIndex = index
                                        com.example.irishhike.repository.HikeRepository.saveSettingsTab(index)
                                    },
                                    text = { Text(title, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                },
                text = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(380.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        when (selectedTabIndex) {
                            0 -> MapSettingsTab(mapConfig, onUpdateMapConfig)
                            1 -> BreadcrumbsSettingsTab(breadcrumbConfig, onUpdateBreadcrumbConfig)
                            2 -> AudioSettingsTab(hikeConfig, onUpdateHikeConfig)
                            3 -> NavigationSettingsTab(
                                hikeConfig = hikeConfig,
                                onUpdateHikeConfig = onUpdateHikeConfig,
                                currentIntervalMs = mapConfig.gpsPollingIntervalMs,
                                onIntervalSelected = onIntervalSelected
                            )
                            4 -> AdvancedSettingsTab(
                                mapConfig = mapConfig,
                                onUpdateMapConfig = onUpdateMapConfig,
                                hikeConfig = hikeConfig,
                                onUpdateHikeConfig = onUpdateHikeConfig,
                                onResetDefaults = onResetDefaults
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSettingsDialog = false }) {
                        Text("Close", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
    }
}

@Composable
private fun SundialWidget(
    sunPosition: com.example.irishhike.util.SunPosition,
    isLegView: Boolean,
    legBearingDeg: Double?,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = Color(0xFF0F172A).copy(alpha = 0.93f),
        border = BorderStroke(1.5.dp, if (sunPosition.isAboveHorizon) Color(0xFFFBBF24) else Color(0xFF475569)),
        shadowElevation = 6.dp,
        modifier = modifier.size(64.dp)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(56.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val r = size.width / 2f - 7f

                val relativeAzimuth = if (isLegView && legBearingDeg != null) {
                    sunPosition.azimuthDeg - legBearingDeg
                } else {
                    sunPosition.azimuthDeg
                }
                val sunRad = Math.toRadians(relativeAzimuth)

                // Background horizon disk
                drawCircle(color = Color(0xFF1E293B), radius = r, center = Offset(cx, cy))
                drawCircle(
                    color = Color(0xFF334155),
                    radius = r,
                    center = Offset(cx, cy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f)
                )

                if (!isLegView) {
                    // --- Normal Map Mode: Hybrid Solar Compass Rose ---
                    val tickLen = 4f
                    drawLine(Color(0xFF38BDF8), Offset(cx, cy - r), Offset(cx, cy - r + tickLen), strokeWidth = 2f) // N (Cyan)
                    drawLine(Color(0xFF64748B), Offset(cx, cy + r - tickLen), Offset(cx, cy + r), strokeWidth = 1.5f) // S
                    drawLine(Color(0xFF64748B), Offset(cx + r - tickLen, cy), Offset(cx + r, cy), strokeWidth = 1.5f) // E
                    drawLine(Color(0xFF64748B), Offset(cx - r, cy), Offset(cx - r + tickLen, cy), strokeWidth = 1.5f) // W

                    // Target Waypoint Gold Arrow if leg is active
                    if (legBearingDeg != null) {
                        val legRad = Math.toRadians(legBearingDeg)
                        val arrowX = cx + (r * 0.85f * sin(legRad)).toFloat()
                        val arrowY = cy - (r * 0.85f * cos(legRad)).toFloat()
                        drawLine(
                            color = Color(0xFFFFD700),
                            start = Offset(cx, cy),
                            end = Offset(arrowX, arrowY),
                            strokeWidth = 2.5f,
                            cap = androidx.compose.ui.graphics.StrokeCap.Round
                        )
                        drawCircle(color = Color(0xFFFFD700), radius = 3f, center = Offset(arrowX, arrowY))
                    }
                } else {
                    // --- Leg View Mode: Hiker Sight-Line Gauge ---
                    // 12 o'clock Ahead direction marker
                    drawLine(Color(0xFFFFD700), Offset(cx, cy - r), Offset(cx, cy - r + 5f), strokeWidth = 2.5f)
                }

                // Render Sunset & Sunrise Markers on the horizon ring
                if (sunPosition.sunsetFormatted.isNotEmpty()) {
                    val relSunsetAz = if (isLegView && legBearingDeg != null) {
                        sunPosition.sunsetAzimuthDeg - legBearingDeg
                    } else {
                        sunPosition.sunsetAzimuthDeg
                    }
                    val sunsetRad = Math.toRadians(relSunsetAz)
                    val ssX = cx + (r * sin(sunsetRad)).toFloat()
                    val ssY = cy - (r * cos(sunsetRad)).toFloat()
                    drawCircle(color = Color(0xFFF59E0B), radius = 3f, center = Offset(ssX, ssY))
                }

                if (sunPosition.sunriseFormatted.isNotEmpty()) {
                    val relSunriseAz = if (isLegView && legBearingDeg != null) {
                        sunPosition.sunriseAzimuthDeg - legBearingDeg
                    } else {
                        sunPosition.sunriseAzimuthDeg
                    }
                    val srRad = Math.toRadians(relSunriseAz)
                    val srX = cx + (r * sin(srRad)).toFloat()
                    val srY = cy - (r * cos(srRad)).toFloat()
                    drawCircle(color = Color(0xFF38BDF8), radius = 2.5f, center = Offset(srX, srY))
                }

                if (sunPosition.isAboveHorizon) {
                    // Sun distance from hiker: 0 at zenith (90° overhead), r at horizon (0°)
                    val sunDistance = (r * (1.0 - (sunPosition.elevationDeg / 90.0).coerceIn(0.0, 1.0))).toFloat()
                    val sunX = cx + (sunDistance * sin(sunRad)).toFloat()
                    val sunY = cy - (sunDistance * cos(sunRad)).toFloat()

                    // Faint ray from hiker to sun
                    drawLine(
                        color = Color(0x55FBBF24),
                        start = Offset(cx, cy),
                        end = Offset(sunX, sunY),
                        strokeWidth = 1.5f
                    )

                    // Glowing Sun dot
                    drawCircle(color = Color(0x44FBBF24), radius = 6f, center = Offset(sunX, sunY))
                    drawCircle(color = Color(0xFFFBBF24), radius = 3.5f, center = Offset(sunX, sunY))
                    drawCircle(color = Color(0xFFFFFBEB), radius = 1.5f, center = Offset(sunX, sunY))
                } else {
                    // Moon / Night indicator
                    val moonX = cx + (r * sin(sunRad)).toFloat()
                    val moonY = cy - (r * cos(sunRad)).toFloat()
                    drawCircle(color = Color(0xFF94A3B8), radius = 3f, center = Offset(moonX, moonY))
                }

                // Hiker at center (white dot with subtle halo)
                drawCircle(color = Color(0x66FFFFFF), radius = 4.5f, center = Offset(cx, cy))
                drawCircle(color = Color.White, radius = 2.5f, center = Offset(cx, cy))
            }

            // Sunrise (East / Left)
            if (sunPosition.sunriseFormatted.isNotEmpty()) {
                Text(
                    text = sunPosition.sunriseFormatted,
                    style = TextStyle(
                        color = Color(0xFF94A3B8),
                        fontSize = 7.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = FontFamily.Monospace
                    ),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 2.dp)
                )
            }

            // Sunset (West / Right)
            if (sunPosition.sunsetFormatted.isNotEmpty()) {
                Text(
                    text = sunPosition.sunsetFormatted,
                    style = TextStyle(
                        color = Color(0xFFF59E0B),
                        fontSize = 7.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 2.dp)
                )
            }

            // Bottom status: remaining daylight or elevation
            val bottomText = if (sunPosition.isAboveHorizon) {
                if (sunPosition.remainingDaylightText.isNotEmpty()) {
                    sunPosition.remainingDaylightText
                } else {
                    "%.0f°".format(sunPosition.elevationDeg)
                }
            } else {
                "Dusk"
            }

            Text(
                text = bottomText,
                style = TextStyle(
                    color = if (sunPosition.isAboveHorizon) Color(0xFFFBBF24) else Color(0xFF94A3B8),
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                ),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 2.dp)
            )
        }
    }
}

@Composable
private fun CompassRoseButton(
    isLegView: Boolean,
    legBearingDeg: Double?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color(0xFF0F172A).copy(alpha = 0.90f),
        border = BorderStroke(
            width = 1.5.dp,
            color = if (isLegView) Color(0xFFFFB300) else Color(0xFF38BDF8)
        ),
        shadowElevation = 4.dp,
        modifier = modifier.size(50.dp)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(42.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val r = size.width / 2f - 3f

                if (!isLegView) {
                    val nPath = Path().apply {
                        moveTo(cx, cy - r)
                        lineTo(cx - 5f, cy)
                        lineTo(cx + 5f, cy)
                        close()
                    }
                    drawPath(nPath, color = Color(0xFFFF3333))

                    val sPath = Path().apply {
                        moveTo(cx, cy + r)
                        lineTo(cx - 5f, cy)
                        lineTo(cx + 5f, cy)
                        close()
                    }
                    drawPath(sPath, color = Color(0xFFE2E8F0))

                    drawCircle(color = Color(0xFF0F172A), radius = 3.5f, center = Offset(cx, cy))
                    drawCircle(color = Color.White, radius = 2f, center = Offset(cx, cy))
                } else {
                    val bearing = legBearingDeg ?: 0.0
                    val northAngleRad = Math.toRadians(-bearing)

                    val nx = cx + (r * sin(northAngleRad)).toFloat()
                    val ny = cy - (r * cos(northAngleRad)).toFloat()
                    val sx = cx - (r * sin(northAngleRad)).toFloat()
                    val sy = cy + (r * cos(northAngleRad)).toFloat()

                    val px = (5f * cos(northAngleRad)).toFloat()
                    val py = (5f * sin(northAngleRad)).toFloat()

                    val nPath = Path().apply {
                        moveTo(nx, ny)
                        lineTo(cx - px, cy - py)
                        lineTo(cx + px, cy + py)
                        close()
                    }
                    drawPath(nPath, color = Color(0xFFFF3333))

                    val sPath = Path().apply {
                        moveTo(sx, sy)
                        lineTo(cx - px, cy - py)
                        lineTo(cx + px, cy + py)
                        close()
                    }
                    drawPath(sPath, color = Color(0xFF94A3B8).copy(alpha = 0.6f))

                    drawLine(
                        color = Color(0xFFFFB300),
                        start = Offset(cx, cy - r + 8f),
                        end = Offset(cx, cy - r),
                        strokeWidth = 2.5f
                    )
                }
            }

            val labelText = if (isLegView && legBearingDeg != null) {
                "%03.0f°".format((legBearingDeg % 360.0 + 360.0) % 360.0)
            } else {
                "N"
            }
            Text(
                text = labelText,
                style = TextStyle(
                    color = if (isLegView) Color(0xFFFFB300) else Color.White,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                ),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp)
            )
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

@Composable
private fun MapSettingsTab(
    mapConfig: MapConfig,
    onUpdateMapConfig: ((MapConfig) -> MapConfig) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Leg View (Trail Heads-Up)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Orient map with active leg pointing straight up", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = mapConfig.isLegView,
                onCheckedChange = { onUpdateMapConfig { cfg -> cfg.copy(isLegView = it) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Show Waypoints", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Display waypoint markers on the map", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = mapConfig.showWaypoints,
                onCheckedChange = { onUpdateMapConfig { cfg -> cfg.copy(showWaypoints = it) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Waypoint Names", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Display names over route waypoints", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = mapConfig.showWaypointNames,
                onCheckedChange = { onUpdateMapConfig { cfg -> cfg.copy(showWaypointNames = it) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Waypoint Heights", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Display altitudes over route waypoints", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = mapConfig.showWaypointHeights,
                onCheckedChange = { onUpdateMapConfig { cfg -> cfg.copy(showWaypointHeights = it) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Waypoint Arrival Times", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Display arrival time (HH:mm) for reached/passed waypoints", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = mapConfig.showWaypointTimes,
                onCheckedChange = { onUpdateMapConfig { cfg -> cfg.copy(showWaypointTimes = it) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Sun Dial Indicator", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Display solar azimuth & shadow widget during navigation", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = mapConfig.showSundial,
                onCheckedChange = { onUpdateMapConfig { cfg -> cfg.copy(showSundial = it) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Major Gridlines", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Adaptive decade lines with labels (max 5 per axis)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = mapConfig.show1kmGrid,
                onCheckedChange = { onUpdateMapConfig { cfg -> cfg.copy(show1kmGrid = it) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Minor Gridlines", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("10x smaller subdivision lines without labels", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = mapConfig.show100mGrid,
                onCheckedChange = { onUpdateMapConfig { cfg -> cfg.copy(show100mGrid = it) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Offline OSM Street Tiles", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Display OpenStreetMap background tiles", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = mapConfig.showOsmBackground,
                onCheckedChange = { onUpdateMapConfig { cfg -> cfg.copy(showOsmBackground = it) } }
            )
        }
    }
}

@Composable
private fun BreadcrumbsSettingsTab(
    breadcrumbConfig: BreadcrumbConfig,
    onUpdateBreadcrumbConfig: ((BreadcrumbConfig) -> BreadcrumbConfig) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Show Breadcrumbs", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Display breadcrumb trail points", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = breadcrumbConfig.showBreadcrumbs,
                onCheckedChange = { onUpdateBreadcrumbConfig { cfg -> cfg.copy(showBreadcrumbs = it) } }
            )
        }

        Column {
            Text("Dot Diameter: %.1f px".format(breadcrumbConfig.dotDiameterPx), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Slider(
                value = breadcrumbConfig.dotDiameterPx,
                onValueChange = { newSize -> onUpdateBreadcrumbConfig { cfg -> cfg.copy(dotDiameterPx = newSize) } },
                valueRange = 1.0f..5.0f,
                steps = 8
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Color Coding Mode", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = breadcrumbConfig.colorMode == BreadcrumbColorMode.GPS_PDR,
                    onClick = { onUpdateBreadcrumbConfig { cfg -> cfg.copy(colorMode = BreadcrumbColorMode.GPS_PDR) } },
                    label = { Text("GPS/PDR") }
                )
                FilterChip(
                    selected = breadcrumbConfig.colorMode == BreadcrumbColorMode.SPEED,
                    onClick = { onUpdateBreadcrumbConfig { cfg -> cfg.copy(colorMode = BreadcrumbColorMode.SPEED) } },
                    label = { Text("Speed") }
                )
                FilterChip(
                    selected = breadcrumbConfig.colorMode == BreadcrumbColorMode.STRIDE,
                    onClick = { onUpdateBreadcrumbConfig { cfg -> cfg.copy(colorMode = BreadcrumbColorMode.STRIDE) } },
                    label = { Text("Stride") }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Age Fading", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Older breadcrumbs gradually fade out", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = breadcrumbConfig.fadeWithAge,
                onCheckedChange = { onUpdateBreadcrumbConfig { cfg -> cfg.copy(fadeWithAge = it) } }
            )
        }

        if (breadcrumbConfig.fadeWithAge) {
            Column {
                Text(
                    "Oldest Breadcrumb Opacity: %.0f%%".format(breadcrumbConfig.oldestBreadcrumbAlpha * 100),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Slider(
                    value = breadcrumbConfig.oldestBreadcrumbAlpha,
                    onValueChange = { newAlpha -> onUpdateBreadcrumbConfig { cfg -> cfg.copy(oldestBreadcrumbAlpha = newAlpha) } },
                    valueRange = 0.05f..0.80f,
                    steps = 15
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Position Accuracy Circles", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Light circle around breadcrumbs showing accuracy", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = breadcrumbConfig.showAccuracyCircles,
                onCheckedChange = { onUpdateBreadcrumbConfig { cfg -> cfg.copy(showAccuracyCircles = it) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Stationary Rest Stops", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Combined circle and duration when stationary for 30s or more", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = breadcrumbConfig.showStationaryStops,
                onCheckedChange = { onUpdateBreadcrumbConfig { cfg -> cfg.copy(showStationaryStops = it) } }
            )
        }
    }
}

@Composable
private fun AudioSettingsTab(
    hikeConfig: HikeConfig,
    onUpdateHikeConfig: ((HikeConfig) -> HikeConfig) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Master switch is first
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Audio Directions", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Enable spoken TTS turn-by-turn prompts", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = hikeConfig.audioEnabled,
                onCheckedChange = { onUpdateHikeConfig { cfg -> cfg.copy(audioEnabled = it) } }
            )
        }

        // Vertically stacked presets so full descriptions fit without horizontal truncation
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Navigation & Terrain Profile", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text("Choose a preset tuned for your terrain", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                NavigationPreset.entries.forEach { preset ->
                    if (preset == NavigationPreset.CUSTOM && hikeConfig.selectedPreset != NavigationPreset.CUSTOM) return@forEach
                    FilterChip(
                        selected = hikeConfig.selectedPreset == preset,
                        onClick = { onUpdateHikeConfig { it.applyPreset(preset) } },
                        label = {
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                Text(
                                    text = preset.displayName,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = preset.description,
                                    fontSize = 10.sp,
                                    color = if (hikeConfig.selectedPreset == preset) Color.White.copy(alpha = 0.85f) else Color(0xFF94A3B8)
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        var minAngleText by remember(hikeConfig) { mutableStateOf("%.0f".format(hikeConfig.offCourseMinAngleDeg)) }
        OutlinedTextField(
            value = minAngleText,
            onValueChange = {
                minAngleText = it
                it.toDoubleOrNull()?.let { newAngle ->
                    onUpdateHikeConfig { cfg ->
                        cfg.copy(
                            offCourseMinAngleDeg = newAngle,
                            offCourseHeadingDevDeg = newAngle,
                            selectedPreset = NavigationPreset.CUSTOM
                        )
                    }
                }
            },
            singleLine = true,
            label = { Text("Mild Off-Course Threshold Angle (degrees)") },
            modifier = Modifier.fillMaxWidth()
        )

        var maxCooldownText by remember(hikeConfig) { mutableStateOf("%d".format(hikeConfig.offCourseMaxCooldownSec)) }
        OutlinedTextField(
            value = maxCooldownText,
            onValueChange = {
                maxCooldownText = it
                it.toLongOrNull()?.let { newSec ->
                    onUpdateHikeConfig { cfg ->
                        cfg.copy(
                            offCourseMaxCooldownSec = newSec,
                            steadyCoolOffSec = newSec,
                            selectedPreset = NavigationPreset.CUSTOM
                        )
                    }
                }
            },
            singleLine = true,
            label = { Text("Mild Off-Course Cooldown (seconds)") },
            modifier = Modifier.fillMaxWidth()
        )

        var severeAngleText by remember(hikeConfig) { mutableStateOf("%.0f".format(hikeConfig.offCourseSevereAngleDeg)) }
        OutlinedTextField(
            value = severeAngleText,
            onValueChange = {
                severeAngleText = it
                it.toDoubleOrNull()?.let { newAngle ->
                    onUpdateHikeConfig { cfg ->
                        cfg.copy(
                            offCourseSevereAngleDeg = newAngle,
                            selectedPreset = NavigationPreset.CUSTOM
                        )
                    }
                }
            },
            singleLine = true,
            label = { Text("Severe Off-Course Threshold Angle (degrees)") },
            modifier = Modifier.fillMaxWidth()
        )

        var minCooldownText by remember(hikeConfig) { mutableStateOf("%d".format(hikeConfig.offCourseMinCooldownSec)) }
        OutlinedTextField(
            value = minCooldownText,
            onValueChange = {
                minCooldownText = it
                it.toLongOrNull()?.let { newSec ->
                    onUpdateHikeConfig { cfg ->
                        cfg.copy(
                            offCourseMinCooldownSec = newSec,
                            driftCoolOffSec = newSec,
                            selectedPreset = NavigationPreset.CUSTOM
                        )
                    }
                }
            },
            singleLine = true,
            label = { Text("Severe Off-Course Cooldown (seconds)") },
            modifier = Modifier.fillMaxWidth()
        )

        Column {
            Text("Speech Rate: %.1fx".format(hikeConfig.speechRate), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Slider(
                value = hikeConfig.speechRate,
                onValueChange = { rate -> onUpdateHikeConfig { cfg -> cfg.copy(speechRate = rate) } },
                valueRange = 0.5f..2.0f,
                steps = 15
            )
        }
    }
}

@Composable
private fun NavigationSettingsTab(
    hikeConfig: HikeConfig,
    onUpdateHikeConfig: ((HikeConfig) -> HikeConfig) -> Unit,
    currentIntervalMs: Long,
    onIntervalSelected: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Route Timing & Naismith Rule", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)

            var paceText by remember(hikeConfig.paceMinPerKm) { mutableStateOf("%.0f".format(hikeConfig.paceMinPerKm)) }
            OutlinedTextField(
                value = paceText,
                onValueChange = {
                    paceText = it
                    it.toDoubleOrNull()?.let { v -> onUpdateHikeConfig { cfg -> cfg.copy(paceMinPerKm = v) } }
                },
                label = { Text("Walking Pace (minutes per km)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            var ascentText by remember(hikeConfig.ascentMinPer10m) { mutableStateOf("%.1f".format(hikeConfig.ascentMinPer10m)) }
            OutlinedTextField(
                value = ascentText,
                onValueChange = {
                    ascentText = it
                    it.toDoubleOrNull()?.let { v -> onUpdateHikeConfig { cfg -> cfg.copy(ascentMinPer10m = v) } }
                },
                label = { Text("Ascent Penalty (minutes per 10m climb)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Phone Mount", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = "Select how the phone is carried while hiking",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(
                    selected = hikeConfig.phoneMount == PhoneMount.HANDHELD_OR_PACK_TOP,
                    onClick = { onUpdateHikeConfig { cfg -> cfg.copy(phoneMount = PhoneMount.HANDHELD_OR_PACK_TOP) } },
                    label = { Text("Handheld / Backpack Top") },
                    modifier = Modifier.fillMaxWidth()
                )
                FilterChip(
                    selected = hikeConfig.phoneMount == PhoneMount.SHOULDER_STRAP_SCREEN_FORWARD,
                    onClick = { onUpdateHikeConfig { cfg -> cfg.copy(phoneMount = PhoneMount.SHOULDER_STRAP_SCREEN_FORWARD) } },
                    label = { Text("Shoulder Strap (Screen Facing Forward)") },
                    modifier = Modifier.fillMaxWidth()
                )
                FilterChip(
                    selected = hikeConfig.phoneMount == PhoneMount.SHOULDER_STRAP_CAMERA_FORWARD,
                    onClick = { onUpdateHikeConfig { cfg -> cfg.copy(phoneMount = PhoneMount.SHOULDER_STRAP_CAMERA_FORWARD) } },
                    label = { Text("Shoulder Strap (Camera Facing Forward)") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("GPS Polling Interval", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = currentIntervalMs == 1000L, onClick = { onIntervalSelected(1000L) }, label = { Text("1s") })
                FilterChip(selected = currentIntervalMs == 2000L, onClick = { onIntervalSelected(2000L) }, label = { Text("2s") })
                FilterChip(selected = currentIntervalMs == 5000L, onClick = { onIntervalSelected(5000L) }, label = { Text("5s") })
                FilterChip(selected = currentIntervalMs == 10000L, onClick = { onIntervalSelected(10000L) }, label = { Text("10s") })
            }
        }
    }
}

@Composable
private fun AdvancedSettingsTab(
    mapConfig: MapConfig,
    onUpdateMapConfig: ((MapConfig) -> MapConfig) -> Unit,
    hikeConfig: HikeConfig,
    onUpdateHikeConfig: ((HikeConfig) -> HikeConfig) -> Unit,
    onResetDefaults: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Save Telemetry Files (.csv)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Write sensor and EKF log files to storage on stop", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = hikeConfig.saveTelemetryFiles,
                onCheckedChange = { onUpdateHikeConfig { cfg -> cfg.copy(saveTelemetryFiles = it) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Hide Tile Seams (Overdraw)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Overlaps tile boundaries by 1 pixel to hide seams", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = mapConfig.hideOsmTileSeams,
                onCheckedChange = { onUpdateMapConfig { cfg -> cfg.copy(hideOsmTileSeams = it) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Audio Messages Viewport", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Display recent spoken prompts panel on main screen", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = hikeConfig.showAudioMessages,
                onCheckedChange = { onUpdateHikeConfig { cfg -> cfg.copy(showAudioMessages = it) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Telemetry Dashboard Viewport", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Display live EKF state telemetry dashboard", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = mapConfig.showTelemetryViewport,
                onCheckedChange = { onUpdateMapConfig { cfg -> cfg.copy(showTelemetryViewport = it) } }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Button(
            onClick = onResetDefaults,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Reset All Settings to Default", color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

private fun getBreadcrumbSpeed(index: Int, list: List<Breadcrumb>): Double {
    val bc = list[index]
    val ekfSpeed = bc.ekfState?.speedMps?.value ?: 0.0
    if (ekfSpeed > 0.05) return ekfSpeed

    if (index > 0) {
        val prev = list[index - 1]
        val dist = CoordinateUtils.getDistance(prev.location, bc.location)
        val dt = (bc.timestampMs - prev.timestampMs) / 1000.0
        if (dt > 0.1) return (dist / dt)
    }
    if (index < list.size - 1) {
        val next = list[index + 1]
        val dist = CoordinateUtils.getDistance(bc.location, next.location)
        val dt = (next.timestampMs - bc.timestampMs) / 1000.0
        if (dt > 0.1) return (dist / dt)
    }
    return ekfSpeed
}

private fun getBreadcrumbStride(index: Int, list: List<Breadcrumb>): Double {
    val bc = list[index]
    return bc.ekfState?.strideLengthMeters?.value ?: 0.75
}