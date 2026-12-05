package fr.trottplay.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

/**
 * Réglages > Trottinette (expérimental) : lire vitesse et batterie en Bluetooth.
 *
 * Désactivé par défaut. Il faut y coller 3 identifiants de la trottinette, récupérés
 * depuis le compte Tuya (guide : docs/trottinette-bluetooth.md), puis indiquer quels
 * numéros de données (DP) correspondent à la vitesse et à la batterie. Pour trouver ces
 * numéros, la liste « Valeurs reçues » montre tout ce que la trottinette envoie.
 */
object ScooterSettings {
    private const val PREFS = "trottinette"

    data class Values(
        val enabled: Boolean = false,
        val localKey: String = "",
        val uuid: String = "",
        val deviceId: String = "",
        val address: String = "",
        val speedDp: Int = 0,
        val speedScale: Double = 1.0,
        val batteryDp: Int = 0,
    ) {
        val ready get() = localKey.length >= 6 && uuid.isNotBlank() && deviceId.isNotBlank()
    }

    fun load(ctx: Context): Values {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Values(
            enabled = p.getBoolean("enabled", false),
            localKey = p.getString("localKey", "") ?: "",
            uuid = p.getString("uuid", "") ?: "",
            deviceId = p.getString("deviceId", "") ?: "",
            address = p.getString("address", "") ?: "",
            speedDp = p.getInt("speedDp", 0),
            speedScale = p.getFloat("speedScale", 1f).toDouble(),
            batteryDp = p.getInt("batteryDp", 0),
        )
    }

    fun save(ctx: Context, v: Values) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", v.enabled)
            .putString("localKey", v.localKey.trim())
            .putString("uuid", v.uuid.trim())
            .putString("deviceId", v.deviceId.trim())
            .putString("address", v.address.trim().uppercase())
            .putInt("speedDp", v.speedDp)
            .putFloat("speedScale", v.speedScale.toFloat())
            .putInt("batteryDp", v.batteryDp)
            .apply()
    }

    fun saveAddress(ctx: Context, address: String) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("address", address).apply()

    /** À appeler au lancement de l'app : se reconnecte si la lecture Bluetooth est activée. */
    fun startIfEnabled(ctx: Context) {
        val v = load(ctx)
        if (v.enabled && hasPermissions(ctx)) ScooterLink.start(ctx, v)
    }

    val permissions: Array<String> = if (Build.VERSION.SDK_INT >= 31)
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasPermissions(ctx: Context) = permissions.all {
        ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
    }
}

