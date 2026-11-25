package com.example.irishhike.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import android.util.Log
import com.example.irishhike.config.BreadcrumbConfig
import com.example.irishhike.config.HikeConfig
import com.example.irishhike.config.MapConfig
import com.example.irishhike.model.Breadcrumb
import com.example.irishhike.model.Route
import com.example.irishhike.ui.map.MapCamera
import com.example.irishhike.ui.map.MapLayerDrawers.drawGridlinesLayer
import com.example.irishhike.ui.map.MapLayerDrawers.drawOsmTilesLayer
import com.example.irishhike.ui.map.MetricBounds
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.hypot

object RouteReportExporter {

    private const val TAG = "RouteReportExporter"

    /**
     * Exports a compact, highly space-efficient A4 Landscape PDF Route Card.
     */
    fun exportRouteCardPdf(context: Context, route: Route, hikeConfig: HikeConfig = HikeConfig()): File? {
        if (route.waypoints.isEmpty()) return null

        val targetDir = HikerTrackExporter.resolveRouteDirectory(context, route.name, route.sourceUri)
        val file = File(targetDir, "${route.name}_Route_Card.pdf")

        val pageWidth = 842
        val pageHeight = 595
        val pdfDoc = PdfDocument()

        val textPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.BLACK
        }

        val linePaint = Paint().apply {
            color = android.graphics.Color.DKGRAY
            strokeWidth = 0.6f
        }

        val headerBgPaint = Paint().apply {
            color = android.graphics.Color.rgb(235, 240, 250)
            style = Paint.Style.FILL
        }

        val waypoints = route.waypoints
        val rowsPerPage = 23
        val totalPages = ((waypoints.size - 1) / rowsPerPage) + 1

        var currentWpIndex = 0
        var cumulativeMinutes = 0.0

        for (pageNum in 1..totalPages) {
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
            val page = pdfDoc.startPage(pageInfo)
            val canvas = page.canvas

            // Page Header
            textPaint.textSize = 13f
            textPaint.isFakeBoldText = true
            canvas.drawText("ROUTE CARD: ${route.name.uppercase()}", 30f, 30f, textPaint)

            textPaint.textSize = 8.5f
            textPaint.isFakeBoldText = false
            val totalKm = route.totalLengthMeters / 1000.0
            canvas.drawText(
                "Total: %.2f km • %d Legs • Pace: %.0f min/km + %.1f min/10m climb • Page %d of %d".format(
                    Locale.US, totalKm, route.numLegs, hikeConfig.paceMinPerKm, hikeConfig.ascentMinPer10m, pageNum, totalPages
                ),
                30f, 44f, textPaint
            )

            val startY = 54f
            val rowHeight = 21f
            val colX = floatArrayOf(
                30f,  // Waypoint Name
                160f, // East
                210f, // North
                260f, // Alt
                300f, // Bearing
                355f, // Dist
                410f, // Leg Time
                465f, // Cumul Time
                525f, // Notes / Comments
                812f  // Right Edge
            )

            // Header Background & Borders
            canvas.drawRect(colX[0], startY, colX.last(), startY + 18f, headerBgPaint)
            canvas.drawLine(colX[0], startY, colX.last(), startY, linePaint)
            canvas.drawLine(colX[0], startY + 18f, colX.last(), startY + 18f, linePaint)

            textPaint.isFakeBoldText = true
            textPaint.textSize = 7.5f
            canvas.drawText("WAYPOINT NAME", colX[0] + 4f, startY + 12f, textPaint)
            canvas.drawText("EAST", colX[1] + 4f, startY + 12f, textPaint)
            canvas.drawText("NORTH", colX[2] + 4f, startY + 12f, textPaint)
            canvas.drawText("ALT", colX[3] + 4f, startY + 12f, textPaint)
            canvas.drawText("BEARING", colX[4] + 4f, startY + 12f, textPaint)
            canvas.drawText("DIST", colX[5] + 4f, startY + 12f, textPaint)
            canvas.drawText("TIME", colX[6] + 4f, startY + 12f, textPaint)
            canvas.drawText("CUMUL", colX[7] + 4f, startY + 12f, textPaint)
            canvas.drawText("NOTES / COMMENTS", colX[8] + 4f, startY + 12f, textPaint)
            textPaint.isFakeBoldText = false

            var y = startY + 18f
            var pageRowCount = 0

            while (currentWpIndex < waypoints.size && pageRowCount < rowsPerPage) {
                val wp = waypoints[currentWpIndex]
                val nextWp = waypoints.getOrNull(currentWpIndex + 1)

                val localE = ((wp.x % 100000.0).toInt().let { if (it < 0) it + 100000 else it }).toString().padStart(5, '0')
                val localN = ((wp.y % 100000.0).toInt().let { if (it < 0) it + 100000 else it }).toString().padStart(5, '0')

                val legBearing = nextWp?.let { wp.bearingTo(it) }
                val legDistM = nextWp?.let { wp.distanceTo(it) }

                val legTimeMin = if (nextWp != null && legDistM != null) {
                    val distKm = legDistM / 1000.0
                    val climbM = (nextWp.altitude - wp.altitude).coerceAtLeast(0.0)
                    (distKm * hikeConfig.paceMinPerKm) + (climbM / 10.0 * hikeConfig.ascentMinPer10m)
                } else null

                if (legTimeMin != null) {
                    cumulativeMinutes += legTimeMin
                }

                val rowBaseline = y + 14f
                textPaint.textSize = 8f
                canvas.drawText("${currentWpIndex + 1}. ${wp.name}", colX[0] + 4f, rowBaseline, textPaint)
                canvas.drawText(localE, colX[1] + 4f, rowBaseline, textPaint)
                canvas.drawText(localN, colX[2] + 4f, rowBaseline, textPaint)
                canvas.drawText("%.0fm".format(wp.altitude), colX[3] + 4f, rowBaseline, textPaint)

                if (legBearing != null && legDistM != null && legTimeMin != null) {
                    canvas.drawText("%03.0f°".format(legBearing), colX[4] + 4f, rowBaseline, textPaint)
                    canvas.drawText(
                        if (legDistM >= 1000) "%.2fkm".format(legDistM / 1000.0) else "%.0fm".format(legDistM),
                        colX[5] + 4f, rowBaseline, textPaint
                    )
                    canvas.drawText("%.0fm".format(legTimeMin), colX[6] + 4f, rowBaseline, textPaint)

                    val cumulH = (cumulativeMinutes / 60).toInt()
                    val cumulM = (cumulativeMinutes % 60).toInt()
                    canvas.drawText("%02d:%02d".format(cumulH, cumulM), colX[7] + 4f, rowBaseline, textPaint)
                } else {
                    canvas.drawText("Finish", colX[4] + 4f, rowBaseline, textPaint)
                }

                y += rowHeight
                canvas.drawLine(colX[0], y, colX.last(), y, linePaint)

                currentWpIndex++
                pageRowCount++
            }

            for (cx in colX) {
                canvas.drawLine(cx, startY, cx, y, linePaint)
            }

            textPaint.textSize = 7f
            canvas.drawText(
                "Naismith Rule: %.0f min/km + %.1f min/10m ascent. Irish Grid (TM65).".format(
                    hikeConfig.paceMinPerKm, hikeConfig.ascentMinPer10m
                ),
                30f, pageHeight - 14f, textPaint
            )

            pdfDoc.finishPage(page)
        }

