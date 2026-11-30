package fr.trottplay.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Couleurs et formes de l'interface, au même endroit pour pouvoir les changer facilement. */
object Ui {
    val Background = Color(0xFF000000)
    val Card = Color(0xF21C1C1E)        // cartes flottantes, presque opaques
    val CardLight = Color(0xFF3A3A3C)
    val Text = Color(0xFFFFFFFF)
    val TextDim = Color(0xFF9A9AA0)
    val Accent = Color(0xFF0A84FF)      // bleu : actions principales, itinéraire
    val Good = Color(0xFF30D158)        // vert : pistes cyclables, appels
    val Warning = Color(0xFFFF9F0A)
    val Danger = Color(0xFFFF453A)
    val MusicColor = Color(0xFFFF375F)
    val NavColor = Color(0xFF0A84FF)
    val PhoneColor = Color(0xFF30D158)
    val SettingsColor = Color(0xFF636366)
    val Radius = 24.dp
}
