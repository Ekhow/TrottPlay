package fr.trottplay.app

import android.location.Location
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource

/** Fond de carte OpenStreetMap gratuit (OpenFreeMap). */
private const val MAP_STYLE = "https://tiles.openfreemap.org/styles/liberty"

/** Andrésy, pour le premier affichage avant que le GPS réponde. */
private val START = LatLng(48.9812, 2.0590)

/**
 * La carte MapLibre, intégrée dans l'écran Compose.
 * Affiche la position (point bleu) et l'itinéraire (trait épais).
 */
@Composable
fun TrottMap(
    location: Location?,
    route: RoutingClient.Route?,
    onLongPress: (RoutingClient.Point) -> Unit,
    modifier: Modifier = Modifier,
    /** En navigation : la carte suit la position, orientée dans le sens de la marche. */
    follow: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var centeredOnce by remember { mutableStateOf(false) }

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            getMapAsync { m ->
                m.cameraPosition = CameraPosition.Builder().target(START).zoom(14.0).build()
                m.addOnMapLongClickListener { latLng ->
                    currentOnLongPress(RoutingClient.Point(latLng.latitude, latLng.longitude))
                    true
                }
                m.setStyle(Style.Builder().fromUri(MAP_STYLE)) { s ->
                    s.addSource(GeoJsonSource("route"))
                    s.addLayer(LineLayer("route-line", "route").withProperties(
                        PropertyFactory.lineColor("#1E88E5"),
                        PropertyFactory.lineWidth(8f),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    ))
                    s.addSource(GeoJsonSource("me"))
                    s.addLayer(CircleLayer("me-dot", "me").withProperties(
                        PropertyFactory.circleColor("#1E88E5"),
                        PropertyFactory.circleRadius(9f),
                        PropertyFactory.circleStrokeColor("#FFFFFF"),
                        PropertyFactory.circleStrokeWidth(3f),
                    ))
                    style = s
                }
                map = m
            }
        }
    }

    // Suivre le cycle de vie de l'écran (obligatoire pour MapLibre)
    DisposableEffect(lifecycle) {
        var destroyed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> if (!destroyed) { destroyed = true; mapView.onDestroy() }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            // La carte quitte l'écran (changement d'onglet ou d'orientation) : on la libère
            if (!destroyed) { destroyed = true; mapView.onPause(); mapView.onStop(); mapView.onDestroy() }
        }
    }

    // Position : met à jour le point bleu, centre la carte la première fois
    LaunchedEffect(location, style, follow) {
        val s = style ?: return@LaunchedEffect
        val loc = location ?: return@LaunchedEffect
        (s.getSource("me") as? GeoJsonSource)?.setGeoJson(pointJson(loc.longitude, loc.latitude))
        if (follow) {
            val camera = CameraPosition.Builder()
                .target(LatLng(loc.latitude, loc.longitude))
                .zoom(17.0)
                .bearing(if (loc.hasBearing() && loc.speed > 1.5f) loc.bearing.toDouble() else map?.cameraPosition?.bearing ?: 0.0)
                .tilt(30.0)
                .build()
            map?.animateCamera(CameraUpdateFactory.newCameraPosition(camera), 900)
        } else if (!centeredOnce) {
            map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 15.0))
            centeredOnce = true
        }
    }

    // Itinéraire : dessine le trait et cadre la carte dessus
    LaunchedEffect(route, style) {
        val s = style ?: return@LaunchedEffect
        val source = s.getSource("route") as? GeoJsonSource ?: return@LaunchedEffect
        val r = route
        if (r == null || r.points.size < 2) {
            source.setGeoJson(lineJson(emptyList()))
            return@LaunchedEffect
        }
        source.setGeoJson(lineJson(r.points))
        val bounds = LatLngBounds.Builder().apply {
            r.points.forEach { include(LatLng(it.lat, it.lon)) }
        }.build()
        map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 80))
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun pointJson(lon: Double, lat: Double): String =
    JSONObject()
        .put("type", "Feature")
        .put("properties", JSONObject())
        .put("geometry", JSONObject().put("type", "Point").put("coordinates", JSONArray().put(lon).put(lat)))
        .toString()

private fun lineJson(points: List<RoutingClient.Point>): String {
    val coords = JSONArray()
    points.forEach { coords.put(JSONArray().put(it.lon).put(it.lat)) }
    return JSONObject()
        .put("type", "Feature")
        .put("properties", JSONObject())
        .put("geometry", JSONObject().put("type", "LineString").put("coordinates", coords))
        .toString()
}
