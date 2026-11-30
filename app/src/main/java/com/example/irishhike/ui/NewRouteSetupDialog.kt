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
    onDismiss: () -> Unit,
    onConfirm: (name: String, startLocation: Location) -> Unit
) {
    val defaultName = remember {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        "Route ${sdf.format(Date())}"
    }
    var routeName by remember { mutableStateOf(defaultName) }
    var selectedMethod by remember {
        mutableStateOf(if (ekfState.isInitializedWithGps) StartPointMethod.GPS else StartPointMethod.GRID_REF)
    }

    var gridInput by remember { mutableStateOf("") }
    var altitudeInput by remember { mutableStateOf("100") }

    // Validation for Irish Grid Ref (Letter A-Z except 'I', plus 6, 8, or 10 digits)
    val isGridValid = remember(gridInput) {
        val clean = gridInput.trim().uppercase().replace(Regex("\\s+"), "")
        clean.length in listOf(7, 9, 11) &&
                clean[0] in 'A'..'Z' && clean[0] != 'I' &&
                clean.substring(1).all { it.isDigit() }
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
                        onClick = { selectedMethod = StartPointMethod.GPS },
                        label = { Text("Current GPS", fontSize = 11.sp) },
                        enabled = ekfState.isInitializedWithGps,
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = selectedMethod == StartPointMethod.GRID_REF,
                        onClick = { selectedMethod = StartPointMethod.GRID_REF },
                        label = { Text("Grid Ref", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = selectedMethod == StartPointMethod.MAP_PICKER,
                        onClick = { selectedMethod = StartPointMethod.MAP_PICKER },
                        label = { Text("Centre Map", fontSize = 11.sp) },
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
                                    text = "Route will start at your current GPS lock:",
                                    fontSize = 11.5.sp,
                                    color = Color.White
                                )
                                val hikerLoc = ekfState.position.value
                                val easting6 = ((hikerLoc.x.toInt() % 100000) / 100).coerceIn(0, 999)
                                val northing6 = ((hikerLoc.y.toInt() % 100000) / 100).coerceIn(0, 999)
                                Text(
                                    text = "Grid: %03d %03d • %.0fm alt".format(easting6, northing6, ekfState.altitudeMeters),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFF38BDF8),
                                    fontWeight = FontWeight.Bold
                                )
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
                            Text(
                                text = "Opens editor at the geographic centre of Ireland (Athlone). You can zoom to your desired mountain and drag the pin to your trailhead.",
                                fontSize = 11.5.sp,
                                color = Color(0xFFCBD5E1),
                                modifier = Modifier.padding(10.dp)
                            )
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
                            val pos = ekfState.position.value
                            Location(pos.x, pos.y, ekfState.altitudeMeters)
                        }
                        StartPointMethod.GRID_REF -> {
                            CoordinateUtils.parseGridRefToLocation(gridInput.trim(), finalAlt)
                        }
                        StartPointMethod.MAP_PICKER -> {
                            // Default to current GPS if present, otherwise centre of Ireland
                            if (ekfState.isInitializedWithGps) {
                                Location(ekfState.position.value.x, ekfState.position.value.y, ekfState.altitudeMeters)
                            } else {
                                Location(200000.0, 250000.0, 100.0)
                            }
                        }
                    }

                    onConfirm(finalName, startLoc)
                },
                enabled = when (selectedMethod) {
                    StartPointMethod.GPS -> ekfState.isInitializedWithGps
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