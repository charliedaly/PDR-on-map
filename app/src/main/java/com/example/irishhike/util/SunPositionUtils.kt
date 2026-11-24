package com.example.irishhike.util

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.*

data class SunPosition(
    val azimuthDeg: Double,
    val elevationDeg: Double,
    val isAboveHorizon: Boolean
)

object SunPositionUtils {

    /**
     * Calculates the sun's azimuth (degrees clockwise from North) and
     * elevation (degrees above the horizon) for a given location and timestamp.
     * Uses standard NOAA solar positioning equations.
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

        // Equation of time (in minutes)
        val eqTime = 229.18 * (0.000075 + 0.001868 * cos(gamma) - 0.032077 * sin(gamma) -
                0.014615 * cos(2.0 * gamma) - 0.040849 * sin(2.0 * gamma))

        // Solar declination angle (in radians)
        val decl = 0.006918 - 0.399912 * cos(gamma) + 0.070257 * sin(gamma) -
                0.006758 * cos(2.0 * gamma) + 0.000907 * sin(2.0 * gamma) -
                0.002697 * cos(3.0 * gamma) + 0.00148 * sin(3.0 * gamma)

        // True solar time in minutes
        val timeOffset = eqTime + 4.0 * lon
        val trueSolarTimeMin = (timeUtcHours * 60.0 + timeOffset) % 1440.0

        // Solar hour angle in degrees and radians
        val hourAngleDeg = if (trueSolarTimeMin / 4.0 < 0) {
            trueSolarTimeMin / 4.0 + 180.0
        } else {
            trueSolarTimeMin / 4.0 - 180.0
        }
        val hourAngleRad = Math.toRadians(hourAngleDeg)
        val latRad = Math.toRadians(lat)

        // Solar zenith angle
        val cosZenith = sin(latRad) * sin(decl) + cos(latRad) * cos(decl) * cos(hourAngleRad)
        val zenithRad = acos(cosZenith.coerceIn(-1.0, 1.0))
        val elevationDeg = 90.0 - Math.toDegrees(zenithRad)

        // Solar azimuth angle (degrees clockwise from North)
        val cosAzimuth = (sin(decl) - cos(zenithRad) * sin(latRad)) / (sin(zenithRad) * cos(latRad))
        var azimuthDeg = Math.toDegrees(acos(cosAzimuth.coerceIn(-1.0, 1.0)))

        if (hourAngleDeg > 0) {
            azimuthDeg = (azimuthDeg + 180.0) % 360.0
        } else {
            azimuthDeg = (540.0 - azimuthDeg) % 360.0
        }

        return SunPosition(
            azimuthDeg = (azimuthDeg % 360.0 + 360.0) % 360.0,
            elevationDeg = elevationDeg,
            isAboveHorizon = elevationDeg > 0.0
        )
    }
}