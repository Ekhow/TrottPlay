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
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap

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
        /** Icône de l'app de musique (Spotify, Deezer...). */
        val appIcon: Bitmap?,
        /** Couleur de l'app (vert Spotify, violet Deezer...) ou tirée de la pochette. */
        val color: Int?,
        val canPrevious: Boolean,
        val canNext: Boolean,
        /** Boutons propres à l'app : « J'aime », aléatoire, répétition... */
        val customActions: List<CustomAction>,
    )

    /** Un bouton propre à l'app de musique, avec son icône d'origine. */
    data class CustomAction(val id: String, val name: String, val icon: Bitmap?)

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
    fun custom(id: String) { controller?.transportControls?.sendCustomAction(id, null) }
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
        val pm = context.packageManager
        val pkg = c.packageName
        // Nom lisible de l'app : celui d'Android, sinon notre liste, sinon le nom technique raccourci
        val appName = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }
            .getOrNull()?.takeIf { it != pkg }
            ?: APP_NAMES[pkg]
            ?: pkg.split('.').filter { it !in setOf("com", "android", "app", "music", "fr", "org") }
                .lastOrNull()?.replaceFirstChar { it.uppercase() } ?: pkg
        val appIcon = runCatching { pm.getApplicationIcon(pkg).toBitmap(96, 96) }.getOrNull()
        val artwork = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val state = c.playbackState
        val actions = state?.actions ?: 0L
        val appResources = runCatching { pm.getResourcesForApplication(pkg) }.getOrNull()
        val custom = state?.customActions.orEmpty().take(3).map { a ->
            val icon = runCatching {
                appResources?.let { ResourcesCompat.getDrawable(it, a.icon, null)?.toBitmap(72, 72) }
            }.getOrNull()
            CustomAction(a.action, a.name.toString(), icon)
        }
        onChange(NowPlaying(
            title = m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "",
            artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "",
            app = appName,
            playing = state?.state == PlaybackState.STATE_PLAYING,
            artwork = artwork,
            appIcon = appIcon,
            color = BRAND_COLORS[pkg] ?: artwork?.let { dominantColor(it) },
            // Certaines apps n'annoncent pas leurs actions : dans le doute on affiche les boutons
            canPrevious = actions == 0L || actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
            canNext = actions == 0L || actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
            customActions = custom,
        ))
    }

    companion object {
        /** Couleurs officielles des principales apps de musique. */
        /** Noms d'affichage des apps de musique courantes (au cas où Android ne les donne pas). */
        private val APP_NAMES = mapOf(
            "com.spotify.music" to "Spotify",
            "deezer.android.app" to "Deezer",
            "com.google.android.apps.youtube.music" to "YouTube Music",
            "com.apple.android.music" to "Apple Music",
            "com.amazon.mp3" to "Amazon Music",
            "com.soundcloud.android" to "SoundCloud",
            "com.aspiro.tidal" to "Tidal",
            "com.google.android.youtube" to "YouTube",
            "com.qobuz.music" to "Qobuz",
            "radio.fr" to "radio.fr",
        )
        private val BRAND_COLORS = mapOf(
            "com.spotify.music" to 0xFF1DB954.toInt(),
            "deezer.android.app" to 0xFFA238FF.toInt(),
            "com.google.android.apps.youtube.music" to 0xFFFF0033.toInt(),
            "com.apple.android.music" to 0xFFFA2D48.toInt(),
            "com.amazon.mp3" to 0xFF25D1DA.toInt(),
            "com.soundcloud.android" to 0xFFFF5500.toInt(),
            "com.aspiro.tidal" to 0xFF33FFEE.toInt(),
        )

        /** Couleur la plus présente d'une pochette, un peu éclaircie si elle est trop sombre. */
        private fun dominantColor(b: Bitmap): Int {
            val small = Bitmap.createScaledBitmap(b, 24, 24, true)
            var r = 0L; var g = 0L; var bl = 0L; var n = 0L
            for (x in 0 until 24) for (y in 0 until 24) {
                val p = small.getPixel(x, y)
                val pr = (p shr 16) and 0xFF; val pg = (p shr 8) and 0xFF; val pb = p and 0xFF
                val sat = maxOf(pr, pg, pb) - minOf(pr, pg, pb)
                if (sat < 40) continue // on ignore les gris
                r += pr; g += pg; bl += pb; n++
            }
            if (n == 0L) return 0xFF0A84FF.toInt()
            var cr = (r / n).toInt(); var cg = (g / n).toInt(); var cb = (bl / n).toInt()
            val max = maxOf(cr, cg, cb)
            if (max < 140) { val k = 140.0 / max.coerceAtLeast(1); cr = (cr * k).toInt().coerceAtMost(255); cg = (cg * k).toInt().coerceAtMost(255); cb = (cb * k).toInt().coerceAtMost(255) }
            return (0xFF shl 24) or (cr shl 16) or (cg shl 8) or cb
        }
    }
}
