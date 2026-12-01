package com.example.irishhike.util

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.*

data class SunPosition(
    val azimuthDeg: Double,
    val elevationDeg: Double,
    val isAboveHorizon: Boolean,
    val sunriseFormatted: String = "",
    val sunsetFormatted: String = "",
    val remainingDaylightText: String = "",
    val sunriseAzimuthDeg: Double = 90.0,
    val sunsetAzimuthDeg: Double = 270.0
)

object SunPositionUtils {

    /**
     * Standard NOAA solar positioning equations.
     * Returns:
     * - azimuthDeg: 0° = North, 90° = East (Right), 180° = South (Bottom), 270° = West (Left).
     *   Moves strictly CLOCKWISE from East (morning) -> South (midday) -> West (evening).
     */
    fun calculateSunPosition(lat: Double, lon: Double, timestampMs: Long): SunPosition {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = timestampMs
        }

        val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)
        val timeUtcHours = hour + minute / 60.0 + second / 3600.0

        // Fractional year in radians
        val gamma = 2.0 * PI / 365.0 * (dayOfYear - 1 + (timeUtcHours - 12.0) / 24.0)

        // Equation of time in minutes
        val eqTime = 229.18 * (0.000075 + 0.001868 * cos(gamma) - 0.032077 * sin(gamma) -
                0.014615 * cos(2.0 * gamma) - 0.040849 * sin(2.0 * gamma))

        // Solar declination in radians
        val decl = 0.006918 - 0.399912 * cos(gamma) + 0.070257 * sin(gamma) -
                0.006758 * cos(2.0 * gamma) + 0.000907 * sin(2.0 * gamma) -
                0.002697 * cos(3.0 * gamma) + 0.00148 * sin(3.0 * gamma)

        // True solar time in minutes
        val timeOffset = eqTime + 4.0 * lon
        val trueSolarTimeMin = (timeUtcHours * 60.0 + timeOffset + 1440.0) % 1440.0

        // Solar Hour Angle: negative in morning (East), 0 at solar noon, positive in afternoon (West)
        val hourAngleDeg = (trueSolarTimeMin / 4.0) - 180.0
        val hourAngleRad = Math.toRadians(hourAngleDeg)
        val latRad = Math.toRadians(lat)

        // Solar elevation
        val sinElev = sin(latRad) * sin(decl) + cos(latRad) * cos(decl) * cos(hourAngleRad)
        val elevRad = asin(sinElev.coerceIn(-1.0, 1.0))
        val elevationDeg = Math.toDegrees(elevRad)

        // Solar azimuth: clockwise from North (0° = N, 90° = E, 180° = S, 270° = W)
        val cosZenith = sinElev
        val sinZenith = cos(elevRad).coerceAtLeast(1e-6)
        val cosAz = (sin(decl) - sin(latRad) * cosZenith) / (cos(latRad) * sinZenith)
        val azBaseDeg = Math.toDegrees(acos(cosAz.coerceIn(-1.0, 1.0)))

        // In standard NOAA solar geometry:
        // Morning (hourAngle < 0): Sun is in East -> azimuth = azBaseDeg (0..180°)
        // Afternoon (hourAngle > 0): Sun is in West -> azimuth = 360° - azBaseDeg (180..360°)
        val azimuthDeg = if (hourAngleDeg > 0.0) {
            (360.0 - azBaseDeg) % 360.0
        } else {
            azBaseDeg % 360.0
        }

        // Sunrise and Sunset calculation (zenith = 90.833° for atmospheric refraction)
        val zenithSunriseRad = Math.toRadians(90.833)
        val cosHA = (cos(zenithSunriseRad) - sin(latRad) * sin(decl)) / (cos(latRad) * cos(decl))

        var sunriseFormatted = ""
        var sunsetFormatted = ""
        var remainingDaylightText = ""
        var sunriseAzimuthDeg = 90.0
        var sunsetAzimuthDeg = 270.0

        if (cosHA in -1.0..1.0) {
            val haSunriseDeg = Math.toDegrees(acos(cosHA))
            val solarNoonUtcMin = 720.0 - 4.0 * lon - eqTime
            val sunriseUtcMin = solarNoonUtcMin - haSunriseDeg * 4.0
            val sunsetUtcMin = solarNoonUtcMin + haSunriseDeg * 4.0

            sunriseFormatted = formatUtcMinutesToLocal(timestampMs, sunriseUtcMin)
            sunsetFormatted = formatUtcMinutesToLocal(timestampMs, sunsetUtcMin)

            // Sunrise is in the East (0°..180°); Sunset is in the West (180°..360°)
            val cosAzSR = (sin(decl) - cos(zenithSunriseRad) * sin(latRad)) / (sin(zenithSunriseRad) * cos(latRad))
            val azBaseSR = Math.toDegrees(acos(cosAzSR.coerceIn(-1.0, 1.0)))
            sunriseAzimuthDeg = azBaseSR
            sunsetAzimuthDeg = (360.0 - azBaseSR) % 360.0

            val nowUtcMin = timeUtcHours * 60.0
            if (elevationDeg > 0.0 && nowUtcMin < sunsetUtcMin) {
                val remainingMin = (sunsetUtcMin - nowUtcMin).toInt()
                val hrs = remainingMin / 60
                val mins = remainingMin % 60
                remainingDaylightText = if (hrs > 0) "${hrs}h ${mins}m" else "${mins}m"
            }
        }

        return SunPosition(
            azimuthDeg = (azimuthDeg % 360.0 + 360.0) % 360.0,
            elevationDeg = elevationDeg,
            isAboveHorizon = elevationDeg > 0.0,
            sunriseFormatted = sunriseFormatted,
            sunsetFormatted = sunsetFormatted,
            remainingDaylightText = remainingDaylightText,
            sunriseAzimuthDeg = sunriseAzimuthDeg,
            sunsetAzimuthDeg = sunsetAzimuthDeg
        )
    }

    private fun formatUtcMinutesToLocal(timestampMs: Long, utcMinutes: Double): String {
        val calUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = timestampMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val targetUtcMs = calUtc.timeInMillis + (utcMinutes * 60000.0).toLong()
        val localCal = Calendar.getInstance().apply {
            timeInMillis = targetUtcMs
        }
        val h = localCal.get(Calendar.HOUR_OF_DAY)
        val m = localCal.get(Calendar.MINUTE)
        return "%02d:%02d".format(h, m)
    }
}