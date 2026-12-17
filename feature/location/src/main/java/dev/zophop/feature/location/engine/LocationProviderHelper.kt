package dev.zophop.feature.location.engine

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import dev.zophop.feature.location.permission.LocationPermissionHelper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val bearingDegrees: Float,
    val speedMps: Float,
    val timestampMs: Long,
)

fun Location.toLocationFix(): LocationFix =
    LocationFix(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = if (hasAccuracy()) accuracy else 0f,
        bearingDegrees = if (hasBearing()) bearing else -1f,
        speedMps = if (hasSpeed()) speed else -1f,
        timestampMs = if (time > 0L) time else System.currentTimeMillis(),
    )

object LocationProviderHelper {
    @SuppressLint("MissingPermission")
    fun getBestLastKnownLocation(
        context: Context,
        requireBackground: Boolean = false,
    ): LocationFix? {
        if (!LocationPermissionHelper.hasForegroundLocationPermission(context)) return null
        if (requireBackground && !LocationPermissionHelper.hasBackgroundLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers =
            buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    add(LocationManager.FUSED_PROVIDER)
                }
                add(LocationManager.GPS_PROVIDER)
                add(LocationManager.NETWORK_PROVIDER)
                add(LocationManager.PASSIVE_PROVIDER)
            }
        var best: Location? = null
        for (provider in providers) {
            val loc =
                try {
                    if (lm.isProviderEnabled(provider)) lm.getLastKnownLocation(provider) else null
                } catch (_: SecurityException) {
                    return null
                } catch (_: IllegalArgumentException) {
                    null
                }
            if (loc != null && (best == null || loc.time > best.time)) {
                best = loc
            }
        }
        return best?.toLocationFix()
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchFreshFix(
        context: Context,
        requireBackground: Boolean = false,
        timeoutMs: Long = 10_000L,
    ): LocationFix? {
        val hasRequiredPerms =
            LocationPermissionHelper.hasForegroundLocationPermission(context) &&
                (!requireBackground || LocationPermissionHelper.hasBackgroundLocationPermission(context))
        val lm = if (hasRequiredPerms) context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager else null
        val primaryProvider =
            if (lm != null) {
                when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        runCatching { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false) ->
                        LocationManager.FUSED_PROVIDER
                    LocationPermissionHelper.hasFineLocationPermission(context) &&
                        runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false) ->
                        LocationManager.GPS_PROVIDER
                    runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false) ->
                        LocationManager.NETWORK_PROVIDER
                    else -> null
                }
            } else {
                null
            }

        val primaryFix =
            if (lm != null && primaryProvider != null) {
                requestSingleLocationFix(context, lm, primaryProvider, timeoutMs)
            } else {
                null
            }
        val canFallbackToNetwork =
            primaryProvider != null &&
                primaryProvider != LocationManager.NETWORK_PROVIDER &&
                runCatching { lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true }.getOrDefault(false)
        val networkFallbackFix =
            if (primaryFix == null && lm != null && canFallbackToNetwork) {
                requestSingleLocationFix(context, lm, LocationManager.NETWORK_PROVIDER, timeoutMs = 4_000L)
            } else {
                null
            }
        return when {
            !hasRequiredPerms || lm == null -> null
            primaryFix != null -> primaryFix
            networkFallbackFix != null -> networkFallbackFix
            else -> getBestLastKnownLocation(context, requireBackground)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleLocationFix(
        context: Context,
        lm: LocationManager,
        provider: String,
        timeoutMs: Long,
    ): LocationFix? =
        withTimeoutOrNull(timeoutMs.milliseconds) {
            suspendCancellableCoroutine<LocationFix?> { cont ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    try {
                        lm.getCurrentLocation(
                            provider,
                            signal,
                            context.mainExecutor,
                        ) { location ->
                            if (cont.isActive) {
                                cont.resume(location?.toLocationFix())
                            }
                        }
                    } catch (_: SecurityException) {
                        if (cont.isActive) cont.resume(null)
                    } catch (_: Exception) {
                        if (cont.isActive) cont.resume(null)
                    }
                } else {
                    val listener =
                        object : LocationListener {
                            override fun onLocationChanged(location: Location) {
                                runCatching { lm.removeUpdates(this) }
                                if (cont.isActive) cont.resume(location.toLocationFix())
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onStatusChanged(
                                provider: String?,
                                status: Int,
                                extras: android.os.Bundle?,
                            ) {}
                        }
                    cont.invokeOnCancellation {
                        runCatching { lm.removeUpdates(listener) }
                    }
                    try {
                        @Suppress("DEPRECATION")
                        lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                    } catch (_: SecurityException) {
                        if (cont.isActive) cont.resume(null)
                    } catch (_: Exception) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }
}
