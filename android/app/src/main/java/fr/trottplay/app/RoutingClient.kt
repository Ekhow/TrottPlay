package fr.trottplay.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Parle au serveur de routage GraphHopper (dossier server/ du dépôt).
 * On envoie un départ et une arrivée, il renvoie le tracé le plus sûr
 * selon le profil « trottinette ».
 */
class RoutingClient(private val serverUrl: String, private val apiKey: String = BuildConfig.API_KEY) {

    /** Un point GPS simple. */
    data class Point(val lat: Double, val lon: Double)

    /**
     * Une consigne de guidage (« Tournez à droite sur Rue de la Gare »).
     * [sign] : type de manœuvre GraphHopper (-2 gauche, 2 droite, 6 rond-point, 4 arrivée...).
     * [startIndex]/[endIndex] : portion du tracé couverte par la consigne.
     */
    data class Instruction(
        val text: String,
        val street: String,
        val sign: Int,
        val distanceMeters: Double,
        val startIndex: Int,
        val endIndex: Int,
    )

    /** Ce que l'app affiche d'un itinéraire. */
    data class Route(
        val points: List<Point>,
        val distanceMeters: Double,
        val durationMinutes: Double,
        /** Part du trajet sur piste cyclable, entre 0 et 1. */
        val cyclewayShare: Double,
        val instructions: List<Instruction> = emptyList(),
    )

    suspend fun route(from: Point, to: Point): Route = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("points", JSONArray()
                .put(JSONArray().put(from.lon).put(from.lat))
                .put(JSONArray().put(to.lon).put(to.lat)))
            .put("profile", "trottinette")
            .put("points_encoded", false)
            .put("locale", "fr")
            .put("details", JSONArray().put("road_class"))
            .put("instructions", true)

        val connection = (URL(serverUrl.trimEnd('/') + "/route").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            // Clé exigée par le serveur en ligne (ignorée par un serveur local)
            if (apiKey.isNotBlank()) setRequestProperty("X-TrottPlay-Key", apiKey)
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            val ok = connection.responseCode in 200..299
            val text = (if (ok) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (!ok) {
                val message = runCatching { JSONObject(text).getString("message") }.getOrDefault(text)
                if (connection.responseCode == 403) throw IllegalStateException("Serveur : accès refusé (clé)")
                throw IllegalStateException("Aucun itinéraire sûr trouvé : $message")
            }
            parse(JSONObject(text))
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(json: JSONObject): Route {
        val path = json.getJSONArray("paths").getJSONObject(0)
        val coords = path.getJSONObject("points").getJSONArray("coordinates")
        val points = (0 until coords.length()).map {
            val c = coords.getJSONArray(it)
            Point(lat = c.getDouble(1), lon = c.getDouble(0))
        }
        // Distance parcourue sur des tronçons « cycleway »
        var cycleway = 0.0
        var total = 0.0
        val segments = path.getJSONObject("details").optJSONArray("road_class") ?: JSONArray()
        for (i in 0 until segments.length()) {
            val s = segments.getJSONArray(i)
            var d = 0.0
            for (k in s.getInt(0) until s.getInt(1)) d += distance(points[k], points[k + 1])
            total += d
            if (s.getString(2) == "cycleway") cycleway += d
        }
        val instr = path.optJSONArray("instructions") ?: JSONArray()
        val instructions = (0 until instr.length()).map { i ->
            val o = instr.getJSONObject(i)
            val interval = o.getJSONArray("interval")
            Instruction(
                text = o.optString("text"),
                street = o.optString("street_name"),
                sign = o.optInt("sign"),
                distanceMeters = o.optDouble("distance", 0.0),
                startIndex = interval.getInt(0),
                endIndex = interval.getInt(1),
            )
        }
        return Route(
            instructions = instructions,
            points = points,
            distanceMeters = path.getDouble("distance"),
            durationMinutes = path.getDouble("time") / 60_000.0,
            cyclewayShare = if (total > 0) cycleway / total else 0.0,
        )
    }

    companion object {
        /** Distance approximative en mètres entre deux points proches. */
        fun distance(a: Point, b: Point): Double {
            val dLat = (b.lat - a.lat) * 111_320.0
            val dLon = (b.lon - a.lon) * 111_320.0 * Math.cos(Math.toRadians(a.lat))
            return Math.sqrt(dLat * dLat + dLon * dLon)
        }
    }
}
