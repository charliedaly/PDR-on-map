package com.example.irishhike.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.irishhike.model.Location
import com.example.irishhike.model.Route
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object OsmTileManager {

    private val memoryCache = LruCache<String, ImageBitmap>(1000)
    private val cornerCache = LruCache<String, MetricTileCorners>(1000)
    private val loadingKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    const val IRELAND_MIN_LAT = 51.4
    const val IRELAND_MAX_LAT = 55.4
    const val IRELAND_MIN_LON = -10.5
    const val IRELAND_MAX_LON = -5.5

    val tileCacheVersion = androidx.compose.runtime.mutableIntStateOf(0)

    fun clearCache() {
        memoryCache.evictAll()
        cornerCache.evictAll()
        tileCacheVersion.intValue++
    }

    fun lonToTileX(lon: Double, zoom: Int): Int = OsmTileProjectionUtils.lonToTileX(lon, zoom)

    fun latToTileY(lat: Double, zoom: Int): Int = OsmTileProjectionUtils.latToTileY(lat, zoom)

    fun getTileCorners(zoom: Int, tileX: Int, tileY: Int): MetricTileCorners {
        val cacheKey = "$zoom/$tileX/$tileY"
        cornerCache.get(cacheKey)?.let { return it }

        val corners = OsmTileProjectionUtils.tileToMetricCorners(zoom, tileX, tileY)
        cornerCache.put(cacheKey, corners)
        return corners
    }

    fun hasTileOnDiskOrCache(context: Context, zoom: Int, tileX: Int, tileY: Int): Boolean {
        val cacheKey = "$zoom/$tileX/$tileY"
        if (memoryCache.get(cacheKey) != null) return true
        val tileFile = File(context.filesDir, "tiles_topo/$zoom/$tileX/$tileY.png")
        if (tileFile.exists() && tileFile.length() > 0L) return true

        return try {
            context.assets.open("tiles_topo/$zoom/$tileX/$tileY.png").use { true }
        } catch (_: Exception) {
            false
        }
    }

    @OptIn(DelicateCoroutinesApi::class)
    fun getTileBitmapFromCacheOnly(
        context: Context,
        zoom: Int,
        tileX: Int,
        tileY: Int,
        allowNetwork: Boolean = true // <-- Network gate
    ): ImageBitmap? {
        val cacheKey = "$zoom/$tileX/$tileY"
        memoryCache.get(cacheKey)?.let { return it }

        if (!loadingKeys.add(cacheKey)) return null

        GlobalScope.launch(Dispatchers.IO) {
            try {
                var pZoom = zoom
                var pX = tileX
                var pY = tileY
                var foundBitmap: Bitmap? = null

                // 1. Search current and parent zoom levels locally on disk / assets
                while (pZoom >= 8) {
                    val pFile = File(context.filesDir, "tiles_topo/$pZoom/$pX/$pY.png")
                    if (pFile.exists() && pFile.length() > 0L) {
                        foundBitmap = BitmapFactory.decodeFile(pFile.absolutePath)
                    }

                    if (foundBitmap == null) {
                        try {
                            context.assets.open("tiles_topo/$pZoom/$pX/$pY.png").use { stream ->
                                foundBitmap = BitmapFactory.decodeStream(stream)
                            }
                        } catch (_: Exception) {
                        }
                    }

                    if (foundBitmap != null) {
                        break
                    }

                    pZoom--
                    pX /= 2
                    pY /= 2
                }

                // 2. Only fetch over HTTP if network is allowed (disabled during hike)
                if (foundBitmap == null && allowNetwork) {
                    try {
                        val subdomains = arrayOf("a", "b", "c")
                        val server = subdomains[(tileX + tileY) % 3]
                        val tileDir = File(context.filesDir, "tiles_topo/$zoom/$tileX")
                        if (!tileDir.exists()) tileDir.mkdirs()
                        val tileFile = File(tileDir, "$tileY.png")

                        val url =
                            URL("https://$server.tile.opentopomap.org/$zoom/$tileX/$tileY.png")
                        val conn = url.openConnection() as HttpURLConnection
                        conn.setRequestProperty(
                            "User-Agent",
                            "IrishHike/2.0 (Android Hillwalking App; polite-fetch)"
                        )
                        conn.connectTimeout = 4000
                        conn.readTimeout = 4000

                        if (conn.responseCode == 200) {
                            conn.inputStream.use { input ->
                                FileOutputStream(tileFile).use { output ->
                                    input.copyTo(output)
                                }
                            }
                            if (tileFile.exists() && tileFile.length() > 0L) {
                                foundBitmap = BitmapFactory.decodeFile(tileFile.absolutePath)
                                pZoom = zoom
                                pX = tileX
                                pY = tileY
                            }
                        }
                    } catch (_: Exception) {
                    }
                }

                val bmp = foundBitmap
                if (bmp != null) {
                    val deltaZ = zoom - pZoom
                    if (deltaZ == 0) {
                        memoryCache.put(cacheKey, bmp.asImageBitmap())
                    } else {
                        // Digital parent tile upscaling
                        val subGridSize = 1 shl deltaZ
                        val subSize = (256 / subGridSize).coerceAtLeast(1)
                        val subX = tileX % subGridSize
                        val subY = tileY % subGridSize
                        val cropX = (subX * subSize).coerceIn(0, 256 - subSize)
                        val cropY = (subY * subSize).coerceIn(0, 256 - subSize)

                        val croppedBitmap = Bitmap.createBitmap(bmp, cropX, cropY, subSize, subSize)
                        val scaledBitmap = Bitmap.createScaledBitmap(croppedBitmap, 256, 256, true)
                        memoryCache.put(cacheKey, scaledBitmap.asImageBitmap())
                    }
                    notifyTileCacheUpdated()
                }
            } catch (_: Exception) {
            } finally {
                loadingKeys.remove(cacheKey)
            }
        }

        return null
    }

    private var pendingNotifyJob: kotlinx.coroutines.Job? = null

    @OptIn(DelicateCoroutinesApi::class)
    @Synchronized
    private fun notifyTileCacheUpdated() {
        pendingNotifyJob?.cancel()
        pendingNotifyJob = GlobalScope.launch(Dispatchers.Main) {
            delay(60L)
            tileCacheVersion.intValue++
        }
    }

    fun getTilesForArea(
        minX: Double,
        maxX: Double,
        minY: Double,
        maxY: Double,
        zoom: Int = 10
    ): List<MetricTileCorners> {
        return OsmTileProjectionUtils.getTilesForMetricArea(minX, maxX, minY, maxY, zoom)
    }

    @OptIn(DelicateCoroutinesApi::class)
    fun getTileBitmap(
        context: Context,
        zoom: Int,
        tileX: Int,
        tileY: Int,
        allowNetwork: Boolean = true
    ): ImageBitmap? {
        val cacheKey = "$zoom/$tileX/$tileY"
        memoryCache.get(cacheKey)?.let { return it }

        getTileBitmapFromCacheOnly(context, zoom, tileX, tileY, allowNetwork)
        return null
    }

    fun calculateRouteCorridorAreaSqKm(route: Route, bufferRadiusKm: Double = 0.6): Double {
        val lengthKm = route.totalLengthMeters / 1000.0
        val corridorWidthKm = bufferRadiusKm * 2.0
        val stripArea = lengthKm * corridorWidthKm
        val endCapsArea = Math.PI * bufferRadiusKm * bufferRadiusKm
        return stripArea + endCapsArea
    }

    /**
     * Downloads offline topo tiles along the route corridor.
     * Enforces the 4x area-to-zoom step-down rule against user-configured maxAreaSqKm.
     */
    suspend fun downloadRouteAreaTiles(
        context: Context,
        route: Route,
        maxAreaSqKm: Double = 50.0,
        baseMaxZoom: Int = 14,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): Int = withContext(Dispatchers.IO) {
        if (route.waypoints.isEmpty()) return@withContext 0

        val corridorArea = calculateRouteCorridorAreaSqKm(route, bufferRadiusKm = 0.6)
        val excessRatio = corridorArea / maxAreaSqKm.coerceAtLeast(1.0)

        // 4x Area Rule: Every 4x multiple of excess area reduces max pre-download zoom by 1
        val zoomReduction = if (excessRatio > 1.0) {
            (kotlin.math.ln(excessRatio) / kotlin.math.ln(4.0)).toInt()
        } else {
            0
        }
        val effectiveMaxZoom = (baseMaxZoom - zoomReduction).coerceIn(10, baseMaxZoom)

        Log.i(
            "OsmTileManager",
            "Route corridor area: %.1f km² (Budget: %.0f km², Ratio: %.1fx) -> Target Max Zoom: %d".format(
                corridorArea, maxAreaSqKm, excessRatio, effectiveMaxZoom
            )
        )

        // 1. Sample points along all legs of the route every 400 meters
        val sampledPoints = mutableListOf<Location>()
        if (route.legs.isNotEmpty()) {
            for (leg in route.legs) {
                val start = leg.start
                val target = leg.target
                val dist = leg.distanceMeters
                val steps = (dist / 400.0).toInt().coerceAtLeast(1)
                for (s in 0..steps) {
                    val t = s.toDouble() / steps
                    val x = start.x + t * (target.x - start.x)
                    val y = start.y + t * (target.y - start.y)
                    sampledPoints.add(Location(x, y))
                }
            }
        } else {
            sampledPoints.addAll(route.waypoints)
        }

        val latLonPoints = sampledPoints.map { CoordinateUtils.metricToLatLon(it) }

        // 2. Build unique corridor tile set for zooms 10..effectiveMaxZoom
        val targetZooms = (10..effectiveMaxZoom).toList()
        val tilesToDownload = LinkedHashSet<Triple<Int, Int, Int>>()

        for (z in targetZooms) {
            for (pt in latLonPoints) {
                val tx = lonToTileX(pt.second, z)
                val ty = latToTileY(pt.first, z)

                // 1-tile buffer ring creates ~600m - 1km corridor
                for (dx in -1..1) {
                    for (dy in -1..1) {
                        tilesToDownload.add(Triple(z, tx + dx, ty + dy))
                    }
                }
            }
        }

        // 3. Skip tiles already downloaded and cached locally
        val missingTiles = tilesToDownload.filter { (z, x, y) ->
            val file = File(context.filesDir, "tiles_topo/$z/$x/$y.png")
            !file.exists() || file.length() == 0L
        }

        val total = missingTiles.size
        if (total == 0) {
            TileDownloadManifest.markRouteDownloaded(context, route.name)
            return@withContext 0
        }

        Log.i("OsmTileManager", "Downloading $total missing corridor tiles for '${route.name}'")

        var downloaded = 0
        var successCount = 0
        var consecutiveErrors = 0

        for (tile in missingTiles) {
            val (z, x, y) = tile
            val tileDir = File(context.filesDir, "tiles_topo/$z/$x")
            if (!tileDir.exists()) tileDir.mkdirs()
            val tileFile = File(tileDir, "$y.png")

            try {
                val subdomains = arrayOf("a", "b", "c")
                val server = subdomains[(x + y) % 3]
                val tileUrl = "https://$server.tile.opentopomap.org/$z/$x/$y.png"
                val conn = URL(tileUrl).openConnection() as HttpURLConnection
                conn.setRequestProperty(
                    "User-Agent",
                    "IrishHike/2.0 (Android Hillwalking App; polite-fetch)"
                )
                conn.connectTimeout = 5000
                conn.readTimeout = 5000

                when (conn.responseCode) {
                    200 -> {
                        conn.inputStream.use { input ->
                            FileOutputStream(tileFile).use { output -> input.copyTo(output) }
                        }
                        if (tileFile.length() > 0) {
                            successCount++
                            consecutiveErrors = 0
                        }
                        delay(80L)
                    }

                    429, 503 -> {
                        consecutiveErrors++
                        Log.w(
                            "OsmTileManager",
                            "Throttled HTTP ${conn.responseCode}. Backing off 8s..."
                        )
                        if (consecutiveErrors >= 3) {
                            Log.e("OsmTileManager", "Server rate limit hit. Halting batch.")
                            break
                        }
                        delay(8000L)
                    }

                    else -> delay(100L)
                }
            } catch (e: Exception) {
                Log.e("OsmTileManager", "Failed tile $z/$x/$y: ${e.message}")
            }

            downloaded++
            onProgress(downloaded, total)
        }

        clearCache()
        TileDownloadManifest.markRouteDownloaded(context, route.name)
        return@withContext successCount
    }
}

object TileDownloadManifest {
    private val downloadedRoutes = mutableSetOf<String>()
    private var isLoaded = false

    fun isRouteDownloaded(context: Context, routeName: String): Boolean {
        ensureLoaded(context)
        return downloadedRoutes.contains(routeName)
    }

    fun markRouteDownloaded(context: Context, routeName: String) {
        ensureLoaded(context)
        downloadedRoutes.add(routeName)
        save(context)
    }

    private fun ensureLoaded(context: Context) {
        if (isLoaded) return
        try {
            val prefs = context.getSharedPreferences("osm_tile_manifest", Context.MODE_PRIVATE)
            val set = prefs.getStringSet("downloaded_routes", emptySet()) ?: emptySet()
            downloadedRoutes.clear()
            downloadedRoutes.addAll(set)
            isLoaded = true
        } catch (_: Exception) {}
    }

    private fun save(context: Context) {
        try {
            val prefs = context.getSharedPreferences("osm_tile_manifest", Context.MODE_PRIVATE)
            prefs.edit()
                .putStringSet("downloaded_routes", downloadedRoutes.toSet())
                .apply()
        } catch (_: Exception) {}
    }
}