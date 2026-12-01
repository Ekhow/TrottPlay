package fr.trottplay.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/**
 * Appels : favoris à appeler en un geste, et appel entrant en plein écran
 * avec deux gros boutons Décrocher / Refuser (utilisables avec des gants).
 */
object Calls {
    val PERMISSIONS = arrayOf(
        Manifest.permission.READ_PHONE_STATE,   // savoir qu'un appel arrive
        Manifest.permission.READ_CALL_LOG,      // connaître le numéro qui appelle
        Manifest.permission.ANSWER_PHONE_CALLS, // décrocher / raccrocher depuis l'app
        Manifest.permission.CALL_PHONE,         // appeler un favori en un appui
        Manifest.permission.READ_CONTACTS,      // afficher le nom de qui appelle
    )

    fun granted(context: Context) = PERMISSIONS.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    data class Favorite(val name: String, val number: String)

    fun loadFavorites(prefs: SharedPreferences): List<Favorite> = runCatching {
        val a = JSONArray(prefs.getString("favorites", "[]"))
        (0 until a.length()).map { a.getJSONObject(it).let { j -> Favorite(j.getString("name"), j.getString("number")) } }
    }.getOrDefault(emptyList())

    fun saveFavorites(prefs: SharedPreferences, list: List<Favorite>) {
        val a = JSONArray(); list.forEach { a.put(JSONObject().put("name", it.name).put("number", it.number)) }
        prefs.edit().putString("favorites", a.toString()).apply()
    }

