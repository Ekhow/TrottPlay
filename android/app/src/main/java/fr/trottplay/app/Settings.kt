package fr.trottplay.app

import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Les rubriques des Réglages, chacune sur sa propre page. */
private enum class Section(val title: String, val symbol: String, val subtitle: String) {
    DISPLAY("Affichage", "◐", "Thème, plein écran, orientation"),
    LAYOUT("Widgets", "▦", "Vitesse, musique et guidage où tu veux"),
    NAVIGATION("Navigation", "➤", "Guidage vocal, serveur, compteur"),
    SCOOTER("Trottinette", "🛴", "Modèle sur la carte, batterie"),
    SAFETY("Sécurité", "✚", "Alerte en cas de chute"),
    UPDATE("Mise à jour", "⟳", "Nouvelle version, infos"),
}

/** Tout ce que les Réglages peuvent changer. */
class SettingsActions(
    val prefs: SharedPreferences,
    val display: DisplayPrefs,
    val serverUrl: String,
    val voiceOn: Boolean,
    val orientation: Int?,
    val onServerChange: (String) -> Unit,
    val onVoiceChange: (Boolean) -> Unit,
    val onOrientation: (Int) -> Unit,
    val onTestSos: () -> Unit,
    val onScooterChange: (ScooterModel) -> Unit,
)

/**
 * Écran Réglages : une liste de rubriques (Affichage, Widgets, Navigation...).
 * Un appui ouvre la rubrique, la flèche ‹ (ou le bouton retour du téléphone) revient à la liste.
 */
