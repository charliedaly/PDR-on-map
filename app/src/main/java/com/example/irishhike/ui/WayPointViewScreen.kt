package com.example.irishhike.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.BorderStroke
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    val waypoints = route?.waypoints ?: emptyList()
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    var cumulativeMinutes = 0.0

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
                        Text(
                            text = "${waypoints.size} Waypoints • %.2f km".format(totalKm),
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
        if (waypoints.isEmpty()) {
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
                itemsIndexed(waypoints) { index, wp ->
                    val nextWp = waypoints.getOrNull(index + 1)
                    val legBearing = nextWp?.let { wp.bearingTo(it) }
                    val legDistM = nextWp?.let { wp.distanceTo(it) }

                    val legTimeMin = if (nextWp != null && legDistM != null) {
                        val distKm = legDistM / 1000.0
                        val climbM = (nextWp.altitude - wp.altitude).coerceAtLeast(0.0)
                        (distKm * hikeConfig.paceMinPerKm) + (climbM / 10.0 * hikeConfig.ascentMinPer10m)
                    } else null

                    if (legTimeMin != null) {
                        cumulativeMinutes += legTimeMin
                    }

                    val wpKey = "${wp.x.toInt()}_${wp.y.toInt()}"
                    val arrivalTimeMs = waypointArrivalTimes[wpKey]
                    val arrivalStr = arrivalTimeMs?.let { timeFormatter.format(Date(it)) }

                    val isCurrentTarget = (activeLeg?.target == wp)

                    Card(
                        shape = RoundedCornerShape(8.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isCurrentTarget) Color(0xFF1E293B) else Color(0xFF0F172A)
                        ),
                        border = if (isCurrentTarget) BorderStroke(1.5.dp, Color(0xFFFFD700)) else BorderStroke(1.dp, Color(0xFF1E293B)),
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
                                        text = "${index + 1}.",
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

                            // Line 3: Description if present
                            if (wp.description.isNotBlank()) {
                                Text(
                                    text = wp.description,
                                    fontSize = 11.sp,
                                    color = Color(0xFFCBD5E1),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            // Line 4: Leg Estimates to Next Waypoint
                            if (nextWp != null && legBearing != null && legDistM != null && legTimeMin != null) {
                                val distStr = if (legDistM >= 1000.0) "%.2fkm".format(legDistM / 1000.0) else "%.0fm".format(legDistM)
                                val cumulH = (cumulativeMinutes / 60).toInt()
                                val cumulM = (cumulativeMinutes % 60).toInt()

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "➔ %03.0f° • $distStr • +%.0f min".format(legBearing, legTimeMin),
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