/** La section affichée dans les Réglages. */
@Composable
fun ScooterSection() {
    val ctx = LocalContext.current
    val state by ScooterLink.state.collectAsState()
    var v by remember { mutableStateOf(ScooterSettings.load(ctx)) }
    var showLog by remember { mutableStateOf(false) }

    fun apply(next: ScooterSettings.Values) {
        v = next
        ScooterSettings.save(ctx, next)
        if (next.enabled) ScooterLink.start(ctx, next) else ScooterLink.stop()
    }

    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) apply(v.copy(enabled = true))
    }

    Text("Trottinette (expérimental)", color = Ui.Text, fontSize = 18.sp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Lire vitesse et batterie en Bluetooth", color = Ui.Text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(checked = v.enabled, onCheckedChange = { on ->
            if (on && !ScooterSettings.hasPermissions(ctx)) askPermission.launch(ScooterSettings.permissions)
            else apply(v.copy(enabled = on))
        })
    }
    Text("Lecture seule : TrottPlay ne modifie jamais les réglages de la trottinette. Ferme complètement l'appli iSinwheel Club avant (glisse-la hors des applis récentes) : la trottinette n'accepte qu'une appli à la fois. Pour la GT4 Dual, rien à saisir : active simplement l'interrupteur.",
        color = Ui.TextDim, fontSize = 14.sp)

    // Identifiants (voir le guide)
    var localKey by remember { mutableStateOf(v.localKey) }
    var uuid by remember { mutableStateOf(v.uuid) }
    var deviceId by remember { mutableStateOf(v.deviceId) }
    var address by remember { mutableStateOf(v.address) }
    var speedDp by remember { mutableStateOf(v.speedDp.takeIf { it > 0 }?.toString() ?: "") }
    var speedScale by remember { mutableStateOf(v.speedScale.toString()) }
    var batteryDp by remember { mutableStateOf(v.batteryDp.takeIf { it > 0 }?.toString() ?: "") }

    Text("Seulement pour les trottinettes Tuya (appli « isinwheel » / Smart Life) :", color = Ui.TextDim, fontSize = 14.sp)
    Field("localKey (16 caractères)", localKey) { localKey = it }
    Field("uuid", uuid) { uuid = it }
    Field("deviceId (id)", deviceId) { deviceId = it }
    Field("Adresse Bluetooth (vide = recherche auto)", address) { address = it }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field("N° vitesse", speedDp, Modifier.weight(1f)) { speedDp = it.filter(Char::isDigit) }
        Field("× échelle", speedScale, Modifier.weight(1f)) { speedScale = it }
        Field("N° DP batterie", batteryDp, Modifier.weight(1f)) { batteryDp = it.filter(Char::isDigit) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton("Enregistrer") {
            apply(v.copy(
                localKey = localKey, uuid = uuid, deviceId = deviceId, address = address,
                speedDp = speedDp.toIntOrNull() ?: 0,
                speedScale = speedScale.replace(',', '.').toDoubleOrNull() ?: 1.0,
                batteryDp = batteryDp.toIntOrNull() ?: 0,
            ))
        }
        PillButton(if (showLog) "Masquer le journal" else "Journal", color = Ui.CardLight) { showLog = !showLog }
    }

    // État en direct
    Text("État : ${state.status}", color = if (state.connected) Ui.Good else Ui.TextDim, fontSize = 15.sp)
    if (state.connected) {
        Text("Vitesse : ${state.speedKmh?.let { "%.1f km/h".format(it) } ?: "?"}   Batterie : ${state.batteryPct?.let { "$it %" } ?: "?"}",
            color = Ui.Text, fontSize = 16.sp)
    }
    if (state.frameHex.isNotEmpty()) {
        Text("Derniers messages reçus par type (n° ${state.frameCount}) :", color = Ui.TextDim, fontSize = 14.sp)
        Text(state.frameHex, color = Ui.Text, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
        state.speedRaw?.let {
            Text("Valeur brute (trame 21, octets 5-6) : $it   (pas la vitesse : sans doute la puissance)", color = Ui.TextDim, fontSize = 14.sp)
        }
        // Enregistrer une balade : chaque message de la trott + la vitesse GPS, à m'envoyer
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Enregistrer une balade", color = Ui.Text, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Switch(checked = state.recording, onCheckedChange = { ScooterLink.setRecording(ctx, it) })
        }
        if (state.recording || state.recordedLines > 0) {
            Text("${state.recordedLines} messages enregistrés", color = Ui.TextDim, fontSize = 14.sp)
        }
        if (!state.recording && ScooterLink.recordFile(ctx).length() > 100) {
            // TEMPORAIRE : envoi direct au serveur TrottPlay (VPS), pour l'analyse
            var sendMsg by remember { mutableStateOf("") }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            PillButton("Envoyer au serveur", enabled = !sendMsg.startsWith("Envoi")) {
                sendMsg = "Envoi en cours..."
                scope.launch {
                    sendMsg = runCatching { ScooterLink.uploadRecording(ctx) }
                        .fold({ "Envoyé ✓ ($it)" }, { "Échec : ${it.message ?: "serveur injoignable"}" })
                }
            }
            if (sendMsg.isNotEmpty()) Text(sendMsg, color = Ui.TextDim, fontSize = 14.sp)
            PillButton("Partager l'enregistrement", color = Ui.CardLight) {
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.fichiers", ScooterLink.recordFile(ctx))
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ctx.startActivity(android.content.Intent.createChooser(send, "Envoyer l'enregistrement"))
            }
        }
        Text("Octets qui bougent (type:position) : " + state.changing.sorted().joinToString(", ").ifEmpty { "aucun pour l'instant" },
            color = Ui.TextDim, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
    }
    if (state.dataPoints.isNotEmpty()) {
        Text("Valeurs reçues (roule un peu : celle qui suit ta vitesse est la bonne)", color = Ui.TextDim, fontSize = 14.sp)
        Column(Modifier.padding(start = 8.dp)) {
            state.dataPoints.values.sortedBy { it.id }.forEach {
                Text("DP ${it.id} (${it.typeName}) = ${it.value}", color = Ui.Text, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
            }
        }
    }
    if (showLog) {
        Column(Modifier.fillMaxWidth().padding(start = 8.dp)) {
            state.log.takeLast(30).forEach {
                Text(it, color = Ui.TextDim, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(), onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, modifier = modifier,
        label = { Text(label, fontSize = 12.sp) },
    )
}
