package fr.trottplay.app

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Build
import android.telephony.SmsManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlin.math.sqrt

/**
 * Alerte accident.
 * 1. Le téléphone ressent un gros choc (plus de 3,5 fois la gravité) alors qu'on roulait,
 * 2. puis on est quasiment à l'arrêt quelques secondes après,
 * 3. alors un compte à rebours de 30 s s'affiche en plein écran avec un énorme bouton « Je vais bien »,
 * 4. sans réponse, un SMS avec ta position part vers le numéro choisi dans Réglages.
 */
object Sos {
    const val COUNTDOWN_S = 30
    private const val KEY_ON = "sos_enabled"
    private const val KEY_NUMBER = "sos_number"

    fun enabled(prefs: SharedPreferences) = prefs.getBoolean(KEY_ON, false) && number(prefs).isNotBlank()
    fun number(prefs: SharedPreferences) = prefs.getString(KEY_NUMBER, "") ?: ""

    fun canSend(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    fun message(loc: Location?, test: Boolean): String = buildString {
        if (test) append("[TEST] ")
        append("TrottPlay : chute détectée en trottinette, sans réponse depuis $COUNTDOWN_S s.")
        if (loc != null) {
            val ageS = ((System.currentTimeMillis() - loc.time) / 1000).coerceAtLeast(0)
            append(" Position de la personne (GPS, précision ±%d m, il y a %d s) : ".format(loc.accuracy.toInt(), ageS))
            append("https://www.google.com/maps/search/?api=1&query=%.6f%%2C%.6f".format(java.util.Locale.US, loc.latitude, loc.longitude))
        } else append(" Position GPS inconnue.")
    }

    /** Envoie le SMS. Renvoie un message d'erreur, ou null si c'est parti. */
    fun send(context: Context, number: String, text: String): String? {
        if (!canSend(context)) return "Autorisation SMS manquante"
        return runCatching {
            val sms = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java)
                else @Suppress("DEPRECATION") SmsManager.getDefault()
            sms.sendMultipartTextMessage(number, null, sms.divideMessage(text), null, null)
        }.exceptionOrNull()?.message
    }

    fun save(prefs: SharedPreferences, on: Boolean, number: String) =
        prefs.edit().putBoolean(KEY_ON, on).putString(KEY_NUMBER, number.trim()).apply()
}

/** Surveille l'accéléromètre pendant qu'on roule ; appelle [onCrash] après un choc suivi d'un arrêt. */
@Composable
fun CrashDetector(enabled: Boolean, location: Location?, onCrash: () -> Unit) {
    if (!enabled) return
    val context = LocalContext.current
    val currentOnCrash by rememberUpdatedState(onCrash)
    // Vitesse max des 10 dernières secondes (pour savoir si on roulait au moment du choc)
    var recentKmh by remember { mutableStateOf(0f) }
    var recentAt by remember { mutableStateOf(0L) }
    var impactAt by remember { mutableStateOf(0L) }
    // Mesures de l'accéléromètre juste après le choc, pour savoir si le téléphone ne bouge plus
    val after = remember { ArrayList<Float>() }
    val kmh = (location?.speed ?: 0f) * 3.6f
    LaunchedEffect(location) {
        val now = System.currentTimeMillis()
        if (kmh >= recentKmh || now - recentAt > 10_000) { recentKmh = kmh; recentAt = now }
    }
    DisposableEffect(Unit) {
        val sm = context.getSystemService(SensorManager::class.java)
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / 9.81f
                val now = System.currentTimeMillis()
                // Choc : plus de 3,5 g en roulant, ou plus de 5 g même à l'arrêt / en marchant
                val riding = recentKmh > 8f && now - recentAt < 10_000
                if ((g > 5f || (g > 3.5f && riding)) && now - impactAt > 60_000) { synchronized(after) { after.clear() }; impactAt = now }
                else if (impactAt > 0 && now - impactAt in 2_000..9_000) synchronized(after) { after.add(g) }
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        acc?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        onDispose { sm.unregisterListener(listener) }
    }
    // Après le choc : si le téléphone reste immobile (au sol, ou sur le guidon de la trott couchée)
    // entre 2 et 9 secondes après, c'est sûrement une chute. Si on le ramasse, il bouge : pas d'alerte.
    LaunchedEffect(impactAt) {
        if (impactAt == 0L) return@LaunchedEffect
        delay(9_500)
        val values = synchronized(after) { after.toList() }
        if (values.size < 20) return@LaunchedEffect
        val mean = values.average()
        val spread = sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
        if (spread < 0.25) currentOnCrash()
    }
}

