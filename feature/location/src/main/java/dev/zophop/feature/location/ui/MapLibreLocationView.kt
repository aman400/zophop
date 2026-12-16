package dev.zophop.feature.location.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.zophop.feature.location.map.MapLibreInitializer
import dev.zophop.feature.location.map.MapLibreStyleConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point

private const val SOURCE_PEER_MARKER = "zophop_peer_marker_source"
private const val LAYER_PEER_ACCURACY = "zophop_peer_accuracy_layer"
private const val LAYER_PEER_SYMBOL = "zophop_peer_symbol_layer"
private const val IMAGE_PEER_AVATAR = "zophop_peer_avatar_image"

@Suppress("LongParameterList")
@Composable
fun MapLibreLocationView(
    latitude: Double,
    longitude: Double,
    accuracyMeters: Float,
    styleConfig: MapLibreStyleConfig,
    modifier: Modifier = Modifier,
    zoom: Double = 15.0,
    interactive: Boolean = true,
    followTarget: Boolean = true,
    recenterTrigger: Int = 0,
    isLiveActive: Boolean = false,
    markerTitle: String = "",
    markerAvatarUri: String = "",
    markerPeerId: String = "",
    onMapClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnMapClick by rememberUpdatedState(onMapClick)
    val isInspectionOrRobolectric =
        LocalInspectionMode.current || Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    val mapLibreReady =
        remember(styleConfig, isInspectionOrRobolectric) {
            if (isInspectionOrRobolectric) {
                false
            } else {
                runCatching {
                    MapLibreInitializer.ensureInitialized(context, styleConfig)
                    true
                }.getOrDefault(false)
            }
        }

    if (!mapLibreReady) {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.LocationOn,
                contentDescription = "Map preview",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        return
    }

    val markerBitmap by
        produceState<Bitmap?>(
            initialValue = null,
            markerTitle,
            markerAvatarUri,
            markerPeerId,
            isLiveActive,
        ) {
            value =
                withContext(Dispatchers.IO) {
                    MapMarkerBitmapHelper.createUserMarkerBitmap(
                        context = context,
                        displayName = markerTitle,
                        avatarUri = markerAvatarUri,
                        peerId = markerPeerId,
                        isLiveActive = isLiveActive,
                    )
                }
        }

    val mapView =
        remember {
            MapView(context).apply {
                onCreate(null)
            }
        }
    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, mapView) {
        var isDestroyed = false
        val destroyOnce = {
            if (!isDestroyed) {
                isDestroyed = true
                runCatching { mapView.onPause() }
                runCatching { mapView.onStop() }
                runCatching { mapView.onDestroy() }
            }
        }
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> if (!isDestroyed) mapView.onStart()
                    Lifecycle.Event.ON_RESUME -> if (!isDestroyed) mapView.onResume()
                    Lifecycle.Event.ON_PAUSE -> if (!isDestroyed) mapView.onPause()
                    Lifecycle.Event.ON_STOP -> if (!isDestroyed) mapView.onStop()
                    Lifecycle.Event.ON_DESTROY -> destroyOnce()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            destroyOnce()
        }
    }

    LaunchedEffect(styleConfig.effectiveStyleUrl(), mapLibreMap) {
        val map = mapLibreMap ?: return@LaunchedEffect
        MapLibreInitializer.updateActiveConfig(styleConfig)
        styleReady = false
        map.setStyle(Style.Builder().fromUri(styleConfig.effectiveStyleUrl())) { style ->
            ensureMarkerLayers(style, isLiveActive, markerBitmap)
            updateMarkerPosition(style, latitude, longitude, accuracyMeters)
            styleReady = true
        }
    }

    LaunchedEffect(latitude, longitude, accuracyMeters, isLiveActive, markerBitmap, styleReady, recenterTrigger) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val style = map.style ?: return@LaunchedEffect
        if (!style.isFullyLoaded) return@LaunchedEffect
        ensureMarkerLayers(style, isLiveActive, markerBitmap)
        updateMarkerPosition(style, latitude, longitude, accuracyMeters)
        val shouldRecenter = followTarget || recenterTrigger > 0
        val hasValidCoords = latitude != 0.0 || longitude != 0.0
        if (shouldRecenter && hasValidCoords) {
            map.animateCamera(
                CameraUpdateFactory.newLatLngZoom(LatLng(latitude, longitude), zoom),
                450,
            )
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                mapView.apply {
                    getMapAsync { map ->
                        mapLibreMap = map
                        map.uiSettings.apply {
                            isScrollGesturesEnabled = interactive
                            isZoomGesturesEnabled = interactive
                            isRotateGesturesEnabled = interactive
                            isTiltGesturesEnabled = interactive
                            isCompassEnabled = interactive
                            isAttributionEnabled = interactive
                            isLogoEnabled = interactive
                        }
                        if (!interactive) {
                            map.addOnMapClickListener {
                                latestOnMapClick?.invoke()
                                true
                            }
                        }
                        if (latitude != 0.0 || longitude != 0.0) {
                            map.moveCamera(
                                CameraUpdateFactory.newLatLngZoom(LatLng(latitude, longitude), zoom),
                            )
                        }
                        map.setStyle(Style.Builder().fromUri(styleConfig.effectiveStyleUrl())) { style ->
                            ensureMarkerLayers(style, isLiveActive, markerBitmap)
                            updateMarkerPosition(style, latitude, longitude, accuracyMeters)
                            styleReady = true
                        }
                    }
                }
            },
        )
    }
}

