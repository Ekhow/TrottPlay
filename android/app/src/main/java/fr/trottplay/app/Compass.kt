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

/**
 * Boussole : la direction vers laquelle pointe le haut de l'écran, en degrés (0 = nord).
 * Tient compte du mode portrait ou paysage, pour que la trottinette tourne comme le téléphone.
 * Ne se met à jour que si la direction change de plus de 3° (économie de batterie).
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
        val rot = FloatArray(9); val remapped = FloatArray(9); val angles = FloatArray(3)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rot, e.values)
                // Adapter les axes à la rotation de l'écran (portrait, paysage gauche/droite)
                val (x, y) = when (view.display?.rotation ?: Surface.ROTATION_0) {
                    Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                    Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                    Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                    else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                }
                SensorManager.remapCoordinateSystem(rot, x, y, remapped)
                SensorManager.getOrientation(remapped, angles)
                val deg = ((Math.toDegrees(angles[0].toDouble()) + 360) % 360).toFloat()
                val old = heading
                if (old == null || abs(((deg - old + 540) % 360) - 180) > 3f) heading = deg
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sensor?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        onDispose { sm.unregisterListener(listener) }
    }
    return heading
}
