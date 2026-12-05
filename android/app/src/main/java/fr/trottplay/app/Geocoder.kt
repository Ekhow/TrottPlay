package fr.trottplay.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Transforme un texte (« 12 rue de la Gare, Andrésy », « gare de Conflans »)
 * en coordonnées GPS.
 *
 * Utilise le service officiel et gratuit de l'IGN (Géoplateforme), qui connaît
 * toutes les adresses françaises et les lieux nommés (gares, mairies, parcs...).
 */
class Geocoder {

    /** Un résultat de recherche affiché dans la liste de suggestions. */
    data class Place(val label: String, val detail: String, val point: RoutingClient.Point)

    /**
     * Cherche les lieux correspondant au texte, en favorisant ceux proches de [near].
     * Renvoie au plus 6 résultats, les adresses d'abord.
     */
    suspend fun search(text: String, near: RoutingClient.Point?): List<Place> = coroutineScope {
        val q = text.trim()
        if (q.length < 3) return@coroutineScope emptyList()
        val addresses = async { runCatching { query(q, near, "address") }.getOrDefault(emptyList()) }
        val pois = async { runCatching { query(q, near, "poi") }.getOrDefault(emptyList()) }
        (addresses.await().take(4) + pois.await().take(3))
            .distinctBy { it.label + it.detail }
            .take(6)
    }

    private suspend fun query(q: String, near: RoutingClient.Point?, index: String): List<Place> =
        withContext(Dispatchers.IO) {
            val url = buildString {
                append("https://data.geopf.fr/geocodage/search?limit=5&autocomplete=1")
                append("&index=").append(index)
                append("&q=").append(URLEncoder.encode(q, "UTF-8"))
                if (near != null) append("&lat=${near.lat}&lon=${near.lon}")
            }
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
            }
            try {
                if (connection.responseCode !in 200..299) return@withContext emptyList()
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val features = json.optJSONArray("features") ?: return@withContext emptyList()
                (0 until features.length()).mapNotNull { i ->
                    val f = features.getJSONObject(i)
                    val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
                    val p = f.optJSONObject("properties") ?: JSONObject()
                    // Les adresses ont un « label » ; les lieux ont un « name » (parfois une liste).
                    val name = p.optJSONArray("name")?.optString(0)?.takeIf { it.isNotBlank() }
                        ?: p.optString("name").takeIf { it.isNotBlank() && !it.startsWith("[") }
                    val label = if (index == "poi") name ?: p.optString("label") else p.optString("label")
                    if (label.isBlank()) return@mapNotNull null
                    val city = p.optJSONArray("city")?.optString(0) ?: p.optString("city")
                    Place(
                        label = label,
                        detail = if (index == "poi") city else p.optString("context"),
                        point = RoutingClient.Point(lat = coords.getDouble(1), lon = coords.getDouble(0)),
                    )
                }
            } finally {
                connection.disconnect()
            }
        }
}
