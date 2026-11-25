package com.example.irishhike.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.irishhike.data.EkfState
import com.example.irishhike.model.Leg
import com.example.irishhike.model.Route
import java.util.Locale

@Composable
fun HikeNavigationPanel(
    activeRoute: Route?,
    activeLeg: Leg?,
    activeEkfState: EkfState,
    currentLegIndex: Int,
    onPrevLeg: () -> Unit,
    onNextLeg: () -> Unit,
    onOpenWaypointView: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalLegs = activeRoute?.legs?.size ?: 0
    val canGoPrev = currentLegIndex > 0
    val canGoNext = activeLeg?.next != null || (currentLegIndex < totalLegs - 1 && totalLegs > 0)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp, max = 80.dp),
        shape = RoundedCornerShape(8.dp),
        color = Color(0xFF1E293B),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.Center
        ) {
            // Line 1: Leg number + Prev / Next / Waypoint View List button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Leg ${currentLegIndex + 1} of ${if (totalLegs > 0) totalLegs else 1}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onPrevLeg,
                        enabled = canGoPrev,
                        modifier = Modifier.size(26.dp)
                    ) {
                        Text(
                            text = "◀",
                            color = if (canGoPrev) Color.White else Color.Gray,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    IconButton(
                        onClick = onNextLeg,
                        enabled = canGoNext,
                        modifier = Modifier.size(26.dp)
                    ) {
                        Text(
                            text = "▶",
                            color = if (canGoNext) Color.White else Color.Gray,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // List Icon (Opens Waypoint View Screen)
                    IconButton(
                        onClick = onOpenWaypointView,
                        modifier = Modifier.size(26.dp)
                    ) {
                        Text(
                            text = "☰",
                            color = Color(0xFF38BDF8),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Line 2: Start waypoint -> bearing & distance -> Target waypoint
            val startName = activeLeg?.start?.name?.ifBlank { "Start" } ?: "Start"
            val targetName = activeLeg?.target?.name?.ifBlank { "Target" } ?: "Target"
            val legBearing = if (activeLeg != null) activeLeg.start.bearingTo(activeLeg.target) else 0.0
            val legLength = if (activeLeg != null) activeLeg.start.distanceTo(activeLeg.target) else 0.0

            val currentAlt = activeEkfState.altitudeMeters
            val targetAlt = activeLeg?.target?.altitude ?: 0.0
            val climbRemaining = if (targetAlt > 0.0 && currentAlt > 0.0) (targetAlt - currentAlt).toInt() else null

            val climbText = when {
                climbRemaining != null && climbRemaining > 5 -> " • ▲ ${climbRemaining}m"
                climbRemaining != null && climbRemaining < -15 -> " • ▼ ${-climbRemaining}m"
                else -> ""
            }

            Text(
                text = "$startName ➔ %03.0f° • %.0fm$climbText ➔ $targetName".format(Locale.US, legBearing, legLength),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF9FB3C8),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Line 3: Hiker status line: (--- ---) when no GPS fix, never wraps
            val hikerLoc = activeEkfState.position.value
            val gridRefStr = if (activeEkfState.isInitializedWithGps) {
                val easting6 = ((hikerLoc.x.toInt() % 100000) / 100).coerceIn(0, 999)
                val northing6 = ((hikerLoc.y.toInt() % 100000) / 100).coerceIn(0, 999)
                String.format(Locale.US, "%03d %03d", easting6, northing6)
            } else {
                "--- ---"
            }

            val hikerBearingDeg = Math.toDegrees(activeEkfState.bearingRad.value)
            val normalizedBearing = (hikerBearingDeg % 360.0 + 360.0) % 360.0
            val distFromTarget = if (activeLeg != null) Math.hypot(activeLeg.target.x - hikerLoc.x, activeLeg.target.y - hikerLoc.y) else 0.0
            val speedMps = activeEkfState.speedMps.value

            val altSuffix = if (currentAlt > 0.0) " %.0fm".format(currentAlt) else ""

            Text(
                text = "Hiker: ($gridRefStr) %03.0f° %.0fm %.1fm/s$altSuffix".format(
                    Locale.US,
                    normalizedBearing,
                    distFromTarget,
                    speedMps
                ),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF00E5FF),
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}