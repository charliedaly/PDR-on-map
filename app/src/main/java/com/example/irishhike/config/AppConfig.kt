package com.example.irishhike.config

enum class PhoneMount {
    HANDHELD_OR_PACK_TOP,
    SHOULDER_STRAP_SCREEN_FORWARD,
    SHOULDER_STRAP_CAMERA_FORWARD
}

enum class BreadcrumbColorMode {
    GPS_PDR,
    SPEED,
    STRIDE
}

data class BreadcrumbConfig(
    val showBreadcrumbs: Boolean = true,
    val dotDiameterPx: Float = 3.0f,
    val colorMode: BreadcrumbColorMode = BreadcrumbColorMode.GPS_PDR,
    val speedStartColor: Long = 0xFF00FF00,
    val speedEndColor: Long = 0xFFFF0000,
    val strideStartColor: Long = 0xFF00E5FF,
    val strideEndColor: Long = 0xFFFFD700,
    val fadeWithAge: Boolean = false,
    val oldestBreadcrumbAlpha: Float = 0.25f, // Configurable opacity for oldest breadcrumbs
    val showAccuracyCircles: Boolean = true,
    val showStationaryStops: Boolean = true
)

data class HikeConfig(
    val audioEnabled: Boolean = true,
    val showAudioMessages: Boolean = false,
    val arriveThresholdMeters: Double = 10.0,
    val approachThresholdMeters: Double = 40.0,
    val offCourseMinSpeedMps: Double = 0.4,
    val offCourseHeadingDevDeg: Double = 10.0,
    val driftCoolOffSec: Long = 4L,
    val steadyCoolOffSec: Long = 25L,
    val offCourseSevereAngleDeg: Double = 90.0,
    val selectedPreset: NavigationPreset = NavigationPreset.OPEN_MOUNTAIN,
    // Configurable walking calculation rules (Naismith's hillwalking formula)
    val paceMinPerKm: Double = 20.0,      // 20 min/km (3 km/h pace)
    val ascentMinPer10m: Double = 1.0,    // 1 min per 10m ascent
    val saveTelemetryFiles: Boolean = true, // Whether to write .csv telemetry logs to storage
    // Aliases
    val offCourseMinAngleDeg: Double = offCourseHeadingDevDeg,
    val offCourseMaxCooldownSec: Long = steadyCoolOffSec,
    val offCourseMinCooldownSec: Long = driftCoolOffSec,
    val speechRate: Float = 1.0f,
    val phoneMount: PhoneMount = PhoneMount.HANDHELD_OR_PACK_TOP
) {
    fun applyPreset(preset: NavigationPreset): HikeConfig {
        return when (preset) {
            NavigationPreset.OPEN_MOUNTAIN -> this.copy(
                selectedPreset = NavigationPreset.OPEN_MOUNTAIN,
                offCourseHeadingDevDeg = 20.0,
                driftCoolOffSec = 4L,
                steadyCoolOffSec = 25L,
                offCourseMinSpeedMps = 0.6,
                arriveThresholdMeters = 10.0,
                paceMinPerKm = 20.0,
                ascentMinPer10m = 1.0
            )
            NavigationPreset.SCRAMBLE_BOG -> this.copy(
                selectedPreset = NavigationPreset.SCRAMBLE_BOG,
                offCourseHeadingDevDeg = 30.0,
                driftCoolOffSec = 6L,
                steadyCoolOffSec = 35L,
                offCourseMinSpeedMps = 0.3,
                arriveThresholdMeters = 12.0,
                paceMinPerKm = 25.0,
                ascentMinPer10m = 1.5
            )
            NavigationPreset.CANOPY_VALLEY -> this.copy(
                selectedPreset = NavigationPreset.CANOPY_VALLEY,
                offCourseHeadingDevDeg = 25.0,
                driftCoolOffSec = 5L,
                steadyCoolOffSec = 30L,
                offCourseMinSpeedMps = 0.5,
                arriveThresholdMeters = 15.0,
                paceMinPerKm = 20.0,
                ascentMinPer10m = 1.0
            )
            NavigationPreset.CUSTOM -> this.copy(
                selectedPreset = NavigationPreset.CUSTOM
            )
        }
    }
}

data class MapConfig(
    val isLegView: Boolean = false,
    val show1kmGrid: Boolean = false,
    val show100mGrid: Boolean = false,
    val showWaypoints: Boolean = true,
    val showWaypointNames: Boolean = true,
    val showWaypointHeights: Boolean = true,
    val showWaypointTimes: Boolean = true,
    val showSundial: Boolean = true,
    val gpsPollingIntervalMs: Long = 1000L,
    val showTelemetryViewport: Boolean = true,
    val showOsmBackground: Boolean = true,
    val hideOsmTileSeams: Boolean = false,
    val maxRouteDownloadAreaSqKm: Double = 50.0,
    val maxDownloadZoom: Int = 14,
    val offlineDuringHike: Boolean = true,
    // Waypoint Leg Styling
    val routeLegColor: Long = 0xFF38BDF8, // Default: Cyan/Sky Blue
    val routeLegWidthDp: Float = 3.5f      // Default: 3.5 dp
)