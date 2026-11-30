package fr.trottplay.app

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/** État de la musique partagé entre la mini-carte (écran Navigation) et l'écran Musique. */
@Stable
class MusicState(context: Context) {
    var nowPlaying by mutableStateOf<MusicController.NowPlaying?>(null)
    var hasAccess by mutableStateOf(false)
    val controller = MusicController(context) { nowPlaying = it }
}

/** Branche le contrôle musique et le rebranche à chaque retour sur l'app. */
@Composable
fun rememberMusicState(): MusicState {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state = remember { MusicState(context) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { state.hasAccess = state.controller.hasAccess(); state.controller.start() }
                Lifecycle.Event.ON_PAUSE -> state.controller.stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); state.controller.stop() }
    }
    return state
}

/** Couleur de l'app de musique en cours (vert Spotify, violet Deezer...), sinon le bleu TrottPlay. */
private fun MusicController.NowPlaying?.accent(): Color = this?.color?.let { Color(it) } ?: Ui.Accent

private fun openNotificationAccess(context: Context) =
    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

/** Petite carte flottante sur la carte : pochette, titre, lecture/pause, suivant. */
@Composable
fun MiniPlayer(music: MusicState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val np = music.nowPlaying
    Row(
        modifier = modifier
            .neonCard()
            .clickable { if (music.hasAccess) onOpen() else openNotificationAccess(context) }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(np, 52.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                when {
                    !music.hasAccess -> "Activer la musique"
                    np == null -> "Aucune musique"
                    else -> np.title
                },
                color = Ui.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (!music.hasAccess) "Touche pour autoriser" else np?.artist?.ifBlank { np.app } ?: "Lance Spotify, Deezer...",
                color = Ui.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (music.hasAccess && np != null) {
            RoundButton(if (np.playing) "❚❚" else "▶", 48.dp, np.accent()) { music.controller.playPause() }
            if (np.canNext) {
                Spacer(Modifier.width(6.dp))
                RoundButton("⏭", 48.dp, Ui.CardLight) { music.controller.next() }
            }
        }
    }
}

/** Écran Musique plein format, façon tableau de bord : grosse pochette et gros boutons. */
@Composable
fun MusicScreen(music: MusicState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val np = music.nowPlaying
    Column(
        modifier = modifier
            .neonCard()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (!music.hasAccess) {
            Text("Pour piloter Spotify, Deezer ou toute autre app, autorise TrottPlay à lire les notifications.",
                color = Ui.Text, fontSize = 20.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            PillButton("Autoriser") { openNotificationAccess(context) }
            return@Column
        }
        AppBadge(np)
        Spacer(Modifier.height(16.dp))
        Box(modifier = Modifier.fillMaxWidth(0.75f).aspectRatio(1f)) { Artwork(np, null) }
        Spacer(Modifier.height(20.dp))
        Text(np?.title ?: "Aucune musique", color = Ui.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(np?.artist?.ifBlank { null } ?: "Lance Spotify, Deezer...",
            color = Ui.TextDim, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(28.dp))
        MusicControls(music, big = true)
        CustomActions(music)
    }
}

/** Les commandes : précédent / lecture / suivant, aux couleurs de l'app. */
@Composable
fun MusicControls(music: MusicState, big: Boolean) {
    val np = music.nowPlaying
    val side = if (big) 76.dp else 60.dp
    val main = if (big) 96.dp else 76.dp
    Row(horizontalArrangement = Arrangement.spacedBy(if (big) 24.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (np?.canPrevious != false) RoundButton("⏮", side, Ui.CardLight) { music.controller.previous() }
        RoundButton(if (np?.playing == true) "❚❚" else "▶", main, np.accent()) { music.controller.playPause() }
        if (np?.canNext != false) RoundButton("⏭", side, Ui.CardLight) { music.controller.next() }
    }
}

/** Boutons propres à l'app (J'aime, aléatoire...), avec les icônes de l'app elle-même. */
@Composable
fun CustomActions(music: MusicState) {
    val actions = music.nowPlaying?.customActions.orEmpty()
    if (actions.isEmpty()) return
    Spacer(Modifier.height(16.dp))
    // Icône de l'app si elle en fournit une, sinon le nom complet dans une pastille
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        actions.forEach { a ->
            val icon = a.icon
            if (icon != null) {
                Box(
                    modifier = Modifier.size(56.dp).neonCard(CircleShape)
                        .clickable { music.controller.custom(a.id) },
                    contentAlignment = Alignment.Center,
                ) { Image(icon.asImageBitmap(), contentDescription = a.name, modifier = Modifier.size(28.dp)) }
            } else {
                Box(
                    modifier = Modifier.height(48.dp).neonCard(RoundedCornerShape(24.dp))
                        .clickable { music.controller.custom(a.id) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(a.name, color = Ui.Text, fontSize = 14.sp, maxLines = 1) }
            }
        }
    }
}

/** Icône et nom de l'app de musique en cours. */
@Composable
fun AppBadge(np: MusicController.NowPlaying?) {
    if (np == null) return
    Row(
        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(np.accent().copy(alpha = 0.18f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        np.appIcon?.let {
            Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)))
            Spacer(Modifier.width(8.dp))
        }
        Text(np.app, color = np.accent(), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Panneau musique compact pour le mode paysage (en bas à droite). */
@Composable
fun MusicPanel(music: MusicState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val np = music.nowPlaying
    Column(
        modifier = modifier.neonCard().padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!music.hasAccess) {
            Text("Musique désactivée", color = Ui.Text, fontSize = 18.sp)
            Spacer(Modifier.height(12.dp))
            PillButton("Autoriser") { openNotificationAccess(context) }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Artwork(np, 64.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                AppBadge(np)
                Text(np?.title ?: "Aucune musique", color = Ui.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(np?.artist ?: "", color = Ui.TextDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        MusicControls(music, big = false)
    }
}

@Composable
private fun Artwork(np: MusicController.NowPlaying?, size: Dp?) {
    val m = (if (size != null) Modifier.size(size) else Modifier.fillMaxSize()).clip(RoundedCornerShape(12.dp))
    val art = np?.artwork
    if (art != null) {
        Image(art.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = m)
    } else {
        Box(m.background(Ui.MusicColor), contentAlignment = Alignment.Center) {
            Text("♪", color = Color.White, fontSize = if (size != null) 26.sp else 96.sp)
        }
    }
}

@Composable
fun RoundButton(symbol: String, size: Dp, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (enabled) color else color.copy(alpha = 0.35f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, color = Ui.onColor(color), fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun PillButton(label: String, enabled: Boolean = true, color: Color = Ui.Accent, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(56.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(if (enabled) color else color.copy(alpha = 0.35f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Ui.onColor(color), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}
