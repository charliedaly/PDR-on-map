package com.example.irishhike

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.irishhike.hike.AppState
import com.example.irishhike.model.Location
import com.example.irishhike.repository.HikeRepository
import com.example.irishhike.ui.ControlPanel
import com.example.irishhike.ui.FreeTrackInfoBar
import com.example.irishhike.ui.HikeNavigationPanel
import com.example.irishhike.ui.HikeViewModel
import com.example.irishhike.ui.MapScreen
import com.example.irishhike.ui.NavigationMessagePanel
import com.example.irishhike.ui.NewRouteSetupDialog
import com.example.irishhike.ui.RouteEditorScreen
import com.example.irishhike.ui.TelemetryDashboard
import com.example.irishhike.ui.WaypointViewScreen
import com.example.irishhike.ui.theme.PDRWithEKFTestTheme
import com.example.irishhike.util.RouteReportExporter
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val viewModel: HikeViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineLocationGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
        if (fineLocationGranted) {
            checkBackgroundLocationAndStart()
        } else {
            Toast.makeText(this, "Location permission required for PDR tracking", Toast.LENGTH_LONG).show()
        }
    }

    private val backgroundLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        checkBatteryOptimizationAndStart()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        HikeRepository.initPreferences(this)

        setContent {
            PDRWithEKFTestTheme {
                MainDiagnosticScreen(
                    viewModel = viewModel,
                    onLoadRouteUri = { uri ->
                        viewModel.loadRouteFromUri(this, uri)
                    },
                    onLoadTelemetryTrackUri = { uri ->
                        viewModel.loadTelemetryTrackFromUri(this, uri)
                    },
                    onRequestPermissionsAndStart = {
                        checkAndRequestPermissions()
                    },
                    onStopTracking = {
                        viewModel.stopTracking(this)
                    }
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                HikeRepository.advanceToNextLeg()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                HikeRepository.announceBearingAndDistance()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                HikeRepository.goToPreviousLeg()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun checkAndRequestPermissions() {
        val permissionsToRequest = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val missingPermissions = permissionsToRequest.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missingPermissions.isEmpty()) {
            checkBackgroundLocationAndStart()
        } else {
            permissionLauncher.launch(missingPermissions.toTypedArray())
        }
    }

    private fun checkBackgroundLocationAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val backgroundGranted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

            if (!backgroundGranted) {
                backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                return
            }
        }
        checkBatteryOptimizationAndStart()
    }

    @SuppressLint("BatteryLife")
    private fun checkBatteryOptimizationAndStart() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!powerManager.isIgnoringBatteryOptimizations(packageName)) {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (e: Exception) {
                try {
                    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    startActivity(intent)
                } catch (e2: Exception) {
                    e2.printStackTrace()
                }
            }
        }
        viewModel.startTracking(this)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainDiagnosticScreen(
    viewModel: HikeViewModel,
    onLoadRouteUri: (Uri) -> Unit,
    onLoadTelemetryTrackUri: (Uri) -> Unit,
    onRequestPermissionsAndStart: () -> Unit,
    onStopTracking: () -> Unit
) {
    val appState by viewModel.appState.collectAsState()
    val ekfState by viewModel.ekfState.collectAsState()
    val isTracking by viewModel.isTracking.collectAsState()
    val breadcrumbs by viewModel.breadcrumbs.collectAsState()
    val activeRoute by viewModel.activeRoute.collectAsState()
    val currentTargetWaypoint by viewModel.currentTargetWaypoint.collectAsState()
    val mapConfig by viewModel.mapConfig.collectAsState()
    val breadcrumbConfig by viewModel.breadcrumbConfig.collectAsState()
    val hikeConfig by viewModel.hikeConfig.collectAsState()
    val activeLeg by viewModel.activeLeg.collectAsState()
    val currentLegIndex by viewModel.currentLegIndex.collectAsState()
    val navigationMessages by viewModel.navigationMessages.collectAsState()
    val relativeBearingCorrection by viewModel.relativeBearingCorrection.collectAsState()
    val waypointArrivalTimes by viewModel.waypointArrivalTimes.collectAsState()
    val currentMapCenter by viewModel.currentMapCenter.collectAsState()

    val isPlaybackPlaying by viewModel.isPlaybackPlaying.collectAsState()
    val isPlaybackPaused by viewModel.isPlaybackPaused.collectAsState()
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val playbackProgress by viewModel.playbackProgress.collectAsState()
    val playbackEvents by viewModel.playbackEvents.collectAsState()

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var showWaypointView by remember { mutableStateOf(false) }
    var showSaveBreadcrumbsDialog by remember { mutableStateOf(false) }
    var showMainMenu by remember { mutableStateOf(false) }
    var showNewRouteDialog by remember { mutableStateOf(false) }

    var lastKnownGpsLocation by remember { mutableStateOf<android.location.Location?>(null) }
    val fusedLocationClient = remember { LocationServices.getFusedLocationProviderClient(context) }

    LaunchedEffect(showNewRouteDialog) {
        if (showNewRouteDialog) {
            try {
                fusedLocationClient.lastLocation.addOnSuccessListener { loc ->
                    if (loc != null) {
                        lastKnownGpsLocation = loc
                    }
                }
            } catch (_: SecurityException) {}
        }
    }

    LaunchedEffect(navigationMessages) {
        if (navigationMessages.any { it.text.contains("Hike completed", ignoreCase = true) }) {
            if (breadcrumbs.isNotEmpty()) {
                showSaveBreadcrumbsDialog = true
            }
        }
    }

    val routePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { onLoadRouteUri(it) }
    }

    val trackPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { onLoadTelemetryTrackUri(it) }
    }

    if (showWaypointView) {
        WaypointViewScreen(
            route = activeRoute,
            currentLegIndex = currentLegIndex,
            activeLeg = activeLeg,
            hikeConfig = hikeConfig,
            waypointArrivalTimes = waypointArrivalTimes,
            onEditRoute = {
                showWaypointView = false
                viewModel.setEditingRoute(true)
            },
            onExportPdf = {
                activeRoute?.let { route ->
                    coroutineScope.launch(Dispatchers.IO) {
                        val pdfFile = RouteReportExporter.exportRouteCardPdf(context, route, hikeConfig, mapConfig)
                        withContext(Dispatchers.Main) {
                            if (pdfFile != null) {
                                Toast.makeText(context, "Saved Route Card to:\n${pdfFile.name}", Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(context, "Failed exporting PDF", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            },
            onBack = { showWaypointView = false }
        )
    } else if (appState == AppState.EDITING_ROUTE) {
        RouteEditorScreen(
            initialRoute = activeRoute,
            mapConfig = mapConfig,
            onSaveRoute = { _, newRoute ->
                viewModel.saveEditedRoute(context, activeRoute?.name ?: "Edited Route", route = newRoute)
            },
            onBack = {
                viewModel.setEditingRoute(false)
            }
        )
    } else {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            when (appState) {
                                AppState.EXPLORING_MAP -> {
                                    Text(
                                        text = "Irish Hike Navigation",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Exploring Map",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    )
                                }
                                AppState.ROUTE_SELECTED -> {
                                    val route = activeRoute!!
                                    val lengthKm = route.totalLengthMeters / 1000.0
                                    val ascentM = route.totalAscentMeters
                                    val estTime = route.formattedEstimatedTime(
                                        paceMinPerKm = hikeConfig.paceMinPerKm,
                                        ascentMinPer10m = hikeConfig.ascentMinPer10m
                                    )

                                    Text(
                                        text = route.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "%.1f km • ▲ %.0fm • ⏱ %s • Tap ▶ to Start".format(lengthKm, ascentM, estTime),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF34D399),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }
                                AppState.ACTIVE_HIKE -> {
                                    val route = activeRoute!!
                                    Text(
                                        text = route.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "Active Hike • Leg ${currentLegIndex + 1} of ${route.numLegs}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFFFD700)
                                    )
                                }
                                AppState.RECORDING_TRACK -> {
                                    Text(
                                        text = "Free Track Recording",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Recording without route guidance",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFEF4444)
                                    )
                                }
                                AppState.PLAYING_BACK -> {
                                    Text(
                                        text = "Track Playback",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${playbackProgress.currentIndex} / ${playbackProgress.totalEvents} events",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF38BDF8)
                                    )
                                }
                                AppState.EDITING_ROUTE -> {}
                            }
                        }
                    },
                    navigationIcon = {
                        Box {
                            IconButton(onClick = { showMainMenu = true }) {
                                Text("≡", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                            }
                            DropdownMenu(
                                expanded = showMainMenu,
                                onDismissRequest = { showMainMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Load Route (CSV / GPX)") },
                                    onClick = {
                                        showMainMenu = false
                                        routePickerLauncher.launch("*/*")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Create Route") },
                                    onClick = {
                                        showMainMenu = false
                                        showNewRouteDialog = true
                                    }
                                )
                                if (activeRoute != null) {
                                    DropdownMenuItem(
                                        text = { Text("Clear Active Route") },
                                        onClick = {
                                            showMainMenu = false
                                            viewModel.clearActiveRoute()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Load Track (Playback)") },
                                    onClick = {
                                        showMainMenu = false
                                        trackPickerLauncher.launch("*/*")
                                    }
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // State-driven top navigation panel
                when (appState) {
                    AppState.ROUTE_SELECTED, AppState.ACTIVE_HIKE -> {
                        HikeNavigationPanel(
                            activeRoute = activeRoute,
                            activeLeg = activeLeg,
                            activeEkfState = ekfState,
                            currentLegIndex = currentLegIndex,
                            onPrevLeg = { viewModel.goToPreviousLeg() },
                            onNextLeg = { viewModel.goToNextLeg() },
                            onOpenWaypointView = { showWaypointView = true }
                        )
                    }
                    AppState.RECORDING_TRACK -> {
                        FreeTrackInfoBar(
                            activeEkfState = ekfState,
                            breadcrumbs = breadcrumbs
                        )
                    }
                    AppState.EXPLORING_MAP, AppState.PLAYING_BACK, AppState.EDITING_ROUTE -> {
                        // Hidden to maximize map visibility
                    }
                }

                if (mapConfig.showTelemetryViewport) {
                    TelemetryDashboard(ekfState = ekfState)
                }

                if (hikeConfig.showAudioMessages && appState == AppState.ACTIVE_HIKE) {
                    NavigationMessagePanel(messages = navigationMessages)
                }

                MapScreen(
                    route = activeRoute,
                    breadcrumbs = breadcrumbs,
                    activeEkfState = ekfState,
                    appState = appState,
                    isTracking = isTracking,
                    isPlaybackActive = (isPlaybackPlaying || isPlaybackPaused),
                    playbackTimestampMs = playbackProgress.currentTimestampMs,
                    onToggleTracking = {
                        if (isTracking) {
                            onStopTracking()
                            if (breadcrumbs.isNotEmpty()) {
                                showSaveBreadcrumbsDialog = true
                            }
                        } else {
                            onRequestPermissionsAndStart()
                        }
                    },
                    currentTargetWaypoint = currentTargetWaypoint,
                    mapConfig = mapConfig,
                    breadcrumbConfig = breadcrumbConfig,
                    hikeConfig = hikeConfig,
                    activeLeg = activeLeg,
                    relativeBearingCorrection = relativeBearingCorrection,
                    waypointArrivalTimes = waypointArrivalTimes,
                    onUpdateMapConfig = { viewModel.updateMapConfig(it) },
                    onUpdateBreadcrumbConfig = { viewModel.updateBreadcrumbConfig(it) },
                    onUpdateHikeConfig = { viewModel.updateHikeConfig(it) },
                    onResetDefaults = {
                        viewModel.resetAllSettings(context)
                        Toast.makeText(context, "Settings reset to defaults", Toast.LENGTH_SHORT).show()
                    },
                    onIntervalSelected = { intervalMs -> viewModel.setGpsPollingInterval(context, intervalMs) },
                    onLoadTelemetryTrack = { trackPickerLauncher.launch("*/*") },
                    onMapCenterChanged = { loc -> viewModel.setMapCenter(loc) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )

                if (playbackEvents.isNotEmpty() && appState == AppState.PLAYING_BACK) {
                    ControlPanel(
                        isPlaybackPlaying = isPlaybackPlaying,
                        isPlaybackPaused = isPlaybackPaused,
                        playbackSpeed = playbackSpeed,
                        playbackCurrentIndex = playbackProgress.currentIndex,
                        playbackTotalEvents = playbackProgress.totalEvents,
                        onPlayPlayback = { viewModel.startPlayback() },
                        onPausePlayback = { viewModel.pausePlayback() },
                        onStopPlayback = { viewModel.stopPlayback() },
                        onStepBackPlayback = { viewModel.stepBackPlayback() },
                        onStepForwardPlayback = { viewModel.stepForwardPlayback() },
                        onSpeedSelected = { speed -> viewModel.setPlaybackSpeed(speed) },
                        onClosePlayback = { viewModel.clearPlayback() },
                        onExportTrackImage = {
                            coroutineScope.launch(Dispatchers.IO) {
                                val file = RouteReportExporter.exportTrackImage(
                                    context = context,
                                    route = activeRoute,
                                    breadcrumbs = breadcrumbs,
                                    mapConfig = mapConfig,
                                    breadcrumbConfig = breadcrumbConfig,
                                    waypointArrivalTimes = waypointArrivalTimes
                                )
                                withContext(Dispatchers.Main) {
                                    if (file != null) {
                                        Toast.makeText(context, "Saved Track Map Image to:\n${file.name}", Toast.LENGTH_LONG).show()
                                    } else {
                                        Toast.makeText(context, "Failed exporting track image", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }

        // Dialogs
        if (showNewRouteDialog) {
            NewRouteSetupDialog(
                ekfState = ekfState,
                lastKnownGpsLocation = lastKnownGpsLocation,
                currentMapCenter = currentMapCenter,
                initialMethod = viewModel.getStartPointMethod(),
                onMethodSelected = { method -> viewModel.saveStartPointMethod(method) },
                onDismiss = { showNewRouteDialog = false },
                onConfirm = { name, startLocation ->
                    showNewRouteDialog = false
                    viewModel.createRouteWithStartPoint(name, startLocation)
                }
            )
        }

        if (showSaveBreadcrumbsDialog) {
            AlertDialog(
                onDismissRequest = { showSaveBreadcrumbsDialog = false },
                title = { Text("Save Breadcrumbs?", fontWeight = FontWeight.Bold) },
                text = { Text("Would you like to save your recorded breadcrumb track as a .gpx file (bc-yyyymmdd-hhmm.gpx)?") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showSaveBreadcrumbsDialog = false
                            viewModel.exportBreadcrumbs(context)
                        }
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showSaveBreadcrumbsDialog = false }
                    ) {
                        Text("Discard")
                    }
                }
            )
        }
    }
}