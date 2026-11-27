package com.example.irishhike.util

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log
import com.example.irishhike.model.Breadcrumb
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

object HikerTrackExporter {

    private const val TAG = "HikerTrackExporter"

    /**
     * Resolves the target route directory:
     * 1. Attempts to resolve the exact parent directory from routeUri if available.
     * 2. Falls back to public: Download / hillwalking / <route_name> /
     * 3. Falls back to app external files: Android/data/.../files/Download/hillwalking/<route_name> /
     */
    fun resolveRouteDirectory(context: Context, routeName: String? = null, routeUri: Uri? = null): File {
        val cleanRouteName = when {
            !routeName.isNullOrBlank() -> routeName.trim()
            routeUri != null -> RouteParser.extractRouteNameFromUri(context, routeUri)
            else -> "default"
        }.replace(Regex("[^a-zA-Z0-9._-]"), "_")

        // 1. Try to extract parent directory directly from routeUri if available
        if (routeUri != null) {
            try {
                if (routeUri.scheme == "file") {
                    val path = routeUri.path
                    if (!path.isNullOrBlank()) {
                        val file = File(path)
                        val parent = file.parentFile
                        if (parent != null && parent.exists() && parent.canWrite()) {
                            Log.i(TAG, "Resolved route directory from file URI: ${parent.absolutePath}")
                            return parent
                        }
                    }
                } else if (routeUri.scheme == "content") {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT &&
                        DocumentsContract.isDocumentUri(context, routeUri)
                    ) {
                        val docId = DocumentsContract.getDocumentId(routeUri)
                        if (docId.startsWith("primary:")) {
                            val relPath = docId.substringAfter("primary:")
                            val file = File(Environment.getExternalStorageDirectory(), relPath)
                            val parent = file.parentFile
                            if (parent != null && parent.exists() && parent.canWrite()) {
                                Log.i(TAG, "Resolved route directory from document URI: ${parent.absolutePath}")
                                return parent
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not resolve direct parent from routeUri: ${e.message}")
            }
        }

        // 2. Primary: Public Downloads / hillwalking / <route_name>
        val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val primaryDir = File(File(publicDownloads, "hillwalking"), cleanRouteName)

        val targetDir = try {
            if (!primaryDir.exists()) {
                val created = primaryDir.mkdirs()
                if (created || primaryDir.exists()) primaryDir else null
            } else {
                primaryDir
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cannot create public hillwalking dir (${e.message}), using app external storage")
            null
        }

        if (targetDir != null && targetDir.canWrite()) {
            Log.i(TAG, "Resolved target route directory: ${targetDir.absolutePath}")
            return targetDir
        }

        // 3. Fallback: app external files directory
        val appExternalDownloads = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: context.filesDir
        val fallbackDir = File(File(appExternalDownloads, "hillwalking"), cleanRouteName)
        if (!fallbackDir.exists()) {
            fallbackDir.mkdirs()
        }
        Log.i(TAG, "Resolved fallback target route directory: ${fallbackDir.absolutePath}")
        return fallbackDir
    }

    /**
     * Resolves the 'breadcrumbs' subdirectory within the route directory:
     *   <route_directory> / breadcrumbs /
     */
    fun resolveBreadcrumbsDirectory(context: Context, routeName: String? = null, routeUri: Uri? = null): File {
        val routeDir = resolveRouteDirectory(context, routeName, routeUri)
        val breadcrumbsDir = File(routeDir, "breadcrumbs")
        if (!breadcrumbsDir.exists()) {
            breadcrumbsDir.mkdirs()
        }
        return if (breadcrumbsDir.exists() && breadcrumbsDir.canWrite()) {
            breadcrumbsDir
        } else {
            routeDir
        }
    }

    /**
     * Exports breadcrumbs to a .gpx file inside <route_directory>/breadcrumbs/
     */
    fun exportBreadcrumbsToGpx(
        context: Context,
        breadcrumbs: List<Breadcrumb>,
        routeName: String? = null,
        routeUri: Uri? = null
    ): File? {
        if (breadcrumbs.isEmpty()) return null

        val targetDir = resolveBreadcrumbsDirectory(context, routeName, routeUri)
        val timeFormatter = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
        val timestampStr = timeFormatter.format(Date())
        val filename = "bc-$timestampStr.gpx"
        val file = File(targetDir, filename)

        val isoFormatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"Irish Hiker Navigation App\"\n")
        sb.append("  xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        sb.append("  <trk>\n")
        sb.append("    <name>Hike Breadcrumbs $timestampStr</name>\n")
        sb.append("    <trkseg>\n")

        for (bc in breadcrumbs) {
            val (lat, lon) = CoordinateUtils.metricToLatLon(bc.location)
            val timeIso = isoFormatter.format(Date(bc.timestampMs))
            val accuracy = if (bc.ekfState != null) {
                sqrt(abs(bc.ekfState.position.variance))
            } else {
                if (bc.isGpsFix) 5.0 else 2.0
            }
            val stride = bc.ekfState?.strideLengthMeters?.value ?: 0.75

            sb.append("      <trkpt lat=\"%.6f\" lon=\"%.6f\">\n".format(Locale.US, lat, lon))
            sb.append("        <ele>%.1f</ele>\n".format(Locale.US, bc.location.altitude))
            sb.append("        <time>$timeIso</time>\n")
            sb.append("        <extensions>\n")
            sb.append("          <accuracy>%.2f</accuracy>\n".format(Locale.US, accuracy))
            sb.append("          <stride>%.2f</stride>\n".format(Locale.US, stride))
            sb.append("          <is_gps_fix>${bc.isGpsFix}</is_gps_fix>\n")
            sb.append("        </extensions>\n")
            sb.append("      </trkpt>\n")
        }

        sb.append("    </trkseg>\n")
        sb.append("  </trk>\n")
        sb.append("</gpx>\n")

        return try {
            file.writeText(sb.toString())
            Log.i(TAG, "Successfully exported breadcrumbs to: ${file.absolutePath}")
            file
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save breadcrumbs: ${e.message}", e)
            null
        }
    }
}