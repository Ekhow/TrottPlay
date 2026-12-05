package fr.trottplay.app

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Un thème = toutes les couleurs de l'app (et de la carte).
 * Le thème « Grille verte » est celui du logo, c'est celui par défaut.
 */
data class AppTheme(
    val id: String,
    val name: String,
    val light: Boolean = false,
    val background: Color,
    val card: Color,
    val cardLight: Color,
    val text: Color,
    val textDim: Color,
    val accent: Color,
    val warning: Color = Color(0xFFFFD23F),
    val danger: Color = Color(0xFFFF3B5C),
    val music: Color,
    val phone: Color,
    val grid: Color,
    // Couleurs de la carte. null = garder les couleurs d'origine de la carte (thème clair).
    val map: MapColors?,
)

data class MapColors(
    val background: String,
    val land: String,
    val building: String,
    val water: String,
    val park: String,
    val road: String,
    val cycleway: String,
    val label: String,
)

/** La liste des thèmes proposés dans Réglages > Affichage. */
object Themes {
    val NEON = AppTheme(
        id = "neon", name = "Grille verte",
        background = Color(0xFF000000), card = Color(0xF2050C09), cardLight = Color(0xFF0F2119),
        text = Color.White, textDim = Color(0xFF7FA894), accent = Color(0xFF30FF9A),
        music = Color(0xFFFF2D95), phone = Color(0xFF22E3FF), grid = Color(0x2630FF9A),
        map = MapColors("#030806", "#050C09", "#0C1814", "#04201A", "#06140E", "#1B3A2D", "#1E8F5A", "#9FE8C4"),
    )
    val CYAN = AppTheme(
        id = "cyan", name = "Cyan polaire",
        background = Color(0xFF000308), card = Color(0xF205090F), cardLight = Color(0xFF0E1A26),
        text = Color.White, textDim = Color(0xFF7F9CB8), accent = Color(0xFF22E3FF),
        music = Color(0xFFFF2D95), phone = Color(0xFF30FF9A), grid = Color(0x2622E3FF),
        map = MapColors("#02060B", "#050A10", "#0C1620", "#04192B", "#061218", "#1B2E40", "#1E7A8F", "#A6DDF0"),
    )
    val SYNTH = AppTheme(
        id = "synth", name = "Synthwave",
        background = Color(0xFF07000F), card = Color(0xF20D0516), cardLight = Color(0xFF221035),
        text = Color.White, textDim = Color(0xFFA889C2), accent = Color(0xFFFF2D95),
        music = Color(0xFFB45CFF), phone = Color(0xFF22E3FF), grid = Color(0x30FF2D95),
        map = MapColors("#08020F", "#0C0516", "#1A0C26", "#120A2E", "#100818", "#3A1B45", "#8F1E6A", "#F0A6D8"),
    )
    val AMBRE = AppTheme(
        id = "ambre", name = "Ambre",
        background = Color(0xFF080400), card = Color(0xF20F0A04), cardLight = Color(0xFF261A0C),
        text = Color.White, textDim = Color(0xFFB89A6F), accent = Color(0xFFFFB020),
        music = Color(0xFFFF5A5F), phone = Color(0xFF22E3FF), grid = Color(0x26FFB020),
        map = MapColors("#0A0602", "#0F0A04", "#1F160C", "#0A1620", "#14100A", "#3D2C14", "#8F6A1E", "#F0D2A6"),
    )
    val ROUGE = AppTheme(
        id = "rouge", name = "Rouge sport",
        background = Color(0xFF080002), card = Color(0xF2100508), cardLight = Color(0xFF2A0E14),
        text = Color.White, textDim = Color(0xFFB88A93), accent = Color(0xFFFF4D5E),
        danger = Color(0xFFFF8A3B),
        music = Color(0xFFFFB020), phone = Color(0xFF22E3FF), grid = Color(0x26FF4D5E),
        map = MapColors("#0A0203", "#100507", "#200C10", "#0A1420", "#140A0C", "#40181E", "#8F1E2A", "#F0A6AE"),
    )
    val JOUR = AppTheme(
        id = "jour", name = "Jour (plein soleil)", light = true,
        background = Color(0xFFEFF3F1), card = Color(0xF7FFFFFF), cardLight = Color(0xFFDCE6E1),
        text = Color(0xFF0B1410), textDim = Color(0xFF4D6358), accent = Color(0xFF00A86B),
        warning = Color(0xFFB87A00), danger = Color(0xFFE0203F),
        music = Color(0xFFD81B7A), phone = Color(0xFF0089A8), grid = Color(0x2200A86B),
        map = null,
    )

