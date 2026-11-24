package com.example.irishhike.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Environment
import android.util.Log
import com.example.irishhike.model.Route
import com.example.irishhike.ui.map.MapCamera
import com.example.irishhike.ui.map.MapLayerDrawers.drawOsmTilesLayer
import com.example.irishhike.ui.map.MetricBounds
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.hypot

object RouteReportExporter {

    private const val TAG = "RouteReportExporter"

    /**
     * Exports a landscape A4 PDF Route Card with all waypoints, coordinates, bearings,
     * distances, Naismith leg times, cumulative times, and handwritten comment space.
     */
    fun exportRouteCardPdf(context: Context, route: Route): File? {
        if (route.waypoints.isEmpty()) return null

        val targetDir = HikerTrackExporter.resolveRouteDirectory(context, route.name, route.sourceUri)
        val file = File(targetDir, "${route.name}_Route_Card.pdf")

        // A4 Landscape dimensions at 72 dpi: 842 x 595 points
        val pageWidth = 842
        val pageHeight = 595
        val pdfDoc = PdfDocument()

        val textPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.BLACK
        }

        val linePaint = Paint().apply {
            color = android.graphics.Color.DKGRAY
            strokeWidth = 0.8f
        }

        val headerBgPaint = Paint().apply {
            color = android.graphics.Color.rgb(230, 235, 245)
            style = Paint.Style.FILL
        }

        val waypoints = route.waypoints
        val rowsPerPage = 14
        val totalPages = ((waypoints.size - 1) / rowsPerPage) + 1

        var currentWpIndex = 0
        var cumulativeMinutes = 0.0

