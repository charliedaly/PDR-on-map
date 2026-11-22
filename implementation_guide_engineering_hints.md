# implementation.md: Engineering Hints & Pitfalls for Building IrishHike

This guide highlights subtle mathematical, Android-specific, and architectural details needed to implement **IrishHike** cleanly without hitting common dead-ends.

---

## 1. Coordinate Systems & Irish Grid Pitfalls

### 1.1 Compass Bearings vs. Mathematical Angles
* **Trap:** `Math.atan2(y, x)` returns standard mathematical angles counter-clockwise from East ($+x$) in radians $[-\pi, \pi]$. Navigation bearings are clockwise from North ($+y$) in degrees $[0^\circ, 360^\circ)$.
* **Solution:** Always compute navigation bearings using `atan2(dx, dy)` (note `dx` first, `dy` second!):
  ```kotlin
  val deg = Math.toDegrees(atan2(dx, dy))
  val bearing = (deg + 360.0) % 360.0
  ```
* Similarly, when projecting a step of length $L$ along compass heading $\psi$ (in radians, $0 = \text{North}$):
  ```kotlin
  val dx = L * sin(psi)
  val dy = L * cos(psi)
  ```

### 1.2 Irish National Grid (TM65) Helmert Transformation
* Do **not** project WGS84 `(lat, lon)` directly onto the Irish Transverse Mercator grid without applying the **WGS84 $\rightarrow$ Airy Modified 1849 Helmert datum shift** first; skipping the datum shift introduces an error of ~60–100 meters across Ireland.
* Standard 7-parameter transformation (WGS84 to TM65 / Ireland 1965):
  * Translations: $\Delta X = -482.530\text{ m}$, $\Delta Y = +130.596\text{ m}$, $\Delta Z = -564.557\text{ m}$
  * Rotations (arc-seconds): $r_x = -1.042''$, $r_y = -0.214''$, $r_z = -0.631''$
  * Scale: $s = -8.150\text{ ppm}$
* Remember that the letter **`I` is omitted** from the $5 \times 5$ Irish Grid letter matrix (`A`–`H`, `J`–`Z`).
* Note: **Irish National Grid (TM65)** is distinct from **ITM (Irish Transverse Mercator, EPSG:2157)** which uses GRS80 and 6-digit coordinates without grid letters. OSI 1:50,000 Discovery Series paper maps use the **Irish National Grid** with grid letters.

### 1.3 Web Mercator Tiles on a Local Metric Canvas
* OpenTopoMap uses standard Spherical Web Mercator (`EPSG:3857`) slippy tiles (`z/x/y.png`).
* **Hint (`OsmTileProjectionUtils.kt`):** Convert the 4 corners of each visible tile `(z, tx, ty)` to WGS84 `(lat, lon)` using standard inverse Mercator formulas, and then convert those 4 corners into your local metric plane `(x, y)` via `latLonToLocalMeters(...)`. Draw each tile bitmap into its exact metric bounding box on the Compose `Canvas`. Because hike areas span $5\text{–}25\text{ km}$, local distortion is negligible and tiles align seamlessly with metric EKF coordinates without reprojecting bitmaps pixel-by-pixel.
* **User-Agent Requirement:** OpenTopoMap tile servers block requests without a descriptive custom `User-Agent` header (e.g., `"IrishHike/1.0 (Android Navigation App)"`). Always set this header in `OsmTileManager.kt`.

---

## 2. EKF & Sensor Fusion Tuning Hints

### 2.1 Keeping the EKF Numerically Stable
* **Matrix Inversion:** For the 2D GPS measurement update ($x, y$), the innovation covariance $\mathbf{S}$ is a $2 \times 2$ matrix. Invert $\mathbf{S}$ analytically in closed form rather than importing a heavy linear algebra library:
  $$\mathbf{S}^{-1} = \frac{1}{S_{00}S_{11} - S_{01}S_{10}} \begin{bmatrix} S_{11} & -S_{01} \\ -S_{10} & S_{00} \end{bmatrix}$$
* **Symmetry & Positive-Definiteness:** After every covariance update $\mathbf{P} = (\mathbf{I} - \mathbf{K}\mathbf{H})\mathbf{P}$ (or Joseph form $\mathbf{P} = (\mathbf{I} - \mathbf{K}\mathbf{H})\mathbf{P}(\mathbf{I} - \mathbf{K}\mathbf{H})^T + \mathbf{K}\mathbf{R}\mathbf{K}^T$), enforce symmetry (`P[i][j] = 0.5 * (P[i][j] + P[j][i])`) and clamp diagonal variances to small positive minimums (e.g., $10^{-4}$) so $\mathbf{P}$ never degenerates.
* **Parameter Clamping:** After every Kalman update, clamp:
  * Stride length $L \in [0.35\text{ m}, 1.35\text{ m}]$
  * Heading bias $b$ wrapped to $[-\pi, \pi]$ (and optionally soft-clamped to $\pm 60^\circ$ so a bad GPS fix cannot spin the compass bias $180^\circ$).