private fun ensureMarkerLayers(
    style: Style,
    isLiveActive: Boolean,
    markerBitmap: Bitmap?,
) {
    if (style.getSource(SOURCE_PEER_MARKER) == null) {
        style.addSource(GeoJsonSource(SOURCE_PEER_MARKER))
    }
    if (markerBitmap != null) {
        style.addImage(IMAGE_PEER_AVATAR, markerBitmap)
    }

    val accuracyFill =
        if (isLiveActive) Color.argb(48, 16, 185, 129) else Color.argb(32, 59, 130, 246)
    val accuracyStroke =
        if (isLiveActive) Color.argb(140, 16, 185, 129) else Color.argb(110, 59, 130, 246)

    val existingAccuracy = style.getLayerAs<CircleLayer>(LAYER_PEER_ACCURACY)
    if (existingAccuracy == null) {
        style.addLayer(
            CircleLayer(LAYER_PEER_ACCURACY, SOURCE_PEER_MARKER).withProperties(
                PropertyFactory.circleRadius(32f),
                PropertyFactory.circleColor(accuracyFill),
                PropertyFactory.circleStrokeWidth(1.5f),
                PropertyFactory.circleStrokeColor(accuracyStroke),
            ),
        )
    } else {
        existingAccuracy.setProperties(
            PropertyFactory.circleColor(accuracyFill),
            PropertyFactory.circleStrokeColor(accuracyStroke),
        )
    }

    if (style.getLayer(LAYER_PEER_SYMBOL) == null && markerBitmap != null) {
        style.addLayer(
            SymbolLayer(LAYER_PEER_SYMBOL, SOURCE_PEER_MARKER).withProperties(
                PropertyFactory.iconImage(IMAGE_PEER_AVATAR),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconSize(0.85f),
            ),
        )
    }
}

private fun updateMarkerPosition(
    style: Style,
    latitude: Double,
    longitude: Double,
    accuracyMeters: Float,
) {
    val source = style.getSourceAs<GeoJsonSource>(SOURCE_PEER_MARKER) ?: return
    val feature = Feature.fromGeometry(Point.fromLngLat(longitude, latitude))
    source.setGeoJson(feature)
    val radiusDp = (accuracyMeters / 7f).coerceIn(26f, 56f)
    style.getLayerAs<CircleLayer>(LAYER_PEER_ACCURACY)?.setProperties(
        PropertyFactory.circleRadius(radiusDp),
    )
}
