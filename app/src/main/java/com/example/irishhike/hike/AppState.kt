package com.example.irishhike.hike

enum class AppState {
    EXPLORING_MAP,    // Free map browsing, no route loaded, no recording
    ROUTE_SELECTED,   // Route loaded/staged, waypoint leg viewport visible, ready to start
    ACTIVE_HIKE,      // Route loaded + recording active: turn-by-turn navigation & audio active
    RECORDING_TRACK,  // No route loaded + recording active: free track recording, leg panel hidden
    EDITING_ROUTE,    // Authoring or editing route waypoints in Map/Spreadsheet editor
    PLAYING_BACK      // Replaying a recorded GPX or telemetry log
}