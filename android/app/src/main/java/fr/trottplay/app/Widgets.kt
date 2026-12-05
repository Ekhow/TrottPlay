package fr.trottplay.app

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.location.LocationManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority

// ---------------------------------------------------------------------------------------------
// Widgets : les petits panneaux (vitesse, musique, guidage) qu'on place où on veut.
// ---------------------------------------------------------------------------------------------

/** Les widgets qu'on peut mettre dans un emplacement du panneau. */
enum class Widget(val label: String, val symbol: String) {
    NONE("Vide", "–"),
    SPEED("Vitesse", "km/h"),
    MUSIC("Musique", "♪"),
    GUIDE("Guidage", "➤"),
}

/**
 * La disposition de l'écran, une pour le portrait et une pour le paysage :
 * - 3 emplacements de widgets dans le panneau (Vide = emplacement caché) ;
 * - panelBefore : panneau à gauche (paysage) ou en haut (portrait), sinon à droite / en bas ;
 * - barBefore : onglets à gauche (paysage) ou en haut (portrait), sinon à droite / en bas.
 */
data class ScreenLayout(val slots: List<Widget>, val panelBefore: Boolean, val barBefore: Boolean) {
    val widgets get() = slots.filter { it != Widget.NONE }

    /** Met un widget dans un emplacement. S'il était déjà ailleurs, les deux s'échangent. */
    fun with(index: Int, w: Widget): ScreenLayout {
        val s = slots.toMutableList()
        val other = s.indexOf(w)
        if (w != Widget.NONE && other >= 0 && other != index) s[other] = s[index]
        s[index] = w
        return copy(slots = s)
    }

    companion object {
        val DEFAULT_LANDSCAPE = ScreenLayout(listOf(Widget.SPEED, Widget.MUSIC, Widget.NONE), panelBefore = false, barBefore = true)
        val DEFAULT_PORTRAIT = ScreenLayout(listOf(Widget.SPEED, Widget.MUSIC, Widget.NONE), panelBefore = false, barBefore = false)
    }
}

/** Réglages d'affichage gardés dans le téléphone : plein écran et dispositions. */
@Stable
class DisplayPrefs(private val prefs: SharedPreferences) {
    var fullscreen by mutableStateOf(prefs.getBoolean("fullscreen", false))
        private set
    var landscape by mutableStateOf(load("layout_land", ScreenLayout.DEFAULT_LANDSCAPE))
        private set
    var portrait by mutableStateOf(load("layout_port", ScreenLayout.DEFAULT_PORTRAIT))
        private set

    fun changeFullscreen(on: Boolean) { fullscreen = on; prefs.edit().putBoolean("fullscreen", on).apply() }

    fun layout(land: Boolean) = if (land) landscape else portrait

    fun setLayout(land: Boolean, l: ScreenLayout) {
        if (land) landscape = l else portrait = l
        prefs.edit().putString(if (land) "layout_land" else "layout_port", save(l)).apply()
    }

    fun reset(land: Boolean) = setLayout(land, if (land) ScreenLayout.DEFAULT_LANDSCAPE else ScreenLayout.DEFAULT_PORTRAIT)

    private fun save(l: ScreenLayout) =
        l.slots.joinToString(",") { it.name } + ";" + l.panelBefore + ";" + l.barBefore

    private fun load(key: String, default: ScreenLayout): ScreenLayout = runCatching {
        val (s, p, b) = prefs.getString(key, null)!!.split(";")
        val slots = s.split(",").map { Widget.valueOf(it) }
        require(slots.size == 3)
        ScreenLayout(slots, p.toBoolean(), b.toBoolean())
    }.getOrDefault(default)
}

/** Ce dont les widgets ont besoin pour s'afficher. */
class WidgetData(
    val kmh: Int,
    val music: MusicState,
    val navigating: Boolean,
    val route: RoutingClient.Route?,
    val progress: Navigator.Progress?,
    val onOpenMusic: () -> Unit,
    val onOpenNav: () -> Unit,
)

/**
 * Le panneau de widgets. En paysage : une colonne sur le côté. En portrait : une rangée.
 * Rien n'est affiché si tous les emplacements sont vides.
 */
