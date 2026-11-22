package com.example.irishhike.config

enum class NavigationPreset(val displayName: String, val description: String) {
    OPEN_MOUNTAIN(
        displayName = "Open Mountain / Moorland",
        description = "Standard hiking on open hills. 20° deviation (25s cooldown), 90° severe (4s), 0.6 m/s gate."
    ),
    SCRAMBLE_BOG(
        displayName = "Steep Scramble / Bog",
        description = "Rough or slow terrain. 30° corridor, 35s cooldown, 0.3 m/s gate to avoid false prompts while picking footholds."
    ),
    CANOPY_VALLEY(
        displayName = "Forest Canopy / Valley",
        description = "Degraded satellite conditions. 25° corridor, 30s cooldown, 15m arrival radius to absorb GPS wander."
    ),
    CUSTOM(
        displayName = "Custom",
        description = "Customized thresholds."
    )
}