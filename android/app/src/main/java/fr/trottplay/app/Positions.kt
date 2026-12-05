package fr.trottplay.app

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

/**
 * Réception de la position, une fois par seconde.
 *
 * On passe par le service de localisation de Google (« fused ») quand il est là : il mélange GPS,
 * capteurs et réseau, et donne une position plus fluide, avec la vitesse et la direction.
 * Sinon, on écoute directement le GPS d'Android (et le réseau en secours).
 * Renvoie une fonction à appeler pour arrêter l'écoute.
 */
@SuppressLint("MissingPermission")
fun startLocationUpdates(context: Context, onLocation: (Location) -> Unit): () -> Unit {
    val playServices = runCatching {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
    }.getOrDefault(false)

    if (playServices) {
        val client = LocationServices.getFusedLocationProviderClient(context)
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(500L)
            .setWaitForAccurateLocation(false)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let(onLocation)
            }
        }
        runCatching {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
            client.lastLocation.addOnSuccessListener { it?.let(onLocation) }
        }
        return { client.removeLocationUpdates(callback) }
    }

    // Sans les services Google : GPS d'Android. La position « réseau » est souvent fausse de 100 à 300 m :
    // on ne la garde que si le GPS n'a rien donné depuis 10 s.
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    var lastGps = 0L
    val listener = LocationListener { new ->
        if (new.provider == LocationManager.GPS_PROVIDER) { lastGps = System.currentTimeMillis(); onLocation(new) }
        else if (System.currentTimeMillis() - lastGps > 10_000) onLocation(new)
    }
    for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
        runCatching {
            if (manager.isProviderEnabled(provider)) {
                manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
            }
        }
    }
    return { manager.removeUpdates(listener) }
}

object Positions {
    /**
     * Complète une nouvelle position avec ce qui lui manque, en la comparant à la précédente :
     * - pas de vitesse fournie → distance parcourue / temps écoulé ;
     * - pas de direction fournie → direction du déplacement (si on a bougé d'au moins 3 m).
     * Certains téléphones ne donnent ni l'une ni l'autre, d'où une vitesse bloquée à 0.
     */
    fun complete(previous: Location?, new: Location): Location {
        if (previous == null) return new
        if (new.time < previous.time) return previous  // position plus ancienne arrivée en retard : on l'ignore
        val dt = (new.time - previous.time) / 1000f
        if (dt <= 0f || dt > 6f) return new
        val dist = previous.distanceTo(new)
        if (!new.hasSpeed()) new.speed = if (dist < 1.5f) 0f else dist / dt
        if (!new.hasBearing() && dist >= 3f) new.bearing = previous.bearingTo(new).let { if (it < 0) it + 360f else it }
        return new
    }
}
