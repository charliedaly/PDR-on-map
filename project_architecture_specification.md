# PROJECT.md: IrishHike — Sensor-Fused Pedestrian Dead Reckoning (PDR) & Irish National Grid Navigation App

## 1. Project Overview & Purpose
**IrishHike** (`com.example.irishhike`) is a native Android hiking and wilderness navigation application built in Kotlin and Jetpack Compose. It is specifically tailored for navigating Irish terrain using **Irish National Grid (OSGB / TM65 / OSI)** coordinates alongside WGS84 GPS.

Because wilderness hiking in Ireland frequently involves dense forest canopy, steep valleys (glens), or battery-saving GPS duty-cycling where GNSS signals degrade or drop out, IrishHike implements a **6-State Extended Kalman Filter (EKF)** that fuses intermittent GPS updates with high-frequency **Pedestrian Dead Reckoning (PDR)** derived from the device's accelerometer and rotation vector sensors. It provides hands-free Text-to-Speech (TTS) audio turn-by-turn guidance, media-button hardware control (for wet/gloved hands or pocket operation), offline OpenTopoMap tile caching, GPX route planning/editing, and diagnostic telemetry recording/playback.

---

## 2. Target Platform & Tech Stack
* **Language:** Kotlin (JVM 17 / Android)
* **Minimum / Target SDK:** Android API 26+ (Android 8.0 Oreo for Foreground Services & Notification Channels) up to API 34/35
* **UI Toolkit:** Jetpack Compose (Material 3) with `Canvas` for custom hardware-accelerated 2D metric map rendering
* **Architecture:** MVVM (`HikeViewModel` + `StateFlow`) decoupled from a Foreground Service (`PdrTrackingService`)
* **Concurrency:** Kotlin Coroutines (`Dispatchers.Main`, `Dispatchers.IO`, `Dispatchers.Default`)
* **Location & Sensors:**
  * Android `SensorManager` (`TYPE_ACCELEROMETER`, `TYPE_ROTATION_VECTOR`)
  * Android `LocationManager` (`GPS_PROVIDER`) / Fused Location
* **Audio & Hardware Integration:**
  * Android `TextToSpeech` (TTS) with `AudioManager` transient ducking
  * `MediaSession` + `BroadcastReceiver` (`ACTION_MEDIA_BUTTON`) for Bluetooth/wired headset button commands
* **Networking & Persistence:**
  * `java.net.HttpURLConnection` for OpenTopoMap (`tile.opentopomap.org`) PNG tile fetching
  * Local file storage (`context.filesDir` / `getExternalFilesDir`) for map tile cache, GPX files, and CSV telemetry logs
* **Testing Stack:** JUnit 4, Robolectric (or pure JVM unit tests for math/EKF/state machine), Compose UI Testing (`createComposeRule`)

---

## 3. Core Mathematical & Coordinate Foundations

### 3.1 Local Tangent Plane (Metric Navigation Frame)
All real-time navigation, EKF state propagation, distance/bearing calculations, and map rendering occur in a **2D Local Tangent Plane** measured in **meters**:
* Origin $(x=0, y=0)$ is anchored at the first GPS fix or route start (`refLat`, `refLon`).
* $+x$ = **East** (meters), $+y$ = **North** (meters).
* **Conversions (`CoordinateUtils.kt`):**
  * `latLonToLocalMeters(lat, lon, refLat, refLon)` $\rightarrow$ `(x, y)` using spherical/ellipsoidal arc approximations ($R \approx 6378137.0\text{ m}$).
  * `localMetersToLatLon(x, y, refLat, refLon)` $\rightarrow$ `(lat, lon)`.
* **Bearings:** Navigation bearings are **Compass Bearings** in degrees $[0^\circ, 360^\circ)$, where $0^\circ = \text{North}$ ($+y$), $90^\circ = \text{East}$ ($+x$), $180^\circ = \text{South}$, $270^\circ = \text{West}$:
  $$\text{bearing} = \left(\text{atan2}(\Delta x, \Delta y) \cdot \frac{180}{\pi} + 360\right) \pmod{360}$$

