package fr.trottplay.app

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/**
 * Zone musique : pochette, titre, artiste et trois gros boutons.
 * Marche avec n'importe quelle app de musique lancée sur le téléphone.
 */
@Composable
fun MusicTile(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var nowPlaying by remember { mutableStateOf<MusicController.NowPlaying?>(null) }
    var hasAccess by remember { mutableStateOf(false) }
    val controller = remember { MusicController(context) { nowPlaying = it } }

    // (Re)brancher à chaque retour sur l'app : l'accès a pu être donné entre-temps
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { hasAccess = controller.hasAccess(); controller.start() }
                Lifecycle.Event.ON_PAUSE -> controller.stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); controller.stop() }
    }

    Row(
        modifier = modifier
            .background(Color(0xFF1C1C1E), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!hasAccess) {
            Button(
                onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Activer le contrôle de la musique", fontSize = 16.sp) }
            return@Row
        }
        val np = nowPlaying
        np?.artwork?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                np?.title?.ifBlank { null } ?: "Aucune musique",
                color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                np?.let { listOf(it.artist, it.app).filter { s -> s.isNotBlank() }.joinToString(" · ") }
                    ?: "Lance Spotify, Deezer...",
                color = Color.Gray, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MusicButton("⏮") { controller.previous() }
            MusicButton(if (np?.playing == true) "⏸" else "▶") { controller.playPause() }
            MusicButton("⏭") { controller.next() }
        }
    }
}

@Composable
private fun MusicButton(symbol: String, onClick: () -> Unit) {
    FilledIconButton(onClick = onClick, modifier = Modifier.size(56.dp), shape = CircleShape) {
        Text(symbol, fontSize = 22.sp)
    }
}
