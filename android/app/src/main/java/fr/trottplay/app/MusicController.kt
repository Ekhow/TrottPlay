package fr.trottplay.app

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * Pilote la musique en cours, quelle que soit l'app (Spotify, Deezer, YouTube Music...),
 * grâce au contrôle média universel d'Android (MediaSession).
 */
class MusicController(private val context: Context, private val onChange: (NowPlaying?) -> Unit) {

    data class NowPlaying(
        val title: String,
        val artist: String,
        val app: String,
        val playing: Boolean,
        val artwork: Bitmap?,
    )

    private val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val component = ComponentName(context, MediaListenerService::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() { attach(null); refresh() }
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { refresh() }

    /** L'utilisateur a-t-il donné l'accès aux notifications à TrottPlay ? */
    fun hasAccess(): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
        return enabled.contains(context.packageName)
    }

    fun start() {
        if (!hasAccess()) { onChange(null); return }
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
        } catch (_: SecurityException) { onChange(null); return }
        refresh()
    }

    fun stop() {
        runCatching { manager.removeOnActiveSessionsChangedListener(sessionsListener) }
        attach(null)
    }

    fun playPause() {
        val c = controller ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
        else c.transportControls.play()
    }

    fun next() { controller?.transportControls?.skipToNext() }
    fun previous() { controller?.transportControls?.skipToPrevious() }

    private fun refresh() {
        val sessions = try { manager.getActiveSessions(component) } catch (_: SecurityException) { emptyList() }
        // On préfère la session qui joue, sinon la plus récente
        val best = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: sessions.firstOrNull()
        if (best?.sessionToken != controller?.sessionToken) attach(best)
        publish()
    }

    private fun attach(c: MediaController?) {
        controller?.unregisterCallback(callback)
        controller = c
        c?.registerCallback(callback, handler)
    }

    private fun publish() {
        val c = controller
        val m = c?.metadata
        if (c == null || m == null) { onChange(null); return }
        val appName = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(c.packageName, 0)).toString()
        }.getOrDefault(c.packageName)
        onChange(NowPlaying(
            title = m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "",
            artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "",
            app = appName,
            playing = c.playbackState?.state == PlaybackState.STATE_PLAYING,
            artwork = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART),
        ))
    }
}