### 3.2 Irish National Grid (OSI) $\leftrightarrow$ WGS84 Projection
IrishHike supports bidirectional conversion between WGS84 `(lat, lon)` and 10-figure (or 6/8-figure) **Irish Grid References** (e.g., `O 12345 67890` or `T 10542 96321`):
* **Datum Transformation:** 7-parameter **Helmert Transformation** between WGS84 and Airy Modified 1849 ellipsoid (TM65 datum).
* **Map Projection:** Transverse Mercator projection with:
  * True Origin: $53^\circ 30'\text{ N}, 8^\circ 00'\text{ W}$
  * False Origin: $200,000\text{ m East}, 250,000\text{ m North}$
  * Scale Factor ($F_0$): $1.000035$
* **Grid Letters:** $5 \times 5$ grid (`A` through `Z` omitting `I`), each letter representing a $100\text{ km} \times 100\text{ km}$ square, followed by 5-digit Easting and 5-digit Northing (1-meter resolution).

---

## 4. Sensor Fusion & Extended Kalman Filter (EKF) Architecture

### 4.1 6-State EKF (`PdrEkfEngine.kt`)
The EKF estimates the hiker's continuous 2D position, dynamic stride length, compass bias, and ambient velocity:
$$\mathbf{x} = \begin{bmatrix} x \\ y \\ L \\ b \\ v_x \\ v_y \end{bmatrix}$$
Where:
* $x, y$: Position in local meters (East, North).
* $L$: Dynamic stride length in meters (initialized $\approx 0.72\text{ m}$, clamped to $[0.35\text{ m}, 1.35\text{ m}]$).
* $b$: Compass/heading bias in radians (accounts for magnetic declination, iron interference, or consistent pocket/hand orientation offset).
* $v_x, v_y$: Velocity components in $\text{m/s}$ (used when walking without step events or riding in a vehicle).

#### Process Model (Step Event Update)
When `PdrStepDetector` detects a step at timestamp $t$ with raw device heading $\psi_{\text{raw}}$:
1. Corrected heading: $\psi = \psi_{\text{raw}} + b$.
2. State transition:
   $$x_{k} = x_{k-1} + L_{k-1} \sin(\psi)$$
   $$y_{k} = y_{k-1} + L_{k-1} \cos(\psi)$$
   $$L_k = L_{k-1}, \quad b_k = b_{k-1}$$
3. Covariance propagation $\mathbf{P} = \mathbf{F}\mathbf{P}\mathbf{F}^T + \mathbf{Q}$ using the Jacobian $\mathbf{F}$ with respect to $L$ and $b$:
   $$\frac{\partial x}{\partial L} = \sin(\psi), \quad \frac{\partial x}{\partial b} = L \cos(\psi)$$
   $$\frac{\partial y}{\partial L} = \cos(\psi), \quad \frac{\partial y}{\partial b} = -L \sin(\psi)$$
4. Also tracks a **Dead-Reckoning-Only (DR-only)** parallel trajectory $(x_{\text{dr}}, y_{\text{dr}})$ without GPS position snapping, allowing diagnostic comparison of pure PDR drift vs. fused EKF trajectory.

#### Measurement Model (GPS Update)
When a GPS location `(lat, lon, accuracy, speed, bearing)` arrives:
* Converts `(lat, lon)` to local metric measurement $\mathbf{z} = [z_x, z_y]^T$.
* Adaptive measurement noise covariance $\mathbf{R} = \text{diag}(\sigma_{\text{gps}}^2, \sigma_{\text{gps}}^2)$ scaled by reported GPS horizontal accuracy.
* **Outlier Rejection (Mahalanobis Gating):** Computes innovation $\mathbf{y} = \mathbf{z} - \mathbf{H}\mathbf{x}$ and innovation covariance $\mathbf{S} = \mathbf{H}\mathbf{P}\mathbf{H}^T + \mathbf{R}$. Rejects GPS spikes if normalized innovation squared exceeds gate threshold (unless uninitialized or recovering from prolonged blackout).
* **Kalman Gain & Update:** $\mathbf{K} = \mathbf{P}\mathbf{H}^T\mathbf{S}^{-1}$, updating position $(x, y)$, automatically calibrating stride length $L$ and heading bias $b$ over multi-step segments!
* **GPS Blackout Simulation:** Supports toggling simulated GPS dropouts (`setGpsBlackout(Boolean)`) for testing and field demonstrations of pure PDR bridging.