@Composable
fun SettingsScreen(a: SettingsActions, locked: Boolean, landscape: Boolean) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val section = open?.let { runCatching { Section.valueOf(it) }.getOrNull() }
    BackHandler(enabled = section != null) { open = null }

    Column(
        modifier = Modifier.fillMaxSize().neonCard().padding(20.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (section != null) {
                Box(
                    Modifier.size(44.dp).neonCard(CircleShape).clickable { open = null },
                    contentAlignment = Alignment.Center,
                ) { Text("‹", color = Ui.Accent, fontSize = 30.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(12.dp))
            }
            Text(section?.title ?: "Réglages", color = Ui.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        if (locked) {
            Text("Réglages bloqués en roulant.", color = Ui.Warning, fontSize = 18.sp)
            return@Column
        }
        when (section) {
            null -> {
                // La liste des rubriques : 2 colonnes en paysage, 1 en portrait
                val rows = Section.entries.chunked(if (landscape) 2 else 1)
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { s -> SectionTile(s, Modifier.weight(1f)) { open = s.name } }
                        if (row.size == 1 && landscape) Spacer(Modifier.weight(1f))
                    }
                }
                Text("TrottPlay ${BuildConfig.VERSION_NAME}", color = Ui.TextDim, fontSize = 13.sp)
            }
            Section.DISPLAY -> DisplaySettings(a)
            Section.LAYOUT -> LayoutSettings(a.display, landscape)
            Section.NAVIGATION -> NavigationSettings(a)
            Section.SCOOTER -> {
                ScooterPicker(a.prefs, a.onScooterChange)
                Text("Batterie de la trott", color = Ui.Text, fontSize = 18.sp)
                BatteryGauge(GaugeIcon.SCOOTER, ScooterBattery.percent)
                Text("La jauge s'affiche à côté des onglets. Elle se remplira quand la lecture Bluetooth de la trottinette sera prête (à tester au retour de réparation).",
                    color = Ui.TextDim, fontSize = 14.sp)
            }
            Section.SAFETY -> SosSettings(a.prefs, onTest = a.onTestSos)
            Section.UPDATE -> {
                UpdateSection()
                Text("TrottPlay ${BuildConfig.VERSION_NAME}", color = Ui.TextDim, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun SectionTile(s: Section, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier.neonCard(RoundedCornerShape(18.dp), fill = Ui.CardLight.copy(alpha = 0.6f))
            .clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Ui.Accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) { Text(s.symbol, color = Ui.Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, color = Ui.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(s.subtitle, color = Ui.TextDim, fontSize = 13.sp, maxLines = 1)
        }
        Text("›", color = Ui.TextDim, fontSize = 26.sp)
    }
}

@Composable
private fun SwitchRow(label: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Ui.Text, fontSize = 18.sp)
            detail?.let { Text(it, color = Ui.TextDim, fontSize = 13.sp) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ---------------------------------------------------------------------------------------------
// Affichage : thème, plein écran, orientation
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.DisplaySettings(a: SettingsActions) {
    Text("Thème", color = Ui.Text, fontSize = 18.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Themes.all.forEach { t -> ThemeCard(t, selected = Ui.theme.id == t.id) { Ui.theme = t; Themes.save(a.prefs, t) } }
    }
    SwitchRow("Plein écran", "Cache la barre du haut (heure, notifications). Glisse depuis le bord pour la revoir.",
        a.display.fullscreen) { a.display.changeFullscreen(it) }
    Text("Orientation", color = Ui.Text, fontSize = 18.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val o = a.orientation
        ChoiceChip("Portrait", o == ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT) {
            a.onOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT)
        }
        ChoiceChip("Paysage", o == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
            a.onOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        }
        ChoiceChip("Auto (suit le téléphone)", o == null || o == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
            a.onOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
        }
    }
}

/** Aperçu d'un thème : fond, carte, et ses 3 couleurs. */
@Composable
private fun ThemeCard(t: AppTheme, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier.width(132.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(t.background)
            .border(if (selected) 3.dp else 1.dp, if (selected) t.accent else t.textDim.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(t.accent, t.phone, t.music).forEach { c -> Box(Modifier.size(20.dp).clip(CircleShape).background(c)) }
        }
        Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(t.accent))
        Text(t.name, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
        if (selected) Text("✓ Choisi", color = t.accent, fontSize = 12.sp)
    }
}

// ---------------------------------------------------------------------------------------------
// Widgets : où vont la vitesse, la musique et le guidage
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.LayoutSettings(display: DisplayPrefs, currentlyLandscape: Boolean) {
    // On règle par défaut l'orientation dans laquelle on est
    var land by remember { mutableStateOf(currentlyLandscape) }
    val layout = display.layout(land)
    fun set(l: ScreenLayout) = display.setLayout(land, l)

    Text("Chaque orientation a sa propre disposition.", color = Ui.TextDim, fontSize = 14.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ChoiceChip("Paysage", land) { land = true }
        ChoiceChip("Portrait", !land) { land = false }
    }

    LayoutPreview(layout, land) { i -> set(layout.with(i, Widget.entries[(layout.slots[i].ordinal + 1) % Widget.entries.size])) }
    Text("Touche une case de l'aperçu pour changer son widget, ou choisis ci-dessous.", color = Ui.TextDim, fontSize = 13.sp)

    layout.slots.forEachIndexed { i, w ->
        Text("Emplacement ${i + 1}", color = Ui.Text, fontSize = 16.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Widget.entries.forEach { c -> ChoiceChip(c.label, w == c) { set(layout.with(i, c)) } }
        }
    }

    Text("Panneau des widgets", color = Ui.Text, fontSize = 16.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ChoiceChip(if (land) "À gauche" else "En haut", layout.panelBefore) { set(layout.copy(panelBefore = true)) }
        ChoiceChip(if (land) "À droite" else "En bas", !layout.panelBefore) { set(layout.copy(panelBefore = false)) }
    }
    Text("Barre des onglets", color = Ui.Text, fontSize = 16.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ChoiceChip(if (land) "À gauche" else "En haut", layout.barBefore) { set(layout.copy(barBefore = true)) }
        ChoiceChip(if (land) "À droite" else "En bas", !layout.barBefore) { set(layout.copy(barBefore = false)) }
    }
    PillButton("Disposition d'origine", color = Ui.CardLight) { display.reset(land) }
}

/** Miniature de l'écran : onglets, carte, et les emplacements de widgets (touchables). */
@Composable
private fun ColumnScope.LayoutPreview(layout: ScreenLayout, land: Boolean, onTapSlot: (Int) -> Unit) {
    val frame = Modifier.border(2.dp, Ui.TextDim.copy(alpha = 0.6f), RoundedCornerShape(16.dp)).padding(6.dp)
    val bar = @Composable { m: Modifier ->
        Box(m.clip(RoundedCornerShape(8.dp)).background(Ui.CardLight), contentAlignment = Alignment.Center) {
            Text("Onglets", color = Ui.TextDim, fontSize = 10.sp, textAlign = TextAlign.Center)
        }
    }
    val main = @Composable { m: Modifier ->
        Box(m.clip(RoundedCornerShape(8.dp)).background(Ui.Accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Text("Carte", color = Ui.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    val slot = @Composable { i: Int, m: Modifier ->
        val w = layout.slots[i]
        Box(
            m.clip(RoundedCornerShape(8.dp))
                .background(if (w == Widget.NONE) Color.Transparent else Ui.CardLight)
                .border(1.dp, if (w == Widget.NONE) Ui.TextDim.copy(alpha = 0.4f) else Ui.Accent, RoundedCornerShape(8.dp))
                .clickable { onTapSlot(i) },
            contentAlignment = Alignment.Center,
        ) {
            Text("${i + 1}. ${w.label}", color = if (w == Widget.NONE) Ui.TextDim else Ui.Text, fontSize = 11.sp,
                textAlign = TextAlign.Center, maxLines = 2)
        }
    }
    if (land) {
        Row(frame.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val panel = @Composable {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    layout.slots.indices.forEach { i -> slot(i, Modifier.weight(1f).fillMaxWidth()) }
                }
            }
            if (layout.barBefore) bar(Modifier.width(36.dp).fillMaxHeight())
            if (layout.panelBefore) panel()
            main(Modifier.weight(1.7f).fillMaxHeight())
            if (!layout.panelBefore) panel()
            if (!layout.barBefore) bar(Modifier.width(36.dp).fillMaxHeight())
        }
    } else {
        Column(frame.width(170.dp).height(260.dp).align(Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val panel = @Composable {
                Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    layout.slots.indices.forEach { i -> slot(i, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
            if (layout.barBefore) bar(Modifier.fillMaxWidth().height(28.dp))
            if (layout.panelBefore) panel()
            main(Modifier.weight(1f).fillMaxWidth())
            if (!layout.panelBefore) panel()
            if (!layout.barBefore) bar(Modifier.fillMaxWidth().height(28.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Navigation : voix, serveur, compteur
// ---------------------------------------------------------------------------------------------

@Composable
private fun NavigationSettings(a: SettingsActions) {
    var draft by remember(a.serverUrl) { mutableStateOf(a.serverUrl) }
    var voice by remember { mutableStateOf(a.voiceOn) }
    SwitchRow("Guidage vocal", "Annonce les directions à voix haute.", voice) { voice = it; a.onVoiceChange(it) }
    Text("Serveur de routage", color = Ui.Text, fontSize = 18.sp)
    OutlinedTextField(value = draft, onValueChange = { draft = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton("Enregistrer") { a.onServerChange(draft.trim()) }
        if (BuildConfig.SERVER_URL.isNotBlank()) {
            PillButton("Serveur en ligne", color = Ui.CardLight) {
                draft = BuildConfig.SERVER_URL; a.onServerChange(BuildConfig.SERVER_URL)
            }
        }
    }
    Text("Serveur en ligne : il marche partout, en 4G comme en Wi-Fi. Serveur local (ton PC) : seulement sur le même Wi-Fi, par exemple http://192.168.1.23:8989",
        color = Ui.TextDim, fontSize = 14.sp)
    val (km, trips) = TripStats.totals(a.prefs)
    Text("Compteur : %.1f km en %d trajet%s".format(km, trips, if (trips > 1) "s" else ""), color = Ui.TextDim, fontSize = 15.sp)
}

// ---------------------------------------------------------------------------------------------
// Mise à jour
// ---------------------------------------------------------------------------------------------

/** Réglages > Mise à jour : vérifie s'il y a une nouvelle version et l'installe. */
@Composable
private fun UpdateSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Updater.Release?>(null) }

    if (!Updater.available) {
        Text("Disponible une fois le serveur en ligne installé sur ton VPS.", color = Ui.TextDim, fontSize = 14.sp)
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val release = found
        if (release == null) {
            PillButton("Rechercher une mise à jour", enabled = !busy) {
                busy = true; message = "Recherche..."
                scope.launch {
                    message = try {
                        val r = Updater.latest()
                        if (r.code > BuildConfig.VERSION_CODE) { found = r; "Nouvelle version ${r.name} disponible." }
                        else "Tu as déjà la dernière version."
                    } catch (e: Exception) { "Impossible de vérifier : ${e.message ?: "serveur injoignable"}" }
                    busy = false
                }
            }
        } else {
            PillButton("Installer ${release.name}", enabled = !busy) {
                if (!Updater.canInstall(context)) {
                    message = "Autorise TrottPlay à installer des applis, puis appuie à nouveau sur Installer."
                    Updater.openInstallPermission(context)
                    return@PillButton
                }
                busy = true; message = "Téléchargement..."
                scope.launch {
                    try {
                        val apk = Updater.download(context) { p -> message = "Téléchargement... ${(p * 100).toInt()} %" }
                        message = "Téléchargé. Confirme l'installation."
                        Updater.install(context, apk)
                    } catch (e: Exception) {
                        message = "Échec du téléchargement : ${e.message ?: "erreur réseau"}"
                    }
                    busy = false
                }
            }
        }
    }
    if (message.isNotBlank()) Text(message, color = Ui.TextDim, fontSize = 14.sp)
}
