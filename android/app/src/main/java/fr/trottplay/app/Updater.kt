package fr.trottplay.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Mise à jour de l'app sans passer par GitHub.
 *
 * À chaque nouvelle version, GitHub dépose l'APK sur ton VPS (dossier /app/).
 * Ici on lit version.json pour savoir s'il y a plus récent, on télécharge l'APK
 * (avec la clé TrottPlay, donc personne d'autre ne peut le récupérer),
 * puis on ouvre l'installeur d'Android.
 */
object Updater {
    data class Release(val code: Int, val name: String)

    private val base get() = BuildConfig.SERVER_URL.trimEnd('/') + "/app"

    val available get() = BuildConfig.SERVER_URL.isNotBlank()

    private fun open(path: String): HttpURLConnection =
        (URL("$base/$path").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 60_000
            if (BuildConfig.API_KEY.isNotBlank()) setRequestProperty("X-TrottPlay-Key", BuildConfig.API_KEY)
        }

    /** La dernière version publiée, ou une erreur si le serveur ne répond pas. */
    suspend fun latest(): Release = withContext(Dispatchers.IO) {
        val c = open("version.json")
        try {
            if (c.responseCode != 200) error("Serveur : code ${c.responseCode}")
            val j = JSONObject(c.inputStream.bufferedReader().readText())
            Release(j.getInt("versionCode"), j.getString("versionName"))
        } finally { c.disconnect() }
    }

    /** Télécharge l'APK dans le cache de l'app, en signalant l'avancement (0 à 1). */
    suspend fun download(context: Context, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, "trottplay.apk")
        val c = open("trottplay.apk")
        try {
            if (c.responseCode != 200) error("Téléchargement : code ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: -1L
            c.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        } finally { c.disconnect() }
        file
    }

    /** Android demande une fois l'autorisation « installer des applis inconnues » pour TrottPlay. */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Ouvre l'écran d'installation d'Android avec l'APK téléchargé. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fichiers", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
