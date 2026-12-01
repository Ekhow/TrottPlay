package fr.trottplay.app

import android.Manifest
import android.app.Activity
import android.content.pm.ActivityInfo
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * L'app en mode « tableau de bord », inspirée des écrans de voiture :
 * un contenu plein écran (carte, musique...) et un dock en bas avec de grosses icônes.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Remet l'orientation choisie avec le bouton ⟳ (portrait ou paysage) et le thème choisi
        prefs.getInt(KEY_ORIENTATION, -99).takeIf { it != -99 }?.let { requestedOrientation = it }
        Ui.theme = Themes.load(prefs)
        setContent {
            val scheme = if (Ui.theme.light) lightColorScheme(primary = Ui.Accent, onPrimary = Color.White)
                else darkColorScheme(primary = Ui.Accent, onPrimary = Color.Black)
            MaterialTheme(colorScheme = scheme) {
                Dashboard()
            }
        }
    }
}

private const val PREFS = "trottplay"
private const val KEY_SERVER = "server_url"
private const val KEY_VOICE = "voice"
private const val KEY_ORIENTATION = "orientation"
private const val KEY_TRIP_START = "trip_start"
private const val KEY_TRIP_END = "trip_end"
private const val KEY_TRIP_ACTIVE = "trip_active"

private fun placeJson(p: Geocoder.Place): String = org.json.JSONObject()
    .put("label", p.label).put("detail", p.detail).put("lat", p.point.lat).put("lon", p.point.lon).toString()

private fun loadPlace(prefs: android.content.SharedPreferences, key: String): Geocoder.Place? =
    prefs.getString(key, null)?.let { s ->
        runCatching {
            val j = org.json.JSONObject(s)
            Geocoder.Place(j.getString("label"), j.optString("detail"), RoutingClient.Point(j.getDouble("lat"), j.getDouble("lon")))
        }.getOrNull()
    }

/** Serveur en ligne (VPS) si l'APK a été fabriqué par GitHub, sinon un exemple d'adresse locale. */
private val DEFAULT_SERVER = BuildConfig.SERVER_URL.ifBlank { "http://192.168.1.10:8989" }

/** Les « apps » du dock. */
enum class Tab(val label: String, val symbol: String) {
    NAV("Plans", "➤"),
    MUSIC("Musique", "♪"),
    PHONE("Appels", "✆"),
    SETTINGS("Réglages", "⚙");

    /** Couleur de l'onglet, prise dans le thème choisi. */
    val color: Color get() = when (this) {
        NAV -> Ui.NavColor
        MUSIC -> Ui.MusicColor
        PHONE -> Ui.PhoneColor
        SETTINGS -> Ui.SettingsColor
    }
}

@Composable
fun Dashboard() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    var tab by rememberSaveable { mutableStateOf(Tab.NAV) }
    var serverUrl by remember { mutableStateOf(prefs.getString(KEY_SERVER, DEFAULT_SERVER)!!) }
    var location by remember { mutableStateOf<Location?>(null) }
    var route by remember { mutableStateOf<RoutingClient.Route?>(null) }
    var status by remember { mutableStateOf("") }
    var hasPermission by remember { mutableStateOf(hasLocationPermission(context)) }
    // Départ : null = ma position GPS. Arrivée : null = pas encore choisie.
    // Le trajet en cours est gardé en mémoire du téléphone : il survit au changement d'onglet,
    // au passage dans une autre app, et même si Android ferme TrottPlay en arrière-plan.
    var startPlace by remember { mutableStateOf(loadPlace(prefs, KEY_TRIP_START)) }
    var endPlace by remember { mutableStateOf(loadPlace(prefs, KEY_TRIP_END)) }
    var searching by remember { mutableStateOf(!prefs.getBoolean(KEY_TRIP_ACTIVE, false)) }
    LaunchedEffect(startPlace, endPlace, searching) {
        prefs.edit()
            .putString(KEY_TRIP_START, startPlace?.let(::placeJson))
            .putString(KEY_TRIP_END, endPlace?.let(::placeJson))
            .putBoolean(KEY_TRIP_ACTIVE, !searching && endPlace != null)
            .apply()
    }
    // Appels : écoute du téléphone (relancée quand on accorde les autorisations)
    var callPermTick by remember { mutableStateOf(0) }
    val call = rememberCallState(callPermTick)
    // Alerte accident : null = rien, false = vraie alerte, true = test depuis Réglages
    var sos by remember { mutableStateOf<Boolean?>(null) }
    CrashDetector(enabled = Sos.enabled(prefs) && sos == null, location = location) { sos = false }
    // Modèle de trottinette affiché sur la carte
    var scooter by remember { mutableStateOf(Scooters.load(prefs)) }
    // Trott garée, bilan du trajet, alerte pluie
    var parking by remember { mutableStateOf(Parking.load(prefs)) }
    val stats = remember { TripStats() }
    var summary by remember { mutableStateOf<TripStats.Summary?>(null) }
    var rainText by remember { mutableStateOf<String?>(null) }
    var focus by remember { mutableStateOf<Pair<Int, RoutingClient.Point>?>(null) }
    // Appui sur l'onglet Plans : recentre la carte sur ta position
    var recenterTick by remember { mutableStateOf(0) }
    val selectTab: (Tab) -> Unit = { t -> if (t == Tab.NAV) recenterTick++; tab = t }
    // Volet de recherche (ouvert avec la loupe)
    var sheetOpen by remember { mutableStateOf(false) }
    // Guidage : progression sur l'itinéraire, voix, recalcul si on sort du tracé
    var progress by remember { mutableStateOf<Navigator.Progress?>(null) }
    var rerouteTick by remember { mutableStateOf(0) }
    var offRouteCount by remember { mutableStateOf(0) }
    val navigator = remember(route) { route?.let { Navigator(it) } }
    val voice = remember { VoiceGuide(context).also { it.enabled = prefs.getBoolean(KEY_VOICE, true) } }
    DisposableEffect(Unit) { onDispose { voice.shutdown() } }
    val music = rememberMusicState()
    // Affichage : plein écran et disposition des widgets (réglables dans Réglages)
    val display = remember { DisplayPrefs(prefs) }
    ApplyFullscreen(display.fullscreen)
    val (phoneBattery, phoneCharging) = rememberPhoneBattery()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted -> hasPermission = granted.values.any { it } || hasLocationPermission(context) }
    val askLocation = {
        permissionLauncher.launch(arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ))
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) askLocation()
    }
    // Localisation du téléphone allumée ? (et autorisation donnée depuis les paramètres d'Android ?)
    val locationOn = rememberLocationEnabled()
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) hasPermission = hasLocationPermission(context)
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    // Fenêtre « Activer la localisation » : masquée avec « Plus tard » jusqu'au prochain problème
    var locationPromptHidden by remember { mutableStateOf(false) }
    LaunchedEffect(hasPermission, locationOn) { if (hasPermission && locationOn) locationPromptHidden = false }

    // Écoute du GPS : position + vitesse, une fois par seconde (relancée quand on rallume la localisation)
    if (hasPermission) {
        DisposableEffect(locationOn) {
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            // GPS et réseau (Wi-Fi/antennes) arrivent tous les deux ici. La position « réseau » est
            // souvent fausse de 100 à 300 m : on l'ignore tant qu'on a un fix GPS de moins de 10 s.
            val listener = LocationListener { new ->
                val cur = location
                val gpsFresh = cur != null && cur.provider == LocationManager.GPS_PROVIDER &&
                    new.time - cur.time < 10_000
                if (new.provider == LocationManager.GPS_PROVIDER || !gpsFresh) location = new
            }
            startGps(manager, listener)
            onDispose { manager.removeUpdates(listener) }
        }
    }

    val here = location?.let { RoutingClient.Point(it.latitude, it.longitude) }
    val gpsReady = here != null

    fun endTrip() {
        // Fin d'un vrai trajet : bilan + on note où la trott est garée
        if (!searching) {
            stats.finish()?.let { summary = it; TripStats.addToTotals(prefs, it) }
            here?.let { parking = it; Parking.save(prefs, it) }
        }
        route = null; endPlace = null; startPlace = null
        status = ""; searching = true; progress = null
    }

    // Calcul de l'itinéraire dès que l'arrivée est choisie (et le départ connu)
    LaunchedEffect(startPlace, endPlace, gpsReady, serverUrl, rerouteTick) {
        val to = endPlace?.point ?: return@LaunchedEffect
        val from = startPlace?.point ?: location?.let { RoutingClient.Point(it.latitude, it.longitude) }
        if (from == null) {
            status = "Position GPS pas encore trouvée, patiente quelques secondes"
            return@LaunchedEffect
        }
        val rerouting = route != null && rerouteTick > 0
        status = "Calcul de l'itinéraire..."
        if (!rerouting) route = null
        try {
            route = RoutingClient(serverUrl).route(from, to)
            voice.reset()
            offRouteCount = 0
            status = ""
        } catch (e: Exception) {
            status = friendlyError(e, serverUrl)
        }
    }

    // À chaque position GPS : où en est-on, faut-il annoncer, faut-il recalculer ?
    LaunchedEffect(location, navigator) {
        val nav = navigator ?: run { progress = null; return@LaunchedEffect }
        val p = nav.update(here ?: return@LaunchedEffect)
        progress = p
        if (searching) return@LaunchedEffect
        location?.let { stats.add(it) }
        voice.onProgress(p)
        if (p.arrived) { endTrip(); return@LaunchedEffect }
        // Plus de 40 m du tracé pendant 3 positions de suite : on recalcule depuis ici
        offRouteCount = if (p.offRouteBy > 40 && !p.arrived) offRouteCount + 1 else 0
        if (offRouteCount >= 3) {
            offRouteCount = 0
            startPlace = null
            voice.say("Recalcul de l'itinéraire")
            rerouteTick++
        }
    }

    // Pluie : on regarde au départ, puis toutes les 10 minutes pendant le trajet
    LaunchedEffect(gpsReady, endPlace, searching) {
        while (true) {
            val at = here ?: break
            val before = rainText
            rainText = runCatching { Weather.message(Weather.minutesUntilRain(at)) }.getOrNull()
            if (!searching && before == null && rainText != null) voice.say(rainText!!.removePrefix("☔ "))
            if (searching) break
            delay(10 * 60_000L)
        }
    }

    val kmh = ((location?.speed ?: 0f) * 3.6f).toInt()
    // Verrouillage en roulant : au-dessus de 5 km/h, pas de saisie ni de menus
    val moving = kmh >= 5
    val navigating = route != null && !searching


    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var orientation by remember { mutableStateOf(prefs.getInt(KEY_ORIENTATION, -99).takeIf { it != -99 }) }
    val setOrientation: (Int) -> Unit = { next ->
        (context as? Activity)?.requestedOrientation = next
        orientation = next
        prefs.edit().putInt(KEY_ORIENTATION, next).apply()
    }
    // Bouton ⟳ : bascule entre portrait et paysage, et s'en souvient
    val rotate: () -> Unit = {
        setOrientation(if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
    }
    val layout = display.layout(landscape)
    val toggleFullscreen = { display.changeFullscreen(!display.fullscreen) }
    val statusInfo = StatusInfo(display.fullscreen, phoneBattery, phoneCharging)

    // Le contenu de l'onglet choisi (Plans, Musique, Appels, Réglages)
    val content: @Composable () -> Unit = {
            when (tab) {
                Tab.NAV -> NavScreen(
                    location = location,
                    route = route,
                    progress = progress,
                    navigating = navigating,
                    follow = navigating && startPlace == null,
                    moving = moving,
                    kmh = kmh,
                    status = status,
                    destination = endPlace?.label,
                    music = music,
                    showBottom = false,
                    sheetOpen = sheetOpen,
                    recenter = recenterTick,
                    onOpenSheet = { sheetOpen = true },
                    onCloseSheet = { sheetOpen = false; endTrip() },
                    onGo = {
                        searching = false; sheetOpen = false; summary = null
                        stats.start(); voice.say("C'est parti")
                        rainText?.let { voice.say(it.removePrefix("☔ ")) }
                    },
                    rain = rainText,
                    parking = parking,
                    focus = focus,
                    scooterIcon = scooter.type.drawable,
                    overlay = {
                        summary?.let { TripSummaryCard(it) { summary = null } }
                        if (!navigating) rainText?.let { RainChip(it) }
                        val p = parking
                        if (p != null && !navigating) {
                            ParkingChip(p, here,
                                onShow = { focus = ((focus?.first ?: 0) + 1) to p },
                                onForget = { parking = null; Parking.save(prefs, null) })
                        } else if (p == null && !navigating && !moving && here != null) {
                            Text("P  Garer ma trott ici", color = Ui.PhoneColor, fontSize = 15.sp,
                                modifier = Modifier.neonCard(RoundedCornerShape(20.dp), borderColor = Ui.PhoneColor)
                                    .clickable { parking = here; Parking.save(prefs, here) }
                                    .padding(horizontal = 14.dp, vertical = 8.dp))
                        }
                    },
                    search = {
                        SearchPanel(
                            start = startPlace,
                            end = endPlace,
                            near = here,
                            onStartChange = { startPlace = it },
                            onEndChange = { endPlace = it },
                        )
                    },
                    onLongPress = { point ->
                        if (!moving && !navigating) {
                            endPlace = Geocoder.Place("Point choisi sur la carte", "", point)
                            sheetOpen = true
                        }
                    },
                    onEndTrip = { endTrip() },
                    onOpenMusic = { tab = Tab.MUSIC },
                )
                Tab.MUSIC -> MusicScreen(music, Modifier.fillMaxSize())
                Tab.PHONE -> PhoneScreen(prefs, moving) { callPermTick++ }
                Tab.SETTINGS -> SettingsScreen(
                    SettingsActions(
                        prefs = prefs,
                        display = display,
                        serverUrl = serverUrl,
                        voiceOn = voice.enabled,
                        orientation = orientation,
                        onServerChange = {
                            serverUrl = it
                            prefs.edit().putString(KEY_SERVER, it).apply()
                        },
                        onVoiceChange = {
                            voice.enabled = it
                            prefs.edit().putBoolean(KEY_VOICE, it).apply()
                        },
                        onOrientation = setOrientation,
                        onTestSos = { sos = true },
                        onScooterChange = { scooter = it },
                    ),
                    locked = moving,
                    landscape = landscape,
                )
            }
    }

    // Les widgets (vitesse, musique, guidage), placés selon Réglages > Widgets
    val widgetData = WidgetData(
        kmh = kmh, music = music, navigating = navigating, route = route, progress = progress,
        onOpenMusic = { tab = Tab.MUSIC },
        onOpenNav = { selectTab(Tab.NAV); if (!navigating) sheetOpen = true },
    )

    Box(Modifier.fillMaxSize()) {
    if (landscape) {
        // Paysage : onglets, contenu et panneau de widgets, chacun du côté choisi
        Row(
            modifier = Modifier.fillMaxSize().neonGrid().safeDrawingPadding(),
        ) {
            val bar = @Composable {
                Sidebar(current = tab, onSelect = selectTab, status = statusInfo, onRotate = rotate, onFullscreen = toggleFullscreen)
            }
            val panel = @Composable {
                if (layout.widgets.isNotEmpty()) WidgetPanel(layout, true, widgetData,
                    Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp).padding(
                        // Petite marge seulement quand le panneau touche le bord de l'écran
                        start = if (layout.panelBefore && !layout.barBefore) 8.dp else 0.dp,
                        end = if (!layout.panelBefore && layout.barBefore) 8.dp else 0.dp))
            }
            if (layout.barBefore) bar()
            if (layout.panelBefore) panel()
            Box(modifier = Modifier.weight(1.7f).fillMaxHeight().padding(8.dp)) { content() }
            if (!layout.panelBefore) panel()
            if (!layout.barBefore) bar()
        }
    } else {
        // Portrait : contenu en grand, rangée de widgets et barre d'onglets en haut ou en bas
        Column(
            modifier = Modifier.fillMaxSize().neonGrid().safeDrawingPadding(),
        ) {
            val bar = @Composable {
                Dock(current = tab, onSelect = selectTab, status = statusInfo, onRotate = rotate, onFullscreen = toggleFullscreen)
            }
            val panel = @Composable {
                WidgetPanel(layout, false, widgetData, Modifier.fillMaxWidth().padding(horizontal = 8.dp))
            }
            if (layout.barBefore) bar()
            if (layout.panelBefore) panel()
            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(8.dp)) { content() }
            if (!layout.panelBefore) panel()
            if (!layout.barBefore) bar()
        }
    }
        // Fenêtre pour activer la localisation, en haut de l'écran
        if ((!hasPermission || !locationOn) && !locationPromptHidden) {
            Box(Modifier.safeDrawingPadding().align(Alignment.TopCenter).let { if (landscape) it.width(520.dp) else it }) {
                LocationPrompt(hasPermission, locationOn, onAskPermission = askLocation) { locationPromptHidden = true }
            }
        }
        // Par-dessus tout : appel entrant en plein écran, ou bandeau « en appel »
        Box(Modifier.safeDrawingPadding()) { CallOverlay(call) }
        sos?.let { test -> SosOverlay(test, prefs, { location }, voice) { sos = null } }
    }
}

/**
 * Écran « Plans », inspiré de l'ergonomie des GPS communautaires :
 * - au repos, la carte seule, avec la vitesse en bas à gauche et une grosse loupe en bas à droite ;
 * - la loupe ouvre un volet Départ / Arrivée qui montre l'aperçu du trajet et un bouton « C'est parti » ;
 * - pendant le trajet, un bandeau compact en haut et une croix rouge pour arrêter.
 */
@Composable
private fun NavScreen(
    location: Location?,
    route: RoutingClient.Route?,
    progress: Navigator.Progress?,
    navigating: Boolean,
    follow: Boolean,
    moving: Boolean,
    kmh: Int,
    status: String,
    destination: String?,
    music: MusicState,
    showBottom: Boolean,
    sheetOpen: Boolean,
    recenter: Int,
    rain: String?,
    parking: RoutingClient.Point?,
    focus: Pair<Int, RoutingClient.Point>?,
    scooterIcon: Int,
    overlay: @Composable () -> Unit,
    onOpenSheet: () -> Unit,
    onCloseSheet: () -> Unit,
    onGo: () -> Unit,
    search: @Composable () -> Unit,
    onLongPress: (RoutingClient.Point) -> Unit,
    onEndTrip: () -> Unit,
    onOpenMusic: () -> Unit,
) {
    // Hauteur du volet de recherche, pour cadrer le trajet dans la partie visible de la carte
    var sheetHeight by remember { mutableStateOf(0) }
    Box(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(Ui.Radius))) {
        // La carte est recréée à chaque nouveau trajet : c'est ce qui se passait en tournant
        // l'écran, et c'est ce qui fait apparaître le trajet à coup sûr.
        key(route, Ui.theme) {
            TrottMap(
                location = location,
                route = route,
                follow = follow,
                onLongPress = onLongPress,
                modifier = Modifier.fillMaxSize(),
                bottomInsetPx = if (sheetOpen && !navigating) sheetHeight else 0,
                recenter = recenter,
                parking = parking,
                focus = focus,
                scooterIcon = scooterIcon,
            )
        }

        // En haut : le bandeau de manœuvre pendant le trajet
        if (navigating && route != null) {
            Box(Modifier.fillMaxWidth().padding(8.dp)) { ManeuverCard(route, progress, destination) }
        }

        // En bas : bilan / pluie / trott garée, puis vitesse, musique, et la loupe (ou la croix)
        if (!sheetOpen) Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            overlay()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showBottom) {
                    SpeedBadge(kmh)
                    MiniPlayer(music, onOpen = onOpenMusic, modifier = Modifier.weight(1f))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (navigating) RoundButton("✕", 64.dp, Ui.Danger, enabled = !moving) { onEndTrip() }
                else SearchButton(onOpenSheet)
            }
        }

        // Le volet de recherche, qui monte depuis le bas
        AnimatedVisibility(
            visible = sheetOpen && !navigating,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { sheetHeight = it.height },
        ) {
            SearchSheet(route, status, moving, destination, rain, search, onClose = onCloseSheet, onGo = onGo)
        }
    }
}

/** La grosse loupe néon en bas à droite de la carte. */
@Composable
private fun SearchButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(72.dp)
            .neonCard(CircleShape, borderColor = Ui.Accent, borderWidth = 2.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(34.dp)) {
            val w = size.width
            val stroke = w * 0.13f
            val r = w * 0.3f
            val c = Offset(w * 0.42f, w * 0.42f)
            drawCircle(Ui.Accent, radius = r, center = c, style = Stroke(stroke))
            drawLine(Ui.Accent, Offset(c.x + r * 0.72f, c.y + r * 0.72f), Offset(w * 0.92f, w * 0.92f),
                strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}

/** Volet Départ / Arrivée : saisie, aperçu du trajet, puis « C'est parti ». */
@Composable
private fun SearchSheet(
    route: RoutingClient.Route?,
    status: String,
    moving: Boolean,
    destination: String?,
    rain: String?,
    search: @Composable () -> Unit,
    onClose: () -> Unit,
    onGo: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .neonCard(RoundedCornerShape(topStart = Ui.Radius, topEnd = Ui.Radius, bottomStart = 0.dp, bottomEnd = 0.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Petite poignée + titre + fermer
        Box(Modifier.align(Alignment.CenterHorizontally).size(width = 40.dp, height = 4.dp)
            .clip(RoundedCornerShape(2.dp)).background(Ui.TextDim))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Où va-t-on ?", color = Ui.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            RoundButton("✕", 40.dp, Ui.CardLight) { onClose() }
        }
        if (moving) Text("Saisie bloquée en roulant", color = Ui.TextDim, fontSize = 16.sp)
        else search()
        if (status.isNotBlank()) Text(status, color = Ui.Warning, fontSize = 15.sp)

        if (route != null) {
            // Aperçu : durée en gros, heure d'arrivée, distance et part de pistes cyclables
            val arrival = SimpleDateFormat("HH:mm", Locale.FRANCE)
                .format(Date(System.currentTimeMillis() + (route.durationMinutes * 60_000).toLong()))
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${route.durationMinutes.toInt()} min", color = Ui.Accent, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Text("%.1f km · arrivée %s".format(route.distanceMeters / 1000, arrival),
                    color = Ui.Text, fontSize = 16.sp, modifier = Modifier.padding(bottom = 5.dp))
            }
            Text("%d %% sur piste cyclable%s".format((route.cyclewayShare * 100).toInt(),
                destination?.let { " · vers $it" } ?: ""),
                color = Ui.TextDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            rain?.let { RainChip(it) }
            Box(
                modifier = Modifier.fillMaxWidth().height(60.dp)
                    .clip(RoundedCornerShape(30.dp)).background(Ui.Accent)
                    .clickable(onClick = onGo),
                contentAlignment = Alignment.Center,
            ) { Text("C'est parti", color = Ui.onColor(Ui.Accent), fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/**
 * Bandeau de manœuvre, volontairement compact pour laisser de la place à la carte :
 * flèche, distance et rue sur une seule ligne, temps restant à droite.
 */
@Composable
private fun ManeuverCard(route: RoutingClient.Route, progress: Navigator.Progress?, destination: String?) {
    val next = progress?.next
    Row(
        modifier = Modifier.fillMaxWidth().neonCard(RoundedCornerShape(18.dp)).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            progress == null || next == null -> {
                Column(Modifier.padding(horizontal = 6.dp)) {
                    Text("%.1f km · %d min".format(route.distanceMeters / 1000, route.durationMinutes.toInt()),
                        color = Ui.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("%d %% sur piste cyclable · vers %s".format((route.cyclewayShare * 100).toInt(), destination ?: "destination"),
                        color = Ui.Good, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            progress.arrived -> Text("⚑  Arrivé !", color = Ui.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 6.dp))
            else -> {
                Box(
                    modifier = Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Ui.Good),
                    contentAlignment = Alignment.Center,
                ) { Text(Navigator.arrow(next.sign), color = Ui.onColor(Ui.Good), fontSize = 32.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(Navigator.formatDistance(progress.distanceToNext),
                        color = Ui.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(next.street.ifBlank { next.text }, color = Ui.TextDim, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val minutesLeft = (progress.remaining / route.distanceMeters.coerceAtLeast(1.0) * route.durationMinutes).toInt()
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 4.dp)) {
                    Text("$minutesLeft min", color = Ui.Accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(Navigator.formatDistance(progress.remaining), color = Ui.TextDim, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun FloatingCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .neonCard()
            .padding(16.dp),
    ) { content() }
}

/** Ce qu'on affiche à côté des onglets : l'heure et la batterie du téléphone (plein écran seulement), la batterie de la trott. */
class StatusInfo(val fullscreen: Boolean, val phoneBattery: Int?, val phoneCharging: Boolean)

/** L'heure (plein écran) puis les jauges de batterie. */
@Composable
private fun StatusBlock(s: StatusInfo) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(10_000) } }
    Column(horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        // L'heure n'apparaît qu'en plein écran : sinon, elle est déjà en haut de l'écran
        if (s.fullscreen) Text(SimpleDateFormat("HH:mm", Locale.FRANCE).format(now), color = Ui.Text, fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.CenterHorizontally))
        BatteryGauge(GaugeIcon.SCOOTER, ScooterBattery.percent)
        if (s.fullscreen) BatteryGauge(GaugeIcon.PHONE, s.phoneBattery, s.phoneCharging)
    }
}

/** La barre d'onglets du mode portrait : l'heure et les batteries, les grosses icônes, puis ⟳ et plein écran. */
@Composable
private fun Dock(current: Tab, onSelect: (Tab) -> Unit, status: StatusInfo, onRotate: () -> Unit, onFullscreen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(96.dp).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        StatusBlock(status)
        Tab.entries.forEach { t -> TabIcon(t, t == current, size = 54.dp) { onSelect(t) } }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RotateButton(onRotate, 36.dp)
            FullscreenButton(status.fullscreen, 36.dp, onFullscreen)
        }
    }
}

/** Barre d'onglets verticale du mode paysage : l'heure et les batteries, ⟳ et plein écran, puis les icônes. */
@Composable
private fun Sidebar(current: Tab, onSelect: (Tab) -> Unit, status: StatusInfo, onRotate: () -> Unit, onFullscreen: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxHeight().width(92.dp).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        StatusBlock(status)
        // ⟳ et plein écran côte à côte en haut, pour qu'ils restent visibles même sur un petit écran
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RotateButton(onRotate, 38.dp)
            FullscreenButton(status.fullscreen, 38.dp, onFullscreen)
        }
        Tab.entries.forEach { t -> TabIcon(t, t == current, size = 48.dp) { onSelect(t) } }
    }
}

/** Petit bouton rond ⟳ pour passer du portrait au paysage (et inversement). */
@Composable
private fun RotateButton(onClick: () -> Unit, size: Dp = 44.dp) {
    Box(
        modifier = Modifier.size(size).neonCard(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text("⟳", color = Ui.Accent, fontSize = (size.value * 0.5f).sp, fontWeight = FontWeight.Bold) }
}

/** Une icône d'onglet : carré arrondi coloré, avec un trait sous l'onglet actif. */
@Composable
private fun TabIcon(t: Tab, selected: Boolean, size: Dp = 60.dp, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier.size(size)
                .neonCard(
                    RoundedCornerShape(16.dp),
                    borderColor = if (selected) t.color else t.color.copy(alpha = 0.45f),
                    borderWidth = if (selected) 2.dp else 1.dp,
                    fill = if (selected) t.color.copy(alpha = 0.18f) else Ui.Card,
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Text(t.symbol, color = t.color, fontSize = 28.sp, fontWeight = FontWeight.Bold) }
        Box(
            modifier = Modifier.padding(top = 4.dp).size(width = 18.dp, height = 3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) t.color else Color.Transparent),
        )
    }
}

@Composable
private fun ComingSoon(title: String, text: String) {
    Column(
        modifier = Modifier.fillMaxSize().neonCard().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = Ui.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(text, color = Ui.TextDim, fontSize = 18.sp, textAlign = TextAlign.Center)
    }
}

/** Transforme une erreur technique en phrase compréhensible. */
private fun friendlyError(e: Exception, serverUrl: String): String {
    val msg = e.message ?: ""
    return when {
        msg.contains("failed to connect", true) || msg.contains("timeout", true) || msg.contains("Unable to resolve", true) ->
            if (serverUrl.contains("192.168.") || serverUrl.contains("10.0."))
                "Serveur local injoignable : es-tu sur le même Wi-Fi que ton PC ? (Réglages pour changer de serveur)"
            else "Serveur injoignable. Vérifie ta connexion."
        else -> msg.ifBlank { "Erreur inconnue" }
    }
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
