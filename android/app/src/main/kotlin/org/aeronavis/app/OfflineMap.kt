package org.aeronavis.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.aeronavis.app.trip.coordinator.TripMap
import org.aeronavis.driving.GroundPoint
import org.aeronavis.regions.OfflineTiles
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.*
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.io.IOException
import kotlin.math.cos

// This client is exclusive to MapLibre. It never calls proceed, DNS or a network server.
private fun localClient(digest: String, tiles: OfflineTiles, failed: () -> Unit) =
    OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val url = request.url
        val parts = url.pathSegments
        if (url.host != "tiles.invalid" || parts.size != 4 || parts.first() != digest) {
            throw IOException("External map resource blocked")
        }
        val (z,x,y) = parts.drop(1).map { it.toIntOrNull() ?: throw IOException("Invalid tile") }
        val bytes = try {
            tiles.read(z,x,y)
        } catch (e: Exception) {
            failed()
            throw IOException("Offline tile unavailable", e)
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(if (bytes == null) 204 else 200).message("Local tile")
            .header("Cache-Control", "no-store").body((bytes ?: byteArrayOf()).toResponseBody()).build()
    }.build()

private fun TripMap.styleJson(): String {
    require(digest.matches(Regex("[a-f0-9]{64}")))
    val b = viewport.bbox
    return """{
        "version":8,"glyphs":"asset://fonts/{fontstack}/{range}.pbf",
        "sources":{
          "local":{"type":"vector","tiles":["https://tiles.invalid/$digest/{z}/{x}/{y}"],
            "bounds":[${b.minLon},${b.minLat},${b.maxLon},${b.maxLat}],"minzoom":14,"maxzoom":16},
          "route":{"type":"geojson","data":{"type":"FeatureCollection","features":[]}},
          "destination":{"type":"geojson","data":{"type":"FeatureCollection","features":[]}},
          "position":{"type":"geojson","data":{"type":"FeatureCollection","features":[]}}
        },
        "layers":[
          {"id":"ground","type":"background","paint":{"background-color":"#edf2f5"}},
          {"id":"buildings","type":"fill","source":"local","source-layer":"buildings","paint":{"fill-color":"#d8e1e6"}},
          {"id":"border","type":"line","source":"local","source-layer":"roads","paint":{"line-color":"#b5c4d0","line-width":9}},
          {"id":"roads","type":"line","source":"local","source-layer":"roads","paint":{"line-color":"#ffffff","line-width":6}},
          {"id":"route","type":"line","source":"route","paint":{"line-color":"#1d4ed8","line-width":5}},
          {"id":"names","type":"symbol","source":"local","source-layer":"roads",
           "layout":{"symbol-placement":"line","text-field":["get","name"],"text-font":["Pilot"],"text-size":13},
           "paint":{"text-color":"#17324c","text-halo-color":"#ffffff","text-halo-width":2}},
          {"id":"places","type":"symbol","source":"local","source-layer":"places",
           "layout":{"text-field":["get","name"],"text-font":["Pilot"],"text-size":12},
           "paint":{"text-color":"#114c40","text-halo-color":"#ffffff","text-halo-width":2}},
          {"id":"destination","type":"circle","source":"destination","paint":{"circle-radius":8,"circle-color":"#be123c","circle-stroke-color":"white","circle-stroke-width":2}},
          {"id":"position","type":"circle","source":"position","paint":{"circle-radius":9,"circle-color":"#1d4ed8","circle-stroke-color":"white","circle-stroke-width":3}}
        ]}"""
}

private const val EMPTY = """{"type":"FeatureCollection","features":[]}"""

@Composable
internal fun OfflineMap(
    region: TripMap, modifier: Modifier, route: List<String>, destination: String?,
    position: GroundPoint? = null, onPin: ((Double, Double) -> Unit)? = null,
    fallback: @Composable () -> Unit = { Text("Offline map unavailable. Use search to preview a route.") }
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val vp = region.viewport
    var failed by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf<MapLibreMap?>(null) }
    var follow by remember { mutableStateOf(true) }
    val pin by rememberUpdatedState(onPin)
    val path = vp.mbtilesPath
    if (failed || path == null) {
        fallback()
        return
    }
    val tiles = remember(region.digest) { OfflineTiles(path) }
    val view = remember(region.digest, context) {
        try {
            MapLibre.getInstance(context.applicationContext)
            HttpRequestUtil.setOkHttpClient(localClient(region.digest, tiles) {
                android.os.Handler(android.os.Looper.getMainLooper()).post { failed = true }
            })
            // Availability of the local tile provider is independent of phone connectivity.
            MapLibre.setConnected(true)
            MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true))
        } catch (_: RuntimeException) { null }
        catch (_: LinkageError) { null }
    }
    if (view == null) { fallback(); return }
    DisposableEffect(view, lifecycle) {
        var active = true
        view.onCreate(null)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        view.addOnDidFailLoadingMapListener { if (active) failed = true }
        view.getMapAsync { map ->
            if (!active) return@getMapAsync
            map.setMinZoomPreference(14.0)
            map.setMaxZoomPreference(19.0)
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(vp.centerLat, vp.centerLon), 15.0))
            map.addOnMapClickListener { p ->
                pin?.invoke(p.latitude, p.longitude)
                pin != null
            }
            map.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) follow = false
            }
            map.setStyle(Style.Builder().fromJson(region.styleJson())) { if (active) ready = map }
        }
        onDispose {
            active = false
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
            tiles.close()
        }
    }
    Box(modifier) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        if (position != null && !follow) Button(onClick = { follow = true },
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) { Text("Recenter") }
    }
    val map = ready ?: return
    LaunchedEffect(map, route, destination) {
        val points = route.map { region.places.getValue(it) }
        val style = map.style ?: return@LaunchedEffect
        val line = style.getSourceAs<GeoJsonSource>("route")
        if (points.size >= 2) line?.setGeoJson(LineString.fromLngLats(points.map { Point.fromLngLat(it.lon, it.lat) }))
        else line?.setGeoJson(EMPTY)
        val target = destination?.let { region.places[it] }
        val dot = style.getSourceAs<GeoJsonSource>("destination")
        if (target == null) dot?.setGeoJson(EMPTY) else dot?.setGeoJson(Point.fromLngLat(target.lon, target.lat))
        if (onPin != null && points.size >= 2) {
            val bounds = LatLngBounds.Builder().apply { points.forEach { include(LatLng(it.lat, it.lon)) } }.build()
            map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, 48))
        }
    }
    LaunchedEffect(map, position, follow) {
        val dot = map.style?.getSourceAs<GeoJsonSource>("position")
        if (position == null) dot?.setGeoJson(EMPTY) else {
            val lat = vp.centerLat + Math.toDegrees(position.north / 6378137.0)
            val lon = vp.centerLon + Math.toDegrees(position.east / (6378137.0 * cos(Math.toRadians(vp.centerLat))))
            dot?.setGeoJson(Point.fromLngLat(lon, lat))
            if (follow) map.moveCamera(CameraUpdateFactory.newLatLng(LatLng(lat, lon)))
        }
    }
}
