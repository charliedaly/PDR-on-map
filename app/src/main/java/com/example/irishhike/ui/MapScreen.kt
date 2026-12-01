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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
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
import com.example.irishhike.hike.AppState
import com.example.irishhike.model.Breadcrumb
import com.example.irishhike.model.Leg
import com.example.irishhike.model.Location
import com.example.irishhike.model.Route
import com.example.irishhike.model.Waypoint
import com.example.irishhike.ui.map.MapCamera
import com.example.irishhike.ui.map.MapLayerDrawers
import com.example.irishhike.ui.map.MapLayerDrawers.drawBreadcrumbsLayer
import com.example.irishhike.ui.map.MapLayerDrawers.drawGridlinesLayer
import com.example.irishhike.ui.map.MapLayerDrawers.drawOsmTilesLayer
import com.example.irishhike.ui.map.MapLayerDrawers.drawRouteLegsLayer
import com.example.irishhike.ui.map.MapLayerDrawers.drawStationaryStopsLayer
import com.example.irishhike.ui.map.MapLayerDrawers.drawWaypointsLayer
import com.example.irishhike.ui.map.MetricBounds
import com.example.irishhike.util.CoordinateUtils
import com.example.irishhike.util.OsmTileManager
import com.example.irishhike.util.SunPositionUtils
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun MapScreen(
    route: Route?,
    breadcrumbs: List<Breadcrumb>,
    activeEkfState: EkfState,
    appState: AppState = AppState.EXPLORING_MAP,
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
    onMapCenterChanged: (Location) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isLegView = mapConfig.isLegView
    val show1kmGrid = mapConfig.show1kmGrid
    val show100mGrid = mapConfig.show100mGrid

    val viewportTracker = remember { ViewportTracker() }
    var routeBoundsVersion by remember { mutableIntStateOf(0) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    var canvasWidthPx by remember { mutableFloatStateOf(0f) }
    var canvasHeightPx by remember { mutableFloatStateOf(0f) }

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
    val tileCacheVersion by remember { OsmTileManager.tileCacheVersion }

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

    // Report viewport center metric location when pan/zoom/size changes
    LaunchedEffect(zoomScale, panOffset, canvasWidthPx, canvasHeightPx, viewportTracker.minX, viewportTracker.maxX) {
        if (canvasWidthPx > 0f && canvasHeightPx > 0f) {
            val camera = MapCamera(
                widthPx = canvasWidthPx,
                heightPx = canvasHeightPx,
                zoomScale = zoomScale,
                panOffset = panOffset,
                isLegView = isLegView,
                baseBounds = MetricBounds(
                    minX = viewportTracker.minX,
                    maxX = viewportTracker.maxX,
                    minY = viewportTracker.minY,
                    maxY = viewportTracker.maxY
                )
            )
            val center = camera.toMetricLocation(Offset(canvasWidthPx / 2f, canvasHeightPx / 2f))
            onMapCenterChanged(center)
        }
    }

    // Unified stats calculation via MapLayerDrawers
    val speedAndStrideStats = remember(validBreadcrumbs.size, breadcrumbConfig.colorMode) {
        MapLayerDrawers.computeSpeedAndStrideStats(validBreadcrumbs, breadcrumbConfig.colorMode)
    }

    val minSpeed = speedAndStrideStats[0].toDouble()
    val maxSpeed = speedAndStrideStats[1].toDouble()
    val minStride = speedAndStrideStats[2].toDouble()
    val maxStride = speedAndStrideStats[3].toDouble()

    val mergedStationaryStops = remember(validBreadcrumbs.size, breadcrumbConfig.showStationaryStops) {
        MapLayerDrawers.computeStationaryStops(validBreadcrumbs, breadcrumbConfig.showStationaryStops)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF0A0F1A))
            .onSizeChanged { size ->
                canvasWidthPx = size.width.toFloat()
                canvasHeightPx = size.height.toFloat()
            }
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
            // Subscribes to tile arrival notifications and bounds changes
            val activeTileVersion = tileCacheVersion
            val activeBoundsVersion = routeBoundsVersion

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

            // 1. Draw OSM Offline Background Tiles (with optional 1px overdraw)
            if (mapConfig.showOsmBackground) {
                val allowNetwork = !(mapConfig.offlineDuringHike && isTracking)

                drawOsmTilesLayer(
                    camera = camera,
                    context = context,
                    sharedTilePaint = sharedTilePaint,
                    sharedPolyMatrix = sharedPolyMatrix,
                    sharedSrcPoly = sharedSrcPoly,
                    sharedDstPoly = sharedDstPoly,
                    hideTileSeams = mapConfig.hideOsmTileSeams,
                    allowNetwork = allowNetwork
                )
            }

            // 2. Draw Guaranteed Metric Gridlines (>=2 in one direction, >=1 in the other)
            drawGridlinesLayer(
                camera = camera,
                textMeasurer = textMeasurer,
                show1kmGrid = show1kmGrid,
                show100mGrid = show100mGrid
            )

            // 3. Draw Route Segments
            if (route != null) {
                drawRouteLegsLayer(
                    camera = camera,
                    legs = route.legs,
                    activeLeg = activeLeg,
                    defaultColor = Color(mapConfig.routeLegColor),
                    baseStrokeWidth = mapConfig.routeLegWidthDp
                )
            }

            // 4. Draw Waypoint Markers & Labels (with combined badges for repeat waypoints)
            if (mapConfig.showWaypoints && route != null) {
                drawWaypointsLayer(
                    camera = camera,
                    waypoints = route.waypoints,
                    mapConfig = mapConfig,
                    textMeasurer = textMeasurer,
                    currentTargetWaypoint = currentTargetWaypoint,
                    waypointArrivalTimes = waypointArrivalTimes
                )
            }

            // 5. Draw Breadcrumbs Trail
            if (breadcrumbConfig.showBreadcrumbs && validBreadcrumbs.isNotEmpty()) {
                drawBreadcrumbsLayer(
                    camera = camera,
                    breadcrumbs = validBreadcrumbs,
                    breadcrumbConfig = breadcrumbConfig,
                    minSpeed = minSpeed,
                    maxSpeed = maxSpeed,
                    minStride = minStride,
                    maxStride = maxStride
                )
            }

            // 6. Draw Stationary Rest Stops
            if (breadcrumbConfig.showStationaryStops && mergedStationaryStops.isNotEmpty()) {
                drawStationaryStopsLayer(
                    camera = camera,
                    stops = mergedStationaryStops,
                    textMeasurer = textMeasurer
                )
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
                    Pair(53.3, -7.9)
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

        // --- LOWER RIGHT CORNER: Mode-Aware Action Button & Fit View ---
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
                color = when {
                    isTracking -> Color(0xFFDC2626) // Red square for Stop
                    appState == AppState.ROUTE_SELECTED -> Color(0xFF059669) // Green for Start Hike
                    else -> Color(0xFFEF4444) // Red dot for Record Free Track
                },
                border = BorderStroke(
                    2.dp,
                    if (isTracking) Color.White
                    else if (appState == AppState.ROUTE_SELECTED) Color(0xFF34D399)
                    else Color(0xFF991B1B)
                ),
                shadowElevation = 6.dp,
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isTracking) {
                        Canvas(modifier = Modifier.size(17.dp)) {
                            drawRect(color = Color.White)
                        }
                    } else if (appState == AppState.ROUTE_SELECTED) {
                        Text("▶", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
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
            val tabs = listOf("Map", "Waypoints", "Breadcrumbs", "Audio", "Navigation", "Advanced")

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
                            1 -> WaypointsSettingsTab(mapConfig, onUpdateMapConfig) // <-- New Tab
                            2 -> BreadcrumbsSettingsTab(breadcrumbConfig, onUpdateBreadcrumbConfig)
                            3 -> AudioSettingsTab(hikeConfig, onUpdateHikeConfig)
                            4 -> NavigationSettingsTab(
                                hikeConfig = hikeConfig,
                                onUpdateHikeConfig = onUpdateHikeConfig,
                                currentIntervalMs = mapConfig.gpsPollingIntervalMs,
                                onIntervalSelected = onIntervalSelected
                            )
                            5 -> AdvancedSettingsTab(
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
        color = Color(0xFF0F172A).copy(alpha = 0.94f),
        border = BorderStroke(1.5.dp, if (sunPosition.isAboveHorizon) Color(0xFFFBBF24) else Color(0xFF475569)),
        shadowElevation = 6.dp,
        modifier = modifier.size(76.dp)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(66.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val r = size.width / 2f - 7f

                // Dial rotation: 0° when North-Up; rotates by -legBearing when in Leg View
                val dialRotationDeg = if (isLegView && legBearingDeg != null) -legBearingDeg.toFloat() else 0f

                // 1. Horizon Rim
                drawCircle(color = Color(0xFF1E293B), radius = r, center = Offset(cx, cy))
                drawCircle(
                    color = Color(0xFF334155),
                    radius = r,
                    center = Offset(cx, cy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f)
                )

                // 2. North Pointer on Dial Rim (Points to True North)
                val northRad = Math.toRadians(dialRotationDeg.toDouble())
                val nTipX = cx + (r * sin(northRad)).toFloat()
                val nTipY = cy - (r * cos(northRad)).toFloat()
                val nBaseX = cx + ((r - 5f) * sin(northRad)).toFloat()
                val nBaseY = cy - ((r - 5f) * cos(northRad)).toFloat()
                drawLine(
                    color = Color(0xFF38BDF8),
                    start = Offset(nBaseX, nBaseY),
                    end = Offset(nTipX, nTipY),
                    strokeWidth = 2.5f
                )

                // 3. Draw Southern Arc across the bottom (East -> South -> West)
                // East (Sunrise) is at Azimuth ~90° (Right); West (Sunset) is at Azimuth ~270° (Left)
                val srRad = Math.toRadians(sunPosition.sunriseAzimuthDeg + dialRotationDeg)
                val ssRad = Math.toRadians(sunPosition.sunsetAzimuthDeg + dialRotationDeg)

                // Solar noon sits due South (180° + dialRotation)
                val noonRad = Math.toRadians(180.0 + dialRotationDeg)
                val noonElev = sunPosition.elevationDeg.coerceIn(12.0, 65.0)
                val noonDist = (r * (1.0 - (noonElev / 90.0))).toFloat()

                val srX = cx + (r * sin(srRad)).toFloat()
                val srY = cy - (r * cos(srRad)).toFloat()
                val ssX = cx + (r * sin(ssRad)).toFloat()
                val ssY = cy - (r * cos(ssRad)).toFloat()
                val noonX = cx + (noonDist * sin(noonRad)).toFloat()
                val noonY = cy - (noonDist * cos(noonRad)).toFloat()

                // Dashed Southern trajectory arc
                val arcPath = Path().apply {
                    moveTo(srX, srY)
                    quadraticBezierTo(noonX, noonY, ssX, ssY)
                }
                drawPath(
                    path = arcPath,
                    color = Color(0xFFFBBF24).copy(alpha = 0.35f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 1.8f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
                    )
                )

                // Small start/end tick marks along the horizon
                drawCircle(color = Color(0xFF38BDF8), radius = 2.0f, center = Offset(srX, srY))
                drawCircle(color = Color(0xFFF59E0B), radius = 2.0f, center = Offset(ssX, ssY))

                // 4. Draw the ONLY Sun Icon
                if (sunPosition.isAboveHorizon) {
                    val relativeSunAz = sunPosition.azimuthDeg + dialRotationDeg
                    val sunRad = Math.toRadians(relativeSunAz)

                    // Distance from center: 0 when overhead (zenith), r at the horizon rim (0° elevation)
                    val sunDistance = (r * (1.0 - (sunPosition.elevationDeg / 90.0).coerceIn(0.0, 1.0))).toFloat()
                    val sunX = cx + (sunDistance * sin(sunRad)).toFloat()
                    val sunY = cy - (sunDistance * cos(sunRad)).toFloat()

                    // Faint shadow/ray line connecting sun to hiker
                    drawLine(
                        color = Color(0x33FBBF24),
                        start = Offset(cx, cy),
                        end = Offset(sunX, sunY),
                        strokeWidth = 1.2f
                    )

                    // Sun Corona & Glowing Core
                    val sunRadius = 4.0f
                    drawCircle(color = Color(0x44FBBF24), radius = sunRadius + 3.5f, center = Offset(sunX, sunY))
                    drawCircle(color = Color(0xFFFBBF24), radius = sunRadius, center = Offset(sunX, sunY))
                    drawCircle(color = Color(0xFFFFFBEB), radius = sunRadius * 0.45f, center = Offset(sunX, sunY))

                    // 4 miniature radial rays ☀️
                    for (i in 0 until 4) {
                        val rayAngle = Math.toRadians(i * 45.0)
                        val r1 = sunRadius + 1.2f
                        val r2 = sunRadius + 3.5f
                        drawLine(
                            color = Color(0xFFFBBF24),
                            start = Offset(sunX + (r1 * cos(rayAngle)).toFloat(), sunY + (r1 * sin(rayAngle)).toFloat()),
                            end = Offset(sunX + (r2 * cos(rayAngle)).toFloat(), sunY + (r2 * sin(rayAngle)).toFloat()),
                            strokeWidth = 1.0f
                        )
                    }
                } else {
                    // At night: single subtle moon dot
                    val relativeSunAz = sunPosition.azimuthDeg + dialRotationDeg
                    val moonRad = Math.toRadians(relativeSunAz)
                    val moonX = cx + (r * sin(moonRad)).toFloat()
                    val moonY = cy - (r * cos(moonRad)).toFloat()
                    drawCircle(color = Color(0xFF94A3B8), radius = 2.5f, center = Offset(moonX, moonY))
                }

                // Center Hiker Landmark (subtle white marker)
                drawCircle(color = Color(0x55FFFFFF), radius = 3.5f, center = Offset(cx, cy))
                drawCircle(color = Color.White, radius = 2.0f, center = Offset(cx, cy))
            }

            // --- Labels ---

            // Top: Remaining Daylight Hours
            val topText = if (sunPosition.isAboveHorizon) {
                if (sunPosition.remainingDaylightText.isNotEmpty()) {
                    "☀️ ${sunPosition.remainingDaylightText}"
                } else {
                    "☀️ %.0f°".format(sunPosition.elevationDeg)
                }
            } else {
                "Dusk"
            }

            Text(
                text = topText,
                style = TextStyle(
                    color = if (sunPosition.isAboveHorizon) Color(0xFFFBBF24) else Color(0xFF94A3B8),
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                ),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 3.dp)
            )

            // West (Left): Sunset Time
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
                        .align(Alignment.CenterStart)
                        .padding(start = 2.dp)
                )
            }

            // East (Right): Sunrise Time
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
                        .align(Alignment.CenterEnd)
                        .padding(end = 2.dp)
                )
            }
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
                Text("Adaptive lines with labels (guaranteed >= 2 in one axis, >= 1 in other)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun WaypointsSettingsTab(
    mapConfig: MapConfig,
    onUpdateMapConfig: ((MapConfig) -> MapConfig) -> Unit
) {
    // High-visibility palette suited for topographic hillwalking maps
    val legColorPalette = listOf(
        0xFF38BDF8 to "Cyan",      // Default Sky Blue
        0xFFF43F5E to "Rose",      // High-Vis Pink/Red
        0xFFF97316 to "Orange",    // Safety Orange
        0xFF10B981 to "Emerald",   // Trail Green
        0xFFA855F7 to "Purple",    // Vivid Purple
        0xFFFACC15 to "Yellow"     // Signal Yellow
    )

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                Text("Display names beside route waypoints", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

        // Leg Stroke Width Slider
        Column {
            Text(
                text = "Leg Line Width: %.1f dp".format(mapConfig.routeLegWidthDp),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Slider(
                value = mapConfig.routeLegWidthDp,
                onValueChange = { newWidth -> onUpdateMapConfig { cfg -> cfg.copy(routeLegWidthDp = newWidth) } },
                valueRange = 1.5f..7.0f,
                steps = 10
            )
        }

        // Leg Line Color Palette
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Leg Line Colour",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                legColorPalette.forEach { (colorLong, label) ->
                    val isSelected = mapConfig.routeLegColor == colorLong
                    FilterChip(
                        selected = isSelected,
                        onClick = { onUpdateMapConfig { cfg -> cfg.copy(routeLegColor = colorLong) } },
                        label = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(colorLong),
                                    modifier = Modifier.size(12.dp)
                                ) {}
                                Text(label, fontSize = 11.sp)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Offline Mode During Hike", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Shuts off live internet downloads while hiking to eliminate network hangs and save battery", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = mapConfig.offlineDuringHike,
                onCheckedChange = { onUpdateMapConfig { cfg -> cfg.copy(offlineDuringHike = it) } }
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Max Pre-Download Detail: Zoom %d".format(mapConfig.maxDownloadZoom),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Higher zoom includes smaller tracks and contour lines, but increases download time and storage.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    //13 to "Z13 (~5m)",
                    14 to "Z14 (Std)",
                    15 to "Z15 (High)",
                    16 to "Z16 (V High)",
                    17 to "Z17 (Max)"
                ).forEach { (zoom, label) ->
                    FilterChip(
                        selected = mapConfig.maxDownloadZoom == zoom,
                        onClick = { onUpdateMapConfig { it.copy(maxDownloadZoom = zoom) } },
                        label = { Text(label, fontSize = 10.5.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Max Offline Route Area: %.0f km²".format(mapConfig.maxRouteDownloadAreaSqKm),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Limits corridor downloads. Exceeding this area by 4× drops the detail level by one zoom step.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(25.0, 50.0, 100.0, 200.0).forEach { area ->
                    FilterChip(
                        selected = mapConfig.maxRouteDownloadAreaSqKm == area,
                        onClick = { onUpdateMapConfig { it.copy(maxRouteDownloadAreaSqKm = area) } },
                        label = { Text("%.0f km²".format(area), fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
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