        for (pageNum in 1..totalPages) {
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
            val page = pdfDoc.startPage(pageInfo)
            val canvas = page.canvas

            // Page Header
            textPaint.textSize = 15f
            textPaint.isFakeBoldText = true
            canvas.drawText("ROUTE CARD: ${route.name.uppercase()}", 40f, 40f, textPaint)

            textPaint.textSize = 9.5f
            textPaint.isFakeBoldText = false
            val totalKm = route.totalLengthMeters / 1000.0
            canvas.drawText(
                "Total Distance: %.2f km • Legs: %d • Page %d of %d".format(
                    Locale.US, totalKm, route.numLegs, pageNum, totalPages
                ),
                40f, 56f, textPaint
            )

            // Table Columns Definition (x coordinates)
            val startY = 72f
            val rowHeight = 30f
            val colX = floatArrayOf(
                40f,  // # & Name
                175f, // Easting (local)
                235f, // Northing (local)
                295f, // Alt
                340f, // Bearing
                400f, // Distance
                465f, // Leg Time
                530f, // Cumul Time
                600f, // Notes / Comments
                802f  // Table Right Edge
            )

            // Header Background & Borders
            canvas.drawRect(colX[0], startY, colX.last(), startY + 22f, headerBgPaint)
            canvas.drawLine(colX[0], startY, colX.last(), startY, linePaint)
            canvas.drawLine(colX[0], startY + 22f, colX.last(), startY + 22f, linePaint)

            textPaint.isFakeBoldText = true
            textPaint.textSize = 8.5f
            canvas.drawText("WAYPOINT NAME", colX[0] + 5f, startY + 15f, textPaint)
            canvas.drawText("EAST", colX[1] + 5f, startY + 15f, textPaint)
            canvas.drawText("NORTH", colX[2] + 5f, startY + 15f, textPaint)
            canvas.drawText("ALT", colX[3] + 5f, startY + 15f, textPaint)
            canvas.drawText("BEARING", colX[4] + 5f, startY + 15f, textPaint)
            canvas.drawText("DIST", colX[5] + 5f, startY + 15f, textPaint)
            canvas.drawText("TIME", colX[6] + 5f, startY + 15f, textPaint)
            canvas.drawText("CUMUL", colX[7] + 5f, startY + 15f, textPaint)
            canvas.drawText("NOTES / COMMENTS", colX[8] + 5f, startY + 15f, textPaint)
            textPaint.isFakeBoldText = false

            // Draw Table Rows
            var y = startY + 22f
            var pageRowCount = 0

            while (currentWpIndex < waypoints.size && pageRowCount < rowsPerPage) {
                val wp = waypoints[currentWpIndex]
                val nextWp = waypoints.getOrNull(currentWpIndex + 1)

                // Local Easting / Northing (5 digits, without grid letter)
                val localE = ((wp.x % 100000.0).toInt().let { if (it < 0) it + 100000 else it }).toString().padStart(5, '0')
                val localN = ((wp.y % 100000.0).toInt().let { if (it < 0) it + 100000 else it }).toString().padStart(5, '0')

                val legBearing = nextWp?.let { wp.bearingTo(it) }
                val legDistM = nextWp?.let { wp.distanceTo(it) }

                // Naismith rule: 20 min per km + 1 min per 10m climb
                val legTimeMin = if (nextWp != null && legDistM != null) {
                    val distKm = legDistM / 1000.0
                    val climbM = (nextWp.altitude - wp.altitude).coerceAtLeast(0.0)
                    (distKm * 20.0) + (climbM / 10.0)
                } else null

                if (legTimeMin != null) {
                    cumulativeMinutes += legTimeMin
                }

                // Row content
                val rowBaseline = y + 19f
                canvas.drawText("${currentWpIndex + 1}. ${wp.name}", colX[0] + 5f, rowBaseline, textPaint)
                canvas.drawText(localE, colX[1] + 5f, rowBaseline, textPaint)
                canvas.drawText(localN, colX[2] + 5f, rowBaseline, textPaint)
                canvas.drawText("%.0fm".format(wp.altitude), colX[3] + 5f, rowBaseline, textPaint)

                if (legBearing != null && legDistM != null && legTimeMin != null) {
                    canvas.drawText("%03.0f°".format(legBearing), colX[4] + 5f, rowBaseline, textPaint)
                    canvas.drawText(
                        if (legDistM >= 1000) "%.2fkm".format(legDistM / 1000.0) else "%.0fm".format(legDistM),
                        colX[5] + 5f, rowBaseline, textPaint
                    )
                    canvas.drawText("%.0fm".format(legTimeMin), colX[6] + 5f, rowBaseline, textPaint)

                    val cumulH = (cumulativeMinutes / 60).toInt()
                    val cumulM = (cumulativeMinutes % 60).toInt()
                    canvas.drawText("%02d:%02d".format(cumulH, cumulM), colX[7] + 5f, rowBaseline, textPaint)
                } else {
                    canvas.drawText("Finish", colX[4] + 5f, rowBaseline, textPaint)
                }

                y += rowHeight
                // Row line
                canvas.drawLine(colX[0], y, colX.last(), y, linePaint)

                currentWpIndex++
                pageRowCount++
            }

            // Draw vertical column gridlines
            for (cx in colX) {
                canvas.drawLine(cx, startY, cx, y, linePaint)
            }

            // Footer note
            textPaint.textSize = 8f
            canvas.drawText(
                "Calculated on 20 min/km walking pace + 1 min per 10m ascent. Irish Grid (TM65).",
                40f, pageHeight - 20f, textPaint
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
     * Exports an image of the route waypoints and trail over the offline topographic map tiles.
     * Chooses Portrait or Landscape depending on route aspect ratio.
     */
    fun exportRouteMapImage(context: Context, route: Route): File? {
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

        // Fill background
        canvas.drawColor(android.graphics.Color.parseColor("#0F172A"))

        // Render offline topo tiles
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

        // Draw waypoints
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
            canvas.drawText("${wp.name} (%.0fm)".format(wp.altitude), pt.x + 28f, pt.y + 6f, labelPaint)
        }

        // Watermark header
        val headerPaint = Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 32f
            isFakeBoldText = true
            isAntiAlias = true
            setShadowLayer(5f, 2f, 2f, android.graphics.Color.BLACK)
        }
        canvas.drawText("${route.name} • ${route.numLegs} Legs • %.2f km".format(route.totalLengthMeters / 1000.0), 30f, 50f, headerPaint)

        return try {
            FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            Log.i(TAG, "Exported Route Map Image: ${file.absolutePath}")
            file
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing Map Image: ${e.message}", e)
            null
        }
    }
}