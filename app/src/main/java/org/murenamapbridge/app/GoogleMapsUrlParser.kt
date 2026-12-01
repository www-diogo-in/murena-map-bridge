package org.murenamapbridge.app

import android.net.Uri
import java.net.URLDecoder

data class ParsedMapTarget(
    val label: String?,
    val latitude: Double?,
    val longitude: Double?
) {
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null
}

object GoogleMapsUrlParser {

    private val dataCoordRegex = Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)""")
    private val atCoordRegex = Regex("""/@(-?\d+\.\d+),(-?\d+\.\d+)""")

    fun parse(rawUrl: String): ParsedMapTarget? {
        if (!rawUrl.contains("google.com/maps") && !rawUrl.startsWith("geo:")) {
            return null
        }

        if (rawUrl.startsWith("geo:")) {
            val uri = Uri.parse(rawUrl)
            val coords = uri.schemeSpecificPart.substringBefore("?").split(",")
            val lat = coords.getOrNull(0)?.toDoubleOrNull()
            val lon = coords.getOrNull(1)?.toDoubleOrNull()
            val q = uri.getQueryParameter("q")
            return ParsedMapTarget(label = q, latitude = lat, longitude = lon)
        }

        val uri = Uri.parse(rawUrl)
        val path = uri.path.orEmpty()

        val lastDataMatch = dataCoordRegex.findAll(rawUrl).lastOrNull()
        val atMatch = atCoordRegex.find(rawUrl)

        val lat = (lastDataMatch ?: atMatch)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        val lon = (lastDataMatch ?: atMatch)?.groupValues?.getOrNull(2)?.toDoubleOrNull()

        val label = when {
            path.contains("/maps/place/") -> {
                path.substringAfter("/maps/place/")
                    .substringBefore("/")
                    .decodePlus()
            }
            path.contains("/maps/dir/") -> {
                val segments = path.substringAfter("/maps/dir/")
                    .split("/")
                    .filter { it.isNotBlank() && !it.startsWith("@") && !it.startsWith("data=") }
                segments.getOrNull(1)?.decodePlus() ?: segments.firstOrNull()?.decodePlus()
            }
            path.contains("/maps/search/") -> {
                path.substringAfter("/maps/search/")
                    .substringBefore("/")
                    .decodePlus()
            }
            else -> uri.getQueryParameter("q") ?: uri.getQueryParameter("daddr")
        }

        if (lat == null && lon == null && label.isNullOrBlank()) return null
        return ParsedMapTarget(label = label, latitude = lat, longitude = lon)
    }

    private fun String.decodePlus(): String {
        return runCatching {
            URLDecoder.decode(replace("+", " "), "UTF-8")
        }.getOrDefault(this)
    }
}
