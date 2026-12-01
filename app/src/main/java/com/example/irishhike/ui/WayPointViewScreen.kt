package com.example.irishhike.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.irishhike.config.HikeConfig
import com.example.irishhike.model.Leg
import com.example.irishhike.model.Route
import com.example.irishhike.model.Waypoint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RouteCardStop(
    val stopIndex: Int,
    val waypoint: Waypoint,
    val outgoingLeg: Leg?,
    val legBearing: Double?,
    val legDistanceMeters: Double?,
    val legTimeMinutes: Double?,
    val cumulativeMinutes: Double
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaypointViewScreen(
    route: Route?,
    currentLegIndex: Int,
    activeLeg: Leg?,
    hikeConfig: HikeConfig,
    waypointArrivalTimes: Map<String, Long>,
    onEditRoute: () -> Unit,
    onExportPdf: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val routeName = route?.name ?: "Route Waypoints"
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    // Build ordered journey stops from route.legs so repeating landmarks
    // (return journeys, loops, figure-8s) get their own sequential rows.
    val routeStops = remember(route, hikeConfig) {
        val stops = mutableListOf<RouteCardStop>()
        val legs = route?.legs ?: emptyList()
        var cumulMinutes = 0.0

        if (legs.isNotEmpty()) {
            legs.forEachIndexed { i, leg ->
                val distKm = leg.distanceMeters / 1000.0
                val climbM = (leg.target.altitude - leg.start.altitude).coerceAtLeast(0.0)
                val legTime = (distKm * hikeConfig.paceMinPerKm) + (climbM / 10.0 * hikeConfig.ascentMinPer10m)
                cumulMinutes += legTime

                stops.add(
                    RouteCardStop(
                        stopIndex = i + 1,
                        waypoint = leg.start,
                        outgoingLeg = leg,
                        legBearing = leg.start.bearingTo(leg.target),
                        legDistanceMeters = leg.distanceMeters,
                        legTimeMinutes = legTime,
                        cumulativeMinutes = cumulMinutes
                    )
                )
            }
            // Final destination stop (target of the final leg)
            stops.add(
                RouteCardStop(
                    stopIndex = stops.size + 1,
                    waypoint = legs.last().target,
                    outgoingLeg = null,
                    legBearing = null,
                    legDistanceMeters = null,
                    legTimeMinutes = null,
                    cumulativeMinutes = cumulMinutes
                )
            )
        } else if (route?.waypoints?.isNotEmpty() == true) {
            stops.add(
                RouteCardStop(
                    stopIndex = 1,
                    waypoint = route.waypoints.first(),
                    outgoingLeg = null,
                    legBearing = null,
                    legDistanceMeters = null,
                    legTimeMinutes = null,
                    cumulativeMinutes = 0.0
                )
            )
        }
        stops
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Route Card: $routeName",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        val totalKm = (route?.totalLengthMeters ?: 0.0) / 1000.0
                        val totalAscent = route?.totalAscentMeters ?: 0.0
                        val estTime = route?.formattedEstimatedTime(
                            paceMinPerKm = hikeConfig.paceMinPerKm,
                            ascentMinPer10m = hikeConfig.ascentMinPer10m
                        ) ?: ""
                        val timeSuffix = if (estTime.isNotEmpty()) " • ⏱ $estTime" else ""

                        Text(
                            text = "%.2f km • ▲ %.0fm$timeSuffix".format(totalKm, totalAscent),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF9FB3C8)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Text("←", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                },
                actions = {
                    IconButton(onClick = onExportPdf) {
                        Text("📄", fontSize = 18.sp)
                    }
                    IconButton(onClick = onEditRoute) {
                        Text("✎", fontSize = 18.sp, color = Color(0xFFFFB300), fontWeight = FontWeight.Bold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0F172A),
                    titleContentColor = Color.White
                )
            )
        }
    ) { innerPadding ->
        if (routeStops.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(Color(0xFF020617)),
                contentAlignment = Alignment.Center
            ) {
                Text("No waypoints loaded", color = Color(0xFF94A3B8))
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(Color(0xFF020617))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(routeStops) { index, stop ->
                    val wp = stop.waypoint
                    val leg = stop.outgoingLeg

                    val wpKey = "${wp.x.toInt()}_${wp.y.toInt()}"
                    val arrivalTimeMs = waypointArrivalTimes["${index}_$wpKey"] ?: waypointArrivalTimes[wpKey]
                    val arrivalStr = arrivalTimeMs?.let { timeFormatter.format(Date(it)) }

                    // Highlight the specific leg target currently being hiked towards
                    val isCurrentTarget = (activeLeg != null && index == currentLegIndex + 1)

                    Card(
                        shape = RoundedCornerShape(8.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isCurrentTarget) Color(0xFF1E293B) else Color(0xFF0F172A)
                        ),
                        border = if (isCurrentTarget) {
                            BorderStroke(1.5.dp, Color(0xFFFFD700))
                        } else {
                            BorderStroke(1.dp, Color(0xFF1E293B))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            // Line 1: Index, Name, Altitude & Arrival Time
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${stop.stopIndex}.",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = if (isCurrentTarget) Color(0xFFFFD700) else Color(0xFF38BDF8)
                                    )
                                    Text(
                                        text = wp.name,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "(%.0fm)".format(wp.altitude),
                                        fontSize = 11.sp,
                                        color = Color(0xFF94A3B8)
                                    )
                                }

                                if (arrivalStr != null) {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = Color(0xFF059669).copy(alpha = 0.25f),
                                        border = BorderStroke(1.dp, Color(0xFF10B981))
                                    ) {
                                        Text(
                                            text = "Arrived $arrivalStr",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF34D399),
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }

                            // Line 2: Grid Reference
                            val localE = ((wp.x % 100000.0).toInt().let { if (it < 0) it + 100000 else it }).toString().padStart(5, '0')
                            val localN = ((wp.y % 100000.0).toInt().let { if (it < 0) it + 100000 else it }).toString().padStart(5, '0')
                            val fullRef = toIrishGridRef(wp.x, wp.y)

                            Text(
                                text = "Grid: $fullRef  ($localE $localN)",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF9FB3C8)
                            )

                            // Line 3: Description / Travel advice for this specific leg
                            val commentText = leg?.legDescription?.ifBlank { wp.description } ?: wp.description
                            if (commentText.isNotBlank()) {
                                Text(
                                    text = commentText,
                                    fontSize = 11.sp,
                                    color = Color(0xFFCBD5E1),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            // Line 4: Leg Estimates to Next Waypoint
                            if (leg != null && stop.legBearing != null && stop.legDistanceMeters != null && stop.legTimeMinutes != null) {
                                val distStr = if (stop.legDistanceMeters >= 1000.0) {
                                    "%.2fkm".format(stop.legDistanceMeters / 1000.0)
                                } else {
                                    "%.0fm".format(stop.legDistanceMeters)
                                }

                                val cumulH = (stop.cumulativeMinutes / 60).toInt()
                                val cumulM = (stop.cumulativeMinutes % 60).toInt()

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "➔ %03.0f° • $distStr • +%.0f min".format(stop.legBearing, stop.legTimeMinutes),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF38BDF8)
                                    )
                                    Text(
                                        text = "Cumul: %02d:%02d".format(cumulH, cumulM),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = Color(0xFFFBBF24)
                                    )
                                }
                            } else {
                                Text(
                                    text = "Route Destination",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFEF4444)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}