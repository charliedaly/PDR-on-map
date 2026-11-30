package com.example.irishhike.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.irishhike.data.EkfState
import com.example.irishhike.model.Breadcrumb
import java.util.Locale

@Composable
fun FreeTrackInfoBar(
    activeEkfState: EkfState,
    breadcrumbs: List<Breadcrumb>,
    modifier: Modifier = Modifier
) {
    // 1. Calculate elapsed time
    val elapsedSec = remember(breadcrumbs.size) {
        if (breadcrumbs.size >= 2) {
            ((breadcrumbs.last().timestampMs - breadcrumbs.first().timestampMs) / 1000L).coerceAtLeast(0L)
        } else {
            0L
        }
    }
    val elapsedH = elapsedSec / 3600
    val elapsedM = (elapsedSec % 3600) / 60
    val elapsedS = elapsedSec % 60
    val timeFormatted = if (elapsedH > 0) {
        "%02d:%02d:%02d".format(elapsedH, elapsedM, elapsedS)
    } else {
        "%02d:%02d".format(elapsedM, elapsedS)
    }

    // 2. Calculate distance walked from breadcrumbs
    val totalDistanceMeters = remember(breadcrumbs.size) {
        var dist = 0.0
        for (i in 1 until breadcrumbs.size) {
            dist += breadcrumbs[i - 1].location.distanceTo(breadcrumbs[i].location)
        }
        dist
    }
    val distFormatted = if (totalDistanceMeters >= 1000.0) {
        "%.2f km".format(totalDistanceMeters / 1000.0)
    } else {
        "%.0f m".format(totalDistanceMeters)
    }

    // 3. Current Irish Grid Reference
    val hikerLoc = activeEkfState.position.value
    val gridRefStr = if (activeEkfState.isInitializedWithGps) {
        val easting6 = ((hikerLoc.x.toInt() % 100000) / 100).coerceIn(0, 999)
        val northing6 = ((hikerLoc.y.toInt() % 100000) / 100).coerceIn(0, 999)
        String.format(Locale.US, "%03d %03d", easting6, northing6)
    } else {
        "--- ---"
    }

    val speedKmh = activeEkfState.speedMps.value * 3.6
    val altM = activeEkfState.altitudeMeters

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp, max = 76.dp),
        shape = RoundedCornerShape(8.dp),
        color = Color(0xFF1E293B),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.Center
        ) {
            // Line 1: Recording Indicator + Elapsed Time + Distance Walked
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFFEF4444),
                        modifier = Modifier.size(8.dp)
                    ) {}
                    Text(
                        text = "Recording Track",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFEF4444)
                    )
                }

                Text(
                    text = "⏱ $timeFormatted • $distFormatted",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = Color.White
                )
            }

            // Line 2: Current Grid Reference, Altitude, Speed & Step Count
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Grid: ($gridRefStr)",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF38BDF8)
                )

                Text(
                    text = "%.0fm • %.1f km/h • %d steps".format(
                        altM,
                        speedKmh,
                        activeEkfState.stepCount
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF9FB3C8),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}