### 4.2 Step & Heading Detector (`PdrStepDetector.kt`)
* **Step Detection:** Processes `TYPE_ACCELEROMETER` at `SENSOR_DELAY_GAME` (~50 Hz). Computes acceleration magnitude $a = \sqrt{a_x^2 + a_y^2 + a_z^2}$, applies low-pass/band-pass gravity filtering, and detects peak-to-valley step cycles subject to adaptive amplitude thresholds and refractory period constraints ($\Delta t_{\text{step}} \in [250\text{ ms}, 2000\text{ ms}]$) to eliminate false steps from handling the phone.
* **Orientation-Independent Heading:** Uses `TYPE_ROTATION_VECTOR` to compute the rotation matrix and device attitude (pitch/roll). Dynamically handles:
  * **Flat / Map-reading mode** (device horizontal): projects device $+Y$ (top edge) onto the horizontal plane.
  * **Upright / Pocket / Hand-swinging mode** (high pitch): projects device $-Z$ (back camera axis) or blended forward vector onto the horizontal plane so compass heading remains stable regardless of phone carry angle.

---

## 5. Hike State Machine & Navigation Guidance (`Hike.kt`)
`Hike` is a pure-Kotlin domain state machine managing a list of `Waypoint` objects (`id`, `name`, `lat`, `lon`, `x`, `y`, `elevation`, `notes`).

### 5.1 Navigation Metrics
For current hiker position $\mathbf{P} = (x, y)$, previous waypoint $\mathbf{A}$, and active target waypoint $\mathbf{B}$:
* **Distance to Target:** $d_{\text{target}} = \|\mathbf{B} - \mathbf{P}\|$.
* **Bearing to Target:** $\theta_{\text{target}} = \text{bearing}(\mathbf{P}, \mathbf{B})$.
* **Cross-Track Error (XTE):** Signed perpendicular distance from $\mathbf{P}$ to the active leg segment $\overline{\mathbf{AB}}$ (positive = right of track, negative = left of track).
* **Along-Track Progress:** Projection of $\mathbf{P} - \mathbf{A}$ onto unit vector $\hat{\mathbf{u}}_{AB}$.
* **ETA & Speed:** Rolling average ground speed and estimated time to target / route completion.

### 5.2 Alert & Progression States
The state machine evaluates each position update and emits structured `NavigationEvent` / alert states with cooldown/hysteresis logic to prevent audio spam:
1. **`APPROACHING`:** Hiker enters approach radius (e.g., $50\text{ m}$) of target waypoint $\mathbf{B}$.
2. **`ARRIVED`:** Hiker enters arrival radius (e.g., $20\text{ m}$) of target waypoint $\mathbf{B}$. Automatically advances `currentWaypointIndex` to $\mathbf{B}+1$ (or triggers `HIKE_COMPLETED` at final waypoint).
3. **`OFF_COURSE`:** $|XTE| > \text{offCourseThreshold}$ (e.g., $35\text{ m}$). Provides corrective bearing and left/right direction to regain track.
4. **`MISSED_WAYPOINT`:** Hiker bypasses $\mathbf{B}$ without entering its arrival radius and continues beyond $\mathbf{B}$ along the leg vector by more than a threshold distance.
5. **`TOO_FAR`:** Distance to target exceeds initial leg length plus margin (hiker walking away from destination).
6. **`VEHICLE_SPEED_WARNING`:** Sustained speed $> 3.5\text{ m/s}$ ($\sim 12.6\text{ km/h}$), warning that the user appears to be in a vehicle rather than hiking.

---

## 6. System Architecture & Module Breakdown

