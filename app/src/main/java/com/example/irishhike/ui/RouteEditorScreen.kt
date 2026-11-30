package com.example.irishhike.ui

import android.graphics.Paint
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.irishhike.config.MapConfig
import com.example.irishhike.model.Location
import com.example.irishhike.model.Route
import com.example.irishhike.model.Waypoint
import com.example.irishhike.ui.map.MapCamera
import com.example.irishhike.ui.map.MapLayerDrawers.drawGridlinesLayer
import com.example.irishhike.ui.map.MapLayerDrawers.drawOsmTilesLayer
import com.example.irishhike.ui.map.MetricBounds
import com.example.irishhike.util.CoordinateUtils
import com.example.irishhike.util.RouteReportExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.round

enum class RouteEditorViewMode {
    MAP,
    SPREADSHEET
}

fun toIrishGridRef(x: Double, y: Double, withSpaces: Boolean = false): String {
    val gridLetters = arrayOf(
        arrayOf('A', 'B', 'C', 'D', 'E'),
        arrayOf('F', 'G', 'H', 'J', 'K'),
        arrayOf('L', 'M', 'N', 'O', 'P'),
        arrayOf('Q', 'R', 'S', 'T', 'U'),
        arrayOf('V', 'W', 'X', 'Y', 'Z')
    )
    val col = (x / 100000.0).toInt().coerceIn(0, 4)
    val row = (4 - (y / 100000.0).toInt()).coerceIn(0, 4)
    val letter = gridLetters[row][col]

    val localE = ((x % 100000.0).toInt().let { if (it < 0) it + 100000 else it })
    val localN = ((y % 100000.0).toInt().let { if (it < 0) it + 100000 else it })

    val eastingStr = localE.toString().padStart(5, '0')
    val northingStr = localN.toString().padStart(5, '0')

    return if (withSpaces) "$letter $eastingStr $northingStr" else "$letter$eastingStr$northingStr"
}

