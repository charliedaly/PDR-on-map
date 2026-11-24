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
import java.io.InputStream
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

        // Check bundled app assets
        return try {
            context.assets.open("tiles_topo/$zoom/$tileX/$tileY.png").use { true }
        } catch (_: Exception) {
            false
        }
    }

    @OptIn(DelicateCoroutinesApi::class)
    fun getTileBitmapFromCacheOnly(context: Context, zoom: Int, tileX: Int, tileY: Int): ImageBitmap? {
        val cacheKey = "$zoom/$tileX/$tileY"
        memoryCache.get(cacheKey)?.let { return it }

        if (!loadingKeys.add(cacheKey)) return null

        GlobalScope.launch(Dispatchers.IO) {
            try {
                var pZoom = zoom
                var pX = tileX
                var pY = tileY

                while (pZoom >= 8) {
                    var parentBitmap: Bitmap? = null

                    // 1. Check local file storage
                    val pFile = File(context.filesDir, "tiles_topo/$pZoom/$pX/$pY.png")
                    if (pFile.exists() && pFile.length() > 0) {
                        parentBitmap = BitmapFactory.decodeFile(pFile.absolutePath)
                    }

                    // 2. Fallback to bundled assets
                    if (parentBitmap == null) {
                        try {
                            val assetBitmap = context.assets.open("tiles_topo/$pZoom/$pX/$pY.png").use { stream ->
                                BitmapFactory.decodeStream(stream)
                            }
                            if (assetBitmap != null) {
                                parentBitmap = assetBitmap
                            }
                        } catch (_: Exception) {}
                    }

                    if (parentBitmap != null) {
                        val deltaZ = zoom - pZoom
                        if (deltaZ == 0) {
                            memoryCache.put(cacheKey, parentBitmap.asImageBitmap())
                        } else {
                            val subGridSize = 1 shl deltaZ
                            val subSize = (256 / subGridSize).coerceAtLeast(1)

                            val subX = tileX % subGridSize
                            val subY = tileY % subGridSize

                            val cropX = (subX * subSize).coerceIn(0, 256 - subSize)
                            val cropY = (subY * subSize).coerceIn(0, 256 - subSize)

                            val croppedBitmap = Bitmap.createBitmap(parentBitmap, cropX, cropY, subSize, subSize)
                            val scaledBitmap = Bitmap.createScaledBitmap(croppedBitmap, 256, 256, true)
                            memoryCache.put(cacheKey, scaledBitmap.asImageBitmap())
                        }
                        notifyTileCacheUpdated()
                        return@launch
                    }
                    pZoom--
                    pX /= 2
                    pY /= 2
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
        if (pendingNotifyJob?.isActive == true) return
        pendingNotifyJob = GlobalScope.launch(Dispatchers.Main) {
            delay(100L)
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
    fun getTileBitmap(context: Context, zoom: Int, tileX: Int, tileY: Int): ImageBitmap? {
        val cacheKey = "$zoom/$tileX/$tileY"
        memoryCache.get(cacheKey)?.let { return it }

        getTileBitmapFromCacheOnly(context, zoom, tileX, tileY)
        return null
    }

    suspend fun downloadRouteAreaTiles(
        context: Context,
        route: Route,
        zoomLevels: List<Int> = listOf(10, 11, 12, 13, 14, 15, 16, 17),
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): Int = withContext(Dispatchers.IO) {
        if (route.waypoints.isEmpty()) return@withContext 0

        var minX = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE

        route.waypoints.forEach { wp ->
            if (wp.x < minX) minX = wp.x
            if (wp.x > maxX) maxX = wp.x
            if (wp.y < minY) minY = wp.y
            if (wp.y > maxY) maxY = wp.y
        }

        minX -= 1000.0
        maxX += 1000.0
        minY -= 1000.0
        maxY += 1000.0

        val swLatLon = CoordinateUtils.metricToLatLon(Location(minX, minY))
        val neLatLon = CoordinateUtils.metricToLatLon(Location(maxX, maxY))

        val minLat = minOf(swLatLon.first, neLatLon.first)
        val maxLat = maxOf(swLatLon.first, neLatLon.first)
        val minLon = minOf(swLatLon.second, neLatLon.second)
        val maxLon = maxOf(swLatLon.second, neLatLon.second)

        val totalTilesList = mutableListOf<Triple<Int, Int, Int>>()

        for (z in zoomLevels) {
            val minTileX = lonToTileX(minLon, z)
            val maxTileX = lonToTileX(maxLon, z)
            val minTileY = latToTileY(maxLat, z)
            val maxTileY = latToTileY(minLat, z)

            for (x in minTileX..maxTileX) {
                for (y in minTileY..maxTileY) {
                    totalTilesList.add(Triple(z, x, y))
                }
            }
        }

        val total = totalTilesList.size
        var downloaded = 0
        var successCount = 0
        var consecutiveErrors = 0

        Log.i("OsmTileManager", "Background downloading $total route tiles for '${route.name}'")

        for (tile in totalTilesList) {
            val (z, x, y) = tile
            val tileDir = File(context.filesDir, "tiles_topo/$z/$x")
            if (!tileDir.exists()) tileDir.mkdirs()

            val tileFile = File(tileDir, "$y.png")
            if (!tileFile.exists() || tileFile.length() == 0L) {
                try {
                    val subdomains = arrayOf("a", "b", "c")
                    val server = subdomains[(x + y) % 3]
                    val tileUrl = "https://$server.tile.opentopomap.org/$z/$x/$y.png"
                    val conn = URL(tileUrl).openConnection() as HttpURLConnection
                    conn.setRequestProperty("User-Agent", "IrishHike/2.0 (Android Hillwalking App; polite-background-fetch)")
                    conn.connectTimeout = 8000
                    conn.readTimeout = 8000

                    when (conn.responseCode) {
                        200 -> {
                            conn.inputStream.use { input ->
                                FileOutputStream(tileFile).use { output ->
                                    input.copyTo(output)
                                }
                            }
                            if (tileFile.length() > 0) {
                                successCount++
                                consecutiveErrors = 0
                            }
                            delay(80L)
                        }
                        429, 503 -> {
                            consecutiveErrors++
                            Log.w("OsmTileManager", "Server throttling HTTP ${conn.responseCode} on $z/$x/$y. Backing off 8s...")
                            if (consecutiveErrors >= 3) {
                                Log.e("OsmTileManager", "Throttled repeatedly. Halting download batch to respect server policy.")
                                break
                            }
                            delay(8000L)
                        }
                        else -> {
                            Log.w("OsmTileManager", "HTTP ${conn.responseCode} for tile $z/$x/$y")
                            delay(100L)
                        }
                    }
                } catch (e: Exception) {
                    Log.e("OsmTileManager", "Failed tile $z/$x/$y: ${e.message}")
                }
            } else {
                successCount++
            }
            downloaded++
            onProgress(downloaded, total)
        }

        clearCache()
        TileDownloadManifest.markRouteDownloaded(context, route.name)
        Log.i("OsmTileManager", "Completed route area tile downloads: $successCount / $total ready.")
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