```text
com.example.irishhike/
├── MainActivity.kt               # Single-activity entry point, permission requests, Compose root
├── PdrTrackingService.kt         # Android Foreground Service holding WakeLock, sensors, GPS, EKF, TTS
├── HikeViewModel.kt              # Exposes unified UI StateFlow, bridges UI commands to Service/Engine
├── Hike.kt                       # Pure-Kotlin navigation state machine, leg geometry, alert hysteresis
├── PdrEkfEngine.kt               # 6-state Extended Kalman Filter (position, stride, bias, velocity)
├── PdrStepDetector.kt            # Accelerometer step detector & multi-pose rotation-vector heading
├── CoordinateUtils.kt            # WGS84 <-> Local Meters, WGS84 <-> Irish National Grid (TM65)
├── OsmTileManager.kt             # Async OpenTopoMap tile downloader, memory/disk LRU cache
├── OsmTileProjectionUtils.kt     # Web Mercator slippy-map tile (z/x/y) to local metric corner mapping
├── GpxTrackParser.kt             # XML pull-parser for importing GPX routes (<rtept>) and tracks (<trkpt>)
├── HikerTrackExporter.kt         # Exports recorded EKF, Raw GPS, and DR-only tracks to multi-track GPX
├── TelemetryRecorder.kt          # High-frequency CSV logger (timestamps, sensors, EKF covariance, GPS)
├── TrackPlaybackEngine.kt        # Replays recorded CSV/GPX logs at 1x–20x speed for offline testing
├── TtsManager.kt                 # Android TextToSpeech wrapper with audio focus & speech queuing
├── HikeMediaButtonReceiver.kt    # Headset media button handler (single/double/triple click -> status/next/prev)
└── ui/
    ├── MapScreen.kt              # Interactive 2D metric Canvas map (tiles, route, breadcrumbs, error ellipse)
    ├── RouteEditorScreen.kt      # Interactive waypoint creator/editor with Irish Grid & Lat/Lon input
    ├── HikeNavigationPanel.kt    # Top HUD: target waypoint, distance, compass bearing, XTE bar, grid ref
    ├── TelemetryDashboard.kt     # Live EKF diagnostics: stride length, compass bias, GPS accuracy, step count
    ├── ControlPanel.kt           # Tracking controls, GPS blackout toggle, GPX import/export, playback controls
    └── NavigationMessagePanel.kt # Scrollable log of spoken/visual navigation alerts
```

---

## 7. User Interface & Interaction Specifications

1. **Interactive Metric Map (`MapScreen.kt`):**
   * Renders cached OpenTopoMap raster tiles projected directly into the local metric coordinate system (`OsmTileProjectionUtils`).
   * Supports multi-touch pan, pinch-to-zoom, auto-follow mode, and North-up vs. Heading-up orientation.
   * Overlays: Planned route legs (dashed/solid), numbered waypoint markers with arrival circles, EKF fused breadcrumb trail, Raw GPS breadcrumb trail (toggleable), DR-only trail (toggleable), current hiker directional chevron, and EKF $1\sigma$ position uncertainty ellipse.
2. **Route Editor (`RouteEditorScreen.kt`):**
   * Tap on map to drop waypoints, reorder/delete waypoints, edit names/notes, or enter exact **Irish National Grid** coordinates (e.g., `T 12345 67890`) which immediately convert to WGS84/metric coordinates.
   * Import `.gpx` routes from device storage via Android Storage Access Framework (`ActivityResultContracts.OpenDocument`).
3. **Hands-Free Audio & Media Button Controls (`HikeMediaButtonReceiver.kt` & `TtsManager.kt`):**
   * **Single Press (Play/Pause):** Speaks current navigation summary (*"Target: Lugnaquilla, distance 420 meters, bearing 215 degrees, on track"*).
   * **Double Press (Next):** Advances to next waypoint and announces it.
   * **Triple Press / Previous:** Reverts to previous waypoint.
4. **Telemetry & Replay Suite (`TelemetryDashboard.kt`, `TrackPlaybackEngine.kt`):**
   * Real-time display of EKF internal states ($L$, $b$, covariance trace, step frequency, GPS fix status).
   * Ability to load a previously recorded CSV/GPX session and replay it through the live `PdrEkfEngine` and `Hike` state machine to tune parameters or verify fixes.

---

## 8. Verification & Test Suite Requirements
To ensure mathematical and navigational reliability, the project includes comprehensive automated tests:
* `CoordUtilsGroundTruthTest.kt`: Validates WGS84 $\leftrightarrow$ Irish Grid conversions against official Ordnance Survey Ireland (OSI) transformation test points (sub-meter accuracy).
* `PdrEkfEngineTest.kt`: Verifies EKF step propagation, GPS measurement updates, Mahalanobis outlier rejection, stride length convergence, and compass bias calibration.
* `HikeTest.kt`: Tests waypoint sequencing, cross-track error sign conventions, approach/arrival radii, missed-waypoint detection, and alert hysteresis.
* `FullHikeRegressionTest.kt`: End-to-end replay of recorded mountain hike telemetry verifying zero regressions in route completion and position accuracy.
* `EkfLatencyBenchmarkTest.kt` & `BreadcrumbUiResponsivenessTest.kt`: Performance benchmarks ensuring EKF updates execute in $< 1\text{ ms}$ and map rendering stays at $60\text{ fps}$ with thousands of breadcrumb points.