    @SuppressLint("MissingPermission")
    fun call(context: Context, number: String) {
        val action = if (granted(context)) Intent.ACTION_CALL else Intent.ACTION_DIAL
        context.startActivity(Intent(action, Uri.parse("tel:" + Uri.encode(number))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    @SuppressLint("MissingPermission")
    fun answer(context: Context) = runCatching { context.getSystemService(TelecomManager::class.java).acceptRingingCall() }

    @SuppressLint("MissingPermission")
    fun hangUp(context: Context) = runCatching { context.getSystemService(TelecomManager::class.java).endCall() }

    /** Nom du contact pour un numéro, sinon le numéro lui-même. */
    fun nameFor(context: Context, number: String?): String {
        if (number.isNullOrBlank()) return "Numéro masqué"
        return runCatching {
            context.contentResolver.query(
                Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null,
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: number
    }
}

enum class CallPhase { IDLE, RINGING, IN_CALL }

class CallState {
    var phase by mutableStateOf(CallPhase.IDLE)
    var who by mutableStateOf("")
    var since by mutableStateOf(0L)
}

/** Écoute l'état du téléphone (sonne, en appel, raccroché). */
@Suppress("DEPRECATION")
@Composable
fun rememberCallState(permissionTick: Int): CallState {
    val context = LocalContext.current
    val state = remember { CallState() }
    DisposableEffect(permissionTick) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return@DisposableEffect onDispose { }
        }
        val tm = context.getSystemService(TelephonyManager::class.java)
        val listener = object : PhoneStateListener() {
            override fun onCallStateChanged(s: Int, number: String?) {
                when (s) {
                    TelephonyManager.CALL_STATE_RINGING -> {
                        state.who = Calls.nameFor(context, number); state.phase = CallPhase.RINGING
                    }
                    TelephonyManager.CALL_STATE_OFFHOOK -> {
                        if (state.phase != CallPhase.IN_CALL) state.since = System.currentTimeMillis()
                        state.phase = CallPhase.IN_CALL
                    }
                    else -> { state.phase = CallPhase.IDLE; state.who = "" }
                }
            }
        }
        tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
        onDispose { tm.listen(listener, PhoneStateListener.LISTEN_NONE) }
    }
    return state
}

/** Appel entrant : plein écran. En appel : un bandeau en haut avec la durée et « Raccrocher ». */
@Composable
fun CallOverlay(call: CallState) {
    val context = LocalContext.current
    when (call.phase) {
        CallPhase.IDLE -> Unit
        CallPhase.RINGING -> Column(
            modifier = Modifier.fillMaxSize().background(Ui.Background.copy(alpha = 0.95f)).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Appel entrant", color = Ui.TextDim, fontSize = 20.sp)
                Spacer(Modifier.height(8.dp))
                Text(call.who, color = Ui.Text, fontSize = 40.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                BigCallButton("✕", "Refuser", Ui.Danger) { Calls.hangUp(context) }
                BigCallButton("✆", "Décrocher", Ui.Accent) { Calls.answer(context) }
            }
        }
        CallPhase.IN_CALL -> {
            var now by remember { mutableStateOf(System.currentTimeMillis()) }
            LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
            val sec = ((now - call.since) / 1000).coerceAtLeast(0)
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp)
                    .neonCard(RoundedCornerShape(20.dp), borderColor = Ui.Accent).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("✆", color = Ui.Accent, fontSize = 24.sp)
                Spacer(Modifier.size(10.dp))
                Text(listOf(call.who.ifBlank { "En appel" }, "%d:%02d".format(sec / 60, sec % 60)).joinToString(" · "),
                    color = Ui.Text, fontSize = 18.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                RoundButton("✕", 48.dp, Ui.Danger) { Calls.hangUp(context) }
            }
        }
    }
}

@Composable
private fun BigCallButton(symbol: String, label: String, color: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        RoundButton(symbol, 110.dp, color, onClick = onClick)
        Spacer(Modifier.height(10.dp))
        Text(label, color = Ui.Text, fontSize = 20.sp)
    }
}

/** Onglet Appels : grosses tuiles de favoris. Appui = appeler ; appui long = retirer. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhoneScreen(prefs: SharedPreferences, moving: Boolean, onPermissionsChanged: () -> Unit) {
    val context = LocalContext.current
    var favorites by remember { mutableStateOf(Calls.loadFavorites(prefs)) }
    var hasPerms by remember { mutableStateOf(Calls.granted(context)) }
    val askPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPerms = Calls.granted(context); onPermissionsChanged()
    }
    // Choisir un numéro dans les contacts (pas besoin d'autorisation pour ça)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        context.contentResolver.query(uri, arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        ), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                favorites = (favorites + Calls.Favorite(c.getString(0) ?: "?", c.getString(1) ?: "")).take(8)
                Calls.saveFavorites(prefs, favorites)
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().neonCard().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Appels", color = Ui.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        if (!hasPerms) {
            Text("Autorise TrottPlay à gérer les appels pour décrocher en un geste et appeler tes favoris.",
                color = Ui.TextDim, fontSize = 15.sp)
            PillButton("Autoriser les appels") { askPerms.launch(Calls.PERMISSIONS) }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(favorites) { f ->
                Column(
                    modifier = Modifier.height(110.dp)
                        .neonCard(RoundedCornerShape(20.dp), borderColor = Ui.PhoneColor)
                        .combinedClickable(
                            onClick = { Calls.call(context, f.number) },
                            onLongClick = {
                                if (!moving) { favorites = favorites - f; Calls.saveFavorites(prefs, favorites) }
                            },
                        )
                        .padding(12.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(44.dp).neonCard(CircleShape, borderColor = Ui.PhoneColor), contentAlignment = Alignment.Center) {
                        Text(f.name.take(1).uppercase(), color = Ui.PhoneColor, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(f.name, color = Ui.Text, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!moving && favorites.size < 8) item {
                Box(
                    modifier = Modifier.height(110.dp).neonCard(RoundedCornerShape(20.dp))
                        .clickable { pick.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) },
                    contentAlignment = Alignment.Center,
                ) { Text("+ Favori", color = Ui.Accent, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
        if (favorites.isNotEmpty()) Text("Appui long sur un favori pour le retirer.", color = Ui.TextDim, fontSize = 13.sp)
    }
}
