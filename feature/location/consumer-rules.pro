# Keep WorkManager worker and Android ForegroundService in :feature:location
-keep class dev.zophop.feature.location.service.LiveLocationForegroundService { *; }
-keep class dev.zophop.feature.location.worker.LongTermLocationWorker { *; }

# Preserve MapLibre Native JNI callbacks, HTTP module, and GeoJSON models
-keep class org.maplibre.android.** { *; }
-keepclassmembers class org.maplibre.android.** { *; }
-keep class org.maplibre.geojson.** { *; }
-dontwarn org.maplibre.**
