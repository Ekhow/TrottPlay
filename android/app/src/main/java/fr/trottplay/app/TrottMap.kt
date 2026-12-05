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
import kotlinx.coroutines.delay
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.HillshadeLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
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
    /** Hauteur (en pixels) cachée en bas par le volet de recherche : le trajet est cadré au-dessus. */
    bottomInsetPx: Int = 0,
    /** Change de valeur quand on appuie sur l'onglet Plans : la carte revient sur ta position. */
    recenter: Int = 0,
    /** Où la trott est garée (rond cyan marqué P). */
    parking: RoutingClient.Point? = null,
    /** Point à montrer (compteur, point) : la carte s'y déplace quand le compteur change. */
    focus: Pair<Int, RoutingClient.Point>? = null,
    /** Dessin de la trottinette choisie dans Réglages. */
    scooterIcon: Int = R.drawable.scooter_double,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var centeredOnce by remember { mutableStateOf(false) }
    var heading by remember { mutableStateOf(0.0) }
    var tracking by remember { mutableStateOf(false) }

    val mapView = remember {
        // Mode TextureView : la carte se dessine comme une vue normale (coins arrondis,
        // superpositions, changement d'onglet), sans les soucis d'affichage du mode SurfaceView.
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true)).apply {
            onCreate(null)
            getMapAsync { m ->
                m.cameraPosition = CameraPosition.Builder().target(START).zoom(14.0).build()
                // Carte déplacée au doigt : on arrête de suivre la position
                m.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) tracking = false
                }
                m.addOnMapLongClickListener { latLng ->
                    currentOnLongPress(RoutingClient.Point(latLng.latitude, latLng.longitude))
                    true
                }
                // Couleurs du thème choisi (la carte est recréée quand on change de thème)
                val theme = Ui.theme
                val accent = Ui.hex(theme.accent)
                m.setStyle(Style.Builder().fromUri(MAP_STYLE)) { s ->
                    theme.map?.let { colorMap(s, it) }
                    s.addSource(GeoJsonSource("route"))
                    // Halo flou sous le trajet, pour l'effet néon
                    s.addLayer(LineLayer("route-glow", "route").withProperties(
                        PropertyFactory.lineColor(accent),
                        PropertyFactory.lineWidth(22f),
                        PropertyFactory.lineBlur(14f),
                        PropertyFactory.lineOpacity(0.55f),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    ))
                    s.addLayer(LineLayer("route-line", "route").withProperties(
                        PropertyFactory.lineColor(accent),
                        PropertyFactory.lineWidth(7f),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    ))
                    s.addSource(GeoJsonSource("parking"))
                    s.addLayer(CircleLayer("parking-dot", "parking").withProperties(
                        PropertyFactory.circleColor(Ui.hex(theme.phone)),
                        PropertyFactory.circleRadius(13f),
                        PropertyFactory.circleStrokeColor("#000000"),
                        PropertyFactory.circleStrokeWidth(2f),
                    ))
                    s.addLayer(SymbolLayer("parking-p", "parking").withProperties(
                        PropertyFactory.textField("P"),
                        PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                        PropertyFactory.textSize(16f),
                        PropertyFactory.textColor("#000000"),
                        PropertyFactory.textAllowOverlap(true),
                        PropertyFactory.textIgnorePlacement(true),
                    ))
                    s.addSource(GeoJsonSource("me"))
                    // Halo vert sous la trottinette
                    s.addLayer(CircleLayer("me-dot", "me").withProperties(
                        PropertyFactory.circleColor(accent),
                        PropertyFactory.circleRadius(22f),
                        PropertyFactory.circleOpacity(0.25f),
                        PropertyFactory.circleBlur(0.8f),
                    ))
                    // Ta trottinette, tournée dans le sens de la marche, couchée avec la carte (effet 3D)
                    s.addLayer(SymbolLayer("me-scooter", "me").withProperties(
                        PropertyFactory.iconImage("scooter"),
                        PropertyFactory.iconRotate(Expression.get("bearing")),
                        PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                        PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                        PropertyFactory.iconAllowOverlap(true),
                        PropertyFactory.iconIgnorePlacement(true),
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

    // « Suivi » : la carte reste centrée sur toi et tourne avec la trottinette (elle pointe
    // toujours vers le haut). Si tu déplaces la carte au doigt, le suivi s'arrête ;
    // un appui sur l'onglet Plans le relance. Pendant un trajet, il est toujours actif.
    LaunchedEffect(follow) { if (follow) tracking = true }

    // Position affichée de la trottinette : elle glisse d'un point GPS au suivant au lieu de sauter
    var shown by remember { mutableStateOf<LatLng?>(null) }

    /** Dessine la trott à [pos] et, si la carte suit, centre la caméra dessus (sans animation : image par image). */
    fun draw(pos: LatLng) {
        shown = pos
        val s = style ?: return
        (s.getSource("me") as? GeoJsonSource)?.setGeoJson(pointJson(pos.longitude, pos.latitude, heading))
        val m = map ?: return
        if (!tracking) {
            if (!centeredOnce && route == null) {
                m.animateCamera(CameraUpdateFactory.newLatLngZoom(pos, 16.0))
                centeredOnce = true; tracking = true
            }
            return
        }
        val camera = CameraPosition.Builder()
            .target(pos)
            .zoom(if (follow) 17.0 else m.cameraPosition.zoom.coerceAtLeast(15.0))
            .bearing(heading)
            .tilt(if (follow) 30.0 else m.cameraPosition.tilt)
            .build()
        m.moveCamera(CameraUpdateFactory.newCameraPosition(camera))
    }

    // Nouvelle position GPS : la trott (et la caméra) glissent jusqu'au nouveau point en 0,9 s.
    // En roulant, la direction vient du GPS.
    LaunchedEffect(location, style, follow) {
        val loc = location ?: return@LaunchedEffect
        if (loc.hasBearing() && loc.speed > 1.5f) heading = loc.bearing.toDouble()
        val to = LatLng(loc.latitude, loc.longitude)
        val from = shown
        // Premier point, ou saut de plus de 200 m : on y va directement
        if (from == null || from.distanceTo(to) > 200.0) { draw(to); return@LaunchedEffect }
        val steps = 27
        for (i in 1..steps) {
            val t = i / steps.toDouble()
            draw(LatLng(from.latitude + (to.latitude - from.latitude) * t, from.longitude + (to.longitude - from.longitude) * t))
            delay(33)
        }
    }

    // À l'arrêt ou à pied : la direction vient de la boussole du téléphone (adoucie pour ne pas trembler)
    val compass = rememberCompassHeading()
    LaunchedEffect(compass) {
        val loc = location ?: return@LaunchedEffect
        val c = compass ?: return@LaunchedEffect
        if (loc.hasBearing() && loc.speed > 1.5f) return@LaunchedEffect  // en roulant, le GPS est plus fiable
        heading = c.toDouble()
        shown?.let { draw(it) }
    }

    // Image de la trottinette (change si on choisit un autre modèle)
    LaunchedEffect(scooterIcon, style) {
        val s = style ?: return@LaunchedEffect
        val d = ContextCompat.getDrawable(context, scooterIcon) ?: return@LaunchedEffect
        val px = (64 * context.resources.displayMetrics.density).toInt()
        s.addImage("scooter", d.toBitmap(px, px))
    }

    // Trott garée
    LaunchedEffect(parking, style) {
        val s = style ?: return@LaunchedEffect
        val src = s.getSource("parking") as? GeoJsonSource ?: return@LaunchedEffect
        if (parking == null) src.setGeoJson("""{"type":"FeatureCollection","features":[]}""")
        else src.setGeoJson(pointJson(parking.lon, parking.lat))
    }

    // Aller voir un point (ex. : la trott garée)
    LaunchedEffect(focus, map) {
        val (_, p) = focus ?: return@LaunchedEffect
        tracking = false
        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(p.lat, p.lon), 17.0), 700)
    }

    // Recentrage demandé (appui sur l'onglet Plans)
    LaunchedEffect(recenter, map) {
        if (recenter == 0) return@LaunchedEffect
        tracking = true
        val loc = location ?: return@LaunchedEffect
        val camera = CameraPosition.Builder()
            .target(LatLng(loc.latitude, loc.longitude))
            .zoom(if (follow) 17.0 else 16.0)
            .tilt(if (follow) 30.0 else 0.0)
            .bearing(heading)
            .build()
        map?.animateCamera(CameraUpdateFactory.newCameraPosition(camera), 700)
    }

    // Itinéraire : dessine le trait et cadre la carte dessus
    LaunchedEffect(route, style, bottomInsetPx, follow) {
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
        if (follow) return@LaunchedEffect  // en guidage, la caméra suit la position
        tracking = false  // aperçu : on montre tout le trajet
        val pad = 80
        // Le volet ne doit pas cacher plus que les deux tiers de la carte
        val maxInset = (mapView.height * 2 / 3 - pad).coerceAtLeast(0)
        map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad, pad, pad, pad + bottomInsetPx.coerceAtMost(maxInset)))
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun pointJson(lon: Double, lat: Double, bearing: Double = 0.0): String =
    JSONObject()
        .put("type", "Feature")
        .put("properties", JSONObject().put("bearing", bearing))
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