### 2.2 Multi-Pose Heading Extraction (`PdrStepDetector.kt`)
* Hikers hold phones flat in their hand to read the map, hold them upright in a chest harness, or put them upside-down in a trouser pocket.
* Using `SensorManager.getOrientation(R, orientation)` directly suffers from **gimbal lock** when pitch approaches $\pm 90^\circ$ (upright/pocket).
* **Hint:** Instead of `getOrientation()`, extract the forward heading vector directly from the $3 \times 3$ rotation matrix $\mathbf{R}$:
  * Columns/rows of $\mathbf{R}$ give the world-frame East and North components of the phone's local axes ($\mathbf{X}_{\text{phone}}$, $\mathbf{Y}_{\text{phone}}$, $\mathbf{Z}_{\text{phone}}$).
  * When the phone is relatively flat ($|Z_{\text{world}}| > 0.7$), use the phone's top edge ($\mathbf{Y}_{\text{phone}}$) projected onto the horizontal East-North plane.
  * When the phone is tilted upright ($|Z_{\text{world}}| \le 0.7$), use the phone's back face normal ($-\mathbf{Z}_{\text{phone}}$) projected onto the horizontal plane, smoothly blending across the transition zone to avoid heading jumps.

### 2.3 Step Detection False-Positive Filtering
* Picking up the phone or tapping the screen produces sharp accelerometer spikes.
* **Hint:** Require:
  1. Peak acceleration above gravity ($9.81\text{ m/s}^2 + \text{threshold}$, e.g., $10.8\text{ m/s}^2$) followed by a valley below gravity ($< 9.2\text{ m/s}^2$).
  2. Minimum inter-step interval $\ge 250\text{ ms}$ (max 4 steps/sec) and maximum $\le 2000\text{ ms}$.
  3. Require **2 consecutive rhythmic steps** before committing the first step burst when starting from stationary, which eliminates 95% of pocket-fumble false steps.

---

## 3. Navigation State Machine (`Hike.kt`) Hints

### 3.1 Cross-Track Error (XTE) Sign Convention
* Define leg vector $\mathbf{V} = \mathbf{B} - \mathbf{A} = (V_x, V_y)$ and hiker vector $\mathbf{W} = \mathbf{P} - \mathbf{A} = (W_x, W_y)$.
* Using the 2D cross product in our $(x=\text{East}, y=\text{North})$ coordinate system:
  $$\text{XTE} = \frac{W_x V_y - W_y V_x}{\|\mathbf{V}\|}$$
  * If $\text{XTE} > 0$, the hiker is to the **right** of the track (needs to steer **left**).
  * If $\text{XTE} < 0$, the hiker is to the **left** of the track (needs to steer **right**).
* Always guard against zero-length legs ($\|\mathbf{V}\| < 10^{-3}\text{ m}$) when duplicate waypoints exist.

### 3.2 Alert Hysteresis & Spoken Guidance
* Hikers frequently walk right along the $35\text{ m}$ off-course boundary. Without hysteresis, the app will repeatedly announce *"Off course"* every few seconds.
* **Hint:** Use a **Schmitt trigger** (dual thresholds) plus a cooldown timer:
  * Trigger `OFF_COURSE` when $|\text{XTE}| > 35\text{ m}$, and only clear the off-course state when $|\text{XTE}| < 20\text{ m}$.
  * Enforce a per-alert-type cooldown (e.g., $30\text{ seconds}$) unless the deviation worsens significantly (e.g., increases by another $+25\text{ m}$).

---

## 4. Android Background Execution, Audio & UI Performance

### 4.1 Keeping Sensors Alive When Screen is Off
* Android aggressively throttles `SensorManager` and `LocationManager` when the screen locks.
* **Mandatory Setup in `PdrTrackingService.kt`:**
  1. Run as a `FOREGROUND_SERVICE` with `foregroundServiceType="location"` in `AndroidManifest.xml` and an active persistent `Notification`.
  2. Acquire a `PowerManager.PARTIAL_WAKE_LOCK` while tracking is active (and release it immediately on pause/stop).
  3. Request `ACCESS_FINE_LOCATION` and `ACTIVITY_RECOGNITION` permissions at runtime before starting the service.

### 4.2 Media Button Interception (`HikeMediaButtonReceiver.kt`)
* On modern Android (API 26+), static manifest receivers for `MEDIA_BUTTON` are ignored unless an active `MediaSession` is registered and playing (or holding playback state) in `PdrTrackingService`.
* **Hint:** Create a `MediaSession` inside `PdrTrackingService`, set `PlaybackState.STATE_PLAYING` (even with silent audio), and attach a `MediaSession.Callback` overriding `onMediaButtonEvent()`. Count rapid clicks within a $600\text{ ms}$ window using a `Handler`/`Coroutine` debounce to distinguish single, double, and triple presses.

### 4.3 Smooth 60fps Map Rendering with Long Breadcrumb Trails
* Over a 6-hour hike at 1 Hz + 2 steps/sec, breadcrumb lists can exceed $30,000$ points. Rebuilding a `Compose Path` from all $30,000$ points on every frame will drop frames.
* **Hint:**
  1. Decimate stored breadcrumb points by minimum distance (e.g., only append a visual breadcrumb if distance from last breadcrumb $\ge 1.5\text{ m}$).
  2. Viewport-cull or stride-sample historical trail segments when zoomed out so the `Canvas` draws at most $\sim 1,500$ line segments per frame.
  3. Keep `PdrEkfEngine` and `Hike` completely free of `android.*` imports where possible (or behind clean interfaces) so the entire navigation and sensor-fusion test suite runs in milliseconds on the local JVM.