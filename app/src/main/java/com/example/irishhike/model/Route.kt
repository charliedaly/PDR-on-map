package com.example.irishhike.model

import android.net.Uri
import com.example.irishhike.util.RouteParser

class Route(
    val name: String,
    val waypoints: List<Waypoint>,
    val legs: List<Leg>,
    val sourceUri: Uri? = null
) {
    val totalLengthMeters: Double
        get() = legs.sumOf { it.distanceMeters }

    val numLegs: Int
        get() = legs.size

    /**
     * Total cumulative elevation gain (ascent) along the hike in meters.
     */
    val totalAscentMeters: Double
        get() = if (legs.isNotEmpty()) {
            legs.sumOf { leg ->
                (leg.target.altitude - leg.start.altitude).coerceAtLeast(0.0)
            }
        } else if (waypoints.size > 1) {
            var climb = 0.0
            for (i in 0 until waypoints.size - 1) {
                climb += (waypoints[i + 1].altitude - waypoints[i].altitude).coerceAtLeast(0.0)
            }
            climb
        } else {
            0.0
        }

    /**
     * Estimated time in minutes using Naismith's Rule:
     * (Distance in km * paceMinPerKm) + (Ascent in meters / 10 * ascentMinPer10m)
     */
    fun estimatedDurationMinutes(paceMinPerKm: Double = 20.0, ascentMinPer10m: Double = 1.0): Double {
        val distKm = totalLengthMeters / 1000.0
        val climbPenalty = (totalAscentMeters / 10.0) * ascentMinPer10m
        return (distKm * paceMinPerKm) + climbPenalty
    }

    /**
     * Formats duration into standard outdoor notation (e.g. "3h 45m" or "50m").
     */
    fun formattedEstimatedTime(paceMinPerKm: Double = 20.0, ascentMinPer10m: Double = 1.0): String {
        val totalMin = estimatedDurationMinutes(paceMinPerKm, ascentMinPer10m).toInt()
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    companion object {
        fun createFromWaypoints(name: String, rawWaypoints: List<Waypoint>, sourceUri: Uri? = null): Route {
            if (rawWaypoints.isEmpty()) {
                return Route(name, emptyList(), emptyList(), sourceUri)
            }

            // Filter out only immediate consecutive duplicates (accidental double-taps at the same spot)
            val cleanedWaypoints = mutableListOf<Waypoint>()
            for (wp in rawWaypoints) {
                if (cleanedWaypoints.isEmpty() ||
                    cleanedWaypoints.last().x != wp.x ||
                    cleanedWaypoints.last().y != wp.y
                ) {
                    cleanedWaypoints.add(wp)
                }
            }

            if (cleanedWaypoints.size < 2) {
                return Route(name = name, waypoints = cleanedWaypoints, legs = emptyList(), sourceUri = sourceUri)
            }

            // Build legs sequentially
            val legs = mutableListOf<Leg>()
            for (i in 0 until cleanedWaypoints.size - 1) {
                val startWp = cleanedWaypoints[i]
                val targetWp = cleanedWaypoints[i + 1]
                val legDesc = startWp.legDescription
                val leg = Leg(start = startWp, target = targetWp, legDescription = legDesc)
                legs.add(leg)
            }

            for (i in 0 until legs.size - 1) {
                legs[i].next = legs[i + 1]
            }

            cleanedWaypoints.forEach { it.legDescription = null }

            return Route(name = name, waypoints = cleanedWaypoints, legs = legs, sourceUri = sourceUri)
        }

        fun parseFromCsvContent(routeName: String, csvContent: String, sourceUri: Uri? = null): Route {
            val waypoints = RouteParser.parseCsv(csvContent)
            return createFromWaypoints(routeName, waypoints, sourceUri)
        }
    }
}