/**
 * Repeint la carte aux couleurs du thème (par défaut « Grille verte » : fond noir, eau vert très
 * sombre, routes en vert éteint, noms de rues en vert clair). On part du style « liberty »
 * d'OpenFreeMap et on change ses couleurs couche par couche.
 */
private fun colorMap(style: Style, c: MapColors) {
    for (layer in style.layers) {
        val id = layer.id
        when (layer) {
            is BackgroundLayer -> layer.setProperties(PropertyFactory.backgroundColor(c.background))
            is FillLayer -> layer.setProperties(
                PropertyFactory.fillPattern(null as String?),
                PropertyFactory.fillColor(
                    when {
                        "water" in id -> c.water
                        "building" in id -> c.building
                        "park" in id || "wood" in id || "grass" in id || "landcover" in id -> c.park
                        else -> c.land
                    }
                ),
            )
            is FillExtrusionLayer -> layer.setProperties(PropertyFactory.fillExtrusionColor(c.building))
            is LineLayer -> layer.setProperties(
                PropertyFactory.lineColor(
                    when {
                        "cycleway" in id || "bicycle" in id -> c.cycleway
                        "water" in id || "river" in id -> c.water
                        "casing" in id -> c.land
                        "boundary" in id || "admin" in id -> c.building
                        else -> c.road
                    }
                ),
                PropertyFactory.linePattern(null as String?),
            )
            is SymbolLayer -> layer.setProperties(
                PropertyFactory.textColor(c.label),
                PropertyFactory.textHaloColor("#000000"),
                PropertyFactory.iconOpacity(0.6f),
            )
            is RasterLayer -> layer.setProperties(PropertyFactory.rasterOpacity(0.15f))
            is HillshadeLayer -> layer.setProperties(PropertyFactory.hillshadeShadowColor("#000000"))
        }
    }
}
