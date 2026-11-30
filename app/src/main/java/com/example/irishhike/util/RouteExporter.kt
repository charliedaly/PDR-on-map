package com.example.irishhike.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.util.Log
import com.example.irishhike.config.BreadcrumbConfig
import com.example.irishhike.config.HikeConfig
import com.example.irishhike.config.MapConfig
import com.example.irishhike.model.Breadcrumb
import com.example.irishhike.model.Route
import com.example.irishhike.model.Waypoint
import com.example.irishhike.model.Leg
import com.example.irishhike.ui.map.MapLayerDrawers
import com.example.irishhike.ui.map.MetricBounds
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

object RouteReportExporter {

    private const val TAG = "RouteReportExporter"

    /**
     * Exports an A4 Landscape PDF Route Card with an appended map page.
     */
    /**
     * Exports a compact A4 Landscape PDF Route Card.
     * Driven by route.legs so repeat waypoints on return journeys, loops,
     * and figure-eights are rendered in full sequential order.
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

        // 1. Build the ordered route card rows from route.legs
        // Each entry is: (Current Landmark, Outgoing Leg leading to the next stop)
        data class RouteCardStop(
            val stopIndex: Int,
            val waypoint: Waypoint,
            val outgoingLeg: Leg?
        )

        val routeStops = mutableListOf<RouteCardStop>()
        if (route.legs.isNotEmpty()) {
            // Legs 1..N: the start of each leg, followed by that leg's travel details
            route.legs.forEachIndexed { i, leg ->
                routeStops.add(RouteCardStop(i + 1, leg.start, leg))
            }
            // Final destination row: the target of the last leg (Finish)
            routeStops.add(RouteCardStop(routeStops.size + 1, route.legs.last().target, null))
        } else {
            // Fallback for single-waypoint routes
            routeStops.add(RouteCardStop(1, route.waypoints.first(), null))
        }

        val rowsPerPage = 27
        val totalPages = ((routeStops.size - 1) / rowsPerPage) + 1

        var currentStopIndex = 0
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
                30f,  // 0: Waypoint Name
                130f, // 1: East
                185f, // 2: North
                240f, // 3: Alt
                275f, // 4: Bearing
                315f, // 5: Dist
                360f, // 6: Time
                400f, // 7: Cumul
                445f, // 8: Notes / Comments
                812f  // 9: Right Edge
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

            while (currentStopIndex < routeStops.size && pageRowCount < rowsPerPage) {
                val stop = routeStops[currentStopIndex]
                val wp = stop.waypoint
                val leg = stop.outgoingLeg

                val localE = ((wp.x % 100000.0).toInt().let { if (it < 0) it + 100000 else it }).toString().padStart(5, '0')
                val localN = ((wp.y % 100000.0).toInt().let { if (it < 0) it + 100000 else it }).toString().padStart(5, '0')

                val rowBaseline = y + 11.5f
                textPaint.textSize = 8f
                canvas.drawText("${stop.stopIndex}. ${wp.name}", colX[0] + 4f, rowBaseline, textPaint)
                canvas.drawText(localE, colX[1] + 4f, rowBaseline, textPaint)
                canvas.drawText(localN, colX[2] + 4f, rowBaseline, textPaint)
                canvas.drawText("%.0fm".format(wp.altitude), colX[3] + 4f, rowBaseline, textPaint)

                if (leg != null) {
                    val legBearing = leg.start.bearingTo(leg.target)
                    val legDistM = leg.distanceMeters
                    val distKm = legDistM / 1000.0
                    val climbM = (leg.target.altitude - leg.start.altitude).coerceAtLeast(0.0)
                    val legTimeMin = (distKm * hikeConfig.paceMinPerKm) + (climbM / 10.0 * hikeConfig.ascentMinPer10m)

                    cumulativeMinutes += legTimeMin

                    canvas.drawText("%03.0f°".format(legBearing), colX[4] + 4f, rowBaseline, textPaint)
                    canvas.drawText(
                        if (legDistM >= 1000) "%.2fkm".format(distKm) else "%.0fm".format(legDistM),
                        colX[5] + 4f, rowBaseline, textPaint
                    )
                    canvas.drawText("%.0fm".format(legTimeMin), colX[6] + 4f, rowBaseline, textPaint)

                    val cumulH = (cumulativeMinutes / 60).toInt()
                    val cumulM = (cumulativeMinutes % 60).toInt()
                    canvas.drawText("%02d:%02d".format(cumulH, cumulM), colX[7] + 4f, rowBaseline, textPaint)

                    // Prefer leg-specific description (directions for this direction of travel)
                    val commentText = leg.legDescription?.ifBlank { wp.description } ?: wp.description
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
                } else {
                    // Final Destination of the hike
                    canvas.drawText("Finish", colX[4] + 4f, rowBaseline, textPaint)
                    val commentText = wp.description.ifEmpty { "Route complete" }
                    canvas.drawText(commentText, colX[8] + 4f, rowBaseline, textPaint)
                }

                y += rowHeight
                canvas.drawLine(colX[0], y, colX.last(), y, linePaint)

                currentStopIndex++
                pageRowCount++
            }

            for (cx in colX) {
                canvas.drawLine(cx, startY, cx, y, linePaint)
            }

            pdfDoc.finishPage(page)
        }

        // Appended Route Map Page (rendered via unified MapLayerDrawers)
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
     * Exports a route map PNG in the route directory.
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

        return MapLayerDrawers.renderMapBitmap(
            context = context,
            imgWidth = imgWidth,
            imgHeight = imgHeight,
            bounds = bounds,
            route = route,
            breadcrumbs = emptyList(),
            mapConfig = mapConfig,
            hikeConfig = hikeConfig,
            isDarkBackground = false
        )
    }

    /**
     * Exports a high-res track map PNG in the breadcrumbs subdirectory.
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

        val bitmap = MapLayerDrawers.renderMapBitmap(
            context = context,
            imgWidth = imgWidth,
            imgHeight = imgHeight,
            bounds = bounds,
            route = route,
            breadcrumbs = breadcrumbs,
            mapConfig = mapConfig,
            breadcrumbConfig = breadcrumbConfig,
            waypointArrivalTimes = waypointArrivalTimes,
            isDarkBackground = true
        )

        return try {
            FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            file
        } catch (e: Exception) {
            null
        }
    }
}