        return try {
            FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
            pdfDoc.close()
            Log.i(TAG, "Exported Route Card PDF: ${file.absolutePath}")
            file
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing PDF: ${e.message}", e)
            pdfDoc.close()
            null
        }
    }

    /**
     * Exports a map image of the route waypoints that adheres to the user's MapConfig.
     */
    fun exportRouteMapImage(context: Context, route: Route, mapConfig: MapConfig = MapConfig()): File? {
        if (route.waypoints.isEmpty()) return null

        val targetDir = HikerTrackExporter.resolveRouteDirectory(context, route.name, route.sourceUri)
        val file = File(targetDir, "${route.name}_Map.png")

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

        val spanX = maxX - minX
        val spanY = maxY - minY
        val isLandscape = spanX >= spanY

        val imgWidth = if (isLandscape) 1920 else 1200
        val imgHeight = if (isLandscape) 1200 else 1920

        val padding = maxOf(400.0, maxOf(spanX, spanY) * 0.15)
        val bounds = MetricBounds(minX - padding, maxX + padding, minY - padding, maxY + padding)

        val bitmap = Bitmap.createBitmap(imgWidth, imgHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val camera = MapCamera(
            widthPx = imgWidth.toFloat(),
            heightPx = imgHeight.toFloat(),
            zoomScale = 1f,
            panOffset = androidx.compose.ui.geometry.Offset.Zero,
            isLegView = false,
            baseBounds = bounds
        )

        canvas.drawColor(android.graphics.Color.parseColor("#0F172A"))

        // Render offline topo tiles if enabled
        if (mapConfig.showOsmBackground) {
            val sharedTilePaint = Paint().apply { isAntiAlias = true; isFilterBitmap = true }
            val sharedPolyMatrix = android.graphics.Matrix()
            val sharedSrcPoly = floatArrayOf(0f, 0f, 256f, 0f, 256f, 256f, 0f, 256f)
            val sharedDstPoly = FloatArray(8)

            val autoZoom = kotlin.math.round(kotlin.math.log2(93113.0 * camera.currentScale)).toInt().coerceIn(8, 17)
            val tiles = OsmTileManager.getTilesForArea(bounds.minX, bounds.maxX, bounds.minY, bounds.maxY, autoZoom.coerceAtMost(14))

            for (tile in tiles) {
                val nw = camera.toScreenOffset(tile.nwMetric.x, tile.nwMetric.y)
                val ne = camera.toScreenOffset(tile.neMetric.x, tile.neMetric.y)
                val se = camera.toScreenOffset(tile.seMetric.x, tile.seMetric.y)
                val sw = camera.toScreenOffset(tile.swMetric.x, tile.swMetric.y)

                sharedDstPoly[0] = nw.x; sharedDstPoly[1] = nw.y
                sharedDstPoly[2] = ne.x; sharedDstPoly[3] = ne.y
                sharedDstPoly[4] = se.x; sharedDstPoly[5] = se.y
                sharedDstPoly[6] = sw.x; sharedDstPoly[7] = sw.y

                sharedPolyMatrix.reset()
                if (sharedPolyMatrix.setPolyToPoly(sharedSrcPoly, 0, sharedDstPoly, 0, 4)) {
                    val tileBmp = OsmTileManager.getTileBitmap(context, tile.zoom, tile.tileX, tile.tileY)
                    if (tileBmp != null) {
                        canvas.save()
                        canvas.concat(sharedPolyMatrix)
                        canvas.drawBitmap(tileBmp.asAndroidBitmap(), 0f, 0f, sharedTilePaint)
                        canvas.restore()
                    }
                }
            }
        }

        // Draw route segments
        val legPaint = Paint().apply {
            color = android.graphics.Color.parseColor("#10B981")
            strokeWidth = 6f
            style = Paint.Style.STROKE
            isAntiAlias = true
        }

        for (i in 0 until route.waypoints.size - 1) {
            val p1 = camera.toScreenOffset(route.waypoints[i].x, route.waypoints[i].y)
            val p2 = camera.toScreenOffset(route.waypoints[i + 1].x, route.waypoints[i + 1].y)
            canvas.drawLine(p1.x, p1.y, p2.x, p2.y, legPaint)
        }

        // Draw waypoints if enabled in MapConfig
        if (mapConfig.showWaypoints) {
            val wpBgPaint = Paint().apply { color = android.graphics.Color.WHITE; style = Paint.Style.FILL; isAntiAlias = true }
            val wpDotPaint = Paint().apply { color = android.graphics.Color.parseColor("#0284C7"); style = Paint.Style.FILL; isAntiAlias = true }
            val wpTextPaint = Paint().apply {
                color = android.graphics.Color.WHITE
                textSize = 24f
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
                isAntiAlias = true
            }
            val labelPaint = Paint().apply {
                color = android.graphics.Color.WHITE
                textSize = 20f
                isFakeBoldText = true
                isAntiAlias = true
                setShadowLayer(4f, 1f, 1f, android.graphics.Color.BLACK)
            }

            route.waypoints.forEachIndexed { idx, wp ->
                val pt = camera.toScreenOffset(wp.x, wp.y)
                canvas.drawCircle(pt.x, pt.y, 22f, wpBgPaint)
                canvas.drawCircle(pt.x, pt.y, 19f, wpDotPaint)
                canvas.drawText("${idx + 1}", pt.x, pt.y + 8f, wpTextPaint)

                val label = when {
                    mapConfig.showWaypointNames && mapConfig.showWaypointHeights -> "${wp.name} (%.0fm)".format(wp.altitude)
                    mapConfig.showWaypointNames -> wp.name
                    mapConfig.showWaypointHeights -> "%.0fm".format(wp.altitude)
                    else -> ""
                }
                if (label.isNotEmpty()) {
                    canvas.drawText(label, pt.x + 28f, pt.y + 6f, labelPaint)
                }
            }
        }

        return try {
            FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            file
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Exports a high-resolution image of the recorded breadcrumb track over the map.
     */
    fun exportTrackImage(
        context: Context,
        route: Route?,
        breadcrumbs: List<Breadcrumb>,
        mapConfig: MapConfig = MapConfig(),
        breadcrumbConfig: BreadcrumbConfig = BreadcrumbConfig()
    ): File? {
        if (breadcrumbs.isEmpty()) return null

        val routeName = route?.name ?: "Track"
        val targetDir = HikerTrackExporter.resolveRouteDirectory(context, routeName, route?.sourceUri)
        val file = File(targetDir, "${routeName}_Track_Map.png")

        var minX = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE

        breadcrumbs.forEach { bc ->
            if (bc.location.x < minX) minX = bc.location.x
            if (bc.location.x > maxX) maxX = bc.location.x
            if (bc.location.y < minY) minY = bc.location.y
            if (bc.location.y > maxY) maxY = bc.location.y
        }
        route?.waypoints?.forEach { wp ->
            if (wp.x < minX) minX = wp.x
            if (wp.x > maxX) maxX = wp.x
            if (wp.y < minY) minY = wp.y
            if (wp.y > maxY) maxY = wp.y
        }

        val spanX = (maxX - minX).coerceAtLeast(100.0)
        val spanY = (maxY - minY).coerceAtLeast(100.0)
        val isLandscape = spanX >= spanY

        val imgWidth = if (isLandscape) 1920 else 1200
        val imgHeight = if (isLandscape) 1200 else 1920

        val padding = maxOf(400.0, maxOf(spanX, spanY) * 0.15)
        val bounds = MetricBounds(minX - padding, maxX + padding, minY - padding, maxY + padding)

        val bitmap = Bitmap.createBitmap(imgWidth, imgHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val camera = MapCamera(
            widthPx = imgWidth.toFloat(),
            heightPx = imgHeight.toFloat(),
            zoomScale = 1f,
            panOffset = androidx.compose.ui.geometry.Offset.Zero,
            isLegView = false,
            baseBounds = bounds
        )

        canvas.drawColor(android.graphics.Color.parseColor("#0F172A"))

        // Render offline topo tiles if enabled
        if (mapConfig.showOsmBackground) {
            val sharedTilePaint = Paint().apply { isAntiAlias = true; isFilterBitmap = true }
            val sharedPolyMatrix = android.graphics.Matrix()
            val sharedSrcPoly = floatArrayOf(0f, 0f, 256f, 0f, 256f, 256f, 0f, 256f)
            val sharedDstPoly = FloatArray(8)

            val autoZoom = kotlin.math.round(kotlin.math.log2(93113.0 * camera.currentScale)).toInt().coerceIn(8, 17)
            val tiles = OsmTileManager.getTilesForArea(bounds.minX, bounds.maxX, bounds.minY, bounds.maxY, autoZoom.coerceAtMost(14))

            for (tile in tiles) {
                val nw = camera.toScreenOffset(tile.nwMetric.x, tile.nwMetric.y)
                val ne = camera.toScreenOffset(tile.neMetric.x, tile.neMetric.y)
                val se = camera.toScreenOffset(tile.seMetric.x, tile.seMetric.y)
                val sw = camera.toScreenOffset(tile.swMetric.x, tile.swMetric.y)

                sharedDstPoly[0] = nw.x; sharedDstPoly[1] = nw.y
                sharedDstPoly[2] = ne.x; sharedDstPoly[3] = ne.y
                sharedDstPoly[4] = se.x; sharedDstPoly[5] = se.y
                sharedDstPoly[6] = sw.x; sharedDstPoly[7] = sw.y

                sharedPolyMatrix.reset()
                if (sharedPolyMatrix.setPolyToPoly(sharedSrcPoly, 0, sharedDstPoly, 0, 4)) {
                    val tileBmp = OsmTileManager.getTileBitmap(context, tile.zoom, tile.tileX, tile.tileY)
                    if (tileBmp != null) {
                        canvas.save()
                        canvas.concat(sharedPolyMatrix)
                        canvas.drawBitmap(tileBmp.asAndroidBitmap(), 0f, 0f, sharedTilePaint)
                        canvas.restore()
                    }
                }
            }
        }

        // Draw Route Line
        if (route != null) {
            val routePaint = Paint().apply {
                color = android.graphics.Color.parseColor("#38BDF8")
                strokeWidth = 4f
                style = Paint.Style.STROKE
                isAntiAlias = true
            }
            for (i in 0 until route.waypoints.size - 1) {
                val p1 = camera.toScreenOffset(route.waypoints[i].x, route.waypoints[i].y)
                val p2 = camera.toScreenOffset(route.waypoints[i + 1].x, route.waypoints[i + 1].y)
                canvas.drawLine(p1.x, p1.y, p2.x, p2.y, routePaint)
            }
        }

        // Draw Breadcrumb Trail
        val bcLinePaint = Paint().apply {
            color = android.graphics.Color.parseColor("#EF4444")
            strokeWidth = 3f
            style = Paint.Style.STROKE
            isAntiAlias = true
        }
        val bcDotPaint = Paint().apply {
            color = android.graphics.Color.parseColor("#EF4444")
            style = Paint.Style.FILL
            isAntiAlias = true
        }

        for (i in 1 until breadcrumbs.size) {
            val p1 = camera.toScreenOffset(breadcrumbs[i - 1].location.x, breadcrumbs[i - 1].location.y)
            val p2 = camera.toScreenOffset(breadcrumbs[i].location.x, breadcrumbs[i].location.y)
            canvas.drawLine(p1.x, p1.y, p2.x, p2.y, bcLinePaint)
            canvas.drawCircle(p2.x, p2.y, 4f, bcDotPaint)
        }

        return try {
            FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            file
        } catch (e: Exception) {
            null
        }
    }
}