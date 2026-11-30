package fr.trottplay.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import org.maplibre.android.MapLibre

/**
 * Écran principal du prototype : recherche départ / arrivée, la carte avec
 * l'itinéraire sûr dessiné, et la vitesse GPS en gros.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                DrivingScreen()
            }
        }
    }
}

private const val PREFS = "trottplay"
private const val KEY_SERVER = "server_url"
/** Serveur en ligne (VPS) si l'APK a été fabriqué par GitHub, sinon un exemple d'adresse locale. */
private val DEFAULT_SERVER = BuildConfig.SERVER_URL.ifBlank { "http://192.168.1.10:8989" }

@Composable
fun DrivingScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    var serverUrl by remember { mutableStateOf(prefs.getString(KEY_SERVER, DEFAULT_SERVER)!!) }
    var showSettings by remember { mutableStateOf(false) }
    var location by remember { mutableStateOf<Location?>(null) }
    var route by remember { mutableStateOf<RoutingClient.Route?>(null) }
    var status by remember { mutableStateOf("") }
    var hasPermission by remember { mutableStateOf(hasLocationPermission(context)) }
    // Départ : null = ma position GPS. Arrivée : null = pas encore choisie.
    var startPlace by remember { mutableStateOf<Geocoder.Place?>(null) }
    var endPlace by remember { mutableStateOf<Geocoder.Place?>(null) }
    var searching by remember { mutableStateOf(true) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted -> hasPermission = granted.values.any { it } }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ))
        }
    }

    // Écoute du GPS : position + vitesse, une fois par seconde
    if (hasPermission) {
        DisposableEffect(Unit) {
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val listener = LocationListener { location = it }
            startGps(manager, listener)
            onDispose { manager.removeUpdates(listener) }
        }
    }

    val here = location?.let { RoutingClient.Point(it.latitude, it.longitude) }
    val gpsReady = here != null

    // Calcul de l'itinéraire dès que l'arrivée est choisie (et le départ connu)
    LaunchedEffect(startPlace, endPlace, gpsReady, serverUrl) {
        val to = endPlace?.point ?: return@LaunchedEffect
        val from = startPlace?.point ?: location?.let { RoutingClient.Point(it.latitude, it.longitude) }
        if (from == null) {
            status = "Position GPS pas encore trouvée, patiente quelques secondes"
            return@LaunchedEffect
        }
        status = "Calcul de l'itinéraire..."
        route = null
        try {
            route = RoutingClient(serverUrl).route(from, to)
            status = ""
            searching = false
        } catch (e: Exception) {
            status = e.message ?: "Serveur injoignable ($serverUrl)"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Zone 1 : recherche du trajet, ou résumé de l'itinéraire
        Panel(modifier = Modifier.fillMaxWidth()) {
            val r = route
            if (searching || r == null) {
                SearchPanel(
                    start = startPlace,
                    end = endPlace,
                    near = here,
                    onStartChange = { startPlace = it },
                    onEndChange = { endPlace = it },
                )
                if (status.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(status, color = Color(0xFFFFB74D), fontSize = 16.sp)
                }
            } else {
                Text(
                    "%.1f km · %d min".format(r.distanceMeters / 1000, r.durationMinutes.toInt()),
                    color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    "%d %% sur piste cyclable · vers %s".format(
                        (r.cyclewayShare * 100).toInt(), endPlace?.label ?: "destination"),
                    color = Color(0xFF7CD992), fontSize = 18.sp, maxLines = 1,
                )
            }
        }

        // Zone 2 : la carte (appui long = choisir l'arrivée directement sur la carte)
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            TrottMap(
                location = location,
                route = route,
                onLongPress = { point ->
                    endPlace = Geocoder.Place("Point choisi sur la carte", "", point)
                },
            )
        }

        // Zone 3 : vitesse + actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Panel(modifier = Modifier.weight(1f)) {
                val kmh = ((location?.speed ?: 0f) * 3.6f).toInt()
                Text("$kmh", color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.Bold)
                Text("km/h", color = Color.Gray, fontSize = 16.sp)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        route = null; endPlace = null; startPlace = null
                        status = ""; searching = true
                    },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) { Text("Nouveau trajet", fontSize = 18.sp) }
                Button(
                    onClick = { showSettings = true },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) { Text("Serveur", fontSize = 18.sp) }
            }
        }
    }

    if (showSettings) {
        var draft by remember { mutableStateOf(serverUrl) }
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Adresse du serveur de routage") },
            text = {
                Column {
                    Text("L'adresse de l'ordinateur qui fait tourner le serveur, par exemple http://192.168.1.10:8989")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = draft, onValueChange = { draft = it }, singleLine = true)
                    if (BuildConfig.SERVER_URL.isNotBlank()) {
                        TextButton(onClick = { draft = BuildConfig.SERVER_URL }) {
                            Text("Utiliser le serveur en ligne")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    serverUrl = draft.trim()
                    prefs.edit().putString(KEY_SERVER, serverUrl).apply()
                    showSettings = false
                }) { Text("Enregistrer") }
            },
            dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .background(Color(0xFF1C1C1E), RoundedCornerShape(16.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.Start,
    ) { content() }
}

private fun hasLocationPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
private fun startGps(manager: LocationManager, listener: LocationListener) {
    for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
        if (manager.isProviderEnabled(provider)) {
            manager.requestLocationUpdates(provider, 1000L, 0f, listener)
            manager.getLastKnownLocation(provider)?.let { listener.onLocationChanged(it) }
        }
    }
}
