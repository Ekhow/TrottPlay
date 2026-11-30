package fr.trottplay.app

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * La voix du guidage. Chaque manœuvre est annoncée deux fois au maximum :
 * une fois en approche (~150 m) et une fois juste avant (~30 m).
 */
class VoiceGuide(context: Context) {

    private var ready = false
    private val tts = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
    }.also { it.language = Locale.FRANCE }

    /** Clés « consigne + palier » déjà annoncées, pour ne pas répéter. */
    private val announced = mutableSetOf<String>()

    var enabled = true

    fun onProgress(p: Navigator.Progress) {
        val next = p.next ?: return
        if (p.arrived) { sayOnce("arrivee", "Vous êtes arrivé."); return }
        val key = "${next.startIndex}"
        when {
            p.distanceToNext <= 35 -> sayOnce("$key-now", next.text)
            p.distanceToNext in 120.0..180.0 ->
                sayOnce("$key-soon", "Dans ${Navigator.formatDistance(p.distanceToNext)}, ${next.text.replaceFirstChar { it.lowercase() }}")
        }
    }

    fun say(text: String) {
        if (enabled && ready) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, text.hashCode().toString())
    }

    /** Nouvel itinéraire : on oublie les annonces précédentes. */
    fun reset() = announced.clear()

    fun shutdown() = tts.shutdown()

    private fun sayOnce(key: String, text: String) {
        if (announced.add(key)) say(text)
    }
}