    val all = listOf(NEON, CYAN, SYNTH, AMBRE, ROUGE, JOUR)

    private const val KEY = "theme"
    fun load(prefs: SharedPreferences): AppTheme = all.firstOrNull { it.id == prefs.getString(KEY, null) } ?: NEON
    fun save(prefs: SharedPreferences, t: AppTheme) = prefs.edit().putString(KEY, t.id).apply()
}

/**
 * Couleurs et formes de l'interface, au même endroit pour pouvoir les changer facilement.
 * Elles viennent du thème choisi : changer de thème repeint tout l'écran instantanément.
 */
object Ui {
    var theme by mutableStateOf(Themes.NEON)

    val Background get() = theme.background
    val Card get() = theme.card             // cartes flottantes
    val CardLight get() = theme.cardLight   // boutons secondaires
    val Text get() = theme.text
    val TextDim get() = theme.textDim       // texte secondaire
    val Accent get() = theme.accent         // la couleur principale : actions, itinéraire
    val Good get() = theme.accent           // pistes cyclables, flèche de direction
    val Warning get() = theme.warning
    val Danger get() = theme.danger
    val MusicColor get() = theme.music      // couleurs des onglets
    val NavColor get() = theme.accent
    val PhoneColor get() = theme.phone
    val SettingsColor get() = theme.textDim
    val Grid get() = theme.grid             // lignes de la grille de fond
    val Radius = 24.dp

    /** Couleur de texte lisible sur un fond donné : noir sur le néon clair, blanc sur le foncé. */
    fun onColor(background: Color): Color = if (background.luminance() > 0.45f) Color.Black else Color.White

    /** Couleur au format « #RRGGBB » pour la carte. */
    fun hex(c: Color): String = String.format("#%06X", c.toArgb() and 0xFFFFFF)
}

/** Une carte « néon » : fond arrondi avec un fin liseré lumineux. */
fun Modifier.neonCard(
    shape: Shape = RoundedCornerShape(Ui.Radius),
    borderColor: Color = Ui.Accent.copy(alpha = 0.35f),
    borderWidth: Dp = 1.dp,
    fill: Color = Ui.Card,
): Modifier = this.clip(shape).background(fill, shape).border(borderWidth, borderColor, shape)

/** Fond uni avec une grille en perspective dans le bas, comme sur le logo. */
fun Modifier.neonGrid(): Modifier = this.drawBehind {
    drawRect(Ui.Background)
    val horizon = size.height * 0.55f
    val w = size.width
    val h = size.height
    val stroke = 1.dp.toPx()
    // Lignes horizontales de plus en plus espacées vers le bas (effet de profondeur)
    var t = 0.02f
    while (t < 1f) {
        val y = horizon + (h - horizon) * t
        drawLine(Ui.Grid, Offset(0f, y), Offset(w, y), stroke)
        t = t * 1.6f + 0.03f
    }
    // Lignes qui convergent vers le centre de l'horizon
    val cx = w / 2
    for (i in -8..8) {
        val bottomX = cx + i * w / 6f
        drawLine(Ui.Grid, Offset(cx + i * w / 40f, horizon), Offset(bottomX, h), stroke)
    }
}
