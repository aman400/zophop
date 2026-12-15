package dev.zophop.feature.location.engine

import android.location.Location
import dev.zophop.plugin.p2p.P2pLiveLocationControlPayload
import dev.zophop.plugin.p2p.P2pLiveLocationUpdatePayload
import kotlin.math.cos
import kotlin.math.round

interface LiveLocationTransport {
    suspend fun sendLiveLocationUpdate(
        peerId: String,
        payload: P2pLiveLocationUpdatePayload,
    ): Boolean

    suspend fun sendLiveLocationControl(
        peerId: String,
        topic: String,
        payload: P2pLiveLocationControlPayload,
    ): Boolean

    suspend fun createAndSendLiveLocationAnchorMessage(
        peerId: String,
        chatId: String,
        sessionId: String,
        mode: String,
        expiresAtMs: Long,
        isApproximate: Boolean,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
    ): String
}

object LiveLocationGeoUtils {
    private const val APPROX_LAT_STEP_DEG = 0.009 // ~1 km

    /**
     * Snaps coordinates to a ~1 km grid when [isApproximate] is enabled.
     */
    fun applyPrecision(
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        isApproximate: Boolean,
    ): Triple<Double, Double, Float> {
        if (!isApproximate) {
            return Triple(latitude, longitude, accuracyMeters)
        }
        val approxLat = round(latitude / APPROX_LAT_STEP_DEG) * APPROX_LAT_STEP_DEG
        val cosLat = cos(Math.toRadians(approxLat)).coerceAtLeast(0.2)
        val lngStep = APPROX_LAT_STEP_DEG / cosLat
        val approxLng = round(longitude / lngStep) * lngStep
        return Triple(approxLat, approxLng, maxOf(accuracyMeters, 1000f))
    }

    fun distanceMeters(
        lat1: Double,
        lng1: Double,
        lat2: Double,
        lng2: Double,
    ): Float {
        val results = FloatArray(1)
        Location.distanceBetween(lat1, lng1, lat2, lng2, results)
        return results[0]
    }
}
