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

private fun openNotificationAccess(context: Context) =
    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

/** Petite carte flottante sur la carte : pochette, titre, lecture/pause, suivant. */
@Composable
fun MiniPlayer(music: MusicState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val np = music.nowPlaying
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(Ui.Radius))
            .background(Ui.Card)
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
            RoundButton(if (np.playing) "❚❚" else "▶", 48.dp, Ui.Accent) { music.controller.playPause() }
            Spacer(Modifier.width(6.dp))
            RoundButton("⏭", 48.dp, Ui.CardLight) { music.controller.next() }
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
            .clip(RoundedCornerShape(Ui.Radius))
            .background(Ui.Card)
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
        Box(modifier = Modifier.fillMaxWidth(0.8f).aspectRatio(1f)) { Artwork(np, null) }
        Spacer(Modifier.height(24.dp))
        Text(np?.title ?: "Aucune musique", color = Ui.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(np?.let { listOf(it.artist, it.app).filter { s -> s.isNotBlank() }.joinToString(" · ") } ?: "Lance Spotify, Deezer...",
            color = Ui.TextDim, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(32.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton("⏮", 76.dp, Ui.CardLight) { music.controller.previous() }
            RoundButton(if (np?.playing == true) "❚❚" else "▶", 96.dp, Ui.Accent) { music.controller.playPause() }
            RoundButton("⏭", 76.dp, Ui.CardLight) { music.controller.next() }
        }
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
        Text(symbol, color = Color.White, fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.Bold)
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
        Text(label, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}
