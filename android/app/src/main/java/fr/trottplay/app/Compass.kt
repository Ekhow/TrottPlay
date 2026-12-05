package fr.trottplay.app

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import kotlin.math.abs
import kotlin.math.atan2

/**
 * Boussole : la direction vers laquelle « regarde » le téléphone, en degrés (0 = nord).
 * - Téléphone à plat : c'est le haut de l'écran (en tenant compte du portrait / paysage).
 * - Téléphone debout (sur le guidon, écran vers toi) : c'est le dos du téléphone, donc devant toi.
 *   Avant, on prenait toujours le haut de l'écran, ce qui donnait une direction inversée sur le guidon.
 * La valeur est adoucie (pas de tremblements) et ne change que si elle bouge de plus de 3°.
 */
@Composable
fun rememberCompassHeading(): Float? {
    val context = LocalContext.current
    val view = LocalView.current
    val orientation = LocalConfiguration.current.orientation
    var heading by remember { mutableStateOf<Float?>(null) }
    DisposableEffect(orientation) {
        val sm = context.getSystemService(SensorManager::class.java)
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val r = FloatArray(9)
        var smooth: Float? = null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(r, e.values)
                // Colonne i de la matrice = l'axe i du téléphone exprimé en (Est, Nord, Haut)
                fun axis(i: Int, sign: Float) = Triple(r[i] * sign, r[3 + i] * sign, r[6 + i] * sign)
                val upright = abs(r[8]) < 0.7f   // l'écran n'est plus tourné vers le ciel
                val (east, north, _) = if (upright) axis(2, -1f) else when (view.display?.rotation ?: Surface.ROTATION_0) {
                    Surface.ROTATION_90 -> axis(0, -1f)
                    Surface.ROTATION_180 -> axis(1, -1f)
                    Surface.ROTATION_270 -> axis(0, 1f)
                    else -> axis(1, 1f)
                }
                if (abs(east) + abs(north) < 0.05f) return
                val deg = ((Math.toDegrees(atan2(east.toDouble(), north.toDouble())) + 360) % 360).toFloat()
                // Adoucissement : on avance d'un quart vers la nouvelle valeur (en passant par le plus court)
                val prev = smooth
                val next = if (prev == null) deg else (prev + 0.25f * (((deg - prev + 540) % 360) - 180) + 360) % 360
                smooth = next
                val old = heading
                if (old == null || abs(((next - old + 540) % 360) - 180) > 3f) heading = next
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sensor?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        onDispose { sm.unregisterListener(listener) }
    }
    return heading
}
