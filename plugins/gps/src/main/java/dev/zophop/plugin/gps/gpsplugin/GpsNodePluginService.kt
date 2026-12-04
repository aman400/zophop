package dev.zophop.plugin.gps.gpsplugin

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Binder
import android.os.IBinder
import android.os.Process
import dev.zophop.plugin.api.ConfigFieldSpec
import dev.zophop.plugin.api.INodePluginService
import dev.zophop.plugin.api.NodeCategory
import dev.zophop.plugin.api.NodePluginManifest
import dev.zophop.plugin.api.NodePluginModule
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object GpsPluginModule : NodePluginModule {
    override val moduleId: String = "gps-plugin-module"

    override fun getManifests(): List<NodePluginManifest> =
        listOf(
            NodePluginManifest(
                typeId = "dev.zophop.gpsplugin.GET_LOCATION_ACTION",
                displayName = "Get Current Location",
                description = "Fetches current device GPS coordinates (latitude, longitude, accuracy) and Google Maps link",
                category = NodeCategory.ACTION,
                requiredPermissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                setupActivity = "dev.zophop.gpsplugin.SetupActivity",
                outputVariables = listOf("latitude", "longitude", "accuracy", "maps_url"),
                configSchema =
                    listOf(
                        ConfigFieldSpec.DropdownField(
                            key = "requireHighAccuracy",
                            label = "Require High Accuracy (GPS)",
                            options =
                                listOf(
                                    "true" to "Yes (GPS Provider)",
                                    "false" to "No (Network/Cell Tower is fine)",
                                ),
                        ),
                    ),
            ),
        )
}

class GpsNodePluginService : Service() {
    private val binder =
        object : INodePluginService.Stub() {
            override fun getPluginApiVersion(): Int {
                if (!isTrustedCaller()) throw SecurityException("Unauthorized caller")
                return 1
            }

            override fun getManifests(): List<NodePluginManifest> {
                if (!isTrustedCaller()) throw SecurityException("Unauthorized caller")
                return GpsPluginModule.getManifests()
            }

            @android.annotation.SuppressLint("MissingPermission")
            override fun executeNode(
                nodeId: String,
                configJson: String,
                inputContextJson: String,
            ): String =
                if (!isTrustedCaller()) {
                    fail("Unauthorized caller")
                } else {
                    executeLocationLookup()
                }

            @android.annotation.SuppressLint("MissingPermission")
            private fun executeLocationLookup(): String {
                val hasLocationPerm =
                    checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                val locationManager = getSystemService(LOCATION_SERVICE) as? LocationManager
                val location =
                    if (hasLocationPerm && locationManager != null) {
                        try {
                            locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                                ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                                ?: locationManager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
                        } catch (_: SecurityException) {
                            null
                        }
                    } else {
                        null
                    }

                return when {
                    !hasLocationPerm ->
                        fail("Location permissions (ACCESS_FINE_LOCATION or ACCESS_COARSE_LOCATION) not granted in GPS Plugin App")
                    locationManager == null ->
                        fail("LocationManager unavailable")
                    location == null ->
                        fail("Unable to determine device location (no cached GPS or network fix available)")
                    else -> {
                        val lat = location.latitude.toString()
                        val lon = location.longitude.toString()
                        val acc = location.accuracy.toString()
                        val mapsUrl = "https://maps.google.com/?q=$lat,$lon"

                        val outputMap =
                            buildJsonObject {
                                put("latitude", lat)
                                put("longitude", lon)
                                put("accuracy", acc)
                                put("maps_url", mapsUrl)
                            }

                        buildJsonObject {
                            put("isSuccess", true)
                            put("outputPort", "main")
                            put("logMessage", "Location: ($lat, $lon)")
                            put("outputDataMap", outputMap)
                            put("latitude", lat)
                            put("longitude", lon)
                            put("accuracy", acc)
                            put("maps_url", mapsUrl)
                        }.toString()
                    }
                }
            }

            private fun fail(reason: String) =
                buildJsonObject {
                    put("isSuccess", false)
                    put("errorReason", reason)
                }.toString()
        }

    private fun isTrustedCaller(): Boolean {
        val callingUid = Binder.getCallingUid()
        val myUid = Process.myUid()
        if (callingUid == myUid) return true
        return packageManager.checkSignatures(myUid, callingUid) == PackageManager.SIGNATURE_MATCH
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
