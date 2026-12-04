package fr.trottplay.app

import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Image
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Ta trottinette sur la carte, à la place du point.
 * 5 dessins originaux vus de dessus (res/drawable/scooter_*.xml), et une liste de modèles
 * triée par marque : chaque modèle utilise le dessin de son type.
 */
enum class ScooterType(val label: String, val drawable: Int) {
    URBAINE("Urbaine", R.drawable.scooter_urbaine),
    DOUBLE("Double moteur", R.drawable.scooter_double),
    TOUT_TERRAIN("Tout-terrain", R.drawable.scooter_toutterrain),
    COMPACTE("Compacte", R.drawable.scooter_compacte),
    SELLE("Avec selle", R.drawable.scooter_selle),
}

data class ScooterModel(val brand: String, val name: String, val type: ScooterType) {
    val id get() = "$brand|$name"
}

object Scooters {
    private fun m(brand: String, type: ScooterType, vararg names: String) = names.map { ScooterModel(brand, it, type) }

    val CATALOG: List<ScooterModel> = listOf(
        m("iSinwheel", ScooterType.DOUBLE, "GT4 Dual", "GT2"),
        m("iSinwheel", ScooterType.URBAINE, "S9 Pro", "S9 Max"),
        m("Apollo", ScooterType.DOUBLE, "City Pro", "Phantom"),
        m("Dualtron", ScooterType.URBAINE, "Mini"),
        m("Dualtron", ScooterType.DOUBLE, "Victor"),
        m("Dualtron", ScooterType.TOUT_TERRAIN, "Thunder 3", "Storm"),
        m("Inokim", ScooterType.COMPACTE, "Light 2"),
        m("Inokim", ScooterType.URBAINE, "Quick 4"),
        m("Inokim", ScooterType.DOUBLE, "OX"),
        m("Kaabo", ScooterType.URBAINE, "Skywalker 10"),
        m("Kaabo", ScooterType.DOUBLE, "Mantis 10"),
        m("Kaabo", ScooterType.TOUT_TERRAIN, "Wolf Warrior 11"),
        m("Kugoo", ScooterType.SELLE, "M4"),
        m("Kugoo", ScooterType.DOUBLE, "Kirin G2 Pro"),
        m("Micro", ScooterType.COMPACTE, "Merlin"),
        m("Navee", ScooterType.URBAINE, "N65"),
        m("NIU", ScooterType.URBAINE, "KQi3 Pro"),
        m("NIU", ScooterType.TOUT_TERRAIN, "KQi 300X"),
        m("Pure Electric", ScooterType.URBAINE, "Air 3 Pro", "Advance"),
        m("Segway-Ninebot", ScooterType.COMPACTE, "E2"),
        m("Segway-Ninebot", ScooterType.URBAINE, "Max G30", "Max G2", "F2 Pro", "P100"),
        m("Segway-Ninebot", ScooterType.TOUT_TERRAIN, "GT2", "ZT3 Pro"),
        m("Unagi", ScooterType.COMPACTE, "Model One"),
        m("Vsett", ScooterType.URBAINE, "9+"),
        m("Vsett", ScooterType.DOUBLE, "10+"),
        m("Vsett", ScooterType.TOUT_TERRAIN, "11+"),
        m("Xiaomi", ScooterType.COMPACTE, "Electric Scooter 4 Lite"),
        m("Xiaomi", ScooterType.URBAINE, "Electric Scooter 4", "Electric Scooter 4 Pro", "Electric Scooter 4 Ultra", "Mi 3"),
        ScooterType.entries.map { ScooterModel("Autre", "Générique : ${it.label.lowercase()}", it) },
    ).flatten().sortedWith(compareBy({ it.brand == "Autre" }, { it.brand }, { it.name }))

    val DEFAULT = CATALOG.first { it.brand == "iSinwheel" && it.name == "GT4 Dual" }

    fun load(prefs: SharedPreferences) = CATALOG.firstOrNull { it.id == prefs.getString("scooter", null) } ?: DEFAULT
    fun save(prefs: SharedPreferences, m: ScooterModel) = prefs.edit().putString("scooter", m.id).apply()
}

/** Réglages > Ma trottinette : le modèle actuel, puis la liste par marque quand on appuie. */
@Composable
fun ScooterPicker(prefs: SharedPreferences, onChange: (ScooterModel) -> Unit) {
    var current by remember { mutableStateOf(Scooters.load(prefs)) }
    var open by remember { mutableStateOf(false) }
    Text("Ma trottinette", color = Ui.Text, fontSize = 18.sp)
    Row(
        modifier = Modifier.fillMaxWidth().neonCard().clickable { open = !open }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(current.type.drawable), contentDescription = null, modifier = Modifier.size(56.dp))
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text("${current.brand} ${current.name}", color = Ui.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(current.type.label + if (open) " · choisis dans la liste" else " · touche pour changer", color = Ui.TextDim, fontSize = 13.sp)
        }
    }
    if (open) {
        Scooters.CATALOG.groupBy { it.brand }.forEach { (brand, models) ->
            Text(brand, color = Ui.Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            models.forEach { model ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clickable { current = model; Scooters.save(prefs, model); onChange(model); open = false }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(painterResource(model.type.drawable), contentDescription = null, modifier = Modifier.size(36.dp))
                    Text(model.name, color = if (model == current) Ui.Accent else Ui.Text, fontSize = 16.sp,
                        modifier = Modifier.weight(1f).padding(start = 8.dp))
                    Text(model.type.label, color = Ui.TextDim, fontSize = 12.sp)
                }
            }
        }
    }
}
