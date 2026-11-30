package fr.trottplay.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private enum class Field { START, END }

/**
 * La barre de recherche : un champ « Départ » (ta position par défaut)
 * et un champ « Arrivée », avec des suggestions pendant la frappe.
 */
@Composable
fun SearchPanel(
    start: Geocoder.Place?,
    end: Geocoder.Place?,
    near: RoutingClient.Point?,
    onStartChange: (Geocoder.Place?) -> Unit,
    onEndChange: (Geocoder.Place?) -> Unit,
) {
    val geocoder = remember { Geocoder() }
    val focus = LocalFocusManager.current
    var startText by remember(start) { mutableStateOf(start?.label ?: "") }
    var endText by remember(end) { mutableStateOf(end?.label ?: "") }
    var active by remember { mutableStateOf<Field?>(null) }
    var suggestions by remember { mutableStateOf<List<Geocoder.Place>>(emptyList()) }

    val query = when (active) {
        Field.START -> startText
        Field.END -> endText
        null -> ""
    }
    // Attendre 300 ms après la dernière lettre avant de chercher
    LaunchedEffect(query, active) {
        suggestions = emptyList()
        if (query.length < 3) return@LaunchedEffect
        delay(300)
        suggestions = geocoder.search(query, near)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = startText,
            onValueChange = { startText = it },
            label = { Text("Départ") },
            placeholder = { Text("Ma position") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { if (it.isFocused) active = Field.START },
        )
        OutlinedTextField(
            value = endText,
            onValueChange = { endText = it },
            label = { Text("Arrivée") },
            placeholder = { Text("Adresse, lieu...") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { if (it.isFocused) active = Field.END },
        )

        val choices = buildList {
            if (active == Field.START) add(null) // « Ma position »
            addAll(suggestions)
        }
        if (active != null && (suggestions.isNotEmpty() || active == Field.START)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .background(Color(0xFF2C2C2E), RoundedCornerShape(12.dp)),
            ) {
                choices.forEach { place ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (active == Field.START) onStartChange(place) else onEndChange(place)
                                active = null
                                suggestions = emptyList()
                                focus.clearFocus()
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(
                            place?.label ?: "Ma position",
                            color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                        )
                        val detail = place?.detail ?: "Position GPS actuelle"
                        if (detail.isNotBlank()) Text(detail, color = Color.Gray, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}