/** Plein écran rouge avec compte à rebours et gros bouton « Je vais bien ». */
@Composable
fun SosOverlay(test: Boolean, prefs: SharedPreferences, location: () -> Location?, voice: VoiceGuide, onDone: () -> Unit) {
    val context = LocalContext.current
    var left by remember { mutableStateOf(Sos.COUNTDOWN_S) }
    var result by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        voice.say("Chute détectée. Touche Je vais bien, sinon un message d'alerte partira dans ${Sos.COUNTDOWN_S} secondes.")
        while (left > 0) { delay(1000); left-- ; if (left == 10) voice.say("Dix secondes") }
        val number = Sos.number(prefs)
        // Position la plus récente au moment de l'envoi (pas celle du début du compte à rebours)
        val loc = location() ?: lastKnown(context)
        result = Sos.send(context, number, Sos.message(loc, test))?.let { "Échec de l'envoi : $it" }
            ?: "Message envoyé au $number"
        voice.say(if (result!!.startsWith("Échec")) "L'envoi du message a échoué" else "Message d'alerte envoyé")
    }
    Column(
        modifier = Modifier.fillMaxSize().background(if (Ui.theme.light) Color(0xF7FFE5E9) else Color(0xF2200006)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        Text(if (test) "TEST · Chute détectée" else "Chute détectée", color = Ui.Danger, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        if (result == null) {
            Text("$left", color = Ui.Text, fontSize = 110.sp, fontWeight = FontWeight.Bold)
            Text("Sans réponse, ta position sera envoyée par SMS au ${Sos.number(prefs)}",
                color = Ui.Text, fontSize = 18.sp, textAlign = TextAlign.Center)
            Box(
                modifier = Modifier.fillMaxWidth().height(110.dp)
                    .neonCard(RoundedCornerShape(55.dp), borderColor = Ui.Accent, fill = Ui.Accent)
                    .clickable { voice.say("D'accord, alerte annulée"); onDone() },
                contentAlignment = Alignment.Center,
            ) { Text("Je vais bien", color = Ui.onColor(Ui.Accent), fontSize = 34.sp, fontWeight = FontWeight.Bold) }
        } else {
            Text(result!!, color = Ui.Text, fontSize = 22.sp, textAlign = TextAlign.Center)
            PillButton("Fermer") { onDone() }
        }
    }
}

/** Section Réglages > Alerte accident. */
@Composable
fun SosSettings(prefs: SharedPreferences, onTest: () -> Unit) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(prefs.getBoolean("sos_enabled", false)) }
    var number by remember { mutableStateOf(Sos.number(prefs)) }
    var note by remember { mutableStateOf("") }
    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        note = if (ok) "" else "Android a refusé l'envoi de SMS : voir l'astuce « paramètres restreints »."
        if (!ok) { on = false; Sos.save(prefs, false, number) }
    }
    Text("Alerte accident", color = Ui.Text, fontSize = 18.sp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("SMS automatique si chute", color = Ui.TextDim, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = {
            on = it; Sos.save(prefs, it, number)
            if (it && !Sos.canSend(context)) askSms.launch(Manifest.permission.SEND_SMS)
        })
    }
    OutlinedTextField(
        value = number, onValueChange = { number = it; Sos.save(prefs, on, it) },
        label = { Text("Numéro à prévenir") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        modifier = Modifier.fillMaxWidth(),
    )
    Text("Après un choc suivi d'un arrêt, tu as ${Sos.COUNTDOWN_S} s pour appuyer sur « Je vais bien ». Sinon, un SMS avec ta position part vers ce numéro. Ne marche que quand TrottPlay est ouvert.",
        color = Ui.TextDim, fontSize = 13.sp)
    if (on && number.isNotBlank()) PillButton("Tester l'alerte (envoie un SMS « TEST »)", color = Ui.CardLight) { onTest() }
    if (note.isNotBlank()) Text(note, color = Ui.Warning, fontSize = 14.sp)
    Spacer(Modifier.height(4.dp))
}

@android.annotation.SuppressLint("MissingPermission")
private fun lastKnown(context: Context): Location? = runCatching {
    val lm = context.getSystemService(android.location.LocationManager::class.java)
    listOf(android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER)
        .mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
}.getOrNull()
