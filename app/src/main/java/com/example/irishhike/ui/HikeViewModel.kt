package com.example.irishhike.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.irishhike.config.BreadcrumbConfig
import com.example.irishhike.config.HikeConfig
import com.example.irishhike.config.MapConfig
import com.example.irishhike.data.EkfState
import com.example.irishhike.model.Breadcrumb
import com.example.irishhike.model.Location
import com.example.irishhike.model.Route
import com.example.irishhike.model.Waypoint
import com.example.irishhike.repository.HikeRepository
import com.example.irishhike.service.PdrTrackingService
import com.example.irishhike.playback.PlaybackProgress
import com.example.irishhike.telemetry.TelemetryEvent
import com.example.irishhike.telemetry.TelemetryRecorder
import com.example.irishhike.util.HikerTrackExporter
import com.example.irishhike.util.OsmTileManager
import com.example.irishhike.util.RouteParser
import com.example.irishhike.util.TileDownloadManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HikeViewModel : ViewModel() {

    val ekfState: StateFlow<EkfState> = HikeRepository.ekfStateFlow
    val isTracking: StateFlow<Boolean> = HikeRepository.isTracking
    val gpsPollingIntervalMs: StateFlow<Long> = HikeRepository.gpsPollingIntervalMs
    val mapConfig: StateFlow<MapConfig> = HikeRepository.mapConfig
    val breadcrumbConfig: StateFlow<BreadcrumbConfig> = HikeRepository.breadcrumbConfig
    val hikeConfig: StateFlow<HikeConfig> = HikeRepository.hikeConfig
    val activeRoute: StateFlow<Route?> = HikeRepository.activeRoute
    val hikeMessage: StateFlow<String?> = HikeRepository.hikeMessage
    val navigationMessages: StateFlow<List<com.example.irishhike.hike.NavigationMessage>> = HikeRepository.navigationMessages
    val relativeBearingCorrection: StateFlow<Double> = HikeRepository.relativeBearingCorrection
    val currentTargetWaypoint: StateFlow<com.example.irishhike.model.Waypoint?> = HikeRepository.currentTargetWaypoint
    val activeLeg: StateFlow<com.example.irishhike.model.Leg?> = HikeRepository.activeLeg
    val currentLegIndex: StateFlow<Int> = HikeRepository.currentLegIndex
    val waypointArrivalTimes: StateFlow<Map<String, Long>> = HikeRepository.waypointArrivalTimes

    fun goToPreviousLeg() {
        val hike = HikeRepository.activeHike ?: return
        val newIndex = (hike.currentLegIndex - 1).coerceAtLeast(0)
        HikeRepository.setCurrentLegIndex(newIndex)
    }

    fun goToNextLeg() {
        val hike = HikeRepository.activeHike ?: return
        val routeLegs = HikeRepository.activeRoute.value?.legs ?: return
        val newIndex = (hike.currentLegIndex + 1).coerceAtMost(routeLegs.size - 1)
        HikeRepository.setCurrentLegIndex(newIndex)
    }

    val isPlaybackPlaying: StateFlow<Boolean> = HikeRepository.trackPlaybackEngine.isPlaying
    val isPlaybackPaused: StateFlow<Boolean> = HikeRepository.trackPlaybackEngine.isPaused
    val playbackSpeed: StateFlow<Double> = HikeRepository.trackPlaybackEngine.speedMultiplier
    val playbackProgress: StateFlow<PlaybackProgress> = HikeRepository.trackPlaybackEngine.progress
    val playbackEvents: StateFlow<List<com.example.irishhike.playback.TrackPlaybackEvent>> = HikeRepository.trackPlaybackEngine.events

    private val _breadcrumbs = MutableStateFlow<List<Breadcrumb>>(emptyList())
    val breadcrumbs: StateFlow<List<Breadcrumb>> = _breadcrumbs.asStateFlow()

    init {
        HikeRepository.breadcrumbsFlow
            .conflate()
            .onEach {
                _breadcrumbs.value = HikeRepository.getBreadcrumbHistory()
            }
            .launchIn(viewModelScope)
    }

    fun startNewRouteCreation(): Route {
        val currentEkf = ekfState.value
        val startLoc = if (currentEkf.isInitializedWithGps && currentEkf.position.value.x > 0.0) {
            Location(currentEkf.position.value.x, currentEkf.position.value.y, currentEkf.altitudeMeters)
        } else {
            Location(112608.0, 83583.0, 150.0)
        }

        val initialWp = Waypoint.fromMetric(
            name = "Start",
            x = startLoc.x,
            y = startLoc.y,
            altitude = startLoc.altitude
        )
        val newRoute = Route.createFromWaypoints("New Route", listOf(initialWp))
        HikeRepository.setActiveRoute(newRoute)
        return newRoute
    }

    fun loadRouteFromUri(context: Context, uri: Uri) {
        try {
            val content = context.contentResolver.openInputStream(uri)?.use { inputStream ->
                inputStream.bufferedReader().use { it.readText() }
            } ?: return

            val routeName = RouteParser.extractRouteNameFromUri(context, uri)
            val waypoints = RouteParser.parseContent(content)
            val parsedRoute = Route.createFromWaypoints(routeName, waypoints, sourceUri = uri)

            HikeRepository.setActiveRouteWithContent(routeName, content, parsedRoute)
            autoFetchRouteTilesInBackground(context.applicationContext, parsedRoute)
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(context, "Error loading route file", Toast.LENGTH_LONG).show()
        }
    }

    private fun autoFetchRouteTilesInBackground(context: Context, route: Route) {
        if (route.waypoints.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            if (!TileDownloadManifest.isRouteDownloaded(context, route.name)) {
                OsmTileManager.downloadRouteAreaTiles(context, route)
            }
        }
    }

    fun exportBreadcrumbs(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val history = HikeRepository.getBreadcrumbHistory()
            val currentRoute = activeRoute.value

            val exportedFile = HikerTrackExporter.exportBreadcrumbsToGpx(
                context,
                history,
                currentRoute?.name,
                currentRoute?.sourceUri
            )

            withContext(Dispatchers.Main) {
                if (exportedFile != null) {
                    val routeFolderName = exportedFile.parentFile?.parentFile?.name ?: (currentRoute?.name ?: "route")
                    Toast.makeText(
                        context,
                        "Saved ${history.size} breadcrumbs to:\n$routeFolderName/breadcrumbs/${exportedFile.name}",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    Toast.makeText(context, "Failed to save breadcrumbs file", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun updateHikeConfig(transform: (HikeConfig) -> HikeConfig) {
        HikeRepository.updateHikeConfig(transform)
    }

    fun updateBreadcrumbConfig(transform: (BreadcrumbConfig) -> BreadcrumbConfig) {
        HikeRepository.updateBreadcrumbConfig(transform)
    }

    fun updateMapConfig(transform: (MapConfig) -> MapConfig) {
        HikeRepository.updateMapConfig(transform)
    }

    fun loadTrackFromUri(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val uriStr = uri.toString().lowercase(java.util.Locale.US)
                val isGpsTrack = uriStr.endsWith(".gpx") || uriStr.contains(".gpx")

                val events: List<com.example.irishhike.playback.TrackPlaybackEvent> = if (isGpsTrack) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        com.example.irishhike.playback.GpxTrackParser.parseGpxToPlaybackEvents(stream)
                    } ?: emptyList()
                } else {
                    val csvContent = context.contentResolver.openInputStream(uri)?.use { inputStream ->
                        inputStream.bufferedReader().use { it.readText() }
                    } ?: ""
                    val telemetryEvents = TelemetryRecorder.fromCsvString(csvContent)
                    telemetryEvents.map { te ->
                        when (te) {
                            is TelemetryEvent.GpsFixEvent -> com.example.irishhike.playback.TrackPlaybackEvent.GpsPointEvent(
                                timestampMs = te.timestampMs,
                                latitude = te.latitude,
                                longitude = te.longitude,
                                accuracyMeters = te.accuracyMeters,
                                activeIntervalMs = te.activeIntervalMs,
                                altitudeMeters = te.altitudeMeters,
                                recordedEkfState = te.recordedEkfState
                            )
                            is TelemetryEvent.StepDetectedEvent -> com.example.irishhike.playback.TrackPlaybackEvent.PdrStepEvent(
                                timestampMs = te.timestampMs,
                                headingRawRad = te.headingRawRad,
                                recordedEkfState = te.recordedEkfState
                            )
                            is TelemetryEvent.PredictionTickEvent -> com.example.irishhike.playback.TrackPlaybackEvent.TimeTickEvent(
                                timestampMs = te.timestampMs,
                                dtSec = te.dtSec,
                                recordedEkfState = te.recordedEkfState
                            )
                        }
                    }
                }

                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    HikeRepository.trackPlaybackEngine.loadEvents(events)
                    _breadcrumbs.value = emptyList()
                    Toast.makeText(
                        context,
                        "Loaded track with ${events.size} points",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Error loading track file", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun loadTelemetryTrackFromUri(context: Context, uri: Uri) = loadTrackFromUri(context, uri)

    fun startPlayback() {
        viewModelScope.launch {
            _breadcrumbs.value = emptyList()
            HikeRepository.trackPlaybackEngine.play(viewModelScope)
        }
    }

    fun pausePlayback() {
        HikeRepository.trackPlaybackEngine.pause()
    }

    fun stopPlayback() {
        HikeRepository.trackPlaybackEngine.stop()
        _breadcrumbs.value = emptyList()
    }

    fun stepForwardPlayback() {
        viewModelScope.launch {
            HikeRepository.trackPlaybackEngine.stepForward()
            _breadcrumbs.value = HikeRepository.getBreadcrumbHistory()
        }
    }

    fun stepBackPlayback() {
        viewModelScope.launch {
            HikeRepository.trackPlaybackEngine.stepBack()
            _breadcrumbs.value = HikeRepository.getBreadcrumbHistory()
        }
    }

    fun setPlaybackSpeed(speed: Double) {
        HikeRepository.trackPlaybackEngine.setSpeedMultiplier(speed)
    }

    fun setShow1kmGrid(show: Boolean) {
        updateMapConfig { it.copy(show1kmGrid = show) }
    }

    fun setShow100mGrid(show: Boolean) {
        updateMapConfig { it.copy(show100mGrid = show) }
    }

    fun setLegView(isLeg: Boolean) {
        updateMapConfig { it.copy(isLegView = isLeg) }
    }

    fun setDriftCoolOffSec(sec: Long) {
        updateHikeConfig { it.copy(driftCoolOffSec = sec) }
    }

    fun setSteadyCoolOffSec(sec: Long) {
        updateHikeConfig { it.copy(steadyCoolOffSec = sec) }
    }

    fun startTracking(context: Context) {
        stopPlayback()
        _breadcrumbs.value = emptyList()
        val intent = Intent(context, PdrTrackingService::class.java).apply {
            action = PdrTrackingService.ACTION_START
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun stopTracking(context: Context) {
        val intent = Intent(context, PdrTrackingService::class.java).apply {
            action = PdrTrackingService.ACTION_STOP
        }
        context.startService(intent)

        viewModelScope.launch(Dispatchers.IO) {
            val currentRoute = activeRoute.value
            val targetDir = HikerTrackExporter.resolveBreadcrumbsDirectory(
                context,
                currentRoute?.name,
                currentRoute?.sourceUri
            )
            val file = if (HikeRepository.hikeConfig.value.saveTelemetryFiles) {
                HikeRepository.telemetryRecorder.saveToTimestampedFile(targetDir)
            } else {
                null
            }
            val count = HikeRepository.telemetryRecorder.getEvents().size

            withContext(Dispatchers.Main) {
                if (file != null && file.exists()) {
                    val routeFolderName = targetDir.parentFile?.name ?: (currentRoute?.name ?: "route")
                    Toast.makeText(
                        context,
                        "Saved $count telemetry events to:\n$routeFolderName/breadcrumbs/${file.name}",
                        Toast.LENGTH_LONG
                    ).show()
                } else if (!HikeRepository.hikeConfig.value.saveTelemetryFiles) {
                    Toast.makeText(
                        context,
                        "Telemetry saving disabled in settings",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    android.util.Log.e("HikeViewModel", "Failed to save telemetry file!")
                }
            }
        }
    }

    fun setGpsPollingInterval(context: Context, intervalMs: Long) {
        HikeRepository.setGpsPollingInterval(intervalMs)
        val intent = Intent(context, PdrTrackingService::class.java).apply {
            action = PdrTrackingService.ACTION_UPDATE_INTERVAL
            putExtra(PdrTrackingService.EXTRA_INTERVAL_MS, intervalMs)
        }
        context.startService(intent)
    }

    fun saveEditedRoute(context: Context, routeName: String, route: Route) {
        val csv = route.waypoints.joinToString("\n") { wp ->
            "${wp.name},${wp.x},${wp.y},${wp.altitude}"
        }
        HikeRepository.setActiveRouteWithContent(routeName, csv, route, preserveTracking = true)
        autoFetchRouteTilesInBackground(context.applicationContext, route)
    }

    fun initTts(context: Context) {
        HikeRepository.initTts(context)
    }

    fun resetAllSettings(context: Context) {
        HikeRepository.resetAllSettings(context)
    }
}