package org.murenamapbridge.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class PlaceResult(
    val name: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double
)

object PlaceSearchClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun searchPlaces(
        query: String,
        biasLat: Double? = null,
        biasLon: Double? = null
    ): List<PlaceResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val photonResults = runCatching { searchPhoton(trimmed, biasLat, biasLon) }.getOrDefault(emptyList())
        if (photonResults.isNotEmpty()) return@withContext photonResults

        runCatching { searchNominatim(trimmed) }.getOrDefault(emptyList())
    }

    suspend fun reverseGeocode(lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=$lat&lon=$lon"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "MurenaMapBridge/1.0")
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string() ?: return@use null
                val json = JSONObject(body)
                val addr = json.optJSONObject("address")
                if (addr != null) {
                    val road = addr.optString("road", "")
                    val house = addr.optString("house_number", "")
                    val city = addr.optString("city", addr.optString("town", addr.optString("village", "")))
                    val streetPart = listOf(road, house).filter { it.isNotBlank() }.joinToString(" ")
                    val combined = listOf(streetPart, city).filter { it.isNotBlank() }.joinToString(", ")
                    if (combined.isNotBlank()) return@use combined
                }
                json.optString("display_name", "").takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    private fun searchPhoton(query: String, biasLat: Double?, biasLon: Double?): List<PlaceResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val bias = if (biasLat != null && biasLon != null) "&lat=$biasLat&lon=$biasLon" else ""
        val url = "https://photon.komoot.io/api/?q=$encoded&limit=15$bias"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "MurenaMapBridge/1.0")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val body = response.body?.string() ?: return emptyList()
            val features = JSONObject(body).optJSONArray("features") ?: return emptyList()

            return buildList {
                for (i in 0 until features.length()) {
                    val feature = features.optJSONObject(i) ?: continue
                    val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                    if (coords.length() < 2) continue
                    val lon = coords.optDouble(0)
                    val lat = coords.optDouble(1)

                    val props = feature.optJSONObject("properties") ?: JSONObject()
                    val name = props.optString("name", "").ifBlank {
                        props.optString("street", "Unknown Place")
                    }
                    val subtitle = listOf(
                        props.optString("street", ""),
                        props.optString("housenumber", ""),
                        props.optString("city", props.optString("town", props.optString("county", ""))),
                        props.optString("country", "")
                    ).filter { it.isNotBlank() }.joinToString(", ")

                    add(
                        PlaceResult(
                            name = name,
                            subtitle = subtitle,
                            latitude = lat,
                            longitude = lon
                        )
                    )
                }
            }
        }
    }

    private fun searchNominatim(query: String): List<PlaceResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=15&q=$encoded"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "MurenaMapBridge/1.0")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val body = response.body?.string() ?: return emptyList()
            val arr = JSONArray(body)

            return buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val lat = item.optString("lat", "").toDoubleOrNull() ?: continue
                    val lon = item.optString("lon", "").toDoubleOrNull() ?: continue
                    val display = item.optString("display_name", "Unknown")
                    val name = display.substringBefore(",").trim()
                    val subtitle = display.substringAfter(",", "").trim()
                    add(
                        PlaceResult(
                            name = name,
                            subtitle = subtitle,
                            latitude = lat,
                            longitude = lon
                        )
                    )
                }
            }
        }
    }
}
