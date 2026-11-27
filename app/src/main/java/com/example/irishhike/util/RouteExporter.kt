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
     * Exports a compact, highly space-efficient A4 Landscape PDF Route Card in the ROUTE DIRECTORY.
     */
    fun exportRouteCardPdf(
        context: Context,
        route: Route,
        hikeConfig: HikeConfig = HikeConfig(),
        mapConfig: MapConfig = MapConfig()
    ): File? {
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
        val rowsPerPage = 27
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
            val rowHeight = 16f
            val colX = floatArrayOf(
                30f,  // Waypoint Name
                130f, // East
                185f, // North
                240f, // Alt
                275f, // Bearing
                315f, // Dist
                360f, // Leg Time
                400f, // Cumul Time
                445f, // Notes / Comments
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

                val rowBaseline = y + 11.5f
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

                val commentText = wp.description.ifEmpty { wp.legDescription ?: "" }
                if (commentText.isNotEmpty()) {
                    val maxCommentWidth = colX[9] - colX[8] - 8f
                    val truncatedComment = if (textPaint.measureText(commentText) > maxCommentWidth) {
                        var truncated = commentText
                        while (truncated.isNotEmpty() && textPaint.measureText("$truncated…") > maxCommentWidth) {
                            truncated = truncated.dropLast(1)
                        }
                        "$truncated…"
                    } else {
                        commentText
                    }
                    canvas.drawText(truncatedComment, colX[8] + 4f, rowBaseline, textPaint)
                }

                y += rowHeight
                canvas.drawLine(colX[0], y, colX.last(), y, linePaint)

                currentWpIndex++
                pageRowCount++
            }

            for (cx in colX) {
                canvas.drawLine(cx, startY, cx, y, linePaint)
            }

            pdfDoc.finishPage(page)
        }

        // --- Appended Route Map Page ---
        val mapBitmap = exportRouteMapImageBitmap(context, route, mapConfig, hikeConfig)
        if (mapBitmap != null) {
            val isLandscapeMap = mapBitmap.width >= mapBitmap.height
            val mapPageWidth = if (isLandscapeMap) 842 else 595
            val mapPageHeight = if (isLandscapeMap) 595 else 842

            val mapPageInfo = PdfDocument.PageInfo.Builder(mapPageWidth, mapPageHeight, totalPages + 1).create()
            val mapPage = pdfDoc.startPage(mapPageInfo)
            val mapCanvas = mapPage.canvas

            textPaint.textSize = 13f
            textPaint.isFakeBoldText = true
            mapCanvas.drawText("ROUTE MAP: ${route.name.uppercase()}", 30f, 30f, textPaint)

            val availWidth = mapPageWidth - 60f
            val availHeight = mapPageHeight - 50f
            val scale = minOf(availWidth / mapBitmap.width, availHeight / mapBitmap.height)
            val scaledW = mapBitmap.width * scale
            val scaledH = mapBitmap.height * scale
            val left = 30f + (availWidth - scaledW) / 2f
            val top = 40f + (availHeight - scaledH) / 2f

            val imgRect = android.graphics.RectF(left, top, left + scaledW, top + scaledH)
            mapCanvas.drawBitmap(mapBitmap, null, imgRect, null)

            pdfDoc.finishPage(mapPage)
        }

        return try {
            FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
            pdfDoc.close()
            Log.i(TAG, "Exported Route Card PDF with Map Page: ${file.absolutePath}")
            file
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing PDF: ${e.message}", e)
            pdfDoc.close()
            null
        }
    }

    /**
     * Exports a map image of the route waypoints in the ROUTE DIRECTORY.
     */
    fun exportRouteMapImage(
        context: Context,
        route: Route,
        mapConfig: MapConfig = MapConfig(),
        hikeConfig: HikeConfig = HikeConfig()
    ): File? {
        if (route.waypoints.isEmpty()) return null

        val targetDir = HikerTrackExporter.resolveRouteDirectory(context, route.name, route.sourceUri)
        val file = File(targetDir, "${route.name}_Map.png")
        val bitmap = exportRouteMapImageBitmap(context, route, mapConfig, hikeConfig) ?: return null

        return try {
            FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            file
        } catch (e: Exception) {
            null
        }
    }

    private fun exportRouteMapImageBitmap(
        context: Context,
        route: Route,
        mapConfig: MapConfig = MapConfig(),
        hikeConfig: HikeConfig = HikeConfig()
    ): Bitmap? {
        if (route.waypoints.isEmpty()) return null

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

        canvas.drawColor(android.graphics.Color.WHITE)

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

        if (mapConfig.show1kmGrid || mapConfig.show100mGrid) {
            val gridPaintMajor = Paint().apply {
                color = android.graphics.Color.parseColor("#0284C7")
                alpha = (0.75f * 255).toInt()
                strokeWidth = 2f
                isAntiAlias = true
            }
            val gridPaintMinor = Paint().apply {
                color = android.graphics.Color.parseColor("#38BDF8")
                alpha = (0.35f * 255).toInt()
                strokeWidth = 1f
                isAntiAlias = true
            }

            if (mapConfig.show100mGrid) {
                val startMinorX = (kotlin.math.floor(bounds.minX / 100.0) * 100.0).toInt()
                val endMinorX = (kotlin.math.ceil(bounds.maxX / 100.0) * 100.0).toInt()
                for (xM in startMinorX..endMinorX step 100) {
                    if (xM % 1000 == 0) continue
                    val p1 = camera.toScreenOffset(xM.toDouble(), bounds.minY)
                    val p2 = camera.toScreenOffset(xM.toDouble(), bounds.maxY)
                    canvas.drawLine(p1.x, p1.y, p2.x, p2.y, gridPaintMinor)
                }

                val startMinorY = (kotlin.math.floor(bounds.minY / 100.0) * 100.0).toInt()
                val endMinorY = (kotlin.math.ceil(bounds.maxY / 100.0) * 100.0).toInt()
                for (yM in startMinorY..endMinorY step 100) {
                    if (yM % 1000 == 0) continue
                    val p1 = camera.toScreenOffset(bounds.minX, yM.toDouble())
                    val p2 = camera.toScreenOffset(bounds.maxX, yM.toDouble())
                    canvas.drawLine(p1.x, p1.y, p2.x, p2.y, gridPaintMinor)
                }
            }

            if (mapConfig.show1kmGrid) {
                val gridTextPaint = Paint().apply {
                    color = android.graphics.Color.parseColor("#0369A1")
                    textSize = 16f
                    isFakeBoldText = true
                    isAntiAlias = true
                }
                val textBgPaint = Paint().apply {
                    color = android.graphics.Color.WHITE
                    alpha = (0.85f * 255).toInt()
                    style = Paint.Style.FILL
                    isAntiAlias = true
                }

                val startMajorX = (kotlin.math.floor(bounds.minX / 1000.0) * 1000.0).toInt()
                val endMajorX = (kotlin.math.ceil(bounds.maxX / 1000.0) * 1000.0).toInt()

                data class GridLineX(val xM: Int, val screenX: Float)
                val visibleXLines = mutableListOf<GridLineX>()

                for (xM in startMajorX..endMajorX step 1000) {
                    val p1 = camera.toScreenOffset(xM.toDouble(), bounds.minY)
                    val p2 = camera.toScreenOffset(xM.toDouble(), bounds.maxY)
                    canvas.drawLine(p1.x, p1.y, p2.x, p2.y, gridPaintMajor)
                    if (p1.x in 10f..(imgWidth.toFloat() - 10f)) {
                        visibleXLines.add(GridLineX(xM, p1.x))
                    }
                }

                val leftmostXLine = visibleXLines.minByOrNull { it.screenX }
                val leftmostScreenX = leftmostXLine?.screenX ?: 40f

                val bottomY = (bounds.let {
                    val bottomPt = camera.toScreenOffset(bounds.minX, bounds.minY)
                    bottomPt.y
                }).coerceIn(100f, imgHeight.toFloat() - 25f)

                for (line in visibleXLines) {
                    val kmVal = kotlin.math.abs((line.xM / 1000) % 100)
                    val labelStr = "%02d".format(kmVal)
                    val textWidth = gridTextPaint.measureText(labelStr)
                    val labelX = line.screenX - (textWidth / 2f)
                    val labelY = bottomY + 18f

                    canvas.drawRect(labelX - 3f, labelY - 14f, labelX + textWidth + 3f, labelY + 4f, textBgPaint)
                    canvas.drawText(labelStr, labelX, labelY, gridTextPaint)
                }

                val startMajorY = (kotlin.math.floor(bounds.minY / 1000.0) * 1000.0).toInt()
                val endMajorY = (kotlin.math.ceil(bounds.maxY / 1000.0) * 1000.0).toInt()

                data class GridLineY(val yM: Int, val screenY: Float)
                val visibleYLines = mutableListOf<GridLineY>()

                for (yM in startMajorY..endMajorY step 1000) {
                    val p1 = camera.toScreenOffset(bounds.minX, yM.toDouble())
                    val p2 = camera.toScreenOffset(bounds.maxX, yM.toDouble())
                    canvas.drawLine(p1.x, p1.y, p2.x, p2.y, gridPaintMajor)
                    if (p1.y in 20f..(imgHeight.toFloat() - 20f)) {
                        visibleYLines.add(GridLineY(yM, p1.y))
                    }
                }

                for (line in visibleYLines) {
                    val kmVal = kotlin.math.abs((line.yM / 1000) % 100)
                    val labelStr = "%02d".format(kmVal)
                    val textWidth = gridTextPaint.measureText(labelStr)
                    val labelX = leftmostScreenX - textWidth - 10f
                    val labelY = line.screenY - 6f

                    canvas.drawRect(labelX - 3f, labelY - 14f, labelX + textWidth + 3f, labelY + 4f, textBgPaint)
                    canvas.drawText(labelStr, labelX, labelY, gridTextPaint)
                }
            }
        }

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

            val cumulativeTimesMin = DoubleArray(route.waypoints.size)
            cumulativeTimesMin[0] = 0.0
            for (i in 0 until route.waypoints.size - 1) {
                val w1 = route.waypoints[i]
                val w2 = route.waypoints[i + 1]
                val dM = w1.distanceTo(w2)
                val cM = (w2.altitude - w1.altitude).coerceAtLeast(0.0)
                val legM = (dM / 1000.0 * hikeConfig.paceMinPerKm) + (cM / 10.0 * hikeConfig.ascentMinPer10m)
                cumulativeTimesMin[i + 1] = cumulativeTimesMin[i] + legM
            }

            route.waypoints.forEachIndexed { idx, wp ->
                val pt = camera.toScreenOffset(wp.x, wp.y)
                canvas.drawCircle(pt.x, pt.y, 22f, wpBgPaint)
                canvas.drawCircle(pt.x, pt.y, 19f, wpDotPaint)
                canvas.drawText("${idx + 1}", pt.x, pt.y + 8f, wpTextPaint)

                val labelParts = mutableListOf<String>()
                if (mapConfig.showWaypointNames) labelParts.add(wp.name)
                if (mapConfig.showWaypointHeights) labelParts.add("%.0fm".format(wp.altitude))

                if (mapConfig.showWaypointTimes) {
                    val totalMin = cumulativeTimesMin[idx]
                    val h = (totalMin / 60).toInt()
                    val m = (totalMin % 60).toInt()
                    labelParts.add("⏱ %02d:%02d".format(h, m))
                }

                val fullLabel = labelParts.joinToString(" • ")
                if (fullLabel.isNotEmpty()) {
                    canvas.drawText(fullLabel, pt.x + 28f, pt.y + 6f, labelPaint)
                }
            }
        }

        return bitmap
    }

    /**
     * Exports a high-resolution image of the recorded breadcrumb track inside the BREADCRUMBS SUBDIRECTORY.
     */
    fun exportTrackImage(
        context: Context,
        route: Route?,
        breadcrumbs: List<Breadcrumb>,
        mapConfig: MapConfig = MapConfig(),
        breadcrumbConfig: BreadcrumbConfig = BreadcrumbConfig(),
        waypointArrivalTimes: Map<String, Long> = emptyMap()
    ): File? {
        if (breadcrumbs.isEmpty()) return null

        val routeName = route?.name ?: "Track"
        val targetDir = HikerTrackExporter.resolveBreadcrumbsDirectory(context, routeName, route?.sourceUri)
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

        if (mapConfig.showWaypoints && route != null) {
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
            val timeFormatter = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)

            route.waypoints.forEachIndexed { idx, wp ->
                val pt = camera.toScreenOffset(wp.x, wp.y)
                canvas.drawCircle(pt.x, pt.y, 22f, wpBgPaint)
                canvas.drawCircle(pt.x, pt.y, 19f, wpDotPaint)
                canvas.drawText("${idx + 1}", pt.x, pt.y + 8f, wpTextPaint)

                val labelParts = mutableListOf<String>()
                if (mapConfig.showWaypointNames) labelParts.add(wp.name)
                if (mapConfig.showWaypointHeights) labelParts.add("%.0fm".format(wp.altitude))

                if (mapConfig.showWaypointTimes) {
                    val wpKey = "${wp.x.toInt()}_${wp.y.toInt()}"
                    val arrivalTimeMs = waypointArrivalTimes[wpKey] ?: waypointArrivalTimes[wp.name]
                    if (arrivalTimeMs != null && arrivalTimeMs > 0L) {
                        labelParts.add("⏱ ${timeFormatter.format(java.util.Date(arrivalTimeMs))}")
                    }
                }

                val fullLabel = labelParts.joinToString(" • ")
                if (fullLabel.isNotEmpty()) {
                    canvas.drawText(fullLabel, pt.x + 28f, pt.y + 6f, labelPaint)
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
}