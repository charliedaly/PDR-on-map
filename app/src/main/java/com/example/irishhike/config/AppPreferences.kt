package com.example.irishhike.config

import android.content.Context
import android.content.SharedPreferences

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("irish_hiker_prefs_v2", Context.MODE_PRIVATE)

    fun saveMapConfig(config: MapConfig) {
        prefs.edit()
            .putBoolean("is_leg_view", config.isLegView)
            .putBoolean("show_1km_grid", config.show1kmGrid)
            .putBoolean("show_100m_grid", config.show100mGrid)
            .putBoolean("show_waypoints", config.showWaypoints)
            .putBoolean("show_wp_names", config.showWaypointNames)
            .putBoolean("show_wp_heights", config.showWaypointHeights)
            .putBoolean("show_wp_times", config.showWaypointTimes)
            .putBoolean("show_sundial", config.showSundial)
            .putLong("gps_interval_ms", config.gpsPollingIntervalMs)
            .putBoolean("show_telemetry", config.showTelemetryViewport)
            .putBoolean("show_osm_bg", config.showOsmBackground)
            .putBoolean("hide_osm_seams", config.hideOsmTileSeams)
            .putFloat("max_route_area_sq_km", config.maxRouteDownloadAreaSqKm.toFloat())
            .putInt("max_download_zoom", config.maxDownloadZoom)
            .putBoolean("offline_during_hike", config.offlineDuringHike)
            .putLong("route_leg_color", config.routeLegColor)     // <-- Persist color
            .putFloat("route_leg_width", config.routeLegWidthDp)   // <-- Persist width
            .apply()
    }

    fun loadMapConfig(): MapConfig {
        return MapConfig(
            isLegView = prefs.getBoolean("is_leg_view", false),
            show1kmGrid = prefs.getBoolean("show_1km_grid", false),
            show100mGrid = prefs.getBoolean("show_100m_grid", false),
            showWaypoints = prefs.getBoolean("show_waypoints", true),
            showWaypointNames = prefs.getBoolean("show_wp_names", true),
            showWaypointHeights = prefs.getBoolean("show_wp_heights", true),
            showWaypointTimes = prefs.getBoolean("show_wp_times", true),
            showSundial = prefs.getBoolean("show_sundial", true),
            gpsPollingIntervalMs = prefs.getLong("gps_interval_ms", 1000L),
            showTelemetryViewport = prefs.getBoolean("show_telemetry", true),
            showOsmBackground = prefs.getBoolean("show_osm_bg", true),
            hideOsmTileSeams = prefs.getBoolean("hide_osm_seams", false),
            maxRouteDownloadAreaSqKm = prefs.getFloat("max_route_area_sq_km", 50.0f).toDouble(),
            maxDownloadZoom = prefs.getInt("max_download_zoom", 14),
            offlineDuringHike = prefs.getBoolean("offline_during_hike", true),
            routeLegColor = prefs.getLong("route_leg_color", 0xFF38BDF8), // <-- Load color
            routeLegWidthDp = prefs.getFloat("route_leg_width", 3.5f)      // <-- Load width
        )
    }

    fun saveBreadcrumbConfig(config: BreadcrumbConfig) {
        prefs.edit()
            .putBoolean("bc_show", config.showBreadcrumbs)
            .putFloat("bc_diameter", config.dotDiameterPx)
            .putString("bc_color_mode", config.colorMode.name)
            .putLong("bc_speed_start_color", config.speedStartColor)
            .putLong("bc_speed_end_color", config.speedEndColor)
            .putLong("bc_stride_start_color", config.strideStartColor)
            .putLong("bc_stride_end_color", config.strideEndColor)
            .putBoolean("bc_fade_age", config.fadeWithAge)
            .putFloat("bc_oldest_alpha", config.oldestBreadcrumbAlpha)
            .putBoolean("bc_show_accuracy", config.showAccuracyCircles)
            .putBoolean("bc_show_stationary", config.showStationaryStops)
            .apply()
    }

    fun loadBreadcrumbConfig(): BreadcrumbConfig {
        val colorModeName = prefs.getString("bc_color_mode", BreadcrumbColorMode.GPS_PDR.name) ?: BreadcrumbColorMode.GPS_PDR.name
        val colorMode = try {
            val mode = BreadcrumbColorMode.valueOf(colorModeName)
            if (mode.name == "DEFAULT") BreadcrumbColorMode.GPS_PDR else mode
        } catch (_: Exception) {
            BreadcrumbColorMode.GPS_PDR
        }

        return BreadcrumbConfig(
            showBreadcrumbs = prefs.getBoolean("bc_show", true),
            dotDiameterPx = prefs.getFloat("bc_diameter", 3.0f),
            colorMode = colorMode,
            speedStartColor = prefs.getLong("bc_speed_start_color", 0xFF00FF00),
            speedEndColor = prefs.getLong("bc_speed_end_color", 0xFFFF0000),
            strideStartColor = prefs.getLong("bc_stride_start_color", 0xFF00E5FF),
            strideEndColor = prefs.getLong("bc_stride_end_color", 0xFFFFD700),
            fadeWithAge = prefs.getBoolean("bc_fade_age", false),
            oldestBreadcrumbAlpha = prefs.getFloat("bc_oldest_alpha", 0.25f),
            showAccuracyCircles = prefs.getBoolean("bc_show_accuracy", true),
            showStationaryStops = prefs.getBoolean("bc_show_stationary", true)
        )
    }

    fun saveHikeConfig(config: HikeConfig) {
        prefs.edit()
            .putBoolean("audio_enabled", config.audioEnabled)
            .putBoolean("show_audio_messages", config.showAudioMessages)
            .putFloat("arrive_threshold", config.arriveThresholdMeters.toFloat())
            .putFloat("approach_threshold", config.approachThresholdMeters.toFloat())
            .putFloat("offcourse_min_speed", config.offCourseMinSpeedMps.toFloat())
            .putFloat("offcourse_min_angle", config.offCourseMinAngleDeg.toFloat())
            .putLong("offcourse_max_cooldown", config.offCourseMaxCooldownSec)
            .putFloat("offcourse_severe_angle", config.offCourseSevereAngleDeg.toFloat())
            .putLong("offcourse_min_cooldown", config.offCourseMinCooldownSec)
            .putString("selected_preset", config.selectedPreset.name)
            .putFloat("pace_min_per_km", config.paceMinPerKm.toFloat())
            .putFloat("ascent_min_per_10m", config.ascentMinPer10m.toFloat())
            .putBoolean("save_telemetry_files", config.saveTelemetryFiles)
            .putFloat("speech_rate", config.speechRate)
            .putString("phone_mount", config.phoneMount.name)
            .apply()
    }

    fun loadHikeConfig(): HikeConfig {
        val mountName = prefs.getString("phone_mount", PhoneMount.HANDHELD_OR_PACK_TOP.name)
            ?: PhoneMount.HANDHELD_OR_PACK_TOP.name
        val phoneMount = try {
            PhoneMount.valueOf(mountName)
        } catch (_: Exception) {
            PhoneMount.HANDHELD_OR_PACK_TOP
        }

        val minAngle = prefs.getFloat("offcourse_min_angle", 20.0f).toDouble()
        val maxCooldown = prefs.getLong("offcourse_max_cooldown", 25L)
        val severeAngle = prefs.getFloat("offcourse_severe_angle", 90.0f).toDouble()
        val minCooldown = prefs.getLong("offcourse_min_cooldown", 4L)
        val presetName = prefs.getString("selected_preset", NavigationPreset.OPEN_MOUNTAIN.name) ?: NavigationPreset.OPEN_MOUNTAIN.name
        val selectedPreset = try {
            NavigationPreset.valueOf(presetName)
        } catch (_: Exception) {
            NavigationPreset.OPEN_MOUNTAIN
        }

        return HikeConfig(
            audioEnabled = prefs.getBoolean("audio_enabled", true),
            showAudioMessages = prefs.getBoolean("show_audio_messages", false),
            arriveThresholdMeters = prefs.getFloat("arrive_threshold", 10.0f).toDouble(),
            approachThresholdMeters = prefs.getFloat("approach_threshold", 40.0f).toDouble(),
            offCourseMinSpeedMps = prefs.getFloat("offcourse_min_speed", 0.4f).toDouble(),
            offCourseMinAngleDeg = minAngle,
            offCourseMaxCooldownSec = maxCooldown,
            offCourseSevereAngleDeg = severeAngle,
            offCourseMinCooldownSec = minCooldown,
            selectedPreset = selectedPreset,
            paceMinPerKm = prefs.getFloat("pace_min_per_km", 20.0f).toDouble(),
            ascentMinPer10m = prefs.getFloat("ascent_min_per_10m", 1.0f).toDouble(),
            saveTelemetryFiles = prefs.getBoolean("save_telemetry_files", true),
            offCourseHeadingDevDeg = minAngle,
            driftCoolOffSec = minCooldown,
            steadyCoolOffSec = maxCooldown,
            speechRate = prefs.getFloat("speech_rate", 1.0f),
            phoneMount = phoneMount
        )
    }

    fun resetAllSettingsToDefaults() {
        prefs.edit().clear().apply()
    }

    fun saveLastRoute(routeName: String, csvContent: String, sourceUriStr: String? = null) {
        prefs.edit()
            .putString("last_route_name", routeName)
            .putString("last_route_csv", csvContent)
            .putString("last_route_uri", sourceUriStr)
            .apply()
    }

    fun loadLastRoute(): Triple<String, String, android.net.Uri?>? {
        val name = prefs.getString("last_route_name", null) ?: return null
        val csv = prefs.getString("last_route_csv", null) ?: return null
        val uriStr = prefs.getString("last_route_uri", null)
        val uri = uriStr?.let { android.net.Uri.parse(it) }
        return Triple(name, csv, uri)
    }

    fun saveStartPointMethod(methodName: String) {
        prefs.edit().putString("last_start_point_method", methodName).apply()
    }

    fun loadStartPointMethod(): String {
        return prefs.getString("last_start_point_method", "MAP_PICKER") ?: "MAP_PICKER"
    }

    fun saveSettingsTab(index: Int) {
        prefs.edit().putInt("settings_selected_tab", index).apply()
    }

    fun loadSettingsTab(): Int {
        return prefs.getInt("settings_selected_tab", 0)
    }
}