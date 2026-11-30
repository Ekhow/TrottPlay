package fr.trottplay.app

import android.content.SharedPreferences
import android.location.Location
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/* ---------------------------------------------------------------------------------------------
 * 1. Où est garée ma trott ?
 * La position est enregistrée automatiquement à la fin de chaque trajet (ou avec le bouton P).
 * ------------------------------------------------------------------------------------------- */
object Parking {
    private const val KEY = "parking"

    fun load(prefs: SharedPreferences): RoutingClient.Point? = prefs.getString(KEY, null)?.let {
        runCatching { JSONObject(it).let { j -> RoutingClient.Point(j.getDouble("lat"), j.getDouble("lon")) } }.getOrNull()
    }

    fun save(prefs: SharedPreferences, p: RoutingClient.Point?) {
        prefs.edit().putString(KEY, p?.let { JSONObject().put("lat", it.lat).put("lon", it.lon).toString() }).apply()
    }

    fun distance(from: RoutingClient.Point, to: RoutingClient.Point): Float {
        val out = FloatArray(1)
        Location.distanceBetween(from.lat, from.lon, to.lat, to.lon, out)
        return out[0]
    }
}

/** Pastille « P Ma trott · 120 m » : appui = centrer la carte dessus, appui long = l'oublier. */
@Composable
fun ParkingChip(parking: RoutingClient.Point, here: RoutingClient.Point?, onShow: () -> Unit, onForget: () -> Unit) {
    val dist = here?.let { Navigator.formatDistance(Parking.distance(it, parking).toDouble()) }
    Row(
        modifier = Modifier.neonCard(RoundedCornerShape(20.dp), borderColor = Ui.PhoneColor)
            .clickable(onClick = onShow)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("P", color = Ui.PhoneColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(listOfNotNull("Ma trott", dist).joinToString(" · "), color = Ui.Text, fontSize = 15.sp)
        Text("✕", color = Ui.TextDim, fontSize = 15.sp, modifier = Modifier.clickable(onClick = onForget))
    }
}

/* ---------------------------------------------------------------------------------------------
 * 2. Bilan du trajet : distance réellement parcourue, temps, vitesse moyenne et maximale.
 * ------------------------------------------------------------------------------------------- */
class TripStats {
    var meters = 0.0; private set
    var maxKmh = 0f; private set
    private var startMs = 0L
    private var last: Location? = null

    val started get() = startMs > 0

    fun start() { meters = 0.0; maxKmh = 0f; startMs = System.currentTimeMillis(); last = null }

    /** À chaque position GPS : on ajoute le bout de chemin, en ignorant les positions imprécises. */
    fun add(loc: Location) {
        if (!started || (loc.hasAccuracy() && loc.accuracy > 25f)) return
        last?.let { prev -> val d = prev.distanceTo(loc); if (d in 1f..200f) meters += d }
        last = loc
        if (loc.hasSpeed()) maxKmh = maxOf(maxKmh, loc.speed * 3.6f)
    }

    fun finish(): Summary? {
        if (!started) return null
        val minutes = (System.currentTimeMillis() - startMs) / 60_000.0
        startMs = 0L
        if (meters < 100) return null  // trop court pour un bilan
        val avg = if (minutes > 0) meters / 1000 / (minutes / 60) else 0.0
        return Summary(meters, minutes, avg, maxKmh.toDouble())
    }

    data class Summary(val meters: Double, val minutes: Double, val avgKmh: Double, val maxKmh: Double)

    companion object {
        /** Totaux de tous les trajets, gardés dans le téléphone (affichés dans Réglages). */
        fun addToTotals(prefs: SharedPreferences, s: Summary) {
            prefs.edit()
                .putFloat("total_km", prefs.getFloat("total_km", 0f) + (s.meters / 1000).toFloat())
                .putInt("total_trips", prefs.getInt("total_trips", 0) + 1)
                .apply()
        }
        fun totals(prefs: SharedPreferences) = prefs.getFloat("total_km", 0f) to prefs.getInt("total_trips", 0)
    }
}

@Composable
fun TripSummaryCard(s: TripStats.Summary, onClose: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().neonCard().clickable(onClick = onClose).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Trajet terminé", color = Ui.Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(String.format(Locale.FRANCE, "%.1f km  ·  %d min", s.meters / 1000, s.minutes.toInt()),
            color = Ui.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(String.format(Locale.FRANCE, "Moyenne %.0f km/h  ·  Max %.0f km/h", s.avgKmh, s.maxKmh),
            color = Ui.TextDim, fontSize = 16.sp)
        Text("Position de la trott enregistrée (P). Touche pour fermer.", color = Ui.TextDim, fontSize = 13.sp)
    }
}

/* ---------------------------------------------------------------------------------------------
 * 3. Alerte pluie : prévisions minute par minute d'Open-Meteo (gratuit, sans compte).
 * On n'envoie qu'une position arrondie (~1 km), jamais l'adresse.
 * ------------------------------------------------------------------------------------------- */
object Weather {
    /** Minutes avant la pluie dans l'heure qui vient (0 = il pleut déjà), ou null si rien de prévu. */
    suspend fun minutesUntilRain(at: RoutingClient.Point): Int? = withContext(Dispatchers.IO) {
        val lat = String.format(Locale.US, "%.2f", at.lat)
        val lon = String.format(Locale.US, "%.2f", at.lon)
        val url = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&minutely_15=precipitation&forecast_minutely_15=5&timezone=auto")
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        try {
            val values = JSONObject(c.inputStream.bufferedReader().readText())
                .getJSONObject("minutely_15").getJSONArray("precipitation")
            (0 until values.length()).firstOrNull { values.optDouble(it, 0.0) >= 0.2 }?.let { it * 15 }
        } finally { c.disconnect() }
    }

    fun message(minutes: Int?): String? = when {
        minutes == null -> null
        minutes == 0 -> "☔ Il pleut en ce moment, prudence"
        else -> "☔ Pluie prévue dans $minutes min"
    }
}

@Composable
fun RainChip(text: String) {
    Text(
        text, color = Ui.Warning, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.neonCard(RoundedCornerShape(16.dp), borderColor = Ui.Warning)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}
