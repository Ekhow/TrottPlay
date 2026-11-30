package fr.trottplay.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Couleurs et formes de l'interface, au même endroit pour pouvoir les changer facilement.
 * Direction artistique « Grille verte » : fond noir, néon vert, grille futuriste.
 */
object Ui {
    val Background = Color(0xFF000000)
    val Card = Color(0xF2050C09)        // cartes flottantes : noir teinté de vert, presque opaque
    val CardLight = Color(0xFF0F2119)   // boutons secondaires
    val Text = Color(0xFFFFFFFF)
    val TextDim = Color(0xFF7FA894)     // texte secondaire, vert grisé
    val Accent = Color(0xFF30FF9A)      // le néon vert : actions principales, itinéraire
    val Good = Color(0xFF30FF9A)        // pistes cyclables, flèche de direction
    val Warning = Color(0xFFFFD23F)
    val Danger = Color(0xFFFF3B5C)
    val MusicColor = Color(0xFFFF2D95)  // touches de néon rose / cyan pour les onglets
    val NavColor = Color(0xFF30FF9A)
    val PhoneColor = Color(0xFF22E3FF)
    val SettingsColor = Color(0xFF7FA894)
    val Grid = Color(0x2630FF9A)        // lignes de la grille de fond
    val Radius = 24.dp

    /** Couleur de texte lisible sur un fond donné : noir sur le néon clair, blanc sur le foncé. */
    fun onColor(background: Color): Color = if (background.luminance() > 0.45f) Color.Black else Color.White
}

/** Une carte « néon » : fond noir-vert arrondi avec un fin liseré lumineux. */
fun Modifier.neonCard(
    shape: Shape = RoundedCornerShape(Ui.Radius),
    borderColor: Color = Ui.Accent.copy(alpha = 0.35f),
    borderWidth: Dp = 1.dp,
    fill: Color = Ui.Card,
): Modifier = this.clip(shape).background(fill, shape).border(borderWidth, borderColor, shape)

/** Fond noir avec une grille verte en perspective dans le bas, comme sur le logo. */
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
