package com.example.irishhike.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.irishhike.data.EkfState
import com.example.irishhike.model.Location
import com.example.irishhike.util.CoordinateUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class StartPointMethod {
    GPS,
    GRID_REF,
    MAP_PICKER
}

@Composable
fun NewRouteSetupDialog(
    ekfState: EkfState,
    lastKnownGpsLocation: android.location.Location? = null,
    currentMapCenter: Location? = null,
    initialMethod: StartPointMethod = StartPointMethod.MAP_PICKER,
    onMethodSelected: (StartPointMethod) -> Unit = {},
    onDismiss: () -> Unit,
    onConfirm: (name: String, startLocation: Location) -> Unit
) {
    val defaultName = remember {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        "Route ${sdf.format(Date())}"
    }
    var routeName by remember { mutableStateOf(defaultName) }

    val hasGpsLock = ekfState.isInitializedWithGps || lastKnownGpsLocation != null

    // Restore previous selection (fallback to MAP if GPS was saved but is currently unavailable)
    var selectedMethod by remember {
        mutableStateOf(
            if (initialMethod == StartPointMethod.GPS && !hasGpsLock) StartPointMethod.MAP_PICKER
            else initialMethod
        )
    }

    var gridInput by remember { mutableStateOf("") }
    var altitudeInput by remember { mutableStateOf("100") }

    val isGridValid = remember(gridInput) {
        val clean = gridInput.trim().uppercase().replace(Regex("\\s+"), "")
        clean.length in listOf(7, 9, 11) &&
                clean[0] in 'A'..'Z' && clean[0] != 'I' &&
                clean.substring(1).all { it.isDigit() }
    }

    val gpsMetricLoc: Location? = remember(ekfState, lastKnownGpsLocation) {
        if (ekfState.isInitializedWithGps && ekfState.position.value.x > 0.0) {
            Location(ekfState.position.value.x, ekfState.position.value.y, ekfState.altitudeMeters)
        } else if (lastKnownGpsLocation != null) {
            val metric = CoordinateUtils.latLonToMetric(lastKnownGpsLocation.latitude, lastKnownGpsLocation.longitude)
            Location(metric.x, metric.y, lastKnownGpsLocation.altitude)
        } else null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create New Route", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = routeName,
                    onValueChange = { routeName = it },
                    label = { Text("Route Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Select Starting Point:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = selectedMethod == StartPointMethod.GPS,
                        onClick = {
                            selectedMethod = StartPointMethod.GPS
                            onMethodSelected(StartPointMethod.GPS)
                        },
                        label = { Text("Current GPS", fontSize = 11.sp) },
                        enabled = hasGpsLock,
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = selectedMethod == StartPointMethod.GRID_REF,
                        onClick = {
                            selectedMethod = StartPointMethod.GRID_REF
                            onMethodSelected(StartPointMethod.GRID_REF)
                        },
                        label = { Text("Grid Ref", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = selectedMethod == StartPointMethod.MAP_PICKER,
                        onClick = {
                            selectedMethod = StartPointMethod.MAP_PICKER
                            onMethodSelected(StartPointMethod.MAP_PICKER)
                        },
                        label = { Text("Map View", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }

                when (selectedMethod) {
                    StartPointMethod.GPS -> {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF1E293B),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "Route will start at your current GPS location:",
                                    fontSize = 11.5.sp,
                                    color = Color.White
                                )
                                if (gpsMetricLoc != null) {
                                    val easting6 = ((gpsMetricLoc.x.toInt() % 100000) / 100).coerceIn(0, 999)
                                    val northing6 = ((gpsMetricLoc.y.toInt() % 100000) / 100).coerceIn(0, 999)
                                    Text(
                                        text = "Grid: %03d %03d • %.0fm alt".format(easting6, northing6, gpsMetricLoc.altitude),
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = Color(0xFF38BDF8),
                                        fontWeight = FontWeight.Bold
                                    )
                                } else {
                                    Text("Waiting for GPS lock...", color = Color.Gray, fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    StartPointMethod.GRID_REF -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(
                                value = gridInput,
                                onValueChange = { gridInput = it.uppercase() },
                                label = { Text("Irish Grid Ref") },
                                placeholder = { Text("e.g. V 862 874 or O 1234 5678") },
                                singleLine = true,
                                isError = gridInput.isNotBlank() && !isGridValid,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = altitudeInput,
                                onValueChange = { altitudeInput = it },
                                label = { Text("Altitude (m)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (gridInput.isNotBlank() && !isGridValid) {
                                Text(
                                    text = "Format: Letter (not 'I') followed by 6, 8, or 10 digits",
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                    }

                    StartPointMethod.MAP_PICKER -> {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF1E293B),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "Route will start at the centre of your current map view:",
                                    fontSize = 11.5.sp,
                                    color = Color.White
                                )
                                val center = currentMapCenter ?: Location(200000.0, 250000.0, 100.0)
                                val easting6 = ((center.x.toInt() % 100000) / 100).coerceIn(0, 999)
                                val northing6 = ((center.y.toInt() % 100000) / 100).coerceIn(0, 999)
                                Text(
                                    text = "Grid: %03d %03d (%s)".format(
                                        easting6,
                                        northing6,
                                        toIrishGridRef(center.x, center.y, false)
                                    ),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFF38BDF8),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalName = routeName.ifBlank { defaultName }
                    val finalAlt = altitudeInput.toDoubleOrNull() ?: 100.0

                    val startLoc: Location = when (selectedMethod) {
                        StartPointMethod.GPS -> {
                            gpsMetricLoc ?: Location(200000.0, 250000.0, 100.0)
                        }
                        StartPointMethod.GRID_REF -> {
                            CoordinateUtils.parseGridRefToLocation(gridInput.trim(), finalAlt)
                        }
                        StartPointMethod.MAP_PICKER -> {
                            currentMapCenter ?: (gpsMetricLoc ?: Location(200000.0, 250000.0, 100.0))
                        }
                    }

                    onConfirm(finalName, startLoc)
                },
                enabled = when (selectedMethod) {
                    StartPointMethod.GPS -> hasGpsLock
                    StartPointMethod.GRID_REF -> isGridValid
                    StartPointMethod.MAP_PICKER -> true
                }
            ) {
                Text("Start Route")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}