@Composable
fun WidgetPanel(layout: ScreenLayout, landscape: Boolean, data: WidgetData, modifier: Modifier = Modifier) {
    val widgets = layout.widgets
    if (widgets.isEmpty()) return
    if (landscape) {
        // Avec 3 widgets, on passe en version compacte pour que tout tienne en hauteur
        val compact = widgets.size >= 3
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            widgets.forEach { w ->
                val weight = when (w) { Widget.MUSIC -> if (compact) 1f else 1.3f; else -> 1f }
                val m = Modifier.weight(weight).fillMaxWidth()
                when (w) {
                    Widget.SPEED -> SpeedPanel(data.kmh, data.progress.takeIf { data.navigating }, compact, m)
                    Widget.MUSIC -> if (compact) MiniPlayer(data.music, data.onOpenMusic, m) else MusicPanel(data.music, m)
                    Widget.GUIDE -> GuidePanel(data, compact, m)
                    Widget.NONE -> Unit
                }
            }
        }
    } else {
        Row(
            modifier.height(84.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            widgets.forEach { w ->
                when (w) {
                    Widget.SPEED -> SpeedBadge(data.kmh)
                    Widget.MUSIC -> MiniPlayer(data.music, data.onOpenMusic, Modifier.weight(1f))
                    Widget.GUIDE -> GuidePanel(data, true, Modifier.weight(1f).height(76.dp))
                    Widget.NONE -> Unit
                }
            }
        }
    }
}

/** Vitesse en grand (panneau du mode paysage). */
@Composable
fun SpeedPanel(kmh: Int, progress: Navigator.Progress?, compact: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.neonCard().padding(if (compact) 6.dp else 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("$kmh", color = if (kmh > 25) Ui.Warning else Ui.Text, fontSize = if (compact) 44.sp else 72.sp,
            fontWeight = FontWeight.Bold, lineHeight = if (compact) 46.sp else 74.sp)
        Text("km/h", color = Ui.TextDim, fontSize = if (compact) 13.sp else 18.sp)
        if (!compact && progress != null && !progress.arrived) {
            Spacer(Modifier.height(6.dp))
            Text("Reste ${Navigator.formatDistance(progress.remaining)}", color = Ui.TextDim, fontSize = 15.sp)
        }
    }
}

/** Vitesse dans une pastille ronde (rangée du mode portrait). */
@Composable
fun SpeedBadge(kmh: Int) {
    Box(
        modifier = Modifier.size(80.dp).neonCard(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$kmh", color = if (kmh > 25) Ui.Warning else Ui.Text, fontSize = 32.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp)
            Text("km/h", color = Ui.TextDim, fontSize = 12.sp)
        }
    }
}

/**
 * Widget Guidage : la prochaine direction, la distance et le temps restant.
 * Sans trajet en cours, un appui ouvre la recherche d'adresse.
 */
@Composable
fun GuidePanel(data: WidgetData, compact: Boolean, modifier: Modifier = Modifier) {
    val p = data.progress
    val next = p?.next
    val route = data.route
    Box(
        modifier = modifier.neonCard().clickable(onClick = data.onOpenNav).padding(if (compact) 8.dp else 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            !data.navigating || route == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("➤", color = Ui.Accent, fontSize = if (compact) 26.sp else 36.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Pas de trajet", color = Ui.Text, fontSize = if (compact) 15.sp else 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("Touche pour chercher", color = Ui.TextDim, fontSize = 12.sp)
                }
            }
            p == null || next == null || p.arrived -> Text(if (p?.arrived == true) "⚑ Arrivé !" else "Guidage...",
                color = Ui.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            else -> {
                val minutesLeft = (p.remaining / route.distanceMeters.coerceAtLeast(1.0) * route.durationMinutes).toInt()
                if (compact) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    ArrowBox(Navigator.arrow(next.sign), 48.dp)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(Navigator.formatDistance(p.distanceToNext), color = Ui.Text, fontSize = 20.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1)
                        Text("$minutesLeft min · ${next.street.ifBlank { next.text }}", color = Ui.TextDim,
                            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ArrowBox(Navigator.arrow(next.sign), 72.dp)
                    Spacer(Modifier.height(8.dp))
                    Text(Navigator.formatDistance(p.distanceToNext), color = Ui.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text(next.street.ifBlank { next.text }, color = Ui.TextDim, fontSize = 14.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text("$minutesLeft min · ${Navigator.formatDistance(p.remaining)}", color = Ui.Accent, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun ArrowBox(arrow: String, size: Dp) {
    Box(
        modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.27f)).background(Ui.Good),
        contentAlignment = Alignment.Center,
    ) { Text(arrow, color = Ui.onColor(Ui.Good), fontSize = (size.value * 0.6f).sp, fontWeight = FontWeight.Bold) }
}

// ---------------------------------------------------------------------------------------------
// Batteries : trottinette (toujours affichée) et téléphone (en plein écran seulement).
// ---------------------------------------------------------------------------------------------

/**
 * Batterie de la trottinette. Elle sera remplie par la lecture Bluetooth (en préparation,
 * trottinette en réparation). En attendant : null, la jauge affiche « -- ».
 */
object ScooterBattery {
    var percent by mutableStateOf<Int?>(null)
}

/** Niveau de batterie du téléphone (en %) et s'il est en charge, mis à jour en direct. */
@Composable
fun rememberPhoneBattery(): Pair<Int?, Boolean> {
    val context = LocalContext.current
    var level by remember { mutableStateOf<Int?>(null) }
    var charging by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (l >= 0 && s > 0) level = l * 100 / s
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return level to charging
}

enum class GaugeIcon { SCOOTER, PHONE }

/** Une jauge de batterie : petite icône (trottinette ou téléphone), la pile, puis le %. */
@Composable
fun BatteryGauge(icon: GaugeIcon, percent: Int?, charging: Boolean = false) {
    val dim = Ui.TextDim
    val color = when {
        percent == null -> dim
        percent <= 15 -> Ui.Danger
        percent <= 35 -> Ui.Warning
        else -> Ui.Accent
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(16.dp)) {
            val w = size.width
            val s = w * 0.1f
            if (icon == GaugeIcon.SCOOTER) {
                // Trottinette vue de côté : 2 roues, le plateau, la colonne et le guidon
                drawCircle(color, radius = w * 0.13f, center = Offset(w * 0.18f, w * 0.8f), style = Stroke(s))
                drawCircle(color, radius = w * 0.13f, center = Offset(w * 0.82f, w * 0.8f), style = Stroke(s))
                drawLine(color, Offset(w * 0.18f, w * 0.72f), Offset(w * 0.7f, w * 0.72f), s, StrokeCap.Round)
                drawLine(color, Offset(w * 0.82f, w * 0.8f), Offset(w * 0.68f, w * 0.12f), s, StrokeCap.Round)
                drawLine(color, Offset(w * 0.5f, w * 0.12f), Offset(w * 0.86f, w * 0.12f), s, StrokeCap.Round)
            } else {
                // Téléphone : rectangle arrondi debout avec le haut-parleur
                drawRoundRect(color, topLeft = Offset(w * 0.27f, w * 0.06f), size = Size(w * 0.46f, w * 0.88f),
                    cornerRadius = CornerRadius(w * 0.1f), style = Stroke(s))
                drawLine(color, Offset(w * 0.42f, w * 0.2f), Offset(w * 0.58f, w * 0.2f), s * 0.8f, StrokeCap.Round)
            }
        }
        Spacer(Modifier.width(4.dp))
        // La pile : contour + remplissage selon le niveau + petit téton à droite
        Canvas(Modifier.size(width = 24.dp, height = 11.dp)) {
            val bodyW = size.width * 0.88f
            val h = size.height
            val st = 1.2.dp.toPx()
            drawRoundRect(color, size = Size(bodyW, h), cornerRadius = CornerRadius(2.dp.toPx()), style = Stroke(st))
            drawRect(color, topLeft = Offset(bodyW, h * 0.3f), size = Size(size.width - bodyW, h * 0.4f))
            if (percent != null) {
                val inner = (bodyW - st * 3) * (percent.coerceIn(0, 100) / 100f)
                drawRect(color, topLeft = Offset(st * 1.5f, st * 1.5f), size = Size(inner, h - st * 3))
            }
        }
        Spacer(Modifier.width(4.dp))
        Text(
            (percent?.toString() ?: "--") + if (charging) "⚡" else "",
            color = if (percent == null) dim else Ui.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Plein écran : cache la barre d'état (heure, notifications, batterie) et la barre de navigation.
// ---------------------------------------------------------------------------------------------

/** Applique le plein écran, et le remet à chaque retour dans l'app. */
@Composable
fun ApplyFullscreen(on: Boolean) {
    val activity = LocalContext.current as? Activity ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(on, lifecycle) {
        fun apply() {
            val c = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            if (on) {
                // Un glissement depuis le bord fait réapparaître les barres quelques secondes
                c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                c.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                c.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        apply()
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) apply() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

// ---------------------------------------------------------------------------------------------
// Localisation : savoir si elle est activée, et la fenêtre pour l'activer en un appui.
// ---------------------------------------------------------------------------------------------

/** true si la localisation du téléphone est activée. Se met à jour quand on l'allume ou l'éteint. */
@Composable
fun rememberLocationEnabled(): Boolean {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(Context.LOCATION_SERVICE) as LocationManager }
    var on by remember { mutableStateOf(LocationManagerCompat.isLocationEnabled(manager)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { on = LocationManagerCompat.isLocationEnabled(manager) }
        }
        val filter = IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION).apply { addAction(LocationManager.MODE_CHANGED_ACTION) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) on = LocationManagerCompat.isLocationEnabled(manager)
        }
        lifecycle.addObserver(observer)
        onDispose { runCatching { context.unregisterReceiver(receiver) }; lifecycle.removeObserver(observer) }
    }
    return on
}

/**
 * Fenêtre « Localisation désactivée » avec un bouton Activer :
 * - autorisation pas encore donnée : redemande l'autorisation (ou ouvre la fiche de l'app si refusée pour de bon) ;
 * - localisation du téléphone éteinte : affiche la petite fenêtre Android « Activer la localisation ? »
 *   (un seul appui sur OK), sinon ouvre les paramètres de localisation.
 */
@Composable
fun LocationPrompt(hasPermission: Boolean, precise: Boolean, enabled: Boolean, onAskPermission: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    var asked by remember { mutableStateOf(false) }
    val resolve = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { }

    fun openLocationSettings() = runCatching {
        context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    }

    fun activate() {
        if (!precise) {
            val canAsk = activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) ?: true
            if (asked && !canAsk) {
                // Refusée avec « Ne plus demander » : on ouvre la fiche de l'app (Autorisations > Position)
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)))
                }
            } else {
                asked = true
                onAskPermission()
            }
            return
        }
        if (activity == null) { openLocationSettings(); return }
        val request = LocationSettingsRequest.Builder()
            .addLocationRequest(LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L).build())
            .setAlwaysShow(true)
            .build()
        LocationServices.getSettingsClient(activity).checkLocationSettings(request)
            .addOnFailureListener { e ->
                if (e is ResolvableApiException) {
                    runCatching { resolve.launch(IntentSenderRequest.Builder(e.resolution).build()) }
                        .onFailure { openLocationSettings() }
                } else openLocationSettings()
            }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp)
            .neonCard(RoundedCornerShape(22.dp), borderColor = Ui.Warning, borderWidth = 2.dp)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("⌖", color = Ui.Warning, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(when {
                    !hasPermission -> "Position non autorisée"
                    !precise -> "Position précise désactivée"
                    else -> "Localisation désactivée"
                }, color = Ui.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(if (hasPermission && !precise) "Choisis « Position exacte » : sinon pas de vitesse et une position qui saute."
                    else "Sans elle, pas de vitesse ni de guidage.", color = Ui.TextDim, fontSize = 14.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Activer") { activate() }
            PillButton("Plus tard", color = Ui.CardLight) { onDismiss() }
        }
    }
}

/** Petit bouton rond avec l'icône « plein écran » (4 coins) ou « quitter le plein écran ». */
@Composable
fun FullscreenButton(on: Boolean, buttonSize: Dp = 44.dp, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(buttonSize).neonCard(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val c = Ui.Accent
        Canvas(Modifier.size(buttonSize * 0.42f)) {
            val w = this.size.width
            val l = w * 0.35f
            val st = w * 0.12f
            // Plein écran : coins tournés vers l'extérieur. Quitter : coins tournés vers l'intérieur.
            val corners = listOf(Offset(0f, 0f) to Offset(1f, 1f), Offset(w, 0f) to Offset(-1f, 1f),
                Offset(0f, w) to Offset(1f, -1f), Offset(w, w) to Offset(-1f, -1f))
            for ((p, d) in corners) {
                val o = if (on) Offset(p.x + d.x * l, p.y + d.y * l) else p
                val dx = if (on) -d.x else d.x
                val dy = if (on) -d.y else d.y
                drawLine(c, o, Offset(o.x + dx * l, o.y), st, StrokeCap.Round)
                drawLine(c, o, Offset(o.x, o.y + dy * l), st, StrokeCap.Round)
            }
        }
    }
}

/** Petite étiquette de couleur pour les rangées de choix (Réglages). */
@Composable
fun ChoiceChip(label: String, selected: Boolean, color: Color = Ui.Accent, onClick: () -> Unit) {
    Box(
        modifier = Modifier.height(44.dp)
            .neonCard(RoundedCornerShape(22.dp),
                borderColor = if (selected) color else Ui.TextDim.copy(alpha = 0.4f),
                borderWidth = if (selected) 2.dp else 1.dp,
                fill = if (selected) color.copy(alpha = 0.2f) else Ui.Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (selected) Ui.Text else Ui.TextDim, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}