private fun csvQuote(text: String): String {
    return "\"${text.replace("\"", "\"\"")}\""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteEditorScreen(
    initialRoute: Route?,
    mapConfig: MapConfig = MapConfig(),
    onSaveRoute: (String, Route) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val routeName = initialRoute?.name ?: "Editable Route"
    val initialWaypoints = remember(initialRoute) {
        if (initialRoute != null && initialRoute.legs.isNotEmpty()) {
            val list = mutableListOf<Waypoint>()
            initialRoute.legs.forEach { leg ->
                if (list.isEmpty() || list.last() != leg.start) {
                    list.add(leg.start)
                }
            }
            list.add(initialRoute.legs.last().target)
            list
        } else if (initialRoute != null && initialRoute.waypoints.isNotEmpty()) {
            initialRoute.waypoints
        } else {
            listOf(
                Waypoint.fromMetric("Start", 112608.0, 83583.0, 150.0)
            )
        }
    }

    var waypoints by remember { mutableStateOf(initialWaypoints) }
    var viewMode by remember { mutableStateOf(RouteEditorViewMode.MAP) }
    var selectedWaypointIndex by remember { mutableStateOf<Int?>(null) }
    var waypointToEditInDialog by remember { mutableStateOf<Pair<Int, Waypoint>?>(null) }
    var showExportMenu by remember { mutableStateOf(false) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var pendingCsvToSave by remember { mutableStateOf<String?>(null) }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { targetUri: Uri? ->
        if (targetUri != null && pendingCsvToSave != null) {
            try {
                context.contentResolver.openOutputStream(targetUri, "wt")?.use { stream ->
                    stream.bufferedWriter().use { writer ->
                        writer.write(pendingCsvToSave!!)
                        writer.flush()
                    }
                }
                Toast.makeText(context, "Saved route file successfully!", Toast.LENGTH_SHORT).show()
                val updatedRoute = Route.createFromWaypoints(routeName, waypoints, sourceUri = targetUri)
                onSaveRoute(pendingCsvToSave!!, updatedRoute)
                onBack()
            } catch (e: Exception) {
                Toast.makeText(context, "Failed saving file: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun handleSave(forceSaveAs: Boolean = false) {
        val newRoute = Route.createFromWaypoints(
            name = routeName,
            rawWaypoints = waypoints,
            sourceUri = initialRoute?.sourceUri
        )

        val header = "name,grid_ref,altitude,description"
        val rows = waypoints.map { wp ->
            "${csvQuote(wp.name)},${toIrishGridRef(wp.x, wp.y)},${wp.altitude.toInt()},${csvQuote(wp.description)}"
        }
        val csv = (listOf(header) + rows).joinToString("\n")

        val sourceUri = initialRoute?.sourceUri
        var directSaveSuccess = false

        if (!forceSaveAs && sourceUri != null) {
            try {
                context.contentResolver.openOutputStream(sourceUri, "wt")?.use { stream ->
                    stream.bufferedWriter().use { writer ->
                        writer.write(csv)
                        writer.flush()
                    }
                }
                directSaveSuccess = true
            } catch (_: Exception) {
                directSaveSuccess = false
            }
        }

        if (directSaveSuccess) {
            Toast.makeText(context, "Saved: $routeName.csv", Toast.LENGTH_SHORT).show()
            onSaveRoute(csv, newRoute)
            onBack()
        } else {
            pendingCsvToSave = csv
            try {
                createDocumentLauncher.launch("$routeName.csv")
            } catch (_: Exception) {
                Toast.makeText(context, "Route saved in app", Toast.LENGTH_SHORT).show()
                onSaveRoute(csv, newRoute)
                onBack()
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Edit Route: $routeName",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1
                        )
                        Text(
                            text = "${waypoints.size} waypoints • Mode: ${viewMode.name}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9FB3C8),
                            fontSize = 11.sp
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Text("←", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { showExportMenu = true }) {
                            Text("🖼️", fontSize = 16.sp)
                        }
                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Export Route Map (Image)") },
                                onClick = {
                                    showExportMenu = false
                                    coroutineScope.launch(Dispatchers.IO) {
                                        val route = Route.createFromWaypoints(routeName, waypoints)
                                        val imgFile = RouteReportExporter.exportRouteMapImage(context, route, mapConfig)
                                        withContext(Dispatchers.Main) {
                                            if (imgFile != null) {
                                                Toast.makeText(context, "Saved Map Image to:\n${imgFile.name}", Toast.LENGTH_LONG).show()
                                            } else {
                                                Toast.makeText(context, "Failed exporting image", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }

                    IconButton(onClick = { handleSave(forceSaveAs = true) }) {
                        Text("💾+", fontSize = 16.sp, color = Color.White)
                    }

                    IconButton(onClick = {
                        viewMode = if (viewMode == RouteEditorViewMode.MAP) {
                            RouteEditorViewMode.SPREADSHEET
                        } else {
                            RouteEditorViewMode.MAP
                        }
                    }) {
                        Text(
                            text = if (viewMode == RouteEditorViewMode.MAP) "📊" else "🗺️",
                            fontSize = 18.sp
                        )
                    }

                    IconButton(onClick = {
                        waypoints = waypoints.reversed()
                    }) {
                        Text("↕", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0F172A),
                    titleContentColor = Color.White
                )
            )
        },
        bottomBar = {
            Surface(
                color = Color(0xFF0F172A),
                border = BorderStroke(1.dp, Color(0xFF1E293B)),
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            viewMode = if (viewMode == RouteEditorViewMode.MAP) {
                                RouteEditorViewMode.SPREADSHEET
                            } else {
                                RouteEditorViewMode.MAP
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF334155))
                    ) {
                        Text(
                            text = if (viewMode == RouteEditorViewMode.MAP) "📊 Spreadsheet" else "🗺️ Map Editor",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Button(
                        onClick = { handleSave(forceSaveAs = false) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
                    ) {
                        Text("💾 Save Route", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Color(0xFF020617))
        ) {
            when (viewMode) {
                RouteEditorViewMode.MAP -> {
                    MapRouteEditor(
                        waypoints = waypoints,
                        mapConfig = mapConfig,
                        selectedWaypointIndex = selectedWaypointIndex,
                        zoomScale = zoomScale,
                        panOffset = panOffset,
                        onZoomPanChange = { newZoom, newPan ->
                            zoomScale = newZoom
                            panOffset = newPan
                        },
                        onWaypointMoved = { index, newX, newY ->
                            val list = waypoints.toMutableList()
                            val cur = list[index]
                            list[index] = Waypoint.fromMetric(cur.name, newX, newY, cur.altitude, cur.description)
                            waypoints = list
                        },
                        onInsertWaypointOnSegment = { segIndex ->
                            val a = waypoints[segIndex]
                            val b = waypoints[segIndex + 1]
                            val midX = (a.x + b.x) / 2.0
                            val midY = (a.y + b.y) / 2.0
                            val midAlt = (a.altitude + b.altitude) / 2.0
                            val newWp = Waypoint.fromMetric("WP ${segIndex + 2}", midX, midY, midAlt)
                            val list = waypoints.toMutableList()
                            list.add(segIndex + 1, newWp)
                            waypoints = list
                            selectedWaypointIndex = segIndex + 1
                        },
                        onPrependWaypoint = { newX, newY, alt ->
                            val newWp = Waypoint.fromMetric("WP 0", newX, newY, alt)
                            val list = waypoints.toMutableList()
                            list.add(0, newWp)
                            waypoints = list
                            selectedWaypointIndex = 0
                        },
                        onAppendWaypoint = { newX, newY, alt ->
                            val newWp = Waypoint.fromMetric("WP ${waypoints.size + 1}", newX, newY, alt)
                            val list = waypoints.toMutableList()
                            list.add(newWp)
                            waypoints = list
                            selectedWaypointIndex = list.lastIndex
                        },
                        onDeleteWaypoint = { index ->
                            if (waypoints.size > 1) {
                                val list = waypoints.toMutableList()
                                list.removeAt(index)
                                waypoints = list
                                selectedWaypointIndex = null
                            }
                        },
                        onSelectWaypoint = { index ->
                            selectedWaypointIndex = if (index >= 0) index else null
                        },
                        onEditWaypoint = { idx, wp ->
                            waypointToEditInDialog = idx to wp
                        }
                    )
                }

                RouteEditorViewMode.SPREADSHEET -> {
                    SpreadsheetRouteEditor(
                        waypoints = waypoints,
                        onWaypointsChange = { waypoints = it },
                        onEditWaypointInDialog = { idx, wp -> waypointToEditInDialog = idx to wp },
                        onInsertWaypointBelow = { idx ->
                            val current = waypoints[idx]
                            val newWp = Waypoint.fromMetric(
                                name = "WP ${waypoints.size + 1}",
                                x = current.x + 50.0,
                                y = current.y + 50.0,
                                altitude = current.altitude
                            )
                            val list = waypoints.toMutableList()
                            list.add(idx + 1, newWp)
                            waypoints = list
                            waypointToEditInDialog = (idx + 1) to newWp
                        }
                    )
                }
            }
        }

        waypointToEditInDialog?.let { (idx, wp) ->
            var editName by remember(wp) { mutableStateOf(wp.name) }
            var editDesc by remember(wp) { mutableStateOf(wp.description) }
            var editGridRef by remember(wp) { mutableStateOf(toIrishGridRef(wp.x, wp.y, withSpaces = false)) }
            var editAlt by remember(wp) { mutableStateOf(wp.altitude.toInt().toString()) }

            AlertDialog(
                onDismissRequest = { waypointToEditInDialog = null },
                title = { Text("Edit Waypoint #${idx + 1}", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = editName,
                            onValueChange = { editName = it },
                            label = { Text("Waypoint Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editDesc,
                            onValueChange = { editDesc = it },
                            label = { Text("Description / Notes") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editGridRef,
                            onValueChange = { editGridRef = it },
                            label = { Text("Irish Grid Ref") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editAlt,
                            onValueChange = { editAlt = it },
                            label = { Text("Altitude (m)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val alt = editAlt.toDoubleOrNull() ?: wp.altitude
                            val cleaned = editGridRef.trim().uppercase()
                            val loc = try {
                                CoordinateUtils.parseGridRefToLocation(cleaned, alt)
                            } catch (_: Exception) {
                                Location(wp.x, wp.y, alt)
                            }

                            val updated = Waypoint.fromMetric(
                                name = editName.ifBlank { wp.name },
                                x = if (loc.x > 0.0) loc.x else wp.x,
                                y = if (loc.y > 0.0) loc.y else wp.y,
                                altitude = alt,
                                description = editDesc
                            )

                            val list = waypoints.toMutableList()
                            list[idx] = updated
                            waypoints = list
                            waypointToEditInDialog = null
                        }
                    ) {
                        Text("Apply", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { waypointToEditInDialog = null }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
fun MapRouteEditor(
    waypoints: List<Waypoint>,
    mapConfig: MapConfig,
    selectedWaypointIndex: Int?,
    zoomScale: Float,
    panOffset: Offset,
    onZoomPanChange: (Float, Offset) -> Unit,
    onWaypointMoved: (Int, Double, Double) -> Unit,
    onInsertWaypointOnSegment: (Int) -> Unit,
    onPrependWaypoint: (Double, Double, Double) -> Unit,
    onAppendWaypoint: (Double, Double, Double) -> Unit,
    onDeleteWaypoint: (Int) -> Unit,
    onSelectWaypoint: (Int) -> Unit,
    onEditWaypoint: (Int, Waypoint) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    val textMeasurer = androidx.compose.ui.text.rememberTextMeasurer()

    val sharedTilePaint = remember {
        Paint().apply {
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

    val textPaint = remember {
        Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 28f
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
            isFakeBoldText = true
        }
    }
    val plusTextPaint = remember {
        Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 28f
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
            isFakeBoldText = true
        }
    }

    var frozenBounds by remember { mutableStateOf<MetricBounds?>(null) }

    if (draggingIndex == null) {
        if (waypoints.isEmpty()) {
            frozenBounds = MetricBounds(20000.0, 360000.0, 20000.0, 450000.0)
        } else if (waypoints.size == 1) {
            val wp = waypoints[0]
            val regionalSpan = 25000.0
            frozenBounds = MetricBounds(
                minX = (wp.x - regionalSpan).coerceAtLeast(0.0),
                maxX = (wp.x + regionalSpan).coerceAtMost(400000.0),
                minY = (wp.y - regionalSpan).coerceAtLeast(0.0),
                maxY = (wp.y + regionalSpan).coerceAtMost(500000.0)
            )
        } else {
            var minX = Double.MAX_VALUE
            var maxX = -Double.MAX_VALUE
            var minY = Double.MAX_VALUE
            var maxY = -Double.MAX_VALUE
            waypoints.forEach { wp ->
                if (wp.x < minX) minX = wp.x
                if (wp.x > maxX) maxX = wp.x
                if (wp.y < minY) minY = wp.y
                if (wp.y > maxY) maxY = wp.y
            }
            val padding = maxOf(800.0, maxOf(maxX - minX, maxY - minY) * 0.20)
            frozenBounds = MetricBounds(
                minX = minX - padding,
                maxX = maxX + padding,
                minY = minY - padding,
                maxY = maxY + padding
            )
        }
    }

    val bounds = frozenBounds ?: MetricBounds(0.0, 1000.0, 0.0, 1000.0)

    val currentWaypoints by rememberUpdatedState(waypoints)
    val currentZoomScale by rememberUpdatedState(zoomScale)
    val currentPanOffset by rememberUpdatedState(panOffset)
    val currentBounds by rememberUpdatedState(bounds)

    val isLoop = currentWaypoints.size >= 3 &&
            currentWaypoints.first().distanceTo(currentWaypoints.last()) < 25.0

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        var touchedWaypointIdx: Int? = null
                        var touchedPlusIdx: Int? = null
                        var touchedStartPlus = false
                        var touchedEndPlus = false
                        var downPos = Offset.Zero
                        var hasMoved = false

                        var dragStartWpMetric = Location(0.0, 0.0)
                        var dragStartPointerPos = Offset.Zero

                        while (true) {
                            val event = awaitPointerEvent()
                            val activePointers = event.changes.filter { it.pressed }

                            val camera = MapCamera(
                                widthPx = size.width.toFloat(),
                                heightPx = size.height.toFloat(),
                                zoomScale = currentZoomScale,
                                panOffset = currentPanOffset,
                                isLegView = false,
                                baseBounds = currentBounds
                            )

                            val extDistPx = (camera.widthPx * 0.12f).coerceIn(65f, 130f)
                            var pStartPlus = Offset.Zero
                            var pEndPlus = Offset.Zero
                            var canExtendStart = false
                            var canExtendEnd = false

                            if (currentWaypoints.size == 1) {
                                val p0 = camera.toScreenOffset(currentWaypoints[0].x, currentWaypoints[0].y)
                                pStartPlus = Offset(p0.x - extDistPx, p0.y)
                                pEndPlus = Offset(p0.x + extDistPx, p0.y)
                                canExtendStart = true
                                canExtendEnd = true
                            } else if (!isLoop && currentWaypoints.size >= 2) {
                                val p0 = camera.toScreenOffset(currentWaypoints[0].x, currentWaypoints[0].y)
                                val p1 = camera.toScreenOffset(currentWaypoints[1].x, currentWaypoints[1].y)
                                val dStart = p0 - p1
                                val dStartLen = dStart.getDistance().coerceAtLeast(1f)
                                pStartPlus = p0 + (dStart / dStartLen) * extDistPx
                                canExtendStart = true

                                val pLast = camera.toScreenOffset(currentWaypoints.last().x, currentWaypoints.last().y)
                                val pPrev = camera.toScreenOffset(currentWaypoints[currentWaypoints.size - 2].x, currentWaypoints[currentWaypoints.size - 2].y)
                                val dEnd = pLast - pPrev
                                val dEndLen = dEnd.getDistance().coerceAtLeast(1f)
                                pEndPlus = pLast + (dEnd / dEndLen) * extDistPx
                                canExtendEnd = true
                            }

                            if (activePointers.isEmpty()) {
                                if (!hasMoved) {
                                    when {
                                        touchedWaypointIdx != null -> onSelectWaypoint(touchedWaypointIdx)
                                        touchedStartPlus -> {
                                            val loc = camera.toMetricLocation(pStartPlus)
                                            onPrependWaypoint(loc.x, loc.y, currentWaypoints[0].altitude)
                                        }
                                        touchedEndPlus -> {
                                            val loc = camera.toMetricLocation(pEndPlus)
                                            onAppendWaypoint(loc.x, loc.y, currentWaypoints.last().altitude)
                                        }
                                        touchedPlusIdx != null -> onInsertWaypointOnSegment(touchedPlusIdx)
                                        else -> onSelectWaypoint(-1)
                                    }
                                }
                                touchedWaypointIdx = null
                                touchedPlusIdx = null
                                touchedStartPlus = false
                                touchedEndPlus = false
                                draggingIndex = null
                                hasMoved = false
                            } else if (activePointers.size == 1) {
                                val pointer = activePointers[0]
                                val isDown = event.changes.any { !it.previousPressed && it.pressed }

                                if (isDown) {
                                    downPos = pointer.position
                                    hasMoved = false
                                    touchedWaypointIdx = null
                                    touchedPlusIdx = null
                                    touchedStartPlus = false
                                    touchedEndPlus = false

                                    for (i in currentWaypoints.indices.reversed()) {
                                        val p = camera.toScreenOffset(currentWaypoints[i].x, currentWaypoints[i].y)
                                        if (hypot((pointer.position.x - p.x).toDouble(), (pointer.position.y - p.y).toDouble()) <= 44.0) {
                                            touchedWaypointIdx = i
                                            draggingIndex = i
                                            dragStartWpMetric = Location(currentWaypoints[i].x, currentWaypoints[i].y)
                                            dragStartPointerPos = pointer.position
                                            break
                                        }
                                    }

                                    if (touchedWaypointIdx == null && canExtendStart) {
                                        if (hypot((pointer.position.x - pStartPlus.x).toDouble(), (pointer.position.y - pStartPlus.y).toDouble()) <= 40.0) {
                                            touchedStartPlus = true
                                        }
                                    }

                                    if (touchedWaypointIdx == null && !touchedStartPlus && canExtendEnd) {
                                        if (hypot((pointer.position.x - pEndPlus.x).toDouble(), (pointer.position.y - pEndPlus.y).toDouble()) <= 40.0) {
                                            touchedEndPlus = true
                                        }
                                    }

                                    if (touchedWaypointIdx == null && !touchedStartPlus && !touchedEndPlus) {
                                        for (i in 0 until currentWaypoints.size - 1) {
                                            val p1 = camera.toScreenOffset(currentWaypoints[i].x, currentWaypoints[i].y)
                                            val p2 = camera.toScreenOffset(currentWaypoints[i + 1].x, currentWaypoints[i + 1].y)
                                            val mid = Offset((p1.x + p2.x) / 2f, (p1.y + p2.y) / 2f)
                                            if (hypot((pointer.position.x - mid.x).toDouble(), (pointer.position.y - mid.y).toDouble()) <= 38.0) {
                                                touchedPlusIdx = i
                                                break
                                            }
                                        }
                                    }
                                } else {
                                    val delta = pointer.position - pointer.previousPosition
                                    if (!hasMoved && (pointer.position - downPos).getDistance() > 10f) {
                                        hasMoved = true
                                    }

                                    if (hasMoved) {
                                        if (touchedWaypointIdx != null && touchedWaypointIdx in currentWaypoints.indices) {
                                            val dragDeltaScreen = pointer.position - dragStartPointerPos
                                            val deltaXMetric = dragDeltaScreen.x / camera.currentScale
                                            val deltaYMetric = -dragDeltaScreen.y / camera.currentScale
                                            onWaypointMoved(
                                                touchedWaypointIdx,
                                                round(dragStartWpMetric.x + deltaXMetric),
                                                round(dragStartWpMetric.y + deltaYMetric)
                                            )
                                        } else {
                                            onZoomPanChange(currentZoomScale, currentPanOffset + delta)
                                        }
                                        pointer.consume()
                                    }
                                }
                            } else if (activePointers.size >= 2) {
                                hasMoved = true
                                touchedWaypointIdx = null
                                touchedPlusIdx = null
                                touchedStartPlus = false
                                touchedEndPlus = false
                                draggingIndex = null

                                val p1 = activePointers[0]
                                val p2 = activePointers[1]

                                val currCentroid = (p1.position + p2.position) / 2f
                                val prevCentroid = (p1.previousPosition + p2.previousPosition) / 2f
                                val panDelta = currCentroid - prevCentroid

                                val currDist = (p1.position - p2.position).getDistance()
                                val prevDist = (p1.previousPosition - p2.previousPosition).getDistance()

                                if (prevDist > 10f) {
                                    val zoomRatio = currDist / prevDist
                                    val newZoom = (currentZoomScale * zoomRatio).coerceIn(0.01f, 100.0f)
                                    val effectiveZoom = newZoom / currentZoomScale

                                    val screenCenter = Offset(size.width / 2f, size.height / 2f)
                                    val f = currCentroid - screenCenter
                                    val newPan = f + panDelta - (f - currentPanOffset) * effectiveZoom

                                    onZoomPanChange(newZoom, newPan)
                                } else {
                                    onZoomPanChange(currentZoomScale, currentPanOffset + panDelta)
                                }

                                p1.consume()
                                p2.consume()
                            }
                        }
                    }
                }
        ) {
            val camera = MapCamera(
                widthPx = size.width,
                heightPx = size.height,
                zoomScale = zoomScale,
                panOffset = panOffset,
                isLegView = false,
                baseBounds = bounds
            )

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

            drawGridlinesLayer(
                camera = camera,
                textMeasurer = textMeasurer,
                show1kmGrid = mapConfig.show1kmGrid,
                show100mGrid = mapConfig.show100mGrid
            )

            val extDistPx = (camera.widthPx * 0.12f).coerceIn(65f, 130f)

            // Draw Route Segments
            for (i in 0 until waypoints.size - 1) {
                val p1 = camera.toScreenOffset(waypoints[i].x, waypoints[i].y)
                val p2 = camera.toScreenOffset(waypoints[i + 1].x, waypoints[i + 1].y)

                drawLine(
                    color = Color(0xFF0F172A).copy(alpha = 0.85f),
                    start = p1,
                    end = p2,
                    strokeWidth = 12f
                )

                drawLine(
                    color = Color(0xFF10B981),
                    start = p1,
                    end = p2,
                    strokeWidth = 6f
                )

                val mid = Offset((p1.x + p2.x) / 2f, (p1.y + p2.y) / 2f)
                drawCircle(color = Color(0xFF0F172A), radius = 24f, center = mid)
                drawCircle(color = Color.White, radius = 20f, center = mid)
                drawCircle(color = Color(0xFF059669), radius = 17f, center = mid)

                drawContext.canvas.nativeCanvas.drawText("+", mid.x, mid.y + 10f, plusTextPaint)
            }

            // Draw End Extension '+' nodes
            if (waypoints.size == 1) {
                val p0 = camera.toScreenOffset(waypoints[0].x, waypoints[0].y)
                val pLeft = Offset(p0.x - extDistPx, p0.y)
                val pRight = Offset(p0.x + extDistPx, p0.y)

                drawLine(Color(0xFF10B981).copy(alpha = 0.7f), p0, pLeft, 4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f))
                drawCircle(Color(0xFF0F172A), 22f, pLeft)
                drawCircle(Color.White, 19f, pLeft)
                drawCircle(Color(0xFF059669), 16f, pLeft)
                drawContext.canvas.nativeCanvas.drawText("+", pLeft.x, pLeft.y + 9f, plusTextPaint)

                drawLine(Color(0xFF10B981).copy(alpha = 0.7f), p0, pRight, 4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f))
                drawCircle(Color(0xFF0F172A), 22f, pRight)
                drawCircle(Color.White, 19f, pRight)
                drawCircle(Color(0xFF059669), 16f, pRight)
                drawContext.canvas.nativeCanvas.drawText("+", pRight.x, pRight.y + 9f, plusTextPaint)
            } else if (!isLoop && waypoints.size >= 2) {
                val p0 = camera.toScreenOffset(waypoints[0].x, waypoints[0].y)
                val p1 = camera.toScreenOffset(waypoints[1].x, waypoints[1].y)
                val dStart = p0 - p1
                val dStartLen = dStart.getDistance().coerceAtLeast(1f)
                val pStartPlus = p0 + (dStart / dStartLen) * extDistPx

                drawLine(Color(0xFF10B981).copy(alpha = 0.7f), p0, pStartPlus, 4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f))
                drawCircle(Color(0xFF0F172A), 22f, pStartPlus)
                drawCircle(Color.White, 19f, pStartPlus)
                drawCircle(Color(0xFF059669), 16f, pStartPlus)
                drawContext.canvas.nativeCanvas.drawText("+", pStartPlus.x, pStartPlus.y + 9f, plusTextPaint)

                val pLast = camera.toScreenOffset(waypoints.last().x, waypoints.last().y)
                val pPrev = camera.toScreenOffset(waypoints[waypoints.size - 2].x, waypoints[waypoints.size - 2].y)
                val dEnd = pLast - pPrev
                val dEndLen = dEnd.getDistance().coerceAtLeast(1f)
                val pEndPlus = pLast + (dEnd / dEndLen) * extDistPx

                drawLine(Color(0xFF10B981).copy(alpha = 0.7f), pLast, pEndPlus, 4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f))
                drawCircle(Color(0xFF0F172A), 22f, pEndPlus)
                drawCircle(Color.White, 19f, pEndPlus)
                drawCircle(Color(0xFF059669), 16f, pEndPlus)
                drawContext.canvas.nativeCanvas.drawText("+", pEndPlus.x, pEndPlus.y + 9f, plusTextPaint)
            }

            // Draw Waypoint Markers
            waypoints.forEachIndexed { index, wp ->
                val pos = camera.toScreenOffset(wp.x, wp.y)
                val isSelected = selectedWaypointIndex == index
                val isDragging = draggingIndex == index
                val isStart = index == 0
                val isEnd = index == waypoints.size - 1

                val color = when {
                    isStart -> Color(0xFF10B981)
                    isEnd -> Color(0xFFEF4444)
                    isSelected -> Color(0xFF0284C7)
                    else -> Color(0xFF38BDF8)
                }

                if (isSelected || isDragging) {
                    drawCircle(color = Color(0xFF38BDF8).copy(alpha = 0.35f), radius = 42f, center = pos)
                    drawCircle(color = Color(0xFF38BDF8), radius = 34f, center = pos, style = Stroke(width = 3f))
                }

                drawCircle(color = Color(0xFF0F172A), radius = 26f, center = pos)
                drawCircle(color = color, radius = 22f, center = pos)

                drawContext.canvas.nativeCanvas.drawText("${index + 1}", pos.x, pos.y + 9f, textPaint)
            }
        }

        // Floating Zoom Controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = Color(0xFF1E293B).copy(alpha = 0.92f),
                border = BorderStroke(1.dp, Color(0xFF475569)),
                modifier = Modifier.size(46.dp)
            ) {
                IconButton(onClick = {
                    val newZoom = (zoomScale * 1.4f).coerceAtMost(100.0f)
                    onZoomPanChange(newZoom, panOffset)
                }) {
                    Text("+", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }

            Surface(
                shape = CircleShape,
                color = Color(0xFF1E293B).copy(alpha = 0.92f),
                border = BorderStroke(1.dp, Color(0xFF475569)),
                modifier = Modifier.size(46.dp)
            ) {
                IconButton(onClick = {
                    val newZoom = (zoomScale / 1.4f).coerceAtLeast(0.01f)
                    onZoomPanChange(newZoom, panOffset)
                }) {
                    Text("-", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color(0xFF0F172A).copy(alpha = 0.92f),
                border = BorderStroke(1.dp, Color(0xFF334155)),
                modifier = Modifier
                    .width(46.dp)
                    .height(30.dp)
            ) {
                IconButton(onClick = {
                    onZoomPanChange(1.0f, Offset.Zero)
                }) {
                    Text("Fit", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF38BDF8))
                }
            }
        }

        // Selected Waypoint Info / Edit & Delete Card (Map View)
        if (selectedWaypointIndex != null && selectedWaypointIndex in waypoints.indices) {
            val wp = waypoints[selectedWaypointIndex]
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color(0xFF0F172A).copy(alpha = 0.95f),
                border = BorderStroke(1.dp, Color(0xFF334155)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${selectedWaypointIndex + 1}. ${wp.name}",
                        color = Color(0xFF38BDF8),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "(%.0fm)".format(wp.altitude),
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                    Text(
                        text = toIrishGridRef(wp.x, wp.y, withSpaces = false),
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )

                    // Edit button directly on map view
                    IconButton(
                        onClick = { onEditWaypoint(selectedWaypointIndex, wp) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Text("✎", color = Color(0xFFFFB300), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }

                    if (waypoints.size > 1) {
                        IconButton(
                            onClick = { onDeleteWaypoint(selectedWaypointIndex) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Text("🗑", color = Color(0xFFFF5252), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SpreadsheetRouteEditor(
    waypoints: List<Waypoint>,
    onWaypointsChange: (List<Waypoint>) -> Unit,
    onEditWaypointInDialog: (Int, Waypoint) -> Unit,
    onInsertWaypointBelow: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        // Table Header
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = Color(0xFF1E293B),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Name", style = MaterialTheme.typography.labelSmall, color = Color(0xFF9FB3C8), modifier = Modifier.weight(1.0f))
                Text("Grid Ref", style = MaterialTheme.typography.labelSmall, color = Color(0xFF9FB3C8), modifier = Modifier.width(80.dp))
                Text("Alt", style = MaterialTheme.typography.labelSmall, color = Color(0xFF9FB3C8), modifier = Modifier.width(38.dp))
                Text("Actions", style = MaterialTheme.typography.labelSmall, color = Color(0xFF9FB3C8), modifier = Modifier.width(165.dp))
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.0f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            itemsIndexed(waypoints) { index, wp ->
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (index % 2 == 0) Color(0xFF131D31) else Color(0xFF0F172A),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditWaypointInDialog(index, wp) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${index + 1}. ${wp.name}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1.0f)
                        )

                        Text(
                            text = toIrishGridRef(wp.x, wp.y, withSpaces = false),
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF38BDF8),
                            maxLines = 1,
                            modifier = Modifier.width(80.dp)
                        )

                        Text(
                            text = "%.0fm".format(wp.altitude),
                            fontSize = 10.5.sp,
                            color = Color(0xFF94A3B8),
                            maxLines = 1,
                            modifier = Modifier.width(38.dp)
                        )

                        // Action Buttons: widened & spaced with clear separation between Edit and Add
                        Row(
                            modifier = Modifier.width(165.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { onEditWaypointInDialog(index, wp) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Text("✎", color = Color(0xFFFFB300), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }

                            Spacer(modifier = Modifier.width(2.dp))

                            IconButton(
                                onClick = { onInsertWaypointBelow(index) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Text("+", color = Color(0xFF10B981), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }

                            Spacer(modifier = Modifier.width(2.dp))

                            IconButton(
                                onClick = {
                                    if (index > 0) {
                                        val list = waypoints.toMutableList()
                                        val item = list.removeAt(index)
                                        list.add(index - 1, item)
                                        onWaypointsChange(list)
                                    }
                                },
                                enabled = index > 0,
                                modifier = Modifier.size(26.dp)
                            ) {
                                Text("↑", color = if (index > 0) Color.White else Color.DarkGray, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }

                            IconButton(
                                onClick = {
                                    if (index < waypoints.size - 1) {
                                        val list = waypoints.toMutableList()
                                        val item = list.removeAt(index)
                                        list.add(index + 1, item)
                                        onWaypointsChange(list)
                                    }
                                },
                                enabled = index < waypoints.size - 1,
                                modifier = Modifier.size(26.dp)
                            ) {
                                Text("↓", color = if (index < waypoints.size - 1) Color.White else Color.DarkGray, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }

                            IconButton(
                                onClick = {
                                    if (waypoints.size > 1) {
                                        val list = waypoints.toMutableList()
                                        list.removeAt(index)
                                        onWaypointsChange(list)
                                    }
                                },
                                enabled = waypoints.size > 1,
                                modifier = Modifier.size(26.dp)
                            ) {
                                Text("🗑", color = if (waypoints.size > 1) Color(0xFFFF5252) else Color.